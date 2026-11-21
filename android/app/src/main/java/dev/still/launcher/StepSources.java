package dev.still.launcher;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where a steps habit's count comes from: Health Connect's total of every app (a STEPS habit whose {@link Habit#app}
 * is null), or one app's own steps ({@link Habit#app} is that app's package, its Health Connect data origin). The
 * pure parts, unit-tested: adding up step records per app over a time range, the diagnostic line, the default for a
 * new steps habit, and app names. {@link HealthSource} reads the records. See docs/implementation.md#habits.
 */
final class StepSources {
    private StepSources() {}

    /** The Pixel Watch's steps reach Health Connect through the Fitbit app. */
    static final String FITBIT = "com.fitbit.FitbitMobile";

    /** One step record: the app that wrote it (its package), when it ran (epoch ms, end exclusive) and its steps. */
    record Span(String origin, long startMs, long endMs, long count) {}

    /**
     * Steps per app within {@code [fromMs, toMs)}, most first. A record that only partly overlaps the range counts the
     * same share of its steps (as Health Connect's own aggregate does); an instant record counts if it lies inside.
     */
    static LinkedHashMap<String, Long> totals(List<Span> spans, long fromMs, long toMs) {
        Map<String, Double> sums = new HashMap<>();
        for (Span s : spans) {
            if (s.origin() == null || s.count() <= 0) continue;
            double share;
            if (s.endMs() <= s.startMs()) share = s.startMs() >= fromMs && s.startMs() < toMs ? 1 : 0;
            else {
                long overlap = Math.min(s.endMs(), toMs) - Math.max(s.startMs(), fromMs);
                share = overlap <= 0 ? 0 : overlap / (double) (s.endMs() - s.startMs());
            }
            if (share > 0) sums.merge(s.origin(), s.count() * share, Double::sum);
        }
        List<Map.Entry<String, Double>> sorted = new ArrayList<>(sums.entrySet());
        sorted.sort((a, b) -> { int c = Long.compare(Math.round(b.getValue()), Math.round(a.getValue())); return c != 0 ? c : a.getKey().compareTo(b.getKey()); });
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : sorted) out.put(e.getKey(), Math.round(e.getValue()));
        return out;
    }

    /** The Diagnostics line for one refresh: Health Connect's total, then each app's own steps. Package names and counts only. */
    static String diagnostic(long aggregate, Map<String, Long> byOrigin) {
        StringBuilder out = new StringBuilder("total=").append(aggregate);
        long sum = 0;
        for (Map.Entry<String, Long> e : byOrigin.entrySet()) { out.append(' ').append(e.getKey()).append('=').append(e.getValue()); sum += e.getValue(); }
        return out.append(" sum=").append(sum).toString();
    }

    /**
     * The source a new steps habit starts with: Fitbit (the Pixel Watch) when it has written steps lately, so the habit
     * matches the watch; otherwise every app (null), Health Connect's total.
     */
    static String defaultFor(Collection<String> recentOrigins) { return recentOrigins != null && recentOrigins.contains(FITBIT) ? FITBIT : null; }

    /** A name for well-known step counters, whatever the phone's package visibility allows; null for others. */
    static String knownName(String origin) {
        if (origin == null) return null;
        return switch (origin) {
            case FITBIT -> "Fitbit";
            case "com.google.android.apps.fitness" -> "Google Fit";
            case "com.google.android.apps.healthdata", "com.google.android.healthconnect.controller", "com.android.healthconnect.controller" -> "Health Connect";
            case "com.sec.android.app.shealth" -> "Samsung Health";
            case "com.strava" -> "Strava";
            case "com.garmin.android.apps.connectmobile" -> "Garmin Connect";
            default -> null;
        };
    }

    /** "from Fitbit", shown quietly on a steps habit that counts one app; "" for Health Connect's total. */
    static String note(String label) { return label == null || label.isEmpty() ? "" : "from " + label; }

    /** "7,012 today", or "none today" for an app that wrote steps earlier this week. */
    static String today(long steps) { return steps <= 0 ? "none today" : String.format(Locale.getDefault(), "%,d today", steps); }

    /** A plausible Android package name (what Health Connect reports as a data origin). */
    static boolean validOrigin(String origin) {
        return origin != null && origin.length() <= 200 && origin.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    }
}
