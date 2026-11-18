package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Process;
import android.provider.Settings;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Habit.Kind APP_MINUTES: whole minutes {@link Habit#app} was in the foreground on a local day, from Android's usage
 * events (needs usage access, Settings › Usage access). Each refresh reports today (since local midnight per
 * {@link Habits#today}) and backfills yesterday, so a day that ended while Still was out of view still gets its total.
 *
 * Foreground time comes from ACTIVITY_RESUMED / ACTIVITY_PAUSED pairs ({@link #foreground}), not queryUsageStats,
 * whose buckets don't line up with local midnight. See docs/implementation.md#habits.
 */
final class AppTimeSource implements HabitSource {
    static final AppTimeSource INSTANCE = new AppTimeSource();
    private AppTimeSource() {}

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "still-app-time"); t.setDaemon(true); return t; });

    @Override public boolean available(Context context) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class); if (ops == null) return false;
        int mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
        if (mode == AppOpsManager.MODE_DEFAULT) return context.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED;
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    @Override public String unavailableNote(Context context) { return "Allow usage access"; }

    /** A short calm explanation, then Settings › Usage access (Still's own page where the phone supports it). Still re-checks on resume. */
    @Override public void requestAccess(Activity activity, Runnable done) {
        AtomicBoolean once = new AtomicBoolean(); Runnable finish = () -> { if (once.compareAndSet(false, true)) done.run(); };
        AlertDialog dialog = Ink.show(new AlertDialog.Builder(activity).setTitle("Allow usage access")
            .setMessage("To count time in an app, Still needs to see when apps are open. Turn on usage access for Still on the next screen. It stays on this phone.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Open settings", (d, w) -> { openSettings(activity); finish.run(); }), new Ink(activity));
        dialog.setOnDismissListener(d -> finish.run());
    }

    private static void openSettings(Activity activity) {
        Intent own = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + activity.getPackageName()));
        try { activity.startActivity(own); }
        catch (ActivityNotFoundException | SecurityException e) {
            try { activity.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); } catch (ActivityNotFoundException | SecurityException ignored) {}
        }
    }

    @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) {
        Context app = context.getApplicationContext(); LocalDate today = Habits.get(app).today();
        WORKER.execute(() -> {
            try {
                ZoneId zone = ZoneId.systemDefault();
                long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli(), yesterdayStart = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                long now = Math.max(System.currentTimeMillis(), dayStart);
                Set<String> packages = new HashSet<>(); for (Habit h : habits) if (h.app != null) packages.add(h.app);
                if (packages.isEmpty()) return;
                UsageStatsManager usm = app.getSystemService(UsageStatsManager.class); if (usm == null) return;
                Map<String, List<long[]>> spans = foreground(read(usm.queryEvents(yesterdayStart, now)), packages, yesterdayStart, now);
                for (Habit h : habits) {
                    if (h.app == null) continue; List<long[]> s = spans.getOrDefault(h.app, List.of());
                    report.progress(h, today.minusDays(1), minutes(s, yesterdayStart, dayStart));
                    report.progress(h, today, minutes(s, dayStart, now));
                }
            } catch (RuntimeException e) { Diagnostics.error("habit_app_time", e); }
            finally { done.run(); }
        });
    }

    /** The usage events {@link #foreground} pairs, from a query. Also used by {@link ScreenTime}. */
    static List<Event> read(UsageEvents events) {
        List<Event> out = new ArrayList<>(); if (events == null) return out; UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e); int t = e.getEventType();
            if (t == UsageEvents.Event.ACTIVITY_RESUMED || t == UsageEvents.Event.ACTIVITY_PAUSED || t == UsageEvents.Event.SCREEN_NON_INTERACTIVE || t == UsageEvents.Event.DEVICE_SHUTDOWN)
                out.add(new Event(e.getTimeStamp(), t, e.getPackageName(), e.getClassName()));
        }
        return out;
    }

    // ---- Event pairing (pure, unit-tested) ----

    /** One usage event: {@code type} is a {@link UsageEvents.Event} type. */
    record Event(long time, int type, String pkg, String cls) {}

    /**
     * Foreground spans {@code [start, end)} per package in {@code packages}, within {@code [from, to]}, from events in
     * time order. A package is in the foreground while any of its activities is resumed (one activity can resume before
     * the previous one pauses). A pause with no resume seen since {@code from} means it was already open then. The
     * screen going off or the phone shutting down ends every span (no pause may follow). A span still open at the end
     * (the app is in use right now) runs to {@code to}.
     */
    static Map<String, List<long[]>> foreground(List<Event> events, Set<String> packages, long from, long to) {
        Map<String, List<long[]>> spans = new HashMap<>(); Map<String, Set<String>> open = new HashMap<>(); Map<String, Long> since = new HashMap<>();
        Map<String, Boolean> seen = new HashMap<>();
        for (Event e : events) {
            long t = Math.max(from, Math.min(to, e.time));
            if (e.type == UsageEvents.Event.SCREEN_NON_INTERACTIVE || e.type == UsageEvents.Event.DEVICE_SHUTDOWN) {
                for (String p : new ArrayList<>(open.keySet())) close(p, t, open, since, spans);
                for (String p : packages) seen.put(p, true); // Nothing is in the foreground after this, so a later lone pause isn't "open since from".
                continue;
            }
            if (e.pkg == null || !packages.contains(e.pkg)) continue;
            String cls = e.cls == null ? "" : e.cls;
            if (e.type == UsageEvents.Event.ACTIVITY_RESUMED) {
                Set<String> acts = open.computeIfAbsent(e.pkg, k -> new HashSet<>());
                if (acts.isEmpty()) since.put(e.pkg, t);
                acts.add(cls); seen.put(e.pkg, true);
            } else if (e.type == UsageEvents.Event.ACTIVITY_PAUSED) {
                Set<String> acts = open.get(e.pkg);
                if (acts == null || acts.isEmpty()) {
                    if (!seen.getOrDefault(e.pkg, false)) add(spans, e.pkg, from, t); // Resumed before the window began.
                } else if (acts.remove(cls) && acts.isEmpty()) close(e.pkg, t, open, since, spans);
                seen.put(e.pkg, true);
            }
        }
        for (String p : new ArrayList<>(open.keySet())) close(p, to, open, since, spans);
        return spans;
    }

    private static void close(String pkg, long t, Map<String, Set<String>> open, Map<String, Long> since, Map<String, List<long[]>> spans) {
        open.remove(pkg); Long start = since.remove(pkg); // since is set only while one of its activities is resumed.
        if (start != null) add(spans, pkg, start, t);
    }
    private static void add(Map<String, List<long[]>> spans, String pkg, long start, long end) {
        if (end > start) spans.computeIfAbsent(pkg, k -> new ArrayList<>()).add(new long[]{start, end});
    }

    /** Whole minutes of {@code spans} inside {@code [from, to)}. */
    static int minutes(List<long[]> spans, long from, long to) {
        long ms = 0; for (long[] s : spans) ms += Math.max(0, Math.min(to, s[1]) - Math.max(from, s[0]));
        return (int) Math.min(Integer.MAX_VALUE, ms / 60_000);
    }
}
