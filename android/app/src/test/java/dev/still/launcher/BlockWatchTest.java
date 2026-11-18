package dev.still.launcher;

import static org.junit.Assert.*;

import android.media.AudioManager;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;

/** The watch's decision about the app in front: calls and the day change. Uses {@link BlocksTest}'s fixtures. */
public class BlockWatchTest {
    final BlocksTest t = new BlocksTest();
    @Before public void setUp() { t.setUp(); }
    BlockWatch.Act front(String pkg, boolean inCall) { return BlockWatch.decide(pkg, t.blocks.blockedPackages(), p -> false, t.blocks::isLockedNow, inCall); }

    @Test public void lockedAppInFrontIsCoveredExceptDuringACall() {
        t.blocks.save(t.block(Block.Rule.ONE, 0, Block.Style.DAY, t.read));
        assertEquals(BlockWatch.Act.COVER, front(BlocksTest.SOCIAL, false));
        assertEquals("ringing or in a call: the call screen stays usable", BlockWatch.Act.NONE, front(BlocksTest.SOCIAL, true));
        assertEquals(BlockWatch.Act.NONE, front(BlocksTest.MAPS, false));
        assertEquals(BlockWatch.Act.NONE, front(null, false));
        assertEquals("never blocked wins", BlockWatch.Act.NONE, BlockWatch.decide(BlocksTest.SOCIAL, Set.of(BlocksTest.SOCIAL), p -> true, p -> true, false));
    }

    @Test public void dayOpenAppIsCoveredAgainAtTheDayChange() {
        t.blocks.save(t.block(Block.Rule.ONE, 0, Block.Style.DAY, t.read));
        t.habits.check(t.read.id, true);
        assertEquals("open for the day: only an unlock would be watched", BlockWatch.Act.WATCH_UNLOCK, front(BlocksTest.SOCIAL, false));
        t.today[0] = BlocksTest.DAY.plusDays(1); t.habits.checkDay(); // What the watch hears as habitsChanged with a new today().
        assertEquals(BlockWatch.Act.COVER, front(BlocksTest.SOCIAL, false));
        assertEquals("not while a call is on; the call's end checks again", BlockWatch.Act.NONE, front(BlocksTest.SOCIAL, true));
    }

    @Test public void callModes() {
        assertTrue(BlockWatch.callMode(AudioManager.MODE_RINGTONE));
        assertTrue(BlockWatch.callMode(AudioManager.MODE_IN_CALL));
        assertTrue(BlockWatch.callMode(AudioManager.MODE_IN_COMMUNICATION));
        assertTrue(BlockWatch.callMode(AudioManager.MODE_CALL_SCREENING));
        assertFalse(BlockWatch.callMode(AudioManager.MODE_NORMAL));
    }

    @Test public void addressBarReadsAreAboutASecondApart() {
        assertEquals("first read: once events settle", 300, BlockWatch.siteDelay(10_000, 0));
        assertEquals("just read: wait out the second", 1_000, BlockWatch.siteDelay(10_000, 10_000));
        assertEquals(600, BlockWatch.siteDelay(10_400, 10_000));
        assertEquals("long since: just settle", 300, BlockWatch.siteDelay(20_000, 10_000));
    }
}
