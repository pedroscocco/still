package dev.still.launcher;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One habit's last few weeks, as the Habits page draws them: a grid of days, a week per row, oldest first, and an honest
 * count ("12 of the last 30 days"). Pure (no Android), built from {@link Habits#history}. Days before the habit's
 * {@link Habit#created} date, and days still to come this week, are blank rather than missed. See DESIGN.md, Habits.
 */
final class HabitHistory {
    /** How a day reads: blank (before the habit existed, or not yet come), missed, partly done, done; today unfinished is OPEN. */
    enum State { BLANK, MISSED, PARTIAL, DONE, OPEN }
    /** One square: its day, how it reads, and for PARTIAL or OPEN how far the day got (0–1). */
    record Day(LocalDate date, State state, float level) {}

    static final int WEEKS = 5, WINDOW = 30;

    /** Rows of 7 days, the oldest week first; each row starts on {@code firstDay}. The last row holds {@code today}. */
    final List<List<Day>> weeks;
    /** Days done within the last {@link #WINDOW} days (today included), counting only days since the habit began. */
    final int done;
    /** How many of those days the habit existed: {@link #WINDOW}, or fewer for a young habit. */
    final int days;

    private HabitHistory(List<List<Day>> weeks, int done, int days) { this.weeks = weeks; this.done = done; this.days = days; }

    /**
     * @param history day to (habit id to entry), as {@link Habits#history} returns it; days without a record may be missing
     * @param firstDay the locale's first day of the week
     */
    static HabitHistory of(Habit habit, LocalDate today, Map<LocalDate, Map<String, Habits.Entry>> history, DayOfWeek firstDay) {
        LocalDate created = habit.created == null ? today : habit.created;
        LocalDate start = today.with(TemporalAdjusters.previousOrSame(firstDay)).minusWeeks(WEEKS - 1);
        List<List<Day>> weeks = new ArrayList<>();
        for (int w = 0; w < WEEKS; w++) {
            List<Day> row = new ArrayList<>(7);
            for (int d = 0; d < 7; d++) { LocalDate date = start.plusDays(w * 7L + d); row.add(day(habit, date, today, created, history)); }
            weeks.add(List.copyOf(row));
        }
        int done = 0, days = 0;
        for (int i = 0; i < WINDOW; i++) {
            LocalDate date = today.minusDays(i); if (date.isBefore(created)) break;
            days++; Habits.Entry e = entry(habit, date, history); if (e != null && e.done()) done++;
        }
        return new HabitHistory(List.copyOf(weeks), done, days);
    }

    private static Day day(Habit habit, LocalDate date, LocalDate today, LocalDate created, Map<LocalDate, Map<String, Habits.Entry>> history) {
        if (date.isAfter(today) || date.isBefore(created)) return new Day(date, State.BLANK, 0);
        Habits.Entry e = entry(habit, date, history);
        if (e != null && e.done()) return new Day(date, State.DONE, 1);
        float level = e == null || e.target() <= 0 ? 0 : Math.max(0, Math.min(1, e.progress() / (float) e.target()));
        if (date.equals(today)) return new Day(date, State.OPEN, level); // The day isn't over: never "missed" yet.
        return new Day(date, level > 0 ? State.PARTIAL : State.MISSED, level);
    }

    private static Habits.Entry entry(Habit habit, LocalDate date, Map<LocalDate, Map<String, Habits.Entry>> history) {
        Map<String, Habits.Entry> m = history.get(date); return m == null ? null : m.get(habit.id);
    }

    /** "12 of the last 30 days", or for a younger habit "4 of 9 days since you began", "Started today". */
    String summary() {
        if (days >= WINDOW) return done + " of the last " + WINDOW + " days";
        if (days <= 1) return done == 1 ? "Done today, its first day" : "Started today";
        return done + " of " + days + " days since you began";
    }

    /** The first day the grid covers, for a caller that reads history. */
    static LocalDate firstShown(LocalDate today, DayOfWeek firstDay) {
        LocalDate grid = today.with(TemporalAdjusters.previousOrSame(firstDay)).minusWeeks(WEEKS - 1), window = today.minusDays(WINDOW - 1);
        return grid.isBefore(window) ? grid : window;
    }
}
