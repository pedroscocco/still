package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.Before;
import org.junit.Test;

public class BlocksTest {
    static final LocalDate DAY = LocalDate.of(2026, 11, 18);
    static final String SOCIAL = "com.example.social", VIDEO = "com.example.video", MAPS = "com.example.maps";

    HabitsTest.MapStore list, days, blockStore; LocalDate[] today; long[] clock; Map<String, HabitLocks.Hold> holds; List<String> errors;
    Habits habits; Blocks blocks; Habit read, walk, stretch;

    @Before public void setUp() {
        list = new HabitsTest.MapStore(); days = new HabitsTest.MapStore(); blockStore = new HabitsTest.MapStore();
        today = new LocalDate[]{DAY}; clock = new long[]{1_000_000}; holds = new HashMap<>(); errors = new ArrayList<>();
        Blocks[] self = new Blocks[1];
        habits = new Habits(list, days, () -> today[0], Runnable::run, (ms, task) -> {},
            id -> { // HabitLocks may take the Blocks lock: Blocks must never ask (or call Habits) while holding its own.
                if (self[0] != null) assertFalse("Habits asked inside the Blocks lock", Thread.holdsLock(self[0]));
                return holds.get(id);
            },
            k -> HabitSources.MANUAL, (name, e) -> errors.add(name));
        read = manual("Read"); walk = manual("Walk"); stretch = manual("Stretch");
        habits.add(read); habits.add(walk); habits.add(stretch);
        blocks = open(); self[0] = blocks;
    }
    Blocks open() { Blocks b = new Blocks(blockStore, habits, () -> clock[0], (n, e) -> errors.add(n)); habits.addListener(b); return b; }
    static Habit manual(String name) { return Habit.create(name, Habit.Kind.MANUAL, 1, null, DAY); }
    Block block(Block.Rule rule, int need, Block.Style style, Habit... hs) {
        List<String> ids = new ArrayList<>(); for (Habit h : hs) ids.add(h.id);
        return Block.create(List.of(SOCIAL, VIDEO), ids, rule, need, style, 15);
    }

    @Test public void appsWithoutABlockAreNeverLocked() {
        assertFalse(blocks.isLockedNow(MAPS)); assertNull(blocks.status(MAPS)); assertEquals(0, blocks.unlockEndsAt(MAPS));
    }

    @Test public void blockedPackagesFollowSavesAndDeletesAndSurviveRestart() {
        assertTrue(blocks.blockedPackages().isEmpty());
        Block b = block(Block.Rule.ONE, 0, Block.Style.DAY, read);
        blocks.save(b);
        assertTrue(blocks.blockedPackages().contains(SOCIAL)); assertTrue(blocks.blockedPackages().contains(VIDEO)); assertFalse(blocks.blockedPackages().contains(MAPS));
        habits.check(read.id, true);
        assertFalse(blocks.isLockedNow(SOCIAL)); assertTrue("open for the day is still held (the watch asks isLockedNow next)", blocks.blockedPackages().contains(SOCIAL));
        assertTrue("a restarted process agrees", open().blockedPackages().contains(SOCIAL));
        blocks.delete(b.id);
        assertTrue(blocks.blockedPackages().isEmpty());
    }

    @Test public void ruleOneAllAndSome() {
        Block one = block(Block.Rule.ONE, 0, Block.Style.DAY, read, walk, stretch);
        assertEquals(1, one.needed(3)); assertEquals(0, one.needed(0));
        Block all = block(Block.Rule.ALL, 0, Block.Style.DAY, read, walk, stretch);
        assertEquals(3, all.needed(3)); assertEquals(2, all.needed(2));
        Block some = block(Block.Rule.SOME, 2, Block.Style.DAY, read, walk, stretch);
        assertEquals(2, some.needed(3)); assertEquals(1, some.needed(1)); assertEquals("Any 2 of 3 habits", some.ruleText());
        assertThrows(IllegalArgumentException.class, () -> block(Block.Rule.SOME, 4, Block.Style.DAY, read, walk, stretch));
        assertThrows(IllegalArgumentException.class, () -> Block.create(List.of(), List.of(read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15));
        assertThrows(IllegalArgumentException.class, () -> Block.create(List.of(SOCIAL), List.of(), Block.Rule.ONE, 1, Block.Style.DAY, 15));
        assertThrows(IllegalArgumentException.class, () -> Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ONE, 1, Block.Style.TIMED, 0));
    }

    @Test public void dayStyleOpensOnceTheRuleIsMetAndStaysOpen() {
        blocks.save(block(Block.Rule.SOME, 2, Block.Style.DAY, read, walk, stretch));
        assertTrue(blocks.isLockedNow(SOCIAL)); assertTrue(blocks.isLockedNow(VIDEO));
        habits.check(read.id, true);
        Blocks.Status s = blocks.status(SOCIAL);
        assertTrue(s.locked()); assertEquals(2, s.needed()); assertEquals(List.of(walk, stretch), s.left()); assertEquals(0, s.unlocksLeft());
        habits.check(walk.id, true);
        assertFalse(blocks.isLockedNow(SOCIAL));
        habits.check(walk.id, false); // Open for the rest of the day, even if a habit is un-ticked.
        assertFalse(blocks.isLockedNow(SOCIAL));
        assertFalse("survives a restart", open().isLockedNow(SOCIAL));
    }

    @Test public void newDayLocksAgain() {
        blocks.save(block(Block.Rule.ONE, 0, Block.Style.DAY, read));
        habits.check(read.id, true); assertFalse(blocks.isLockedNow(SOCIAL));
        today[0] = DAY.plusDays(1); habits.checkDay();
        assertTrue(blocks.isLockedNow(SOCIAL));
        assertTrue("a restarted process agrees", open().isLockedNow(SOCIAL));
        habits.check(read.id, true); assertFalse(blocks.isLockedNow(SOCIAL));
    }

    @Test public void timedUnlocksBankOncePerHabitPerDay() {
        blocks.save(block(Block.Rule.ALL, 0, Block.Style.TIMED, read, walk, stretch));
        assertEquals(0, blocks.status(SOCIAL).unlocksLeft()); assertEquals(0, blocks.useUnlock(SOCIAL));
        habits.check(read.id, true);
        assertEquals(1, blocks.status(SOCIAL).unlocksLeft());
        habits.check(read.id, false); habits.check(read.id, true); habits.check(read.id, false); habits.check(read.id, true); // Flips never bank twice.
        assertEquals(1, blocks.status(SOCIAL).unlocksLeft());
        habits.check(read.id, false);
        assertEquals("an un-ticked habit keeps what it banked", 1, blocks.status(SOCIAL).unlocksLeft());
        habits.check(walk.id, true);
        assertEquals(2, blocks.status(VIDEO).unlocksLeft());
        assertTrue(blocks.isLockedNow(SOCIAL));
        assertEquals(2, open().status(SOCIAL).unlocksLeft()); // Banked unlocks survive a restart.
    }

    @Test public void timedUnlockRunsOutAndSurvivesRestart() {
        blocks.save(block(Block.Rule.ALL, 0, Block.Style.TIMED, read, walk));
        habits.check(read.id, true);
        long end = blocks.useUnlock(SOCIAL);
        assertEquals(clock[0] + 15 * 60_000L, end);
        assertFalse(blocks.isLockedNow(SOCIAL)); assertFalse("one unlock covers the block's apps", blocks.isLockedNow(VIDEO));
        assertEquals(end, blocks.unlockEndsAt(SOCIAL)); assertEquals(0, blocks.status(SOCIAL).unlocksLeft());
        assertEquals("nothing left to spend", 0, blocks.useUnlock(SOCIAL));
        clock[0] += 10 * 60_000L;
        Blocks restarted = open();
        assertFalse(restarted.isLockedNow(SOCIAL)); assertEquals(end, restarted.unlockEndsAt(SOCIAL));
        clock[0] = end;
        assertTrue(restarted.isLockedNow(SOCIAL)); assertEquals(0, restarted.unlockEndsAt(SOCIAL));
        habits.check(read.id, false); habits.check(read.id, true);
        assertEquals("re-ticking doesn't bank a new unlock", 0, restarted.status(SOCIAL).unlocksLeft());
        habits.check(walk.id, true);
        assertTrue("a timed block never opens for the whole day", restarted.isLockedNow(SOCIAL));
        assertEquals(1, restarted.status(SOCIAL).unlocksLeft());
    }

    @Test public void oneHabitTimedBlockBanksAndNeverOpensForTheDay() {
        blocks.save(block(Block.Rule.ONE, 0, Block.Style.TIMED, read));
        habits.check(read.id, true);
        Blocks.Status s = blocks.status(SOCIAL);
        assertTrue(s.locked()); assertFalse(s.openForDay()); assertEquals(1, s.unlocksLeft());
        habits.delete(read.id);
        assertEquals("what it banked stays", 1, blocks.status(SOCIAL).unlocksLeft());
        assertFalse("with no habits left it doesn't stay locked", blocks.isLockedNow(SOCIAL));
    }

    @Test public void newDayClearsBankedUnlocks() {
        blocks.save(block(Block.Rule.ALL, 0, Block.Style.TIMED, read, walk));
        habits.check(read.id, true); assertEquals(1, blocks.status(SOCIAL).unlocksLeft());
        today[0] = DAY.plusDays(1);
        assertEquals(0, blocks.status(SOCIAL).unlocksLeft()); assertTrue(blocks.isLockedNow(SOCIAL));
    }

    @Test public void deletedHabitIsNotRequired() {
        blocks.save(block(Block.Rule.ALL, 0, Block.Style.DAY, read, walk));
        habits.check(read.id, true); assertTrue(blocks.isLockedNow(SOCIAL));
        habits.delete(walk.id);
        assertFalse(blocks.isLockedNow(SOCIAL));
        Habit only = manual("Only"); habits.add(only);
        Block lone = Block.create(List.of(MAPS), List.of(only.id), Block.Rule.ONE, 1, Block.Style.DAY, 15); blocks.save(lone);
        assertTrue(blocks.isLockedNow(MAPS));
        habits.delete(only.id);
        assertFalse("a block whose habits are all gone never stays locked", blocks.isLockedNow(MAPS));
    }

    @Test public void appTimeHabitCantGateItsOwnApp() {
        Habit social = Habit.create("Less social", Habit.Kind.APP_MINUTES, 10, SOCIAL, DAY); habits.add(social);
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, () -> blocks.save(block(Block.Rule.ONE, 0, Block.Style.DAY, social)));
        assertTrue(refused.getMessage().contains("could never be done"));
        assertTrue(blocks.all().isEmpty());
        Habit maps = Habit.create("Map time", Habit.Kind.APP_MINUTES, 10, MAPS, DAY); habits.add(maps);
        blocks.save(block(Block.Rule.ALL, 0, Block.Style.DAY, maps, read)); // Another app's time is fine.
        habits.check(read.id, true); assertTrue(blocks.isLockedNow(SOCIAL));
        habits.update(maps.edited("Map time", Habit.Kind.APP_MINUTES, 10, SOCIAL)); // Edited into one that could never be done: it stops counting.
        assertFalse(blocks.isLockedNow(SOCIAL));
    }

    @Test public void anAppBelongsToOneBlock() {
        blocks.save(block(Block.Rule.ONE, 0, Block.Style.DAY, read));
        assertThrows(IllegalArgumentException.class, () -> blocks.save(Block.create(List.of(VIDEO, MAPS), List.of(walk.id), Block.Rule.ONE, 1, Block.Style.DAY, 15)));
        assertEquals(1, blocks.all().size());
    }

    @Test public void editingKeepsTodaysUnlocksAndMayLockAgain() {
        Block b = block(Block.Rule.ONE, 0, Block.Style.DAY, read, walk); blocks.save(b);
        habits.check(read.id, true); assertFalse(blocks.isLockedNow(SOCIAL));
        blocks.save(b.edited(b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15));
        assertTrue("a harder rule locks it again", blocks.status(SOCIAL).locked());
        blocks.save(b.edited(b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.TIMED, 15));
        assertEquals("switching to timed banks what's already done", 1, blocks.status(SOCIAL).unlocksLeft());
        blocks.delete(b.id);
        assertFalse(blocks.isLockedNow(SOCIAL)); assertTrue(open().all().isEmpty());
    }

    @Test public void commitmentLockRefusesEasierEditsAndDelete() {
        Block b = block(Block.Rule.ALL, 0, Block.Style.DAY, read, walk); blocks.save(b);
        holds.put(read.id, new HabitLocks.Hold(1, false));
        assertTrue(blocks.heldByLock(b));
        assertThrows(IllegalStateException.class, () -> blocks.delete(b.id));
        assertThrows(IllegalStateException.class, () -> blocks.save(b.edited(List.of(SOCIAL), b.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15)));
        assertThrows(IllegalStateException.class, () -> blocks.save(b.edited(b.apps, b.habits, Block.Rule.ONE, 0, Block.Style.DAY, 15)));
        blocks.save(b.edited(List.of(SOCIAL, VIDEO, MAPS), List.of(read.id, walk.id, stretch.id), Block.Rule.ALL, 0, Block.Style.DAY, 15)); // Harder is fine.
        assertEquals(3, blocks.find(b.id).apps.size());
    }
}
