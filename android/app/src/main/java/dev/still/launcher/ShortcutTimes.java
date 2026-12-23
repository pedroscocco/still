package dev.still.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * When a shortcut shows on the sheet ({@link ShortcutSheet}): optional, per app, a {@link BlockWhen.Window} (chosen
 * weekdays and a time window on the phone's wall clock, past midnight if the end is at or before the start) and
 * whether to skip England and Wales bank holidays ({@link BankHolidays}). No schedule: always shown, as before.
 * Kept by package in the {@code shortcut_times} preference (JSON object). The rules are pure and unit-tested.
 * See docs/implementation.md#shortcuts.
 */
final class ShortcutTimes {
    private ShortcutTimes() {}

    private static final String KEY = "shortcut_times";

    /** {@code skipHolidays}: hidden all through a window that opens on a bank holiday. */
    record Schedule(BlockWhen.Window window, boolean skipHolidays) {
        Schedule { Objects.requireNonNull(window); }

        /** Whether the shortcut shows at wall-clock time {@code t}. A window past midnight belongs to the day it opened. */
        boolean shows(LocalDateTime t) {
            int m = t.getHour() * 60 + t.getMinute(); LocalDate today = t.toLocalDate();
            LocalDate opened;
            if (!window.crossesMidnight()) opened = window.on(t.getDayOfWeek()) && m >= window.start() && m < window.end() ? today : null;
            else if (window.on(t.getDayOfWeek()) && m >= window.start()) opened = today;
            else opened = window.on(t.getDayOfWeek().minus(1)) && m < window.end() ? today.minusDays(1) : null;
            return opened != null && !(skipHolidays && BankHolidays.is(opened));
        }

        /**
         * The next wall-clock minute after {@code from} at which it starts or stops showing, or null if that's more
         * than ten days away (or never). It only changes at the window's start or end minute.
         */
        LocalDateTime nextEdge(LocalDateTime from) {
            LocalDateTime t = from.withSecond(0).withNano(0); boolean now = shows(t);
            LocalDateTime best = null;
            for (int k = 0; k <= 10; k++) {
                LocalDate day = t.toLocalDate().plusDays(k);
                for (int minute : new int[]{window.start(), window.end() % BlockWhen.DAY_MINUTES}) {
                    LocalDateTime c = day.atStartOfDay().plusMinutes(minute);
                    if (c.isAfter(t) && shows(c) != now && (best == null || c.isBefore(best))) best = c;
                }
                if (best != null) return best;
            }
            return null;
        }

        /** "Weekdays 9:30–17:30, not on bank holidays". */
        String text() { return window.text() + (skipHolidays ? ", not on bank holidays" : ""); }

        JSONObject toJson() {
            try { return new JSONObject().put("days", window.days()).put("start", window.start()).put("end", window.end()).put("skipHolidays", skipHolidays); }
            catch (JSONException e) { throw new IllegalStateException(e); }
        }
        static Schedule fromJson(JSONObject o) throws JSONException {
            return new Schedule(new BlockWhen.Window(o.getInt("days"), o.getInt("start"), o.getInt("end")), o.optBoolean("skipHolidays"));
        }
    }

    /** The shortcuts that show at {@code t}, in order; apps without a schedule always do. */
    static List<Actions.App> shown(List<Actions.App> apps, Map<String, Schedule> times, LocalDateTime t) {
        List<Actions.App> out = new ArrayList<>();
        for (Actions.App app : apps) { Schedule s = times.get(app.packageName()); if (s == null || s.shows(t)) out.add(app); }
        return out;
    }
    /** The soonest edge among {@code apps}' schedules after {@code t}, or null. */
    static LocalDateTime nextEdge(List<Actions.App> apps, Map<String, Schedule> times, LocalDateTime t) {
        LocalDateTime best = null;
        for (Actions.App app : apps) { Schedule s = times.get(app.packageName()); LocalDateTime e = s == null ? null : s.nextEdge(t); if (e != null && (best == null || e.isBefore(best))) best = e; }
        return best;
    }
    /**
     * Milliseconds from {@code now} until wall-clock {@code edge} in {@code now}'s zone, a little past it so the change
     * has happened, and at least a second. A time skipped by a clock change comes as much later as the clock jumped.
     */
    static long delay(ZonedDateTime now, LocalDateTime edge) {
        return Math.max(1000, Duration.between(now, edge.atZone(now.getZone())).toMillis() + 500);
    }

    // ---- Storage ----

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("still", 0); }

    /** Every schedule, by package. Unreadable entries are skipped (that shortcut then always shows). */
    static Map<String, Schedule> all(Context c) {
        Map<String, Schedule> out = new HashMap<>();
        try {
            JSONObject o = new JSONObject(prefs(c).getString(KEY, "{}"));
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { String pkg = it.next();
                try { out.put(pkg, Schedule.fromJson(o.getJSONObject(pkg))); } catch (JSONException | IllegalArgumentException ignored) {} }
        } catch (JSONException ignored) {}
        return out;
    }
    static Schedule get(Context c, String pkg) { return all(c).get(pkg); }
    /** Sets or (null) clears an app's schedule. */
    static void set(Context c, String pkg, Schedule s) {
        Map<String, Schedule> all = all(c); if (s == null) all.remove(pkg); else all.put(pkg, s);
        JSONObject o = new JSONObject();
        try { for (Map.Entry<String, Schedule> e : all.entrySet()) o.put(e.getKey(), e.getValue().toJson()); } catch (JSONException e) { throw new IllegalStateException(e); }
        prefs(c).edit().putString(KEY, o.toString()).apply();
        Diagnostics.action(s == null ? "shortcut_times_cleared" : "shortcut_times_set", pkg);
    }
    /** The installed shortcuts that show now. */
    static List<Actions.App> shownNow(Context c, List<Actions.App> installed) { return shown(Shortcuts.get(c, installed), all(c), LocalDateTime.now()); }
}
