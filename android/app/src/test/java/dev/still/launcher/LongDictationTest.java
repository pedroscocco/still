package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** Long report dictation: the recording forgets what's transcribed, and the clean-up waits longer for long text. */
public class LongDictationTest {
    private static final int S = Dictation.RATE, C = Listen.Cutter.CHUNK;

    private static void fill(Dictation.Buffer buffer, int samples) {
        short[] chunk = new short[C];
        for (int done = 0; done < samples; done += C) { int start = buffer.length(); for (int i = 0; i < C; i++) chunk[i] = (short) ((start + i) % 30000); buffer.add(chunk, C); }
    }

    @Test public void tenMinutesHoldOnlyWhatIsKept() {
        Dictation.Buffer buffer = new Dictation.Buffer();
        for (int minute = 0; minute < 10; minute++) {
            fill(buffer, 60 * S); buffer.forget(buffer.length() - 5 * S); // As Listen does: only the phrase in progress stays.
        }
        assertEquals(600 * S, buffer.length()); assertEquals(595 * S, buffer.first());
        float[] tail = buffer.samples(0, buffer.length()); assertEquals(5 * S, tail.length); // Forgotten samples are left out.
        assertEquals((595 * S) % 30000 / 32768f, tail[0], 0); // Positions still count from the start.
    }

    @Test public void samplesKeepTheirPositionsAfterForgetting() {
        Dictation.Buffer buffer = new Dictation.Buffer(); fill(buffer, 3 * S);
        float[] before = buffer.samples(2 * S, 2 * S + 10);
        buffer.forget(S); buffer.forget(S / 2); // Forgetting is never undone.
        assertEquals(S, buffer.first()); assertArrayEquals(before, buffer.samples(2 * S, 2 * S + 10), 0);
        fill(buffer, 40 * S); buffer.forget(buffer.length()); assertEquals(0, buffer.samples(0, buffer.length()).length);
        fill(buffer, S); assertEquals(S, buffer.samples(0, buffer.length()).length);
    }

    @Test public void listenForgetsPhrasesOnceHeard() {
        Listen.Cutter cutter = new Listen.Cutter(); int at = 0;
        for (int i = 0; i < 20; i++) { at += C; cutter.chunk(0.3f, at); }
        for (int i = 0; i < 8; i++) { at += C; cutter.chunk(0.005f, at); }
        cutter.cutAt(cutter.cut(at));
        assertEquals(cutter.start, Listen.forgettable(cutter, true, at));
        assertTrue("keeps quiet audio for the last try while nothing is heard", Listen.forgettable(cutter, false, at) <= 0);
        assertEquals(at + 300 * S - Listen.UNHEARD_KEPT, Listen.forgettable(farAlong(cutter, at), false, at + 300 * S));
    }
    private static Listen.Cutter farAlong(Listen.Cutter cutter, int at) {
        for (int i = 0; i < 3000; i++) { at += C; cutter.chunk(0.005f, at); } cutter.voiced = false; return cutter;
    }

    @Test public void cleanupWaitsLongerForLongText() {
        assertEquals(3000, Cleanup.budget(0)); assertEquals(3000, Cleanup.budget(200));
        assertTrue(Cleanup.budget(1800) >= 8000); // A two-minute account.
        assertEquals(Cleanup.LONGEST_BUDGET_MS, Cleanup.budget(9000));
    }
}
