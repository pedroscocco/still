package dev.still.launcher;

import static org.junit.Assert.*;

import java.util.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

/** Blocked websites: what a typed or shown address normalises to, which listed domain it falls under, and sites in blocks and locks. */
public class SitesTest {
    BlocksTest t;

    @Before public void setUp() { t = new BlocksTest(); t.setUp(); }

    @Test public void normaliseKeepsOnlyTheDomain() {
        assertEquals("youtube.com", Sites.normalise("youtube.com"));
        assertEquals("youtube.com", Sites.normalise("  https://www.YouTube.com/watch?v=abc#t=1 "));
        assertEquals("youtube.com", Sites.normalise("http://youtube.com:443/"));
        assertEquals("m.youtube.com", Sites.normalise("m.youtube.com/feed"));
        assertEquals("x.com", Sites.normalise("x.com?ref=1"));
        assertEquals("reddit.com", Sites.normalise("www.reddit.com."));
        assertEquals("old.reddit.com", Sites.normalise("user@old.reddit.com/r/android"));
        assertEquals("bbc.co.uk", Sites.normalise("BBC.co.uk"));
        assertEquals("xn--bcher-kva.example", Sites.normalise("bücher.example"));
    }

    @Test public void normaliseRefusesWhatIsNotAWebAddress() {
        for (String s : new String[]{null, "", "   ", "youtube", "how to cook rice", "192.168.1.1", "localhost", "a..com", "-a.com", "foo.c", "foo.123", "https://", "chrome://flags"})
            assertNull(s, Sites.normalise(s));
    }

    @Test public void matchCoversSubdomainsButNotLookAlikes() {
        Set<String> sites = Set.of("youtube.com", "x.com", "reddit.com");
        assertEquals("youtube.com", Sites.match("youtube.com", sites));
        assertEquals("youtube.com", Sites.match("m.youtube.com", sites));
        assertEquals("youtube.com", Sites.match(Sites.normalise("https://www.youtube.com/shorts/1"), sites));
        assertNull("another site ending the same", Sites.match("notyoutube.com", sites));
        assertNull("a suffix that isn't a subdomain", Sites.match("box.com", sites));
        assertNull(Sites.match("youtube.com.evil.example", sites));
        assertNull(Sites.match("wikipedia.org", sites));
        assertNull(Sites.match(null, sites));
        assertEquals("most specific listed domain", "music.youtube.com", Sites.match("music.youtube.com", Set.of("youtube.com", "music.youtube.com")));
    }

    @Test public void keys() {
        assertEquals("site:youtube.com", Sites.key("youtube.com"));
        assertEquals("youtube.com", Sites.domainOf("site:youtube.com"));
        assertNull(Sites.domainOf("com.google.android.youtube"));
        assertTrue(Sites.browser("com.brave.browser")); assertTrue(Sites.browser("com.android.chrome")); assertFalse(Sites.browser("com.example.social"));
    }

    @Test public void aBlockCanHoldSitesAloneOrBesideApps() {
        Block b = Block.create(List.of(), List.of("https://www.YouTube.com/", "x.com", "youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        assertEquals("normalised, without repeats", List.of("youtube.com", "x.com"), b.sites);
        assertTrue(b.holds("site:youtube.com")); assertFalse(b.holds("site:m.youtube.com")); assertFalse(b.holds("youtube.com"));
        assertEquals(List.of("site:youtube.com", "site:x.com"), b.keys());
        assertThrows(IllegalArgumentException.class, () -> Block.create(List.of(), List.of(), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15));
        assertThrows(IllegalArgumentException.class, () -> Block.create(List.of(), List.of("not a site"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15));
        Block mixed = Block.create(List.of(BlocksTest.SOCIAL), List.of("reddit.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        assertEquals("the old edit keeps its sites", List.of("reddit.com"), mixed.edited(List.of(BlocksTest.SOCIAL, BlocksTest.VIDEO), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15).sites);
        assertEquals("stored and read back", mixed, Block.fromJson(mixed.toJson()));
        Block appsOnly = Block.create(List.of(BlocksTest.SOCIAL), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        assertFalse("apps-only blocks store as before", appsOnly.toJson().has("sites"));
    }

    @Test public void oldStoredBlocksHaveNoSites() throws Exception {
        JSONObject o = new JSONObject("{\"id\":\"b1\",\"apps\":[\"com.example.social\"],\"habits\":[\"h\"],\"rule\":\"ONE\",\"need\":1,\"style\":\"DAY\",\"minutes\":15}");
        assertEquals(List.of(), Block.fromJson(o).sites);
    }

    @Test public void blockedSitesLockAndOpenLikeApps() {
        Blocks blocks = t.blocks;
        assertTrue(blocks.blockedSites().isEmpty());
        Block b = Block.create(List.of(BlocksTest.SOCIAL), List.of("youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        blocks.save(b);
        assertEquals(Set.of("youtube.com"), blocks.blockedSites());
        assertTrue(blocks.blockedPackages().contains("site:youtube.com"));
        assertTrue(blocks.isLockedNow("site:youtube.com")); assertEquals(b.id, blocks.blockFor("site:youtube.com").id);
        assertFalse(blocks.isLockedNow("site:x.com")); assertNull(blocks.status("site:x.com"));
        assertEquals(Set.of("youtube.com"), t.open().blockedSites());
        t.habits.check(t.read.id, true);
        assertFalse("habits done: the site opens with the block's apps", blocks.isLockedNow("site:youtube.com"));
        Block other = Block.create(List.of(BlocksTest.VIDEO), List.of("www.youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        assertThrows("a site belongs to one block", IllegalArgumentException.class, () -> blocks.save(other));
        blocks.delete(b.id);
        assertTrue(blocks.blockedSites().isEmpty());
    }

    @Test public void clashCatchesSubdomainsAndParentsAcrossBlocks() {
        assertNull(Sites.clash("x.com", List.of("youtube.com")));
        assertNull("a look-alike isn't a subdomain", Sites.clash("notyoutube.com", List.of("youtube.com")));
        assertEquals("youtube.com is already in another block.", Sites.clash("youtube.com", List.of("youtube.com")));
        assertEquals("m.youtube.com is part of youtube.com, which is in another block.", Sites.clash("m.youtube.com", List.of("x.com", "youtube.com")));
        assertEquals("youtube.com includes music.youtube.com, which is in another block.", Sites.clash("youtube.com", List.of("music.youtube.com")));
    }

    @Test public void aLockedSiteCantBeSidesteppedWithASubdomainInAnotherBlock() {
        Blocks blocks = t.blocks;
        Block locked = Block.create(List.of(BlocksTest.SOCIAL), List.of("youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        blocks.save(locked); blocks.lockUntil(locked.id, BlocksTest.DAY.plusDays(7));
        Block looser = Block.create(List.of(BlocksTest.VIDEO), List.of("m.youtube.com"), List.of(t.walk.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> blocks.save(looser));
        assertEquals("m.youtube.com is part of youtube.com, which is in another block.", e.getMessage());
        Block parent = Block.create(List.of(BlocksTest.VIDEO), List.of("x.com"), List.of(t.walk.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        blocks.save(parent);
        assertThrows("adding a parent of a site in another block", IllegalArgumentException.class,
            () -> blocks.save(parent.edited(List.of(BlocksTest.VIDEO), List.of("x.com", "music.youtube.com"), List.of(t.walk.id), Block.Rule.ONE, 1, Block.Style.DAY, 15)));
        assertEquals("youtube.com", Sites.match("m.youtube.com", blocks.blockedSites()));
        blocks.save(locked.edited(List.of(BlocksTest.SOCIAL), List.of("youtube.com", "m.youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15)); // Within one block it's fine.
    }

    @Test public void timedUnlockCoversTheBlocksSites() {
        Blocks blocks = t.blocks;
        blocks.save(Block.create(List.of(BlocksTest.SOCIAL), List.of("x.com"), List.of(t.read.id), Block.Rule.ALL, 1, Block.Style.TIMED, 10));
        t.habits.check(t.read.id, true);
        assertEquals(1, blocks.status("site:x.com").unlocksLeft());
        long end = blocks.useUnlock("site:x.com"); assertTrue(end > 0);
        assertFalse(blocks.isLockedNow("site:x.com")); assertFalse(blocks.isLockedNow(BlocksTest.SOCIAL));
        assertEquals(end, blocks.unlockEndsAt("site:x.com"));
    }

    @Test public void removingASiteLoosensAddingOneDoesNot() {
        Block before = Block.create(List.of(BlocksTest.SOCIAL), List.of("youtube.com", "x.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        Block fewer = before.edited(List.of(BlocksTest.SOCIAL), List.of("youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        Block more = before.edited(List.of(BlocksTest.SOCIAL), List.of("youtube.com", "x.com", "reddit.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        assertEquals("Websites it locks can’t be taken out until the lock ends.", Block.loosens(before, fewer));
        assertNull(Block.loosens(before, more));
        assertNull("same sites, typed differently", Block.loosens(before, before.edited(List.of(BlocksTest.SOCIAL), List.of("https://x.com/home", "www.youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15)));
    }

    @Test public void aCommitmentLockHoldsItsSites() {
        Blocks blocks = t.blocks;
        Block b = Block.create(List.of(BlocksTest.SOCIAL), List.of("youtube.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        blocks.save(b);
        BlockLock lock = blocks.lockUntil(b.id, BlocksTest.DAY.plusDays(7));
        assertEquals("the snapshot keeps the sites", List.of("youtube.com"), lock.snapshot.sites);
        Block without = b.edited(List.of(BlocksTest.SOCIAL), List.of(), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> blocks.save(without));
        assertEquals("Websites it locks can’t be taken out until the lock ends.", e.getMessage());
        blocks.save(b.edited(List.of(BlocksTest.SOCIAL), List.of("youtube.com", "reddit.com"), List.of(t.read.id), Block.Rule.ONE, 1, Block.Style.DAY, 15));
        assertEquals(Set.of("youtube.com", "reddit.com"), blocks.blockedSites());
        assertEquals("a restarted process keeps the snapshot's sites", List.of("youtube.com"), t.open().lockOf(b.id).snapshot.sites);
    }
}
