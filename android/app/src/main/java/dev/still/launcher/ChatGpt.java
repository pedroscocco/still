package dev.still.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * "Sign in with ChatGPT" and model requests from the phone, using the same OAuth client and endpoint as
 * the Codex CLI, so requests use the user's ChatGPT plan. This endpoint is undocumented and may change.
 * Tokens are stored encrypted with Android Keystore and never logged.
 */
final class ChatGpt {
    static final String MODEL = "gpt-6.1-terra", EFFORT = "low";
    private static final String CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann", ISSUER = "https://auth.openai.com";
    private static final int PORT = 1455; private static final String REDIRECT = "http://127.0.0.1:" + PORT + "/auth/callback";
    private static final String RESPONSES = "https://chatgpt.com/backend-api/codex/responses", TRANSCRIBE = "https://chatgpt.com/backend-api/transcribe";
    private static final SecureRandom random = new SecureRandom();
    private static final Object tokenLock = new Object();
    private static ServerSocket callbackServer;
    /** Debug builds only: a local fake of the model endpoint for emulator tests. Ignored in release builds. */
    static volatile String debugEndpoint = "";
    private static boolean fake() { return BuildConfig.DEBUG && !debugEndpoint.isEmpty(); }

    static final class SignedOut extends Exception { SignedOut(String m) { super(m); } }
    interface SignInDone { void finished(String error); } // null on success

    // ---- Account ----

    private static JSONObject tokens(Context c) { try { String s = Secrets.get(c, "chatgpt"); return s.isEmpty() ? null : new JSONObject(s); } catch (Exception e) { return null; } }
    static boolean signedIn(Context c) { return fake() || tokens(c) != null; }
    static JSONObject claims(String jwt) {
        try { return new JSONObject(new String(Base64.decode(jwt.split("\\.")[1], Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP), StandardCharsets.UTF_8)); }
        catch (Exception e) { return new JSONObject(); }
    }
    static String email(Context c) { JSONObject t = tokens(c); return t == null ? "" : claims(t.optString("id_token")).optString("email"); }
    /** First name from the ChatGPT profile, for the home greeting. */
    static String firstName(Context c) {
        JSONObject t = tokens(c); if (t == null) return "";
        String name = claims(t.optString("id_token")).optString("name").trim(); return name.isEmpty() ? "" : name.split("\\s+")[0];
    }
    /** The full name on the ChatGPT profile; Transcribe drops a cloud transcript that is only this (made up from near-silence). */
    static String fullName(Context c) { JSONObject t = tokens(c); return t == null ? "" : claims(t.optString("id_token")).optString("name").trim(); }
    static void signOut(Context c) { try { Secrets.put(c, "chatgpt", ""); } catch (Exception ignored) {} }

    // ---- Sign-in: browser + loopback callback, as the Codex CLI does ----

    private static String b64(byte[] bytes) { return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }
    private static String enc(String v) { return URLEncoder.encode(v, StandardCharsets.UTF_8); }

    /**
     * Starts the local callback listener and returns the browser intent for the ChatGPT sign-in page.
     * The callback arrives while Still is in the background, where Android may block its network access,
     * so the listener only records the code; {@link #finishSignIn} exchanges it once Still is back in view.
     */
    static Intent beginSignIn(Context context) throws Exception {
        byte[] raw = new byte[64]; random.nextBytes(raw); String verifier = b64(raw);
        String challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        byte[] stateBytes = new byte[32]; random.nextBytes(stateBytes); String state = b64(stateBytes);
        synchronized (ChatGpt.class) {
            pending = null;
            if (callbackServer != null) try { callbackServer.close(); } catch (Exception ignored) {}
            callbackServer = new ServerSocket(); callbackServer.setReuseAddress(true);
            callbackServer.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT)); callbackServer.setSoTimeout(10 * 60_000);
        }
        ServerSocket server = callbackServer;
        new Thread(() -> listen(server, verifier, state), "still-signin").start();
        String url = ISSUER + "/oauth/authorize?response_type=code&client_id=" + CLIENT_ID + "&redirect_uri=" + enc(REDIRECT)
            + "&code_challenge=" + challenge + "&code_challenge_method=S256&state=" + state + "&scope=" + enc("openid profile email offline_access")
            + "&id_token_add_organizations=true&codex_cli_simplified_flow=true&originator=codex_cli_rs";
        return new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** {code, verifier} from a valid callback, or {null, error message}. */
    private static volatile String[] pending;

    private static void listen(ServerSocket server, String verifier, String state) {
        try (server) {
            while (true) {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(10_000);
                    String line = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
                    if (line == null || !line.startsWith("GET ")) continue;
                    URI uri = URI.create(line.split(" ")[1]);
                    if (!"/auth/callback".equals(uri.getPath())) { page(socket.getOutputStream(), 404, "Not found.", false); continue; }
                    Map<String, String> query = new HashMap<>();
                    if (uri.getRawQuery() != null) for (String pair : uri.getRawQuery().split("&")) {
                        int i = pair.indexOf('='); if (i > 0) query.put(URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
                    }
                    String code = query.get("code"), error = null;
                    if (!state.equals(query.get("state"))) error = "Sign-in expired. Try again from Still.";
                    else if (query.containsKey("error") || code == null || code.isEmpty()) error = "ChatGPT sign-in was not completed.";
                    pending = error == null ? new String[]{code, verifier} : new String[]{null, error};
                    page(socket.getOutputStream(), error == null ? 200 : 400, error == null ? "Almost done. Return to Still to finish signing in." : error, true);
                    return;
                }
            }
        } catch (Exception ignored) {} // Timed out or replaced by a newer sign-in.
    }

    /** Completes a sign-in whose callback has arrived. Call when Still is in view; does nothing otherwise. */
    static void finishSignIn(Context context, SignInDone done) {
        String[] p; synchronized (ChatGpt.class) { p = pending; pending = null; }
        if (p == null) return;
        if (p[0] == null) { done.finished(p[1]); return; }
        Context c = context.getApplicationContext();
        new Thread(() -> {
            String error = null;
            for (int attempt = 0; ; attempt++) {
                try { exchange(c, p[0], p[1]); break; }
                catch (java.io.IOException e) {
                    if (attempt < 3) { try { Thread.sleep(1500L * (attempt + 1)); } catch (InterruptedException ignored) {} continue; }
                    error = "Couldn’t reach ChatGPT to finish signing in. Check your connection and try again."; Diagnostics.error("chatgpt_signin", e.getClass().getSimpleName() + ": " + e.getMessage()); break;
                } catch (Exception e) { error = "ChatGPT sign-in failed. Try again."; Diagnostics.error("chatgpt_signin", e.getClass().getSimpleName() + ": " + e.getMessage()); break; }
            }
            done.finished(error);
        }, "still-signin-exchange").start();
    }

    private static void page(OutputStream out, int status, String message, boolean back) throws Exception {
        String html = "<!doctype html><meta name=viewport content='width=device-width'><body style='background:#101310;color:#EBEEE5;font:20px sans-serif;padding:32px'>"
            + "<p>" + message + "</p>" + (back ? "<p><a style='display:inline-block;padding:14px 22px;border-radius:12px;background:#D4E8B2;color:#101310;text-decoration:none' href='still://signed-in'>Return to Still</a></p>"
            + "<script>setTimeout(function(){location.href='still://signed-in'},300)</script>" : "");
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 " + status + " OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body); out.flush();
    }

    private static JSONObject post(String url, String contentType, String body) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URI(url).toURL().openConnection();
        try {
            conn.setConnectTimeout(15000); conn.setReadTimeout(30000); conn.setRequestMethod("POST"); conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", contentType);
            try (var out = conn.getOutputStream()) { out.write(body.getBytes(StandardCharsets.UTF_8)); }
            int code = conn.getResponseCode(); var in = code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String text = in == null ? "" : new String(in.readNBytes(200_000), StandardCharsets.UTF_8);
            if (code == 400 || code == 401) throw new SignedOut("Your ChatGPT sign-in expired. Sign in again in Settings.");
            if (code >= 300) throw new Exception("ChatGPT sign-in service returned " + code + ".");
            return new JSONObject(text);
        } finally { conn.disconnect(); }
    }

    private static void exchange(Context c, String code, String verifier) throws Exception {
        if (code == null || code.isEmpty()) throw new Exception("Missing code.");
        JSONObject t = post(ISSUER + "/oauth/token", "application/x-www-form-urlencoded", "grant_type=authorization_code&client_id=" + CLIENT_ID
            + "&code=" + enc(code) + "&redirect_uri=" + enc(REDIRECT) + "&code_verifier=" + enc(verifier));
        save(c, t);
        Diagnostics.action("chatgpt_signed_in", "");
    }

    private static void save(Context c, JSONObject t) throws Exception {
        JSONObject stored = new JSONObject().put("access_token", t.getString("access_token")).put("refresh_token", t.getString("refresh_token")).put("id_token", t.getString("id_token"));
        String account = claims(t.getString("id_token")).optJSONObject("https://api.openai.com/auth") == null ? "" : claims(t.getString("id_token")).getJSONObject("https://api.openai.com/auth").optString("chatgpt_account_id");
        Secrets.put(c, "chatgpt", stored.put("account_id", account).toString());
    }

    /** A valid access token, refreshing it (refresh tokens rotate) when it is close to expiry. */
    private static JSONObject fresh(Context c, boolean force) throws Exception {
        synchronized (tokenLock) {
            if (fake()) return new JSONObject().put("access_token", "debug").put("account_id", "debug");
            JSONObject t = tokens(c); if (t == null) throw new SignedOut("Sign in with ChatGPT in Settings first.");
            long expires = claims(t.getString("access_token")).optLong("exp") * 1000;
            if (!force && expires - System.currentTimeMillis() > 5 * 60_000) return t;
            JSONObject r;
            try { r = post(ISSUER + "/oauth/token", "application/json", new JSONObject().put("client_id", CLIENT_ID).put("grant_type", "refresh_token").put("refresh_token", t.getString("refresh_token")).toString()); }
            catch (SignedOut e) { signOut(c); Diagnostics.error("chatgpt_refresh", "rejected"); throw e; }
            JSONObject merged = new JSONObject().put("access_token", r.getString("access_token"))
                .put("refresh_token", r.optString("refresh_token", t.getString("refresh_token"))).put("id_token", r.optString("id_token", t.getString("id_token")));
            save(c, merged); return tokens(c);
        }
    }

    // ---- Responses (streamed) ----

    interface Stream { void text(String delta); void tool(String name, JSONObject arguments); }

    /** Sends one Responses request. Returns normally once the response completes; throws a user-facing message otherwise. */
    static void respond(Context c, JSONObject body, Stream stream, java.util.concurrent.atomic.AtomicReference<HttpURLConnection> handle) throws Exception {
        for (int attempt = 0; ; attempt++) {
            JSONObject t = fresh(c, attempt > 0);
            HttpURLConnection conn = (HttpURLConnection) new URI(fake() ? debugEndpoint : RESPONSES).toURL().openConnection(); if (handle != null) handle.set(conn);
            long started = System.currentTimeMillis(); int code = 0;
            try {
                conn.setConnectTimeout(15000); conn.setReadTimeout(90000); conn.setRequestMethod("POST"); conn.setDoOutput(true);
                conn.setRequestProperty("Authorization", "Bearer " + t.getString("access_token"));
                conn.setRequestProperty("chatgpt-account-id", t.optString("account_id"));
                conn.setRequestProperty("OpenAI-Beta", "responses=experimental"); conn.setRequestProperty("originator", "codex_cli_rs");
                conn.setRequestProperty("session_id", UUID.randomUUID().toString()); conn.setRequestProperty("Accept", "text/event-stream");
                conn.setRequestProperty("Content-Type", "application/json");
                try (var out = conn.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
                code = conn.getResponseCode();
                if (code == 401 && attempt == 0) continue;
                if (code != 200) {
                    String detail = ""; var err = conn.getErrorStream(); if (err != null) try (err) { detail = new String(err.readNBytes(4000), StandardCharsets.UTF_8); }
                    Diagnostics.network("POST chatgpt/responses", code, System.currentTimeMillis() - started, "", new Exception(detail.length() > 300 ? detail.substring(0, 300) : detail));
                    if (code == 401) { signOut(c); throw new SignedOut("Your ChatGPT sign-in expired. Sign in again in Settings."); }
                    if (code == 429) throw new Exception("ChatGPT usage limit reached. Try again later.");
                    throw new Exception("ChatGPT couldn’t answer (" + code + "). Try again.");
                }
                read(conn, stream);
                Diagnostics.network("POST chatgpt/responses", code, System.currentTimeMillis() - started, "", null);
                return;
            } catch (SignedOut e) { throw e; }
            catch (java.io.IOException e) {
                Diagnostics.network("POST chatgpt/responses", code, System.currentTimeMillis() - started, "", e);
                throw new Exception("Couldn’t reach ChatGPT. Check your connection.", e);
            } finally { conn.disconnect(); if (handle != null) handle.set(null); }
        }
    }

    // ---- Transcription (Settings › Dictation › Better transcription; see Transcribe) ----

    /**
     * Why a transcription request failed, as a short code for diagnostics and fallback: {@code signed_out},
     * {@code http 429}, {@code http 5xx}-style codes, {@code timeout}, {@code network}, {@code bad_response}.
     */
    static final class TranscribeFailed extends Exception { final String reason; TranscribeFailed(String reason) { super(reason); this.reason = reason; } }

    /** File extension the endpoint expects for a MIME type, as Codex maps them; null for an unsupported type. */
    static String audioExtension(String mime) {
        return switch (mime) { case "audio/wav" -> "wav"; case "audio/mpeg" -> "mp3"; case "audio/mp4" -> "m4a"; case "audio/webm" -> "webm"; case "audio/ogg" -> "ogg"; default -> null; };
    }

    /** The multipart body: one {@code file} field named {@code audio.<ext>}, byte for byte as Codex builds it. Pure, for tests. */
    static byte[] multipart(String boundary, String mime, byte[] audio) {
        String extension = audioExtension(mime); if (extension == null) throw new IllegalArgumentException("Unsupported audio type " + mime);
        byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio." + extension + "\"\r\nContent-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[head.length + audio.length + tail.length];
        System.arraycopy(head, 0, body, 0, head.length); System.arraycopy(audio, 0, body, head.length, audio.length); System.arraycopy(tail, 0, body, head.length + audio.length, tail.length);
        return body;
    }

    static String transcribe(Context c, byte[] audio, String mime) throws TranscribeFailed { return transcribe(c, audio, mime, 30_000, null); }

    /**
     * Transcribes one clip with ChatGPT's dictation endpoint, the one the Codex app uses for voice input with the same
     * sign-in: {@code POST https://chatgpt.com/backend-api/transcribe}, multipart with a single {@code file} field,
     * answering {@code {"text": …}}. Request shape from openai/codex {@code codex-rs/backend-client/src/client.rs},
     * {@code transcribe_audio} (commit 83c46d0, 2026-11). Undocumented: it may change or stop working, so every failure
     * is a {@link TranscribeFailed} for the caller to fall back on, never a crash. The audio is kept by OpenAI as a
     * ChatGPT file asset for 30 days. {@code timeoutMs} bounds connecting and reading; {@code handle} lets a caller
     * disconnect early. Returns the text, possibly empty.
     */
    static String transcribe(Context c, byte[] audio, String mime, int timeoutMs, java.util.concurrent.atomic.AtomicReference<HttpURLConnection> handle) throws TranscribeFailed {
        String boundary = UUID.randomUUID().toString(); byte[] body = multipart(boundary, mime, audio);
        for (int attempt = 0; ; attempt++) {
            JSONObject t;
            try { t = fresh(c, attempt > 0); }
            catch (SignedOut e) { throw new TranscribeFailed("signed_out"); }
            catch (java.io.IOException e) { throw new TranscribeFailed("network"); }
            catch (Exception e) { throw new TranscribeFailed("signed_out"); } // A refresh the sign-in service refused.
            long started = System.currentTimeMillis(); int code = 0; HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URI(fake() ? URI.create(debugEndpoint).resolve("/backend-api/transcribe").toString() : TRANSCRIBE).toURL().openConnection();
                if (handle != null) handle.set(conn);
                conn.setConnectTimeout(timeoutMs); conn.setReadTimeout(timeoutMs); conn.setRequestMethod("POST"); conn.setDoOutput(true); conn.setFixedLengthStreamingMode(body.length);
                conn.setRequestProperty("Authorization", "Bearer " + t.getString("access_token"));
                conn.setRequestProperty("ChatGPT-Account-Id", t.optString("account_id")); conn.setRequestProperty("User-Agent", "codex-cli"); conn.setRequestProperty("originator", "codex_cli_rs");
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary); conn.setRequestProperty("Accept", "application/json");
                try (var out = conn.getOutputStream()) { out.write(body); }
                code = conn.getResponseCode();
                if (code == 401 && attempt == 0) continue; // The token may have just expired; refresh once.
                if (code != 200) {
                    var err = conn.getErrorStream(); if (err != null) try (err) { err.readNBytes(4000); } // Drained, not logged: it could echo account details.
                    Diagnostics.network("POST chatgpt/transcribe", code, System.currentTimeMillis() - started, "", new Exception("HTTP " + code));
                    throw new TranscribeFailed("http " + code);
                }
                String text; try (var in = conn.getInputStream()) { text = new String(in.readNBytes(64 * 1024), StandardCharsets.UTF_8); }
                Diagnostics.network("POST chatgpt/transcribe", code, System.currentTimeMillis() - started, "", null);
                try { return new JSONObject(text).getString("text").trim(); } catch (Exception e) { throw new TranscribeFailed("bad_response"); }
            } catch (TranscribeFailed e) { throw e; }
            catch (java.net.SocketTimeoutException e) { Diagnostics.network("POST chatgpt/transcribe", code, System.currentTimeMillis() - started, "", e); throw new TranscribeFailed("timeout"); }
            catch (Exception e) { Diagnostics.network("POST chatgpt/transcribe", code, System.currentTimeMillis() - started, "", e); throw new TranscribeFailed("network"); }
            finally { if (conn != null) conn.disconnect(); if (handle != null) handle.set(null); }
        }
    }

    /** Server-sent events: text deltas stream to the screen; a completed function call is the action. */
    private static void read(HttpURLConnection conn, Stream stream) throws Exception {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder data = new StringBuilder(); String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("data:")) { data.append(line.substring(5).trim()); continue; }
                if (!line.isEmpty() || data.length() == 0) continue;
                JSONObject event = new JSONObject(data.toString()); data.setLength(0);
                switch (event.optString("type")) {
                    case "response.output_text.delta" -> stream.text(event.optString("delta"));
                    case "response.output_item.done" -> {
                        JSONObject item = event.optJSONObject("item");
                        if (item != null && "function_call".equals(item.optString("type"))) stream.tool(item.optString("name"), new JSONObject(item.optString("arguments", "{}")));
                    }
                    case "response.completed" -> { return; }
                    case "response.failed", "error" -> throw new Exception("ChatGPT couldn’t answer. Try again.");
                    default -> {}
                }
            }
        }
    }
}
