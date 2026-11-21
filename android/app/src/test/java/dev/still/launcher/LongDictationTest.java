package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** Long report dictation: the recording forgets what's kept, only speech is kept, and the clean-up waits longer for long text. */
public class LongDictationTest {
    private static final int S = Dictation.RATE, C = Dictation.RATE / 10;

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

    @Test public void tenMinutesOfTalkHoldOnlyTheSpeech() {
        // Ten minutes: 8 s of speech, then 7 s of quiet, over and over, through a real buffer that forgets as Listen does.
        Dictation.Buffer buffer = new Dictation.Buffer(); Listen.Cutter cutter = new Listen.Cutter(); int maxHeld = 0;
        short[] chunk = new short[C];
        for (int at = 0; at < 600 * S; at += C) {
            short v = (short) ((at % (15 * S)) < 8 * S ? 0.6 * 32767 : 0); java.util.Arrays.fill(chunk, v); buffer.add(chunk, C);
            cutter.scan(buffer::samples, buffer.length(), SpeechTest.SCRIPT);
            while (cutter.ready.poll() != null) {} // As if each phrase were transcribed at once.
            buffer.forget(cutter.forgettable()); maxHeld = Math.max(maxHeld, buffer.length() - buffer.first());
        }
        assertTrue("the recorder held " + maxHeld / S + " s at most", maxHeld <= 15 * S);
        Vad.Clip clip = cutter.tracker.clip;
        assertEquals("all the speech is kept", 40 * 8f, cutter.tracker.speech.seconds(), 1);
        assertTrue("and not the long quiet: kept " + clip.seconds() + " s", clip.seconds() < 40 * (8 + 1));
    }

    @Test public void cleanupWaitsLongerForLongText() {
        assertEquals(3000, Cleanup.budget(0)); assertEquals(3000, Cleanup.budget(200));
        assertTrue(Cleanup.budget(1800) >= 8000); // A two-minute account.
        assertEquals(Cleanup.LONGEST_BUDGET_MS, Cleanup.budget(9000));
    }
}
