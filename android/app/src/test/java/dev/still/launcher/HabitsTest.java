package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.Before;
import org.junit.Test;

public class HabitsTest {
    static final class MapStore implements Habits.Store {
        final Map<String, String> map = new HashMap<>();
        public String get(String key) { return map.get(key); }
        public void put(String key, String value) { map.put(key, value); }
        public void remove(String key) { map.remove(key); }
        public Set<String> keys() { return new HashSet<>(map.keySet()); }
    }

    MapStore list, days; LocalDate[] today; Set<String> locked; int notified; Habits habits;

    @Before public void setUp() {
        list = new MapStore(); days = new MapStore(); today = new LocalDate[]{LocalDate.of(2026, 11, 18)}; locked = new HashSet<>(); notified = 0;
        habits = open();
    }
    Habits open() { Habits h = new Habits(list, days, () -> today[0], Runnable::run, locked::contains); h.addListener(() -> notified++); return h; }

    @Test public void manualCheckOffCountsAndSurvivesRestart() {
        Habit read = Habit.create("Read", Habit.Kind.MANUAL, 99, null), walk = Habit.create("  Walk   outside ", Habit.Kind.MANUAL, 1, null);
        habits.add(read); habits.add(walk);
        assertEquals(1, read.target); assertEquals("Walk outside", walk.name);
        assertFalse(habits.isDoneToday(read.id)); assertEquals(0, habits.doneCount());
        habits.check(read.id, true);
        assertTrue(habits.isDoneToday(read.id)); assertEquals(1, habits.progressToday(read.id)); assertEquals(1, habits.doneCount()); assertFalse(habits.allDone());
        assertTrue(notified >= 3);
        Habits again = open();
        assertEquals(List.of(read, walk), again.all()); assertTrue(again.isDoneToday(read.id));
        again.check(read.id, false); assertFalse(again.isDoneToday(read.id));
    }

    @Test public void newDayStartsEmptyAndKeepsHistory() {
        Habit read = Habit.create("Read", Habit.Kind.MANUAL, 1, null); habits.add(read); habits.check(read.id, true);
        today[0] = today[0].plusDays(1);
        assertFalse(habits.isDoneToday(read.id)); assertEquals(0, habits.doneCount());
        Map<String, Habits.Entry> yesterday = habits.day(LocalDate.of(2026, 11, 18));
        assertEquals(new Habits.Entry(1, 1, true), yesterday.get(read.id));
        assertEquals(1, habits.history(LocalDate.of(2026, 11, 1), today[0]).size());
    }

    @Test public void sourcesReportAutomaticProgress() {
        Habit steps = Habit.create("Walk", Habit.Kind.STEPS, 8000, null); habits.add(steps);
        habits.report(steps.id, 4210);
        assertEquals(4210, habits.progressToday(steps.id)); assertFalse(habits.isDoneToday(steps.id));
        habits.report(steps.id, 8001); assertTrue(habits.isDoneToday(steps.id));
        habits.check(steps.id, false); assertTrue("check() is for manual habits only", habits.isDoneToday(steps.id));
        habits.report("unknown", 5); habits.report(steps.id, -1); assertEquals(8001, habits.progressToday(steps.id));
    }

    @Test public void editingTargetReevaluatesToday() {
        Habit steps = Habit.create("Walk", Habit.Kind.STEPS, 8000, null); habits.add(steps); habits.report(steps.id, 6000);
        habits.update(steps.edited("Walk", Habit.Kind.STEPS, 5000, null));
        assertTrue(habits.isDoneToday(steps.id)); assertEquals(5000, habits.find(steps.id).target);
    }

    @Test public void lockedHabitsCantBeMadeEasierOrDeleted() {
        Habit steps = Habit.create("Walk", Habit.Kind.STEPS, 8000, null); habits.add(steps); locked.add(steps.id);
        assertTrue(habits.inUseByBlock(steps.id));
        assertThrows(IllegalStateException.class, () -> habits.update(steps.edited("Walk", Habit.Kind.STEPS, 7000, null)));
        assertThrows(IllegalStateException.class, () -> habits.update(steps.edited("Walk", Habit.Kind.MANUAL, 1, null)));
        assertThrows(IllegalStateException.class, () -> habits.delete(steps.id));
        habits.update(steps.edited("Long walk", Habit.Kind.STEPS, 9000, null)); // Harder or renamed is fine.
        assertEquals("Long walk", habits.find(steps.id).name);
        locked.clear(); habits.delete(steps.id); assertEquals(0, habits.count());
    }

    @Test public void validation() {
        assertThrows(IllegalArgumentException.class, () -> Habit.create(" ", Habit.Kind.MANUAL, 1, null));
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Steps", Habit.Kind.STEPS, 0, null));
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Duolingo", Habit.Kind.APP_MINUTES, 10, ""));
        Habit app = Habit.create("Duolingo", Habit.Kind.APP_MINUTES, 10, "com.duolingo");
        assertEquals("com.duolingo", app.app); assertEquals(app, Habit.fromJson(app.toJson()));
        assertNull(Habit.create("Read", Habit.Kind.MANUAL, 1, "com.x").app);
    }

    @Test public void unreadableEntriesAreSkipped() {
        list.put("list", "[{\"id\":\"a\",\"name\":\"Read\",\"kind\":\"MANUAL\",\"target\":1},{\"id\":\"b\",\"name\":\"Fly\",\"kind\":\"FUTURE\",\"target\":1}]");
        assertEquals(1, open().count());
    }

    @Test public void oldHistoryIsPruned() {
        days.put("2020-01-01", "{\"x\":{\"p\":1,\"t\":1,\"d\":true}}");
        Habit read = Habit.create("Read", Habit.Kind.MANUAL, 1, null); habits.add(read); habits.check(read.id, true);
        assertNull(days.get("2020-01-01")); assertNotNull(days.get("2026-11-18"));
    }
}
