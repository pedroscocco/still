package dev.still.launcher;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

/** HealthSource's pure parts, and Habits honouring a source's per-kind availability (steps allowed, mindfulness not). */
public class HealthSourceTest {
    @Test public void totalsBecomeHabitUnits() {
        assertEquals(9000, HealthSource.value(Habit.Kind.STEPS, 9000L));
        assertEquals(35, HealthSource.value(Habit.Kind.WORKOUT_MINUTES, 35 * 60_000L + 59_999)); // Whole minutes only.
        assertEquals(0, HealthSource.value(Habit.Kind.MEDITATION_MINUTES, null)); // No data yet.
        assertEquals(Integer.MAX_VALUE, HealthSource.value(Habit.Kind.STEPS, Long.MAX_VALUE));
        assertEquals(0, HealthSource.value(Habit.Kind.STEPS, -5L));
    }

    @Test public void eachKindHasItsOwnPermission() {
        assertEquals("android.permission.health.READ_STEPS", HealthSource.permission(Habit.Kind.STEPS));
        assertEquals("android.permission.health.READ_EXERCISE", HealthSource.permission(Habit.Kind.WORKOUT_MINUTES));
        assertEquals("android.permission.health.READ_MINDFULNESS", HealthSource.permission(Habit.Kind.MEDITATION_MINUTES));
        assertNull(HealthSource.permission(Habit.Kind.APP_MINUTES));
    }

    /** Serves STEPS and MEDITATION_MINUTES, but only steps is allowed. */
    static final class PartlyAllowed implements HabitSource {
        final List<List<Habit>> asked = new ArrayList<>();
        public boolean available(android.content.Context c) { return true; }
        public String unavailableNote(android.content.Context c) { return "source-wide"; }
        @Override public boolean available(android.content.Context c, Habit.Kind kind) { return kind == Habit.Kind.STEPS; }
        @Override public String unavailableNote(android.content.Context c, Habit.Kind kind) { return kind == Habit.Kind.STEPS ? "" : "Allow Health Connect"; }
        public void refresh(android.content.Context c, List<Habit> habits, Reporter report, Runnable done) { asked.add(habits); done.run(); }
    }

    @Test public void habitsAskPerKindAndRefreshOnlyAllowedKinds() {
        PartlyAllowed source = new PartlyAllowed();
        Habits habits = new Habits(new HabitsTest.MapStore(), new HabitsTest.MapStore(), () -> HabitsTest.DAY, Runnable::run, (ms, task) -> {}, id -> null,
            k -> k == Habit.Kind.MANUAL ? HabitSources.MANUAL : source, (name, e) -> fail(name));
        Habit walk = Habit.create("Walk", Habit.Kind.STEPS, 8000, null, HabitsTest.DAY), sit = Habit.create("Sit", Habit.Kind.MEDITATION_MINUTES, 10, null, HabitsTest.DAY);
        habits.add(walk); habits.add(sit);
        assertTrue(habits.available(Habit.Kind.STEPS)); assertFalse(habits.available(Habit.Kind.MEDITATION_MINUTES));
        assertEquals("Allow Health Connect", habits.unavailableNote(Habit.Kind.MEDITATION_MINUTES));
        habits.refresh();
        assertEquals(List.of(List.of(walk)), source.asked);
    }
}
