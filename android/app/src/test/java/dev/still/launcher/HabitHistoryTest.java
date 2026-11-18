package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import org.junit.Test;

public class HabitHistoryTest {
    static final LocalDate TODAY = LocalDate.of(2026, 11, 18); // A Wednesday.

    static Map<LocalDate, Map<String, Habits.Entry>> history(Habit h, Object... dayEntry) {
        Map<LocalDate, Map<String, Habits.Entry>> m = new TreeMap<>();
        for (int i = 0; i < dayEntry.length; i += 2) m.put((LocalDate) dayEntry[i], Map.of(h.id, (Habits.Entry) dayEntry[i + 1]));
        return m;
    }
    static Habits.Entry done() { return new Habits.Entry(1, 1, true); }
    static HabitHistory.Day at(HabitHistory hh, LocalDate date) {
        for (List<HabitHistory.Day> w : hh.weeks) for (HabitHistory.Day d : w) if (d.date().equals(date)) return d;
        throw new AssertionError("not shown: " + date);
    }

    @Test public void gridIsFiveWeeksStartingOnTheLocaleFirstDayEndingThisWeek() {
        Habit h = Habit.create("Read", Habit.Kind.MANUAL, 1, null, TODAY.minusDays(100));
        HabitHistory hh = HabitHistory.of(h, TODAY, Map.of(), DayOfWeek.MONDAY);
        assertEquals(5, hh.weeks.size());
        for (List<HabitHistory.Day> w : hh.weeks) { assertEquals(7, w.size()); assertEquals(DayOfWeek.MONDAY, w.get(0).date().getDayOfWeek()); }
        assertEquals(LocalDate.of(2026, 10, 19), hh.weeks.get(0).get(0).date());
        assertEquals(LocalDate.of(2026, 11, 22), hh.weeks.get(4).get(6).date());
        assertEquals(DayOfWeek.SUNDAY, HabitHistory.of(h, TODAY, Map.of(), DayOfWeek.SUNDAY).weeks.get(0).get(0).date().getDayOfWeek());
        // Days still to come this week are blank; today, unfinished, is open, never missed.
        assertEquals(HabitHistory.State.BLANK, at(hh, TODAY.plusDays(1)).state());
        assertEquals(HabitHistory.State.OPEN, at(hh, TODAY).state());
        assertEquals(HabitHistory.State.MISSED, at(hh, TODAY.minusDays(1)).state());
    }

    @Test public void daysBeforeCreatedAreBlankNotMissed() {
        LocalDate created = TODAY.minusDays(3);
        Habit h = Habit.create("Read", Habit.Kind.MANUAL, 1, null, created);
        HabitHistory hh = HabitHistory.of(h, TODAY, history(h, created, done()), DayOfWeek.MONDAY);
        assertEquals(HabitHistory.State.BLANK, at(hh, created.minusDays(1)).state()); // The day before it began.
        assertEquals(HabitHistory.State.DONE, at(hh, created).state()); // Its first day counts.
        assertEquals(HabitHistory.State.MISSED, at(hh, created.plusDays(1)).state());
        assertEquals(1, hh.done); assertEquals(4, hh.days); // Created, two more, today.
        assertEquals("1 of 4 days since you began", hh.summary());
    }

    @Test public void stalePastRecordsBeforeCreatedDoNotCount() {
        // A record from before the first day (an id reused, or a clock that moved) still reads blank and isn't counted.
        LocalDate created = TODAY.minusDays(1);
        Habit h = Habit.create("Read", Habit.Kind.MANUAL, 1, null, created);
        HabitHistory hh = HabitHistory.of(h, TODAY, history(h, created.minusDays(1), done(), TODAY, done()), DayOfWeek.MONDAY);
        assertEquals(HabitHistory.State.BLANK, at(hh, created.minusDays(1)).state());
        assertEquals(1, hh.done); assertEquals(2, hh.days);
    }

    @Test public void countsTheLastThirtyDaysIncludingToday() {
        Habit h = Habit.create("Walk", Habit.Kind.STEPS, 8000, null, TODAY.minusDays(200));
        Map<LocalDate, Map<String, Habits.Entry>> m = new TreeMap<>();
        for (int i = 0; i < 40; i += 2) m.put(TODAY.minusDays(i), Map.of(h.id, new Habits.Entry(9000, 8000, true))); // Every other day, today included.
        m.put(TODAY.minusDays(1), Map.of(h.id, new Habits.Entry(2000, 8000, false)));
        HabitHistory hh = HabitHistory.of(h, TODAY, m, DayOfWeek.MONDAY);
        assertEquals(30, hh.days); assertEquals(15, hh.done); // Days 0, 2, … 28.
        assertEquals("15 of the last 30 days", hh.summary());
        HabitHistory.Day partly = at(hh, TODAY.minusDays(1));
        assertEquals(HabitHistory.State.PARTIAL, partly.state()); assertEquals(0.25f, partly.level(), 0.001f);
        assertEquals(HabitHistory.State.DONE, at(hh, TODAY).state());
    }

    @Test public void partialProgressUsesThatDaysTargetAndOtherHabitsDontLeakIn() {
        Habit h = Habit.create("Walk", Habit.Kind.STEPS, 10000, null, TODAY.minusDays(10)), other = Habit.create("Read", Habit.Kind.MANUAL, 1, null, TODAY.minusDays(10));
        Map<LocalDate, Map<String, Habits.Entry>> m = new TreeMap<>();
        m.put(TODAY.minusDays(2), Map.of(h.id, new Habits.Entry(3000, 6000, false), other.id, done())); // The target was 6,000 that day.
        m.put(TODAY, Map.of(h.id, new Habits.Entry(5000, 10000, false)));
        HabitHistory hh = HabitHistory.of(h, TODAY, m, DayOfWeek.MONDAY);
        assertEquals(0.5f, at(hh, TODAY.minusDays(2)).level(), 0.001f);
        assertEquals(HabitHistory.State.OPEN, at(hh, TODAY).state()); assertEquals(0.5f, at(hh, TODAY).level(), 0.001f);
        assertEquals(0, hh.done); assertEquals("0 of 11 days since you began", hh.summary());
    }

    @Test public void aHabitAddedTodaySaysSo() {
        Habit h = Habit.create("Read", Habit.Kind.MANUAL, 1, null, TODAY);
        assertEquals("Started today", HabitHistory.of(h, TODAY, Map.of(), DayOfWeek.MONDAY).summary());
        assertEquals("Done today, its first day", HabitHistory.of(h, TODAY, history(h, TODAY, done()), DayOfWeek.MONDAY).summary());
        HabitHistory hh = HabitHistory.of(h, TODAY, Map.of(), DayOfWeek.MONDAY);
        int blank = 0; for (List<HabitHistory.Day> w : hh.weeks) for (HabitHistory.Day d : w) if (d.state() == HabitHistory.State.BLANK) blank++;
        assertEquals(34, blank); // Everything but today.
    }

    @Test public void readsRealHabitsHistory() {
        HabitsTest.MapStore list = new HabitsTest.MapStore(), days = new HabitsTest.MapStore(); LocalDate[] now = {TODAY.minusDays(2)};
        Habits habits = new Habits(list, days, () -> now[0], Runnable::run, (ms, t) -> {}, id -> null, k -> HabitSources.MANUAL, (n, e) -> {});
        Habit h = Habit.create("Read", Habit.Kind.MANUAL, 1, null, now[0]); habits.add(h);
        habits.check(h.id, true); now[0] = TODAY;
        LocalDate from = HabitHistory.firstShown(TODAY, DayOfWeek.MONDAY);
        HabitHistory hh = HabitHistory.of(h, TODAY, habits.history(from, TODAY), DayOfWeek.MONDAY);
        assertEquals(HabitHistory.State.DONE, at(hh, TODAY.minusDays(2)).state());
        assertEquals(HabitHistory.State.MISSED, at(hh, TODAY.minusDays(1)).state());
        assertEquals(HabitHistory.State.BLANK, at(hh, TODAY.minusDays(3)).state());
        assertEquals("1 of 3 days since you began", hh.summary());
    }
}
