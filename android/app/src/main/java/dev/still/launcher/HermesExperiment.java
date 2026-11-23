package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.os.SystemClock;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Experiment "Hermes from home": what you say or type to the assistant goes to Pedro's Hermes agent on the Mac,
 * through the paired companion ({@code POST /v1/experiments/hermes/chat}, backend/experiments/hermes.mjs), instead
 * of ChatGPT. Replies are text on the answer page; nothing Hermes says reaches {@link Actions}. One conversation per
 * home chat: it carries on while you reply (or ask again within {@link #CHAT_MS}) and Done ends it.
 */
final class HermesExperiment implements Experiment, Experiment.Answers {
    static final long CHAT_MS = 10 * 60_000;
    private static final String NOT_PAIRED = "Pair the Mac companion in Settings to talk to Hermes.";
    private static final String UNREACHABLE = "Couldn’t reach your Mac, so Hermes can’t answer. Check that it’s awake and on Tailscale.";
    private static String chat; private static long lastTurn; // In memory only: a restart starts a new conversation.

    public String id() { return "hermes"; }
    public String title() { return "Hermes from home"; }
    public String description() { return "Talking or typing to the assistant goes to your Hermes agent on the Mac instead of ChatGPT. Replies are text only."; }
    public String who() { return "Hermes"; }

    public void settings(Activity a, Ink ink, LinearLayout panel) {
        panel.addView(ink.text("Needs the Mac companion paired (Settings › Mac companion) and Hermes’s API server set up on the Mac. Hermes can’t open apps or do anything on the phone; app names still open apps.", 14, ink.soft, ink.sans));
        TextView result = ink.text("", 14, ink.soft, ink.sans);
        panel.addView(ink.link("Test Hermes", () -> {
            result.setText("Asking your Mac…");
            new Thread(() -> {
                String said;
                try { JSONObject ok = api(a).request("/v1/experiments/hermes/health", null); said = "Hermes is answering on your Mac (" + ok.optString("model", "hermes-agent") + ")."; }
                catch (Api.HttpError e) { said = e.getMessage(); }
                catch (Exception e) { said = paired(a) ? UNREACHABLE : NOT_PAIRED; }
                String shown = said; a.runOnUiThread(() -> result.setText(shown));
            }, "still-hermes-test").start();
        }));
        panel.addView(result);
    }
    public void off(Context c) { end(c); }
    public void end(Context c) { synchronized (HermesExperiment.class) { chat = null; lastTurn = 0; } }

    private static boolean paired(Context c) { return !c.getSharedPreferences("still", 0).getString("url", "").isEmpty(); }
    private static Api api(Context c) throws Exception { return new Api(c.getSharedPreferences("still", 0).getString("url", ""), Secrets.read(c)); }
    /** The current home chat, or a new one when there's none or it went quiet. */
    private static synchronized String chatId() {
        long now = SystemClock.elapsedRealtime();
        if (chat == null || now - lastTurn > CHAT_MS) chat = UUID.randomUUID().toString();
        lastTurn = now; return chat;
    }

    public Assistant.Running ask(Context c, String prompt, Assistant.Listener listener) {
        AtomicBoolean cancelled = new AtomicBoolean(); AtomicReference<HttpURLConnection> connection = new AtomicReference<>();
        new Thread(() -> {
            String route = "POST /v1/experiments/hermes/chat", requestId = UUID.randomUUID().toString(); long started = System.currentTimeMillis(); int code = 0;
            StringBuilder reply = new StringBuilder(); String id = chatId();
            try {
                Api api; try { api = api(c); } catch (Exception e) { if (!cancelled.get()) listener.failed(NOT_PAIRED); return; }
                HttpURLConnection conn = api.connection("/v1/experiments/hermes/chat"); connection.set(conn);
                conn.setRequestProperty("X-Still-Request-Id", requestId); conn.setReadTimeout(45000); // The companion sends a line at least every 10 s.
                conn.setRequestMethod("POST"); conn.setDoOutput(true); conn.setRequestProperty("Content-Type", "application/json");
                try (var out = conn.getOutputStream()) { out.write(new JSONObject().put("chat", id).put("message", prompt).toString().getBytes(StandardCharsets.UTF_8)); }
                code = conn.getResponseCode();
                if (code != 200) {
                    String message = "Hermes couldn’t answer (" + code + ").";
                    var err = conn.getErrorStream();
                    if (err != null) try (err) { message = new JSONObject(new String(err.readNBytes(20000), StandardCharsets.UTF_8)).optString("error", message); } catch (Exception ignored) {}
                    Diagnostics.network(route, code, System.currentTimeMillis() - started, requestId, null);
                    if (!cancelled.get()) listener.failed(message); return;
                }
                String outcome = null;
                try (BufferedReader lines = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String line; outcome == null && (line = lines.readLine()) != null; ) {
                        if (cancelled.get()) return;
                        JSONObject event; try { event = new JSONObject(line); } catch (Exception e) { continue; }
                        switch (event.optString("type")) {
                            case "text" -> { reply.append(event.optString("delta")); listener.text(reply.toString()); }
                            case "tool" -> listener.working("Hermes is using " + event.optString("tool", "a tool") + "…");
                            case "done" -> outcome = "done";
                            case "error" -> outcome = event.optString("error", "Hermes couldn’t answer.");
                            default -> {} // "wait": still working.
                        }
                    }
                }
                Diagnostics.network(route, code, System.currentTimeMillis() - started, requestId, null);
                if (cancelled.get()) return;
                synchronized (HermesExperiment.class) { if (id.equals(chat)) lastTurn = SystemClock.elapsedRealtime(); }
                if ("done".equals(outcome) && reply.length() > 0) { Diagnostics.action("exp_hermes_answer", reply.length() + " chars in " + (System.currentTimeMillis() - started) + " ms"); listener.answered(reply.toString().trim()); }
                else { Diagnostics.action("exp_hermes_failed", outcome == null ? "cut" : "done".equals(outcome) ? "empty" : "error"); listener.failed(outcome == null ? "Hermes’s reply was cut off. Try again." : "done".equals(outcome) ? "Hermes sent an empty reply." : outcome); }
            } catch (Exception e) {
                if (cancelled.get()) return;
                Diagnostics.network(route, code, System.currentTimeMillis() - started, requestId, e);
                listener.failed(reply.length() > 0 ? "Hermes’s reply was cut off. Try again." : UNREACHABLE);
            }
        }, "still-hermes").start();
        return () -> { cancelled.set(true); HttpURLConnection conn = connection.get(); if (conn != null) conn.disconnect(); };
    }
}
