package dev.still.launcher;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App diagnostics: a durable outbox of crash, error, network, and navigation events, plus
 * user-filed reports. Events hold names, statuses, and stack traces, never chat text or tokens.
 */
final class Diagnostics {
    private static final String TAG = "Still";
    private static final int OUTBOX_LIMIT = 2000, TRAIL_LIMIT = 40, REPORT_LIMIT = 20;
    private static final Object lock = new Object();
    private static final ArrayDeque<JSONObject> trail = new ArrayDeque<>();
    private static final ExecutorService sender = Executors.newSingleThreadExecutor();
    /** Appends to the outbox off the calling thread: the sender holds the same lock while it rewrites the file. */
    private static final ExecutorService writer = Executors.newSingleThreadExecutor();
    static final String session = UUID.randomUUID().toString();
    private static android.app.Application app; private static String device = "unknown";
    private static long lastFlush;

    static void init(Context context) {
        synchronized (lock) { if (app != null) return; app = (android.app.Application) context.getApplicationContext(); }
        RequestLog.init(app);
        SharedPreferences prefs = app.getSharedPreferences("still", 0);
        device = prefs.getString("device", "");
        if (device.isEmpty()) { device = UUID.randomUUID().toString(); prefs.edit().putString("device", device).apply(); }
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            // Written synchronously: the process is about to die, and the next launch uploads it.
            try { JSONObject event = event("crash", "fatal", error.getClass().getName(), thread.getName() + ": " + error.getMessage(), stack(error), "", 0, 0); if (event != null) save(event); } catch (Throwable ignored) {}
            if (previous != null) previous.uncaughtException(thread, error);
        });
        sender.execute(Diagnostics::previousExits);
        record("action", "info", "app_start", BuildConfig.VERSION_NAME, "", "", 0, 0);
    }

    static String device() { return device; }

    static void screen(String name) { record("screen", "info", name, "", "", "", 0, 0); }
    static void action(String name, String detail) { record("action", "info", name, detail, "", "", 0, 0); }
    static void error(String name, Throwable error) {
        record("error", "error", name, error == null ? "" : error.getClass().getSimpleName() + ": " + error.getMessage(), error == null ? "" : stack(error), "", 0, 0);
        flushSoon();
    }
    static void error(String name, String detail) { record("error", "error", name, detail, "", "", 0, 0); flushSoon(); }
    static void network(String route, int status, long duration, String requestId, Throwable error) {
        boolean failed = error != null || status >= 400;
        record("network", failed ? "error" : "info", route, error == null ? "" : error.getClass().getSimpleName() + ": " + error.getMessage(), "", requestId, status, duration);
        if (failed) flushSoon();
    }

    private static void record(String kind, String level, String name, String detail, String stack, String requestId, int status, long duration) {
        JSONObject event = event(kind, level, name, detail, stack, requestId, status, duration);
        if (event != null) writer.execute(() -> save(event));
    }
    /** Builds the event, logs it, and adds it to the in-memory trail; null if it couldn't be built. */
    private static JSONObject event(String kind, String level, String name, String detail, String stack, String requestId, int status, long duration) {
        try {
            JSONObject event = new JSONObject().put("id", UUID.randomUUID().toString()).put("at", System.currentTimeMillis())
                .put("kind", kind).put("level", level).put("device", device).put("session", session).put("build", BuildConfig.VERSION_NAME)
                .put("screen", MainActivity.currentPage).put("name", clip(name, 100)).put("detail", clip(detail, 500)).put("stack", clip(stack, 8000))
                .put("requestId", clip(requestId, 80)).put("status", status).put("durationMs", duration);
            Log.println(level.equals("info") ? Log.INFO : Log.ERROR, TAG, kind + " " + name + (detail.isEmpty() ? "" : " " + clip(detail, 200)));
            synchronized (trail) { trail.addLast(event); while (trail.size() > TRAIL_LIMIT) trail.removeFirst(); }
            return event;
        } catch (Exception e) { Log.w(TAG, "Diagnostic not recorded", e); return null; }
    }
    private static void save(JSONObject event) {
        try {
            synchronized (lock) {
                if (app == null) return;
                File file = outbox();
                try (FileOutputStream out = new FileOutputStream(file, true)) { out.write((event + "\n").getBytes(StandardCharsets.UTF_8)); }
                if (file.length() > 4_000_000) { List<String> lines = lines(); write(lines.subList(Math.max(0, lines.size() - OUTBOX_LIMIT), lines.size())); }
            }
        } catch (Exception e) { Log.w(TAG, "Diagnostic not recorded", e); }
    }

    /** Recent events from this run, attached to reports so the Mac sees what led up to them. */
    static JSONArray trail() { synchronized (trail) { return new JSONArray(new ArrayList<>(trail)); } }

    /** Save first, then send: a report survives a dropped connection or companion restart. */
    static void submitReport(JSONObject report, Callback done) {
        sender.execute(() -> {
            try {
                File folder = reports(); File file = new File(folder, report.getString("id") + ".json");
                File temp = new File(folder, file.getName() + ".tmp");
                Files.write(temp.toPath(), report.toString().getBytes(StandardCharsets.UTF_8)); if (!temp.renameTo(file)) throw new Exception("Could not save report.");
                File[] saved = folder.listFiles((dir, name) -> name.endsWith(".json"));
                if (saved != null && saved.length > REPORT_LIMIT) { Arrays.sort(saved, (a, b) -> Long.compare(a.lastModified(), b.lastModified())); for (int i = 0; i < saved.length - REPORT_LIMIT; i++) saved[i].delete(); }
            } catch (Exception e) { done.finished(false); return; }
            done.finished(sendAll());
        });
    }
    interface Callback { void finished(boolean sent); }

    static void flushSoon() {
        long now = System.currentTimeMillis(); if (now - lastFlush < 5000) return; lastFlush = now;
        sender.execute(Diagnostics::sendAll);
    }
    static int pendingReports() { File[] files = reports().listFiles((d, n) -> n.endsWith(".json")); return files == null ? 0 : files.length; }

    private static boolean sendAll() {
        Api api;
        try { SharedPreferences prefs = app.getSharedPreferences("still", 0); api = new Api(prefs.getString("url", ""), Secrets.read(app)); }
        catch (Exception e) { return false; } // Not paired yet; everything stays queued.
        boolean ok = true;
        try {
            while (true) {
                List<String> batch; synchronized (lock) { List<String> all = lines(); batch = new ArrayList<>(all.subList(0, Math.min(50, all.size()))); }
                if (batch.isEmpty()) break;
                JSONArray events = new JSONArray(); for (String line : batch) try { events.put(new JSONObject(line)); } catch (Exception ignored) {}
                try { if (events.length() > 0) api.request("/v1/diagnostics", new JSONObject().put("events", events)); }
                catch (Api.HttpError e) { if (e.status != 400) throw e; Log.w(TAG, "Dropping rejected diagnostics: " + e.getMessage()); }
                synchronized (lock) { List<String> all = lines(); write(all.subList(Math.min(batch.size(), all.size()), all.size())); }
            }
        } catch (Exception e) { ok = false; }
        try { RequestLog.send(api); } catch (Exception e) { ok = false; } // What was asked of the assistant (text included), to the paired Mac only.
        File[] files = reports().listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) for (File file : files) {
            try {
                JSONObject report = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                if (System.currentTimeMillis() - report.optLong("at") > 7L * 86400000) { file.delete(); continue; }
                api.request("/v1/reports", report); file.delete();
            } catch (Api.HttpError e) {
                ok = false; if (e.status == 400) { file.delete(); error("report_rejected", e.getMessage()); }
            } catch (Exception e) { ok = false; Log.w(TAG, "Report not sent yet: " + e.getMessage()); }
        }
        return ok;
    }

    /** Native crashes, ANRs, and OS kills are invisible to the Java crash handler; Android reports them on the next launch. */
    private static void previousExits() {
        try {
            SharedPreferences prefs = app.getSharedPreferences("still", 0); long seen = prefs.getLong("lastExit", 0), newest = seen;
            for (ApplicationExitInfo exit : app.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 10)) {
                if (exit.getTimestamp() <= seen) continue; newest = Math.max(newest, exit.getTimestamp());
                int reason = exit.getReason(); String name, level, trace = "";
                switch (reason) {
                    case ApplicationExitInfo.REASON_ANR: name = "anr"; level = "fatal"; trace = trace(exit); break;
                    case ApplicationExitInfo.REASON_CRASH_NATIVE: name = "native_crash"; level = "fatal"; break;
                    case ApplicationExitInfo.REASON_CRASH: name = "crash"; level = "error"; break; // Stack already captured by the handler.
                    case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: name = "initialization_failure"; level = "fatal"; break;
                    case ApplicationExitInfo.REASON_LOW_MEMORY: name = "low_memory"; level = "warning"; break;
                    case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: name = "excessive_resource_usage"; level = "warning"; break;
                    default: continue;
                }
                record("process_exit", level, name, String.valueOf(exit.getDescription()), trace, "", 0, 0);
            }
            if (newest > seen) prefs.edit().putLong("lastExit", newest).apply();
        } catch (Exception e) { Log.w(TAG, "Exit reasons unavailable", e); }
        sendAll();
    }
    private static String trace(ApplicationExitInfo exit) {
        try (var in = exit.getTraceInputStream()) { return in == null ? "" : new String(in.readNBytes(8000), StandardCharsets.UTF_8); } catch (Exception e) { return ""; }
    }

    /** This app's own recent logcat lines. Android does not let a normal app read other apps' logs. */
    static String ownLogs() {
        try {
            Process process = new ProcessBuilder("logcat", "-d", "-t", "400", "--pid", String.valueOf(android.os.Process.myPid())).redirectErrorStream(true).start();
            try (var in = process.getInputStream()) { byte[] bytes = in.readNBytes(100_000); process.destroy(); return new String(bytes, StandardCharsets.UTF_8); }
        } catch (Exception e) { return ""; }
    }

    static String stack(Throwable error) { StringWriter out = new StringWriter(); error.printStackTrace(new PrintWriter(out)); return out.toString(); }
    private static String clip(String value, int max) { return value == null ? "" : value.length() > max ? value.substring(0, max) : value; }
    private static File outbox() { return new File(app.getFilesDir(), "diagnostics.jsonl"); }
    private static File reports() { File dir = new File(app.getFilesDir(), "reports"); dir.mkdirs(); return dir; }
    private static List<String> lines() throws Exception {
        File file = outbox(); if (!file.exists()) return new ArrayList<>();
        List<String> lines = new ArrayList<>(); for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) if (!line.isBlank()) lines.add(line);
        return lines;
    }
    private static void write(List<String> lines) throws Exception {
        File file = outbox(), temp = new File(file.getPath() + ".tmp");
        Files.write(temp.toPath(), lines.isEmpty() ? new byte[0] : (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        if (!temp.renameTo(file)) throw new Exception("Could not update diagnostics outbox.");
    }
}
