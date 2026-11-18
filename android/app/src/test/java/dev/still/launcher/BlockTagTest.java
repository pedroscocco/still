package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

/** NFC tags that unlock a block: the tag counts as one more habit, granted once a day, and commitment locks treat it so. */
public class BlockTagTest {
    static final LocalDate DAY = LocalDate.of(2026, 11, 18);
    static final ZoneId ZONE = ZoneOffset.UTC;
    static final long HOUR = 3_600_000L, NOON = DAY.atStartOfDay(ZONE).toInstant().toEpochMilli() + 12 * HOUR;
    static final String SOCIAL = "com.example.social", VIDEO = "com.example.video";
    static final String BAG = Tags.hash(new byte[]{0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66}), DESK = Tags.hash(new byte[]{0x04, 0x77, 0x77, 0x77, 0x77, 0x77, 0x77});

    HabitsTest.MapStore list, days, blockStore; LocalDate[] today; long[] wall, elapsed; List<String> errors;
    Habits habits; Blocks blocks; Habit read, walk;
    BlockLock.Clock clock = new BlockLock.Clock() {
        public long elapsed() { return elapsed[0]; } public int boot() { return 7; } public ZoneId zone() { return ZONE; }
    };

    @Before public void setUp() {
        list = new HabitsTest.MapStore(); days = new HabitsTest.MapStore(); blockStore = new HabitsTest.MapStore();
        today = new LocalDate[]{DAY}; wall = new long[]{NOON}; elapsed = new long[]{50 * HOUR}; errors = new ArrayList<>();
        Blocks[] self = new Blocks[1];
        habits = new Habits(list, days, () -> today[0], Runnable::run, (ms, task) -> {},
            id -> { if (self[0] == null) return null; assertFalse("Habits asked inside the Blocks lock", Thread.holdsLock(self[0])); return self[0].holdFor(id); },
            k -> HabitSources.MANUAL, (name, e) -> errors.add(name));
        read = Habit.create("Read", Habit.Kind.MANUAL, 1, null, DAY); walk = Habit.create("Walk", Habit.Kind.MANUAL, 1, null, DAY);
        habits.add(read); habits.add(walk);
        blocks = open(); self[0] = blocks;
    }
    Blocks open() { Blocks b = new Blocks(blockStore, habits, () -> wall[0], clock, (n, e) -> errors.add(n)); habits.addListener(b); return b; }
    Block day(Block.Rule rule, int need, String tag, Habit... hs) {
        List<String> ids = new ArrayList<>(); for (Habit h : hs) ids.add(h.id);
        return Block.create(List.of(SOCIAL, VIDEO), ids, rule, need, Block.Style.DAY, 15, tag);
    }
    void nextDay() { wall[0] += 24 * HOUR; elapsed[0] += 24 * HOUR; today[0] = today[0].plusDays(1); habits.checkDay(); }
    void refused(Runnable r) { assertThrows(IllegalStateException.class, r::run); }

    @Test public void hashIsStableAndNeverTheUid() {
        byte[] uid = {0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66};
        assertEquals(BAG, Tags.hash(uid.clone()));
        assertNotEquals(BAG, DESK);
        assertEquals(64, BAG.length()); assertFalse(BAG.contains("04112233445566"));
    }

    @Test public void randomCardIdsAreRefused() {
        assertTrue("ISO 14443-3A random UID", Tags.random(new byte[]{0x08, 0x12, 0x34, 0x56}));
        assertTrue(Tags.random(new byte[0])); assertTrue(Tags.random(null));
        assertFalse("a 7-byte sticker", Tags.random(new byte[]{0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66}));
        assertFalse("a fixed 4-byte UID", Tags.random(new byte[]{0x1a, 0x2b, 0x3c, 0x4d}));
    }

    @Test public void theTagCountsAsOneMoreHabit() {
        Block all = day(Block.Rule.ALL, 0, BAG, read);
        assertEquals(2, all.need); assertEquals(2, all.parts()); assertEquals("One habit and its tag", all.ruleText());
        assertEquals("Any one of 2 habits or its tag", day(Block.Rule.ONE, 0, BAG, read, walk).ruleText());
        assertEquals("Its tag", day(Block.Rule.ONE, 0, BAG).ruleText());
        assertEquals("Any 2 of 2 habits and its tag", day(Block.Rule.SOME, 2, BAG, read, walk).ruleText());
        assertEquals("N of M counts the tag", 3, day(Block.Rule.SOME, 3, BAG, read, walk).need);
        assertThrows(IllegalArgumentException.class, () -> day(Block.Rule.SOME, 3, null, read, walk));
        assertThrows("a tag or a habit", IllegalArgumentException.class, () -> day(Block.Rule.ONE, 0, null));
        assertEquals("edited keeps the tag", BAG, all.edited(all.apps, all.habits, Block.Rule.ONE, 0, Block.Style.DAY, 15).tag);
        assertNull("…unless removed", all.edited(all.apps, all.habits, Block.Rule.ONE, 0, Block.Style.DAY, 15, null).tag);
    }

    @Test public void tagStoredAndRead() throws Exception {
        Block b = day(Block.Rule.ONE, 0, BAG, read);
        JSONObject j = b.toJson(); assertEquals(BAG, j.getString("tag"));
        assertEquals(b, Block.fromJson(j));
        Block none = day(Block.Rule.ONE, 0, null, read);
        assertFalse(none.toJson().has("tag")); assertNull(Block.fromJson(none.toJson()).tag);
        assertNotEquals("the tag is part of the block", none, Block.fromJson(new JSONObject(none.toJson().toString()).put("tag", BAG)));
    }

    @Test public void tagAloneOpensAnyOneBlockForTheDay() {
        Block b = day(Block.Rule.ONE, 0, BAG, read, walk); blocks.save(b);
        assertTrue(blocks.isLockedNow(SOCIAL)); assertFalse(blocks.status(SOCIAL).tagged());
        assertFalse("another tag does nothing", blocks.tagTapped(DESK)); assertTrue(blocks.isLockedNow(SOCIAL));
        assertTrue(blocks.tagTapped(BAG));
        assertFalse(blocks.isLockedNow(SOCIAL)); assertTrue(blocks.status(SOCIAL).tagged()); assertTrue(blocks.status(SOCIAL).openForDay());
        assertFalse("survives a restart", open().isLockedNow(SOCIAL));
        nextDay();
        assertTrue("a new day needs a new tap", blocks.isLockedNow(SOCIAL)); assertFalse(blocks.status(SOCIAL).tagged());
    }

    @Test public void allOfThemNeedsTheTagToo() {
        Block b = day(Block.Rule.ALL, 0, BAG, read); blocks.save(b);
        habits.check(read.id, true);
        Blocks.Status s = blocks.status(SOCIAL); assertTrue("the habit alone isn't enough", s.locked()); assertEquals(2, s.needed());
        blocks.tagTapped(BAG);
        assertFalse(blocks.isLockedNow(SOCIAL));
    }

    @Test public void tagFirstThenHabit() {
        blocks.save(day(Block.Rule.ALL, 0, BAG, read));
        blocks.tagTapped(BAG); assertTrue(blocks.isLockedNow(SOCIAL));
        habits.check(read.id, true); assertFalse(blocks.isLockedNow(SOCIAL));
    }

    @Test public void timedTagBanksOneUnlockOncePerDay() {
        Block b = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ONE, 1, Block.Style.TIMED, 10, BAG); blocks.save(b);
        assertEquals(0, blocks.status(SOCIAL).unlocksLeft());
        blocks.tagTapped(BAG); blocks.tagTapped(BAG); blocks.tagTapped(BAG);
        assertEquals("tapped three times, banked once", 1, blocks.status(SOCIAL).unlocksLeft());
        habits.check(read.id, true);
        assertEquals(2, blocks.status(SOCIAL).unlocksLeft());
        assertTrue(blocks.useUnlock(SOCIAL) > 0); assertEquals(1, open().status(SOCIAL).unlocksLeft());
        blocks.tagTapped(BAG); assertEquals("never re-banked after spending", 1, blocks.status(SOCIAL).unlocksLeft());
    }

    @Test public void oneTagServesEveryBlockItUnlocks() {
        blocks.save(day(Block.Rule.ONE, 0, BAG, read));
        Block other = Block.create(List.of("com.example.maps"), List.of(walk.id), Block.Rule.ONE, 1, Block.Style.DAY, 15, BAG); blocks.save(other);
        blocks.tagTapped(BAG);
        assertFalse(blocks.isLockedNow(SOCIAL)); assertFalse(blocks.isLockedNow("com.example.maps"));
    }

    @Test public void changingTheTagNeedsTheNewOne() {
        Block b = day(Block.Rule.ONE, 0, BAG, read); blocks.save(b);
        blocks.save(b.edited(b.apps, b.habits, Block.Rule.ONE, 0, Block.Style.DAY, 15, DESK));
        assertFalse(blocks.tagTapped(BAG)); assertTrue(blocks.isLockedNow(SOCIAL));
        assertTrue(blocks.tagTapped(DESK)); assertFalse(blocks.isLockedNow(SOCIAL));
    }

    // ---- Loosening ----

    @Test public void loosensWithTags() {
        Block all = day(Block.Rule.ALL, 0, null, read), one = day(Block.Rule.ONE, 0, null, read, walk);
        assertNull("a tag required too (All of them) is stricter", Block.loosens(all, all.edited(all.apps, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG)));
        assertNotNull("a tag as another way in (Any one) is looser", Block.loosens(one, one.edited(one.apps, one.habits, Block.Rule.ONE, 0, Block.Style.DAY, 15, BAG)));
        assertNotNull("…and so is an alternative under All of them that no longer needs a habit",
            Block.loosens(all, all.edited(all.apps, all.habits, Block.Rule.SOME, 1, Block.Style.DAY, 15, BAG)));
        assertNull("Some, needing one more with the tag", Block.loosens(one, one.edited(one.apps, one.habits, Block.Rule.SOME, 2, Block.Style.DAY, 15, BAG)));
        Block tagged = all.edited(all.apps, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG);
        assertNotNull("taken out", Block.loosens(tagged, tagged.edited(tagged.apps, tagged.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, null)));
        assertNotNull("swapped", Block.loosens(tagged, tagged.edited(tagged.apps, tagged.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, DESK)));
        assertNull("kept", Block.loosens(tagged, tagged.edited(tagged.apps, List.of(read.id, walk.id), Block.Rule.ALL, 0, Block.Style.DAY, 15)));
        Block onlyTag = day(Block.Rule.ONE, 0, BAG);
        assertNull("a habit added alongside a lone tag, both needed", Block.loosens(onlyTag, onlyTag.edited(onlyTag.apps, List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15)));
        assertNotNull("a habit as another way in than the tag", Block.loosens(onlyTag, onlyTag.edited(onlyTag.apps, List.of(read.id), Block.Rule.ONE, 0, Block.Style.DAY, 15)));
        Block timed = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ONE, 1, Block.Style.TIMED, 10);
        String why = Block.loosens(timed, timed.edited(timed.apps, timed.habits, Block.Rule.ONE, 1, Block.Style.TIMED, 10, BAG));
        assertNotNull("a tag banks another unlock", why); assertTrue(why.contains("tag"));
    }

    @Test public void commitmentLockRefusesLooserTagEdits() {
        Block b = day(Block.Rule.ONE, 0, null, read, walk); blocks.save(b); blocks.lockUntil(b.id, DAY.plusDays(3));
        refused(() -> blocks.save(b.edited(b.apps, b.habits, Block.Rule.ONE, 0, Block.Style.DAY, 15, BAG)));
        Block stricter = b.edited(b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG);
        blocks.save(stricter); assertEquals(BAG, blocks.find(b.id).tag);
        blocks.save(b); assertNull("back to the snapshot is allowed", blocks.find(b.id).tag);
    }

    @Test public void lockedTagCantBeRemovedOrSwapped() {
        Block b = day(Block.Rule.ALL, 0, BAG, read); blocks.save(b); BlockLock lock = blocks.lockUntil(b.id, DAY.plusDays(3));
        assertEquals("the snapshot carries the tag", BAG, lock.snapshot.tag);
        refused(() -> blocks.save(b.edited(b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, null)));
        refused(() -> blocks.save(b.edited(b.apps, b.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, DESK)));
        assertEquals("…and survives a restart", BAG, open().lockOf(b.id).snapshot.tag);
    }
    @Test public void sitesAndATagTogether() throws Exception {
        Block b = Block.create(List.of(SOCIAL), List.of("https://www.youtube.com/watch", "reddit.com"), List.of(read.id), Block.Rule.ONE, 0, Block.Style.DAY, 15, BAG);
        assertEquals(List.of("youtube.com", "reddit.com"), b.sites); assertEquals(BAG, b.tag); assertEquals(2, b.parts());
        Block back = Block.fromJson(new JSONObject(b.toJson().toString()));
        assertEquals(b, back); assertEquals(b.sites, back.sites); assertEquals(BAG, back.tag);

        Block sitesOnly = Block.create(List.of(), List.of("youtube.com"), List.of(), Block.Rule.ONE, 0, Block.Style.DAY, 15, BAG);
        assertEquals("a site and a tag are enough", sitesOnly, Block.fromJson(new JSONObject(sitesOnly.toJson().toString())));
        assertEquals("Choose at least one app or website.", assertThrows(IllegalArgumentException.class,
            () -> Block.create(List.of(), List.of(), List.of(), Block.Rule.ONE, 0, Block.Style.DAY, 15, BAG)).getMessage());
        assertEquals("Choose at least one habit, or add a tag.", assertThrows(IllegalArgumentException.class,
            () -> Block.create(List.of(), List.of("youtube.com"), List.of(), Block.Rule.ONE, 0, Block.Style.DAY, 15, null)).getMessage());
        Block old = Block.fromJson(new JSONObject("{\"id\":\"x\",\"apps\":[\"" + SOCIAL + "\"],\"habits\":[\"" + read.id + "\"],\"rule\":\"ONE\",\"style\":\"DAY\"}"));
        assertNotNull("saved before sites and tags", old); assertEquals(List.of(), old.sites); assertNull(old.tag);

        Block all = Block.create(List.of(SOCIAL), List.of("youtube.com"), List.of(read.id), Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG);
        assertNotNull("site taken out", Block.loosens(all, all.edited(all.apps, List.of(), all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG)));
        assertNotNull("tag taken out", Block.loosens(all, all.edited(all.apps, all.sites, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, null)));
        assertNotNull("tag swapped", Block.loosens(all, all.edited(all.apps, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, DESK)));
        assertNotNull("app taken out", Block.loosens(all, all.edited(List.of(), all.sites, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG)));
        Block more = all.edited(all.apps, List.of("youtube.com", "reddit.com"), all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG);
        assertNull("a site added, tag kept", Block.loosens(all, more));
        assertEquals("editing the rule keeps its sites and tag", all.sites, all.edited(all.apps, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15).sites);
        assertEquals(BAG, all.edited(all.apps, all.sites, all.habits, Block.Rule.ALL, 0, Block.Style.DAY, 15).tag);

        blocks.save(Block.create(List.of(), List.of("youtube.com"), List.of(read.id), Block.Rule.ONE, 0, Block.Style.DAY, 15, BAG));
        String yt = Sites.key("youtube.com");
        assertTrue(blocks.isLockedNow(yt));
        assertTrue(blocks.tagTapped(BAG));
        assertFalse("the tag opens a website block too", blocks.isLockedNow(yt)); assertTrue(blocks.status(yt).tagged());
    }

    @Test public void lockWordsForATagOnlyBlockAndItsRisks() {
        Block tagOnly = Block.create(List.of(SOCIAL), List.of(), Block.Rule.ALL, 0, Block.Style.DAY, 15, BAG);
        List<String> points = BlocksPage.heldPoints(tagOnly, Map.of(), habits, Map.of(SOCIAL, "Social"));
        assertTrue(points.toString(), points.contains("It keeps needing its tag, and opens for the rest of the day."));
        assertEquals(List.of("If you lose the tag, it stays shut until the lock ends."), BlocksPage.lockRisks(tagOnly, habits));
        Block either = Block.create(List.of(SOCIAL), List.of(read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15, BAG);
        assertTrue(BlocksPage.heldPoints(either, Map.of(), habits, Map.of()).contains("It keeps needing any one of Read and its tag, and opens for the rest of the day."));
        assertEquals(List.of("If you lose the tag, only its habits open it until the lock ends."), BlocksPage.lockRisks(either, habits));
        Habit commits = Habit.create("Commit", Habit.Kind.GITHUB_COMMITS, 3, null, DAY); habits.add(commits);
        Block mac = Block.create(List.of(VIDEO), List.of(commits.id, walk.id), Block.Rule.ALL, 0, Block.Style.DAY, 15, null);
        assertEquals(List.of("“Commit” counts only while Still can reach your Mac."), BlocksPage.lockRisks(mac, habits));
        assertEquals(List.of(), BlocksPage.lockRisks(Block.create(List.of(VIDEO), List.of(walk.id), Block.Rule.ALL, 0, Block.Style.DAY, 15, null), habits));
    }
}
