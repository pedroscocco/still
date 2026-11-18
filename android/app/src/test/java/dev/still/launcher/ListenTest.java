package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** Where listening on home cuts your speech into phrases (see Listen.Cutter). */
public class ListenTest {
    private static final int C = Listen.Cutter.CHUNK, S = Dictation.RATE;

    /** Feeds {@code count} chunks at {@code level}; returns the sample count after them. */
    private static int feed(Listen.Cutter cutter, int at, int count, float level) { for (int i = 0; i < count; i++) { at += C; cutter.chunk(level, at); } return at; }

    @Test public void quietBeforeSpeechKeepsOnlyALittle() {
        Listen.Cutter cutter = new Listen.Cutter(); int at = feed(cutter, 0, 30, 0.005f); // 3 s of room noise
        assertFalse(cutter.voiced); assertEquals(-1, cutter.cut(at));
        int kept = at - cutter.start; assertTrue("kept " + kept, kept >= Listen.Cutter.PREROLL && kept <= Listen.Cutter.QUIET_KEPT + C); // Between 0.3 and ~1 s.
    }

    @Test public void aPauseEndsThePhraseJustAfterTheVoice() {
        Listen.Cutter cutter = new Listen.Cutter(); int at = feed(cutter, 0, 5, 0.005f);
        at = feed(cutter, at, 15, 0.2f); int voiceEnd = at; // 1.5 s of speech
        at = feed(cutter, at, 4, 0.005f); assertEquals("a short breath isn't a pause", -1, cutter.cut(at));
        at = feed(cutter, at, 4, 0.005f); assertEquals(voiceEnd + Listen.Cutter.TAIL, cutter.cut(at));
        cutter.cutAt(voiceEnd + Listen.Cutter.TAIL); assertFalse(cutter.voiced); assertEquals(-1, cutter.cut(at));
    }

    @Test public void aLongBreathlessPhraseIsCutAnyway() {
        Listen.Cutter cutter = new Listen.Cutter(); int at = feed(cutter, 0, 139, 0.3f);
        assertEquals(-1, cutter.cut(at)); at = feed(cutter, at, 1, 0.3f); assertEquals(14 * S, cutter.cut(at));
    }

    @Test public void joinsPhrases() {
        assertEquals("Hello there. Open maps", Listen.join("Hello there.", "Open maps"));
        assertEquals("Open maps", Listen.join("", "Open maps")); assertEquals("Hi.", Listen.join("Hi.", ""));
        assertTrue(Listen.Cutter.VOICE > 0.01f);
    }
}
