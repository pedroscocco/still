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

    /** A source the tests drive by hand: records each refresh, can be unavailable, slow or broken. */
    static final class FakeSource implements HabitSource {
        boolean available = true, fails, finishes = true; final List<List<Habit>> asked = new ArrayList<>(); Reporter reporter; Runnable done;
        public boolean available(android.content.Context c) { return available; }
        public String unavailableNote(android.content.Context c) { return "Allow access"; }
        public void refresh(android.content.Context c, List<Habit> habits, Reporter report, Runnable done) {
            asked.add(habits); reporter = report; this.done = done;
            if (fails) throw new IllegalStateException("source broke");
            if (finishes) done.run();
        }
    }

    static final LocalDate DAY = LocalDate.of(2026, 11, 18);
    MapStore list, days; LocalDate[] today; Map<String, HabitLocks.Hold> holds; int notified; Habits habits;
    FakeSource health; List<Runnable> timers; List<String> errors;

    @Before public void setUp() {
        list = new MapStore(); days = new MapStore(); today = new LocalDate[]{DAY}; holds = new HashMap<>(); notified = 0;
        health = new FakeSource(); timers = new ArrayList<>(); errors = new ArrayList<>();
        habits = open();
    }
    Habits open() {
        Habits[] self = new Habits[1];
        Habits h = new Habits(list, days, () -> today[0], Runnable::run, (ms, task) -> { assertEquals(Habits.REFRESH_TIMEOUT_MS, ms); timers.add(task); },
            id -> { // HabitLocks may take the Blocks lock, so Habits must not hold its own monitor while asking.
                if (self[0] != null) assertFalse("Hold asked inside the Habits monitor", Thread.holdsLock(self[0]));
                return holds.get(id);
            },
            k -> k == Habit.Kind.MANUAL ? HabitSources.MANUAL : health, (name, e) -> errors.add(name));
        self[0] = h; h.addListener(() -> notified++); return h;
    }
    static Habit manual(String name) { return Habit.create(name, Habit.Kind.MANUAL, 1, null, DAY); }
    static Habit steps(int target) { return Habit.create("Walk", Habit.Kind.STEPS, target, null, DAY); }

    @Test public void manualCheckOffCountsAndSurvivesRestart() {
        Habit read = Habit.create("Read", Habit.Kind.MANUAL, 99, null, DAY), walk = Habit.create("  Walk   outside ", Habit.Kind.MANUAL, 1, null, DAY);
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
        Habit read = manual("Read"); habits.add(read); habits.check(read.id, true);
        today[0] = today[0].plusDays(1);
        assertFalse(habits.isDoneToday(read.id)); assertEquals(0, habits.doneCount());
        Map<String, Habits.Entry> yesterday = habits.day(LocalDate.of(2026, 11, 18));
        assertEquals(new Habits.Entry(1, 1, true), yesterday.get(read.id));
        assertEquals(1, habits.history(LocalDate.of(2026, 11, 1), today[0]).size());
    }

    @Test public void sourcesReportAutomaticProgress() {
        Habit steps = steps(8000); habits.add(steps);
        habits.report(steps, DAY, 4210);
        assertEquals(4210, habits.progressToday(steps.id)); assertFalse(habits.isDoneToday(steps.id));
        habits.report(steps, DAY, 8001); assertTrue(habits.isDoneToday(steps.id));
        habits.check(steps.id, false); assertTrue("check() is for manual habits only", habits.isDoneToday(steps.id));
        habits.report(steps(5), DAY, 5); habits.report(steps, DAY, -1); habits.report(steps, DAY.plusDays(1), 9000);
        assertEquals(8001, habits.progressToday(steps.id));
        Habit read = manual("Read"); habits.add(read); habits.report(read, DAY, 1); assertFalse("Sources can't tick manual habits", habits.isDoneToday(read.id));
    }

    @Test public void editingTargetReevaluatesToday() {
        Habit steps = steps(8000); habits.add(steps); habits.report(steps, DAY, 6000);
        habits.update(steps.edited("Walk", Habit.Kind.STEPS, 5000, null));
        assertTrue(habits.isDoneToday(steps.id)); assertEquals(5000, habits.find(steps.id).target);
    }

    @Test public void heldHabitsKeepTheirFloor() {
        Habit steps = steps(8000); habits.add(steps); holds.put(steps.id, new HabitLocks.Hold(7000, false));
        assertNull(habits.heldByLock("other")); assertEquals(7000, habits.heldByLock(steps.id).minTarget());
        habits.update(steps.edited("Walk", Habit.Kind.STEPS, 7000, null)); // Down to the floor is allowed.
        assertThrows(IllegalStateException.class, () -> habits.update(steps.edited("Walk", Habit.Kind.STEPS, 6999, null)));
        assertThrows(IllegalStateException.class, () -> habits.update(steps.edited("Walk", Habit.Kind.MANUAL, 1, null)));
        assertThrows(IllegalStateException.class, () -> habits.delete(steps.id));
        habits.update(steps.edited("Long walk", Habit.Kind.STEPS, 9000, null)); // Harder or renamed is fine.
        assertEquals("Long walk", habits.find(steps.id).name);
        holds.put(steps.id, new HabitLocks.Hold(9000, true)); // A hold that lets it go, but not lower.
        assertThrows(IllegalStateException.class, () -> habits.update(steps.edited("Walk", Habit.Kind.STEPS, 8000, null)));
        habits.delete(steps.id); assertEquals(0, habits.count());
    }

    @Test public void validation() {
        assertThrows(IllegalArgumentException.class, () -> Habit.create(" ", Habit.Kind.MANUAL, 1, null, DAY));
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Steps", Habit.Kind.STEPS, 0, null, DAY));
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Duolingo", Habit.Kind.APP_MINUTES, 10, "", DAY));
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Read", Habit.Kind.MANUAL, 1, null, null));
        Habit app = Habit.create("Duolingo", Habit.Kind.APP_MINUTES, 10, "com.duolingo", DAY);
        assertEquals("com.duolingo", app.app); assertEquals(app, Habit.fromJson(app.toJson())); assertEquals(DAY, Habit.fromJson(app.toJson()).created);
        assertNull(Habit.create("Read", Habit.Kind.MANUAL, 1, "com.x", DAY).app);
    }

    @Test public void unreadableEntriesAreSkipped() {
        list.put("list", "[{\"id\":\"a\",\"name\":\"Read\",\"kind\":\"MANUAL\",\"target\":1},{\"id\":\"b\",\"name\":\"Fly\",\"kind\":\"FUTURE\",\"target\":1}]");
        assertEquals(1, open().count());
    }

    @Test public void oldHistoryIsPruned() {
        days.put("2020-01-01", "{\"x\":{\"p\":1,\"t\":1,\"d\":true}}");
        Habit read = manual("Read"); habits.add(read); habits.check(read.id, true);
        assertNull(days.get("2020-01-01")); assertNotNull(days.get("2026-11-18"));
    }

    // ---- Reports carry the habit asked about and the day ----

    @Test public void lateReportsForAnEarlierMeasureAreDropped() {
        Habit app = Habit.create("Duolingo", Habit.Kind.APP_MINUTES, 10, "com.duolingo", DAY); habits.add(app);
        habits.report(app, DAY, 4); assertEquals(4, habits.progressToday(app.id));
        Habit other = app.edited("Duolingo", Habit.Kind.APP_MINUTES, 10, "com.other"); habits.update(other);
        assertEquals("A new app starts from nothing", 0, habits.progressToday(app.id));
        habits.report(app, DAY, 12); assertEquals("Answer about the old app arrived late", 0, habits.progressToday(app.id));
        habits.report(other, DAY, 3); assertEquals(3, habits.progressToday(app.id));
        Habit renamed = other.edited("Spanish", Habit.Kind.APP_MINUTES, 20, "com.other"); habits.update(renamed);
        habits.report(other, DAY, 5); assertEquals("Same measure, new name and target: still counts", 5, habits.progressToday(app.id));
        assertEquals(20, habits.day(DAY).get(app.id).target());
    }

    @Test public void reportsBackfillEarlierDays() {
        today[0] = DAY.plusDays(1); Habit steps = steps(8000); habits.add(steps); // Created on DAY.
        habits.report(steps, DAY, 9000); habits.report(steps, DAY.plusDays(1), 100);
        assertEquals(new Habits.Entry(9000, 8000, true), habits.day(DAY).get(steps.id));
        assertEquals(100, habits.progressToday(steps.id));
        habits.report(steps, DAY.minusDays(1), 5000); assertTrue("Before the habit existed", habits.day(DAY.minusDays(1)).isEmpty());
        habits.update(steps.edited("Walk", Habit.Kind.STEPS, 10_000, null)); // Past days keep the target they had.
        habits.report(steps, DAY, 9500); assertEquals(new Habits.Entry(9500, 8000, true), habits.day(DAY).get(steps.id));
    }

    @Test public void automaticProgressKeepsTheDaysMaximum() {
        Habit steps = steps(8000); habits.add(steps);
        habits.report(steps, DAY, 8200); habits.report(steps, DAY, 3100); // A stale answer arrives last.
        assertEquals(8200, habits.progressToday(steps.id)); assertTrue(habits.isDoneToday(steps.id));
        habits.update(steps.edited("Meditate", Habit.Kind.MEDITATION_MINUTES, 10, null));
        assertEquals("Measured differently: starts over", 0, habits.progressToday(steps.id));
        Habit meditate = habits.find(steps.id); habits.report(meditate, DAY, 4); assertEquals(4, habits.progressToday(steps.id));
    }

    // ---- Refresh completes ----

    @Test public void refreshSignalsWhenSourcesFinish() {
        int[] finished = {0};
        habits.refresh(() -> finished[0]++); assertEquals("Nothing to ask: done at once", 1, finished[0]); assertTrue(timers.isEmpty());
        Habit steps = steps(8000); habits.add(steps); habits.add(manual("Read"));
        health.finishes = false; habits.refresh(() -> finished[0]++);
        assertEquals(List.of(List.of(steps)), health.asked); assertEquals(1, finished[0]);
        health.reporter.progress(steps, DAY, 500); assertEquals(500, habits.progressToday(steps.id));
        health.done.run(); health.done.run(); assertEquals("Once, even if done is called twice", 2, finished[0]);
        timers.forEach(Runnable::run); assertEquals("The timeout after finishing does nothing", 2, finished[0]);
    }

    @Test public void refreshTimesOutAndSurvivesBrokenSources() {
        int[] finished = {0}; habits.add(steps(8000));
        health.finishes = false; habits.refresh(() -> finished[0]++);
        assertEquals(0, finished[0]); assertEquals(1, timers.size());
        timers.get(0).run(); assertEquals("Slow source: the timeout finishes it", 1, finished[0]);
        health.done.run(); assertEquals(1, finished[0]);
        health.fails = true; habits.refresh(() -> finished[0]++);
        assertEquals("A throwing source still completes", 2, finished[0]); assertEquals(List.of("habit_source"), errors);
        health.fails = false; health.available = false; health.asked.clear(); habits.refresh(() -> finished[0]++);
        assertTrue("Unavailable sources aren't asked", health.asked.isEmpty()); assertEquals(3, finished[0]);
    }

    // ---- A new day ----

    @Test public void newDayIsNoticedOnceAndRefreshes() {
        Habit steps = steps(8000); habits.add(steps); health.asked.clear(); notified = 0;
        assertFalse(habits.checkDay()); assertEquals(0, notified); assertTrue(health.asked.isEmpty());
        today[0] = DAY.plusDays(1);
        assertEquals(DAY.plusDays(1), habits.today());
        assertTrue(habits.checkDay()); assertEquals(1, notified); assertEquals(1, health.asked.size());
        assertFalse("Further ticks the same day are quiet", habits.checkDay()); assertEquals(1, notified);
        today[0] = DAY; assertTrue("Clock set back: a different day again", habits.checkDay());
    }

    // ---- Locks are asked outside the monitor (the hold lambda in open() asserts it) ----

    @Test public void holdsAreAskedOutsideTheMonitor() throws Exception {
        Habit steps = steps(8000); habits.add(steps); holds.put(steps.id, new HabitLocks.Hold(8000, false));
        // Another thread holding the Habits monitor must not stop a hold check from starting (as Blocks would, from its own lock).
        java.util.concurrent.CountDownLatch inside = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
        Thread holder = new Thread(() -> { synchronized (habits) { inside.countDown(); try { release.await(); } catch (InterruptedException ignored) {} } });
        holder.start(); inside.await();
        assertNotNull(habits.heldByLock(steps.id)); release.countDown(); holder.join();
        habits.update(steps.edited("Long walk", Habit.Kind.STEPS, 9000, null));
        assertThrows(IllegalStateException.class, () -> habits.delete(steps.id));
    }

    // ---- First day ----

    @Test public void createdIsBackfilledFromHistory() {
        list.put("list", "[{\"id\":\"a\",\"name\":\"Read\",\"kind\":\"MANUAL\",\"target\":1},{\"id\":\"b\",\"name\":\"Run\",\"kind\":\"MANUAL\",\"target\":1}]");
        days.put("2026-10-02", "{\"a\":{\"p\":1,\"t\":1,\"d\":true}}"); days.put("2026-11-01", "{\"a\":{\"p\":0,\"t\":1,\"d\":false}}");
        Habits loaded = open();
        assertEquals(LocalDate.of(2026, 10, 2), loaded.find("a").created); assertEquals(DAY, loaded.find("b").created);
        assertTrue("Saved, so it's only worked out once", list.get("list").contains("\"created\":\"2026-10-02\""));
        loaded.update(loaded.find("a").edited("Read more", Habit.Kind.MANUAL, 1, null));
        assertEquals(LocalDate.of(2026, 10, 2), loaded.find("a").created);
    }
}
