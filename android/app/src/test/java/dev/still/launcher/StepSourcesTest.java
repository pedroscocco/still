package dev.still.launcher;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

/** Where a steps habit's count comes from: per-app totals, the diagnostic line, the default source, and the habit keeping it. */
public class StepSourcesTest {
    static final long MIN = 60_000, MIDNIGHT = 1_000 * MIN;
    static StepSources.Span span(String origin, long startMin, long endMin, long count) { return new StepSources.Span(origin, MIDNIGHT + startMin * MIN, MIDNIGHT + endMin * MIN, count); }

    @Test public void totalsAddUpEachAppOnItsOwnMostFirst() {
        List<StepSources.Span> spans = List.of(
            span(StepSources.FITBIT, 60, 75, 1500), span(StepSources.FITBIT, 75, 90, 2000),
            span("com.google.android.apps.fitness", 60, 90, 3100), span("com.example.walk", 100, 101, 40));
        LinkedHashMap<String, Long> totals = StepSources.totals(spans, MIDNIGHT, MIDNIGHT + 24 * 60 * MIN);
        assertEquals(List.of(StepSources.FITBIT, "com.google.android.apps.fitness", "com.example.walk"), new ArrayList<>(totals.keySet()));
        assertEquals(3500L, (long) totals.get(StepSources.FITBIT)); assertEquals(3100L, (long) totals.get("com.google.android.apps.fitness"));
    }

    @Test public void recordsAcrossTheRangeCountTheirShare() {
        List<StepSources.Span> spans = List.of(span("a.b", -30, 30, 600), span("a.b", 120, 120, 7), span("a.b", -5, -5, 9), span(null, 0, 10, 50), span("a.b", 200, 300, 1000));
        // Half of the record across midnight, the instant one inside, nothing from the one before or without an origin, 0-20% of the last.
        assertEquals(300 + 7 + 200, (long) StepSources.totals(spans, MIDNIGHT, MIDNIGHT + 220 * MIN).get("a.b"));
        assertTrue(StepSources.totals(List.of(span("a.b", -60, -1, 100)), MIDNIGHT, MIDNIGHT + MIN).isEmpty());
    }

    @Test public void diagnosticHoldsPackagesAndCountsOnly() {
        LinkedHashMap<String, Long> by = new LinkedHashMap<>(); by.put(StepSources.FITBIT, 7010L); by.put("com.google.android.apps.fitness", 5100L);
        assertEquals("total=9012 com.fitbit.FitbitMobile=7010 com.google.android.apps.fitness=5100 sum=12110", StepSources.diagnostic(9012, by));
        assertEquals("total=0 sum=0", StepSources.diagnostic(0, Map.of()));
    }

    @Test public void newStepsHabitsFollowTheWatchWhenFitbitWritesSteps() {
        assertEquals(StepSources.FITBIT, StepSources.defaultFor(List.of("com.google.android.apps.fitness", StepSources.FITBIT)));
        assertNull(StepSources.defaultFor(List.of("com.google.android.apps.fitness"))); assertNull(StepSources.defaultFor(null));
        assertEquals("from Fitbit", StepSources.note(StepSources.knownName(StepSources.FITBIT))); assertEquals("", StepSources.note(null));
        assertNull(StepSources.knownName("com.example.walk"));
        assertEquals("none today", StepSources.today(0));
    }

    @Test public void aStepsHabitKeepsItsSource() throws Exception {
        Habit all = Habit.create("Walk", Habit.Kind.STEPS, 8000, null, HabitsTest.DAY), watch = all.edited("Walk", Habit.Kind.STEPS, 8000, StepSources.FITBIT);
        assertNull(all.app); assertEquals(StepSources.FITBIT, watch.app);
        assertTrue("Another source measures differently", all.measuresDifferently(watch));
        assertEquals(watch, Habit.fromJson(new org.json.JSONObject(watch.toJson().toString())));
        assertNull("Blank means every app", Habit.create("Walk", Habit.Kind.STEPS, 8000, "  ", HabitsTest.DAY).app);
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Walk", Habit.Kind.STEPS, 8000, "not a package", HabitsTest.DAY));
        assertNull("Other kinds drop it", Habit.create("Sit", Habit.Kind.MEDITATION_MINUTES, 10, StepSources.FITBIT, HabitsTest.DAY).app);
    }

    @Test public void healthTotalsReplaceWhatsRecordedEvenWhenLower() {
        HabitsTest.FakeSource health = new HabitsTest.FakeSource();
        Habits habits = new Habits(new HabitsTest.MapStore(), new HabitsTest.MapStore(), () -> HabitsTest.DAY, Runnable::run, (ms, task) -> {}, id -> null,
            k -> k == Habit.Kind.MANUAL ? HabitSources.MANUAL : health, (name, e) -> fail(name));
        Habit walk = Habit.create("Walk", Habit.Kind.STEPS, 8000, null, HabitsTest.DAY); habits.add(walk);
        habits.refresh();
        health.reporter.total(walk, HabitsTest.DAY, 9100); assertTrue(habits.isDoneToday(walk.id));
        health.reporter.total(walk, HabitsTest.DAY, 7200); // Health Connect de-duplicated data that arrived later.
        assertEquals(7200, habits.progressToday(walk.id)); assertFalse(habits.isDoneToday(walk.id));
        health.reporter.progress(walk, HabitsTest.DAY, 5000); assertEquals("A plain value still only rises", 7200, habits.progressToday(walk.id));
        health.reporter.total(walk, HabitsTest.DAY.minusDays(1), 4000); assertEquals("Before the habit's first day", 0, habits.day(HabitsTest.DAY.minusDays(1)).size());
    }
}
