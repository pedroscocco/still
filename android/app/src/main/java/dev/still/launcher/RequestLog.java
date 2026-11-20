package dev.still.launcher;

import android.content.Context;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What was asked of the assistant, one record per request: the words sent, the raw transcript when they were spoken,
 * how they were sent, and what came of it. Unlike {@link Diagnostics}, this holds the text, so it goes only to the
 * paired Mac (`.local/observability/requests.json`), to find requests that took several tries. A record is saved
 * again as the request moves on (sent, then acted or answered, then the stream's end); the Mac keeps the latest
 * version of each id.
 */
final class RequestLog {
    /** How the words were sent. */
    static final String HOME_LISTEN = "home_listen", COMPOSER_TYPED = "composer_typed", COMPOSER_DICTATED = "composer_dictated", RETRY = "retry";
    private static final int OUTBOX_LIMIT = 500, TEXT_MAX = 2000;
    private static final Object lock = new Object();
    private static final ExecutorService writer = Executors.newSingleThreadExecutor();
    private static File dir;

    static void init(Context context) { synchronized (lock) { if (dir == null) dir = context.getApplicationContext().getFilesDir(); } }

    /** One request, from sending to the end of the model's stream. Thread-safe: the stream and the UI both report to it. */
    static final class Entry {
        private final JSONObject record = new JSONObject(); private final long started = System.currentTimeMillis();
        private Entry(String mode, String text, String transcript, String retryOf) {
            try {
                record.put("id", UUID.randomUUID().toString()).put("at", started).put("device", Diagnostics.device()).put("session", Diagnostics.session)
                    .put("build", BuildConfig.VERSION_NAME).put("mode", mode).put("text", clip(text)).put("outcome", "pending");
                if (transcript != null && !transcript.isBlank()) record.put("transcript", clip(transcript.trim()));
                if (retryOf != null) record.put("retryOf", retryOf);
            } catch (Exception ignored) {}
        }
        /** Opened by its exact name, without the model. */
        synchronized void opened(String packageName) { set("outcome", "opened_by_name").set("action", "open_app → " + packageName).set("target", packageName).set("ms", elapsed()); save(); }
        /** The model chose an action; {@code description} is "tool → package" (see Actions.describe). */
        synchronized void action(String description) {
            int arrow = description.indexOf(" → ");
            set("outcome", "action").set("action", description).set("ms", elapsed());
            if (arrow > 0) set("target", description.substring(arrow + 3)); save();
        }
        /** Shown the block screen instead of the app. */
        synchronized void blocked() { set("blocked", true); save(); }
        synchronized void answered(String text) { set("outcome", "answer").set("answer", clip(text)).set("answerChars", text.length()).set("ms", elapsed()); save(); }
        synchronized void failed(String message) { set("outcome", "error").set("error", clip(message == null ? "" : message)).set("ms", elapsed()); save(); }
        synchronized void signedOut() { set("outcome", "signed_out"); save(); }
        /** Left before an outcome (Back, home, another page). */
        synchronized void cancelled() { if ("pending".equals(record.optString("outcome"))) { set("outcome", "cancelled").set("ms", elapsed()); save(); } }
        /** The model's stream ended after an action; {@code error} is set when it was cut (typically as the opened app took over). */
        synchronized void streamEnded(String error) { set("streamMs", elapsed()); if (error != null) set("tailError", clip(error)); save(); }

        private Entry set(String key, Object value) { try { record.put(key, value); } catch (Exception ignored) {} return this; }
        private long elapsed() { return System.currentTimeMillis() - started; }
        private void save() { set("updatedAt", System.currentTimeMillis()); String line = record.toString(); writer.execute(() -> append(line)); }
    }

    /** Starts a record and saves it at once, so a request that never finishes still shows as pending. */
    static Entry start(String mode, String text, String transcript, String retryOf) { Entry e = new Entry(mode, text, transcript, retryOf); synchronized (e) { e.save(); } return e; }

    private static void append(String line) {
        try {
            synchronized (lock) {
                if (dir == null) return;
                File file = outbox();
                try (FileOutputStream out = new FileOutputStream(file, true)) { out.write((line + "\n").getBytes(StandardCharsets.UTF_8)); }
                List<String> lines = lines(); if (lines.size() > OUTBOX_LIMIT) write(lines.subList(lines.size() - OUTBOX_LIMIT, lines.size()));
            }
        } catch (Exception e) { Log.w("Still", "Request not logged", e); }
    }

    /** Called from Diagnostics' sender with the paired companion. Throws if the companion can't be reached; everything stays queued. */
    static void send(Api api) throws Exception {
        while (true) {
            List<String> batch; synchronized (lock) { if (dir == null) return; List<String> all = lines(); batch = new ArrayList<>(all.subList(0, Math.min(50, all.size()))); }
            if (batch.isEmpty()) return;
            JSONArray requests = new JSONArray(); for (String line : batch) try { requests.put(new JSONObject(line)); } catch (Exception ignored) {}
            try { if (requests.length() > 0) api.request("/v1/requests", new JSONObject().put("requests", requests)); }
            catch (Api.HttpError e) { if (e.status != 400 && e.status != 404) throw e; Log.w("Still", "Dropping rejected request log: " + e.status); } // 404: a companion without the request log.
            synchronized (lock) { List<String> all = lines(); write(all.subList(Math.min(batch.size(), all.size()), all.size())); }
        }
    }

    private static String clip(String value) { return value == null ? "" : value.length() > TEXT_MAX ? value.substring(0, TEXT_MAX) : value; }
    private static File outbox() { return new File(dir, "requests.jsonl"); }
    private static List<String> lines() throws Exception {
        File file = outbox(); if (!file.exists()) return new ArrayList<>();
        List<String> lines = new ArrayList<>(); for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) if (!line.isBlank()) lines.add(line);
        return lines;
    }
    private static void write(List<String> lines) throws Exception {
        File file = outbox(), temp = new File(file.getPath() + ".tmp");
        Files.write(temp.toPath(), lines.isEmpty() ? new byte[0] : (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        if (!temp.renameTo(file)) throw new Exception("Could not update the request log.");
    }
}
