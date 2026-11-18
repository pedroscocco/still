package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

/** Commitment locks: what a locked block refuses, what it allows, the snapshot floor, and when it ends. */
public class BlockLockTest {
    static final LocalDate DAY = LocalDate.of(2026, 11, 18);
    static final ZoneId ZONE = ZoneOffset.UTC;
    static final long HOUR = 3_600_000L, NOON = DAY.atStartOfDay(ZONE).toInstant().toEpochMilli() + 12 * HOUR;
    static final String SOCIAL = "com.example.social", VIDEO = "com.example.video", MAPS = "com.example.maps";

    HabitsTest.MapStore list, days, blockStore; LocalDate[] today; long[] wall, elapsed; int[] boot; List<String> errors;
    Habits habits; Blocks blocks; Habit read, walk, stretch;
    BlockLock.Clock clock = new BlockLock.Clock() {
        public long elapsed() { return elapsed[0]; } public int boot() { return boot[0]; } public ZoneId zone() { return ZONE; }
    };

    @Before public void setUp() {
        list = new HabitsTest.MapStore(); days = new HabitsTest.MapStore(); blockStore = new HabitsTest.MapStore();
        today = new LocalDate[]{DAY}; wall = new long[]{NOON}; elapsed = new long[]{50 * HOUR}; boot = new int[]{7}; errors = new ArrayList<>();
        Blocks[] self = new Blocks[1];
        habits = new Habits(list, days, () -> today[0], Runnable::run, (ms, task) -> {},
            id -> { // As on the phone: HabitLocks.held asks Blocks, outside the Habits monitor and never inside the Blocks lock.
                if (self[0] == null) return null;
                assertFalse("Habits asked inside the Blocks lock", Thread.holdsLock(self[0]));
                return self[0].holdFor(id);
            },
            k -> HabitSources.MANUAL, (name, e) -> errors.add(name));
        read = Habit.create("Read", Habit.Kind.MANUAL, 1, null, DAY); walk = Habit.create("Walk", Habit.Kind.STEPS, 8000, null, DAY);
        stretch = Habit.create("Stretch", Habit.Kind.MANUAL, 1, null, DAY);
        habits.add(read); habits.add(walk); habits.add(stretch);
        blocks = open(); self[0] = blocks;
    }
    Blocks open() { return new Blocks(blockStore, habits, () -> wall[0], clock, (n, e) -> errors.add(n)); }

    /** A DAY block on SOCIAL and VIDEO needing all of Read and Walk, locked until {@code until}. */
    Block lockedDay(LocalDate until) {
        Block b = Block.create(List.of(SOCIAL, VIDEO), List.of(read.id, walk.id), Block.Rule.ALL, 0, Block.Style.DAY, 15); blocks.save(b);
        blocks.lockUntil(b.id, until); return b;
    }
    Block edit(Block b, List<String> apps, List<String> hs, Block.Rule rule, int need, Block.Style style, int minutes) { return b.edited(apps, hs, rule, need, style, minutes); }
    void refused(Runnable r) { assertThrows(IllegalStateException.class, r::run); }
    /** Moves both clocks on by {@code ms} of real time, and the local day with them. */
    void pass(long ms) { wall[0] += ms; elapsed[0] += ms; today[0] = java.time.Instant.ofEpochMilli(wall[0]).atZone(ZONE).toLocalDate(); habits.checkDay(); }

    @Test public void lockedBlockRefusesEveryLoosening() {
        Block b = lockedDay(DAY.plusDays(7)); List<String> hs = List.of(read.id, walk.id);
        assertTrue(blocks.heldByLock(b)); assertEquals(DAY.plusDays(7), blocks.lockOf(b.id).until);
        refused(() -> blocks.save(edit(b, List.of(SOCIAL), hs, Block.Rule.ALL, 0, Block.Style.DAY, 15)));            // an app taken out
        refused(() -> blocks.delete(b.id));                                                                        // deleted (Still has no "off": this is it)
        refused(() -> blocks.save(edit(b, b.apps, hs, Block.Rule.ONE, 0, Block.Style.DAY, 15)));                  // fewer needed
        refused(() -> blocks.save(edit(b, b.apps, hs, Block.Rule.SOME, 1, Block.Style.DAY, 15)));
        refused(() -> blocks.save(edit(b, b.apps, hs, Block.Rule.ALL, 0, Block.Style.TIMED, 15)));                // another way of opening
        refused(() -> blocks.save(edit(b, b.apps, List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15)));    // a habit taken out
        refused(() -> habits.update(walk.edited("Walk", Habit.Kind.STEPS, 7999, null)));                           // target below the snapshot
        refused(() -> habits.update(walk.edited("Walk", Habit.Kind.WORKOUT_MINUTES, 8000, null)));                 // measured differently
        refused(() -> habits.delete(walk.id)); refused(() -> habits.delete(read.id));                              // held habits deleted
        assertEquals(b, blocks.find(b.id)); assertEquals(8000, habits.find(walk.id).target); assertEquals(3, habits.count());
        assertTrue("still locked after all that", blocks.isLockedNow(SOCIAL));
    }

    @Test public void lockedBlockAllowsTightening() {
        Block b = lockedDay(DAY.plusDays(7));
        blocks.save(edit(b, List.of(SOCIAL, VIDEO, MAPS), List.of(read.id, walk.id), Block.Rule.ALL, 0, Block.Style.DAY, 15)); // add an app
        blocks.save(edit(b, List.of(SOCIAL, VIDEO, MAPS), List.of(read.id, walk.id, stretch.id), Block.Rule.ALL, 0, Block.Style.DAY, 15)); // add a habit it needs
        habits.update(walk.edited("Walk", Habit.Kind.STEPS, 10_000, null)); // raise a target
        habits.update(walk.edited("Long walk", Habit.Kind.STEPS, 10_000, null)); // renaming is fine
        assertEquals(3, blocks.find(b.id).apps.size()); assertEquals(3, blocks.find(b.id).habits.size()); assertEquals(10_000, habits.find(walk.id).target);
        assertTrue(blocks.heldByLock(blocks.find(b.id)));
        habits.delete(stretch.id); // Added after the lock, so not held: back to what was locked.
        assertNull(habits.heldByLock(stretch.id));
    }

    @Test public void theFloorIsTheSnapshotNotTheLatestEdit() {
        Block b = lockedDay(DAY.plusDays(7));
        habits.update(walk.edited("Walk", Habit.Kind.STEPS, 80_000, null)); // A typo.
        assertEquals(8000, habits.heldByLock(walk.id).minTarget());
        habits.update(walk.edited("Walk", Habit.Kind.STEPS, 8000, null)); // Back to what it was when locked.
        refused(() -> habits.update(walk.edited("Walk", Habit.Kind.STEPS, 7999, null)));
        Block wider = edit(b, List.of(SOCIAL, VIDEO, MAPS), List.of(read.id, walk.id, stretch.id), Block.Rule.ALL, 0, Block.Style.DAY, 15); blocks.save(wider);
        blocks.save(b); // Undo both additions: no looser than the snapshot.
        assertEquals(b, blocks.find(b.id));
        HabitLocks.Hold hold = habits.heldByLock(walk.id);
        assertFalse(hold.removable()); assertEquals(DAY.plusDays(7), hold.until());
        assertNull("habits outside locked blocks aren't held", habits.heldByLock(stretch.id));
    }

    @Test public void addingAHabitThatCouldStandInIsRefused() {
        Block b = Block.create(List.of(SOCIAL), List.of(read.id, walk.id), Block.Rule.SOME, 2, Block.Style.DAY, 15); blocks.save(b); blocks.lockUntil(b.id, DAY);
        List<String> three = List.of(read.id, walk.id, stretch.id);
        refused(() -> blocks.save(edit(b, b.apps, three, Block.Rule.SOME, 2, Block.Style.DAY, 15))); // stretch could replace walk
        refused(() -> blocks.save(edit(b, b.apps, three, Block.Rule.ONE, 0, Block.Style.DAY, 15)));
        blocks.save(edit(b, b.apps, three, Block.Rule.SOME, 3, Block.Style.DAY, 15)); // need one more for each added: fine
        blocks.save(edit(b, b.apps, three, Block.Rule.ALL, 0, Block.Style.DAY, 15));
    }

    @Test public void timedLockKeepsMinutesHabitsAndStyle() {
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.TIMED, 15); blocks.save(b); blocks.lockUntil(b.id, DAY.plusDays(1));
        refused(() -> blocks.save(edit(b, b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.TIMED, 20)));           // longer unlocks
        refused(() -> blocks.save(edit(b, b.apps, List.of(read.id, stretch.id), Block.Rule.ALL, 0, Block.Style.TIMED, 15))); // banks more unlocks
        refused(() -> blocks.save(edit(b, b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15)));            // opens for the day
        blocks.save(edit(b, b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.TIMED, 10));                          // shorter is fine
        blocks.save(edit(b, b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.TIMED, 15));                          // and back again
    }

    @Test public void lockEndsAtTheDayBoundary() {
        Block b = lockedDay(DAY); // Until the end of today.
        pass(11 * HOUR + 59 * 60_000L); // 23:59
        assertTrue(blocks.heldByLock(b)); assertNotNull(habits.heldByLock(walk.id));
        pass(60_000L); // Midnight.
        assertEquals(DAY.plusDays(1), today[0]);
        assertFalse(blocks.heldByLock(b)); assertNull(blocks.lockOf(b.id)); assertNull(habits.heldByLock(walk.id));
        habits.update(walk.edited("Walk", Habit.Kind.STEPS, 100, null));
        blocks.save(edit(b, List.of(SOCIAL), List.of(read.id), Block.Rule.ONE, 0, Block.Style.TIMED, 60));
        blocks.delete(b.id);
        assertFalse("the ended lock is gone from storage", blockStore.get("locks").contains(b.id));
    }

    @Test public void dateMovedForwardDoesntEndItWithinTheBoot() {
        Block b = lockedDay(DAY);
        wall[0] += 3 * 24 * HOUR; today[0] = DAY.plusDays(3); elapsed[0] += HOUR; // The date jumps three days; an hour really passed.
        assertTrue(blocks.heldByLock(b)); refused(() -> blocks.delete(b.id));
        assertTrue("a restart in the same boot agrees", open().heldByLock(b));
        assertEquals("Locked until Wed 18 Nov ends in real time (the phone’s date moved)", blocks.lockOf(b.id).statusText(today[0]));
        assertEquals("Locked until Wed 18 Nov", blocks.lockOf(b.id).statusText(DAY));
        elapsed[0] += 11 * HOUR; // Now the real end of that day has passed.
        assertFalse(blocks.heldByLock(b));
    }

    @Test public void afterARebootOnlyTheDateCounts() {
        Block b = lockedDay(DAY);
        boot[0] = 8; elapsed[0] = 60_000L; // Rebooted.
        assertTrue("still that day", blocks.heldByLock(b));
        today[0] = DAY.plusDays(3);
        assertFalse("a wrong clock never traps anyone past a reboot", blocks.heldByLock(b));
    }

    @Test public void dateOnlyClockEndsWithTheDate() {
        Blocks plain = new Blocks(new HabitsTest.MapStore(), habits, () -> wall[0], (n, e) -> errors.add(n));
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15); plain.save(b); plain.lockUntil(b.id, DAY);
        assertTrue(plain.heldByLock(b));
        today[0] = DAY.plusDays(1); assertFalse(plain.heldByLock(b));
    }

    @Test public void lockSurvivesARestartAndCantBeShortened() {
        Block b = lockedDay(DAY.plusDays(7));
        Blocks again = open();
        assertTrue(again.heldByLock(b)); assertEquals(DAY.plusDays(7), again.lockOf(b.id).until);
        assertThrows(IllegalStateException.class, () -> again.delete(b.id));
        assertThrows(IllegalArgumentException.class, () -> blocks.lockUntil(b.id, DAY.plusDays(3)));
        assertThrows(IllegalArgumentException.class, () -> blocks.lockUntil(b.id, DAY.plusDays(7)));
        blocks.lockUntil(b.id, DAY.plusDays(30)); // Longer is fine.
        assertEquals(DAY.plusDays(30), open().lockOf(b.id).until);
    }

    @Test public void lockDatesAreChecked() {
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15); blocks.save(b);
        assertThrows(IllegalArgumentException.class, () -> blocks.lockUntil(b.id, DAY.minusDays(1)));
        assertThrows(IllegalArgumentException.class, () -> blocks.lockUntil(b.id, DAY.plusDays(BlockLock.MAX_DAYS + 1)));
        assertThrows(IllegalArgumentException.class, () -> blocks.lockUntil("nope", DAY));
        assertNull(blocks.lockOf(b.id));
        blocks.lockUntil(b.id, DAY.plusDays(BlockLock.MAX_DAYS));
    }

    @Test public void snapshotRemembersTheBlockAndHabits() throws Exception {
        Block b = lockedDay(DAY.plusDays(7));
        BlockLock l = blocks.lockOf(b.id);
        assertEquals(b, l.snapshot); assertEquals(new BlockLock.Held(8000, Habit.Kind.STEPS, null), l.habits.get(walk.id));
        assertEquals(new BlockLock.Held(1, Habit.Kind.MANUAL, null), l.habits.get(read.id));
        assertEquals(DAY.plusDays(8).atStartOfDay(ZONE).toInstant().toEpochMilli() - NOON, l.realLength);
        BlockLock back = BlockLock.fromJson(new JSONObject(l.toJson().toString()));
        assertEquals(l.snapshot, back.snapshot); assertEquals(l.habits, back.habits); assertEquals(l.until, back.until); assertEquals(l.boot, back.boot);
        assertEquals("Wed 25 Nov", BlockLock.day(DAY.plusDays(7)));
    }

    @Test public void anUnreadableLockIsDroppedNotFatal() {
        Block b = lockedDay(DAY.plusDays(7));
        blockStore.put("locks", "{\"" + b.id + "\": {\"until\": \"soon\"}}");
        Blocks again = open();
        assertFalse(again.heldByLock(b)); assertTrue(errors.contains("block_lock_load"));
    }

    // ---- When a block applies (BlockWhenTest has the rules) ----

    /** Blocks on this test's clocks, with a sense that reports {@code fix} and {@code links}. */
    Blocks sensing(BlockWhen.Fix[] fix, Map<String, Boolean> links) {
        return new Blocks(blockStore, habits, () -> wall[0], clock, new BlockWhen.Sense() {
            public BlockWhen.Fix location() { return fix[0]; } public Boolean connected(String a) { return links.get(a); }
        }, (n, e) -> errors.add(n));
    }

    @Test public void outsideItsHoursTheAppOpensAndStatusSaysSo() {
        // DAY is Wednesday 18 Nov; the clock starts at noon UTC (the zone).
        BlockWhen morning = BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(BlockWhen.EVERY_DAY, 0, 12 * 60)));
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15).withWhen(morning); blocks.save(b);
        assertFalse("12:00 is past “until 12:00”", blocks.isLockedNow(SOCIAL));
        Blocks.Status s = blocks.status(SOCIAL); assertFalse(s.applies()); assertFalse(s.unsure()); assertFalse(s.locked()); assertFalse(s.openForDay());
        assertEquals("next midnight", DAY.plusDays(1).atStartOfDay(ZONE).toInstant().toEpochMilli(), blocks.nextChange(SOCIAL));
        wall[0] -= HOUR; // 11:00
        assertTrue(blocks.isLockedNow(SOCIAL)); assertTrue(blocks.status(SOCIAL).applies());
        assertEquals(NOON, blocks.nextChange(SOCIAL));
        habits.check(read.id, true); assertFalse("habits still open it", blocks.isLockedNow(SOCIAL));
        assertEquals("no hours: nothing to watch", 0, blocks.nextChange(VIDEO));
        assertTrue("survives a restart", open().find(b.id).when.equals(morning));
    }

    @Test public void placesAndDevicesGateThroughBlocksAndUnsureLocks() {
        BlockWhen.Fix[] fix = {null}; Map<String, Boolean> links = new HashMap<>(); Blocks blocks = sensing(fix, links);
        BlockWhen.Place work = new BlockWhen.Place("w", "Work", 51.5, -0.1, 150); BlockWhen.Device car = new BlockWhen.Device("AA:BB:CC:DD:EE:01", "Car");
        BlockWhen when = BlockWhen.ALWAYS.withPlaces(List.of(work), BlockWhen.Mode.IN).withDevices(List.of(car), BlockWhen.Mode.OUT);
        blocks.save(Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15).withWhen(when));
        Blocks.Status s = blocks.status(SOCIAL);
        assertTrue("nothing known: it applies", s.locked()); assertTrue(s.unsure());
        links.put(car.address(), false); fix[0] = new BlockWhen.Fix(51.5, -0.1, 20);
        s = blocks.status(SOCIAL); assertTrue(s.locked()); assertFalse(s.unsure());
        fix[0] = new BlockWhen.Fix(51.6, -0.1, 20); assertFalse("away from work", blocks.isLockedNow(SOCIAL));
        fix[0] = new BlockWhen.Fix(51.5, -0.1, 20); links.put(car.address(), true); assertFalse("in the car", blocks.isLockedNow(SOCIAL));
    }

    @Test public void aLockedBlockCanOnlyApplyMoreOften() {
        BlockWhen work = BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(BlockWhen.WEEKDAYS, 9 * 60, 18 * 60)));
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15).withWhen(work); blocks.save(b);
        blocks.lockUntil(b.id, DAY.plusDays(7));
        assertEquals("the snapshot keeps its hours", work, blocks.lockOf(b.id).snapshot.when);
        refused(() -> blocks.save(b.withWhen(BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(BlockWhen.WEEKDAYS, 10 * 60, 18 * 60))))));
        refused(() -> blocks.save(b.withWhen(work.withPlaces(List.of(new BlockWhen.Place("h", "Home", 51.5, -0.1, 150)), BlockWhen.Mode.IN))));
        refused(() -> blocks.save(b.withWhen(work.withDevices(List.of(new BlockWhen.Device("AA:BB:CC:DD:EE:01", "Car")), BlockWhen.Mode.IN))));
        BlockWhen wider = BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(BlockWhen.EVERY_DAY, 8 * 60, 20 * 60)));
        blocks.save(b.withWhen(wider)); assertEquals(wider, blocks.find(b.id).when);
        blocks.save(b.withWhen(work)); // Back to the snapshot: allowed, it's compared with the lock's start, not the last edit.
        blocks.save(b.withWhen(BlockWhen.ALWAYS)); assertTrue("all day: applies most", blocks.find(b.id).when.always());
        Blocks again = open();
        assertEquals("the lock's snapshot survives a restart", work, again.lockOf(b.id).snapshot.when);
        assertThrows(IllegalStateException.class, () -> again.save(b.withWhen(BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(BlockWhen.WEEKDAYS, 9 * 60, 17 * 60))))));
        assertNotNull(Block.loosens(b, b.withWhen(BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(BlockWhen.WEEKEND, 0, 1440))))));
    }

    @Test public void conditionsOnAnUnlockedBlockCanBeAnything() {
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15); blocks.save(b);
        BlockWhen narrow = BlockWhen.ALWAYS.withWindows(List.of(new BlockWhen.Window(1, 9 * 60, 10 * 60)));
        blocks.save(b.withWhen(narrow)); assertEquals(narrow, blocks.find(b.id).when);
        assertEquals("edits keep when it applies", narrow, blocks.find(b.id).edited(List.of(SOCIAL, VIDEO), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15).when);
    }
}
