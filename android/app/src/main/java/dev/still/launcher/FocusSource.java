package dev.still.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Habit.Kind FOCUS_MINUTES: minutes of Still's own focus timer ({@link Focus}), per habit and local day, kept on the
 * phone in the "focus" preferences ({@code day:yyyy-MM-dd} → {@code {habit id: minutes}}). Always available: nothing
 * to ask for. Each refresh first settles a session that ended while Still wasn't running (its alarm lost to a
 * restart, say), then reports today's and yesterday's totals. Sessions report as they end too, so a habit ticks at once.
 *
 * Accounting ({@link #counted}, {@link #byDay}) is pure and unit-tested: whole minutes only, a completed session
 * counts its length, a session stopped early counts the whole minutes it ran, and minutes land on the day they were
 * spent (a session across midnight is split). See docs/implementation.md#habits.
 */
final class FocusSource implements HabitSource {
    static final FocusSource INSTANCE = new FocusSource();
    private FocusSource() {}

    @Override public boolean available(Context context) { return true; }
    @Override public String unavailableNote(Context context) { return ""; }

    @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) {
        try {
            Context app = context.getApplicationContext(); Focus.settle(app);
            Ledger ledger = ledger(app); LocalDate today = Habits.get(app).today();
            for (Habit h : habits) for (LocalDate day : new LocalDate[]{today.minusDays(1), today}) {
                int m = ledger.minutes(day, h.id); if (m > 0) report.progress(h, day, m);
            }
        } catch (RuntimeException e) { Diagnostics.error("habit_focus", e); }
        finally { done.run(); }
    }

    /** Adds a finished session's minutes to the ledger and tells Habits at once (if the habit still counts focus). */
    static void record(Context context, String habitId, long start, int minutes) {
        if (minutes <= 0) return;
        Context app = context.getApplicationContext(); Map<LocalDate, Integer> totals = ledger(app).add(habitId, byDay(start, minutes, ZoneId.systemDefault()));
        Habits habits = Habits.get(app); Habit h = habits.find(habitId);
        if (h == null || h.kind != Habit.Kind.FOCUS_MINUTES) return; // Deleted or now counted another way: the minutes stay in the ledger only.
        for (Map.Entry<LocalDate, Integer> e : totals.entrySet()) habits.report(h, e.getKey(), e.getValue());
    }

    /** Minutes of focus recorded for a habit today. */
    static int today(Context context, String habitId) {
        Context app = context.getApplicationContext(); return ledger(app).minutes(Habits.get(app).today(), habitId);
    }

    // ---- Accounting (pure, unit-tested) ----

    /** Whole minutes a session of {@code lengthMs} started at {@code start} has counted at {@code now}: never negative, never past its length. */
    static int counted(long start, long now, long lengthMs) {
        long ran = Math.max(0, Math.min(lengthMs, now - start)); return (int) (ran / 60_000);
    }

    /** {@code minutes} spent from {@code start} onwards, by the local day each minute began on. */
    static Map<LocalDate, Integer> byDay(long start, int minutes, ZoneId zone) {
        Map<LocalDate, Integer> out = new LinkedHashMap<>(); long t = start; int left = minutes;
        while (left > 0) {
            ZonedDateTime at = Instant.ofEpochMilli(t).atZone(zone); LocalDate day = at.toLocalDate();
            long midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            int here = (int) Math.min(left, Math.max(1, (midnight - t + 59_999) / 60_000)); // A minute that starts before midnight belongs to that day.
            out.merge(day, here, Integer::sum); left -= here; t += here * 60_000L;
        }
        return out;
    }

    /** Focus minutes per day and habit, in a {@link Habits.Store} (preferences on the phone, a map in tests). */
    static final class Ledger {
        private final Habits.Store store;
        Ledger(Habits.Store store) { this.store = store; }

        synchronized int minutes(LocalDate day, String habitId) { return read(day).optInt(habitId, 0); }

        /** Adds minutes per day for a habit; returns that habit's new total for each day touched. */
        synchronized Map<LocalDate, Integer> add(String habitId, Map<LocalDate, Integer> minutes) {
            Map<LocalDate, Integer> totals = new LinkedHashMap<>();
            for (Map.Entry<LocalDate, Integer> e : minutes.entrySet()) {
                if (e.getValue() <= 0) continue;
                JSONObject o = read(e.getKey()); int total = o.optInt(habitId, 0) + e.getValue();
                try { o.put(habitId, total); } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
                store.put(key(e.getKey()), o.toString()); totals.put(e.getKey(), total);
            }
            prune(); return totals;
        }

        private JSONObject read(LocalDate day) {
            String s = store.get(key(day)); if (s == null) return new JSONObject();
            try { return new JSONObject(s); } catch (JSONException e) { return new JSONObject(); } // A damaged day reads as empty.
        }
        /** Keeps as many days as Habits does. */
        private void prune() {
            Set<String> keys = new HashSet<>(store.keys()); String oldest = key(LocalDate.now().minusDays(Habits.KEEP_DAYS));
            for (String k : keys) if (k.startsWith("day:") && k.compareTo(oldest) < 0) store.remove(k);
        }
        private static String key(LocalDate day) { return "day:" + day; }
    }

    private static Ledger ledger;
    private static synchronized Ledger ledger(Context app) {
        if (ledger == null) {
            SharedPreferences p = app.getSharedPreferences("focus", 0);
            ledger = new Ledger(new Habits.Store() {
                public String get(String key) { return p.getString(key, null); }
                public void put(String key, String value) { p.edit().putString(key, value).apply(); }
                public void remove(String key) { p.edit().remove(key).apply(); }
                public Set<String> keys() { return new HashSet<>(p.getAll().keySet()); }
            });
        }
        return ledger;
    }
}
