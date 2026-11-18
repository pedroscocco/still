package dev.still.launcher;

import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The week's screen time per app, for the Habits page: the launcher's apps that were in front most over the last 7
 * local days (today so far included), as minutes a day. Reads Android's usage events (needs the usage access that
 * {@link AppTimeSource} asks for) and pairs them with {@link AppTimeSource#foreground}, so both count time the same way.
 * Read on a background thread each time the page opens; nothing is stored.
 */
final class ScreenTime {
    private ScreenTime() {}

    static final int DAYS = 7, TOP = 5;

    /** One app's week: {@code perDay} is the week's whole minutes divided by {@link #DAYS}, rounded. */
    record Usage(String pkg, String label, int minutes, int perDay) {}

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "still-screen-time"); t.setDaemon(true); return t; });

    /** Whether usage access is on (the same check as time-in-an-app habits). */
    static boolean available(Context c) { return AppTimeSource.INSTANCE.available(c); }

    /** Reads the week in the background; {@code result} gets the top apps on the main thread (empty if nothing or no access). */
    static void load(Context context, Consumer<List<Usage>> result) {
        Context app = context.getApplicationContext(); LocalDate today = Habits.get(app).today(); Handler main = new Handler(Looper.getMainLooper());
        WORKER.execute(() -> {
            List<Usage> out = List.of();
            try {
                UsageStatsManager usm = app.getSystemService(UsageStatsManager.class);
                if (usm != null && available(app)) {
                    long from = today.minusDays(DAYS - 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), to = Math.max(from, System.currentTimeMillis());
                    Map<String, String> labels = new HashMap<>(); for (Actions.App a : Actions.installed(app)) labels.putIfAbsent(a.packageName(), a.label()); // The launcher's apps, never Still.
                    Map<String, List<long[]>> spans = AppTimeSource.foreground(AppTimeSource.read(usm.queryEvents(from, to)), labels.keySet(), from, to);
                    out = top(spans, labels, from, to, TOP);
                }
            } catch (RuntimeException e) { Diagnostics.error("screen_time", e); }
            List<Usage> done = out; main.post(() -> result.accept(done));
        });
    }

    /** The {@code limit} apps with the most whole minutes in {@code [from, to)}, most first; apps under a minute are left out. Pure, unit-tested. */
    static List<Usage> top(Map<String, List<long[]>> spans, Map<String, String> labels, long from, long to, int limit) {
        List<Usage> all = new ArrayList<>();
        for (Map.Entry<String, List<long[]>> e : spans.entrySet()) {
            int m = AppTimeSource.minutes(e.getValue(), from, to); if (m < 1) continue;
            all.add(new Usage(e.getKey(), labels.getOrDefault(e.getKey(), e.getKey()), m, Math.round(m / (float) DAYS)));
        }
        all.sort(Comparator.comparingInt(Usage::minutes).reversed().thenComparing(Usage::label, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(all.subList(0, Math.min(limit, all.size())));
    }

    /** "1 h 25 min a day", "40 min a day", "under a minute a day". */
    static String perDay(int minutes) {
        if (minutes < 1) return "under a minute a day";
        if (minutes < 60) return minutes + " min a day";
        return minutes / 60 + " h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min") + " a day";
    }
}
