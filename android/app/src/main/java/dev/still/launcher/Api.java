package dev.still.launcher;

import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class Api {
    final String base, token;
    Api(String base, String token) throws Exception {
        URI uri = new URI(base.trim());
        boolean localDebug = dev.still.launcher.BuildConfig.DEBUG && "http".equals(uri.getScheme()) &&
                ("10.0.2.2".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
        if ((!"https".equals(uri.getScheme()) && !localDebug) || uri.getHost() == null || uri.getRawUserInfo() != null ||
                uri.getRawQuery() != null || uri.getRawFragment() != null || !(uri.getPath().isEmpty() || uri.getPath().equals("/")))
            throw new Exception("Use an HTTPS companion address, without a path.");
        if (token.length() < 32) throw new Exception("Enter the pairing token from your Mac.");
        this.base = base.trim().replaceAll("/+$", ""); this.token = token;
    }
    HttpURLConnection connection(String path) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URI(base + path).toURL().openConnection();
        conn.setInstanceFollowRedirects(false); conn.setConnectTimeout(10000); conn.setReadTimeout(20000);
        conn.setRequestProperty("Authorization", "Bearer " + token); return conn;
    }
    static final class HttpError extends Exception { final int status; HttpError(int status, String message) { super(message); this.status = status; } }
    JSONObject request(String path, JSONObject data) throws Exception {
        // Diagnostic uploads are not themselves logged, to avoid feedback loops while offline.
        boolean tracked = !path.startsWith("/v1/diagnostics") && !path.startsWith("/v1/reports");
        String route = (data == null ? "GET " : "POST ") + path.replaceAll("^/v1/jobs/[^/]+$", "/v1/jobs/:id");
        String requestId = path.startsWith("/v1/jobs/") ? path.substring(9) : data != null && path.equals("/v1/jobs") ? data.optString("id") : UUID.randomUUID().toString();
        long started = System.currentTimeMillis(); int code = 0;
        HttpURLConnection conn = connection(path); conn.setRequestProperty("X-Still-Request-Id", requestId);
        if (path.equals("/v1/reports") || path.equals("/v1/voice-samples")) conn.setReadTimeout(60000); // Both carry a few MB.
        try {
            if (data != null) {
                conn.setRequestMethod("POST"); conn.setDoOutput(true); conn.setRequestProperty("Content-Type", "application/json");
                try (var out = conn.getOutputStream()) { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            code = conn.getResponseCode();
            var stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String text = ""; if (stream != null) try (stream) { text = new String(stream.readNBytes(200000), StandardCharsets.UTF_8); }
            JSONObject result;
            try { result = new JSONObject(text); } catch (Exception e) { throw new HttpError(code, "Companion returned an unexpected response (" + code + ")."); }
            if (code < 200 || code >= 300) throw new HttpError(code, result.optString("error", "Connection failed (" + code + ")."));
            if (tracked) Diagnostics.network(route, code, System.currentTimeMillis() - started, requestId, null);
            return result;
        } catch (Exception e) {
            if (tracked) Diagnostics.network(route, code, System.currentTimeMillis() - started, requestId, e);
            throw e;
        } finally { conn.disconnect(); }
    }
}
