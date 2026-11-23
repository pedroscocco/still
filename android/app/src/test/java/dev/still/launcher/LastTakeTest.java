package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** The last dictation kept for a voice sample (LastTake) and the recorder's tape it comes from. */
public class LastTakeTest {
    private static final int S = Dictation.RATE;

    @Test public void onlyDictationsAreKept() {
        assertEquals(LastTake.REPORT, LastTake.surface("report_listen")); assertEquals(LastTake.HOME, LastTake.surface("home_listen"));
        assertEquals(LastTake.COMPOSER, LastTake.surface("dictation")); assertEquals(LastTake.PEBBLE, LastTake.surface("dictate_anywhere"));
        assertNull("the sample page's own draft isn't a dictation", LastTake.surface("voice_sample")); assertNull(LastTake.surface("tier_transcribe"));
    }

    @Test public void theRawRecordingIsPreferredThenTheKeptSpeech() {
        Vad.Clip clip = new Vad.Clip(); clip.begin(0); clip.append(new float[3 * S], 3 * S);
        String[] kind = {null};
        float[] raw = new float[20 * S]; raw[5] = 0.5f;
        assertArrayEquals(raw, LastTake.pick(raw, clip, kind), 0); assertEquals("raw", kind[0]);
        // A ten-minute report has no tape (the recorder stops keeping one past two minutes): its kept speech, if that fits.
        assertEquals(3 * S, LastTake.pick(null, clip, kind).length); assertEquals("speech", kind[0]);
        Vad.Clip long_ = new Vad.Clip(); long_.begin(0); long_.append(new float[121 * S], 121 * S);
        assertNull("too long for a sample", LastTake.pick(null, long_, kind));
        assertNull("a slip of the thumb", LastTake.pick(new float[S / 4], null, kind));
    }

    @Test public void itLastsTenMinutes() {
        long now = 1_800_000_000_000L;
        assertFalse(LastTake.expired(now - 9 * 60_000, now)); assertTrue(LastTake.expired(now - 11 * 60_000, now));
        assertTrue("a clock that jumped back doesn't keep it forever", LastTake.expired(now + 10 * 60_000, now));
    }

    @Test public void theTapeHoldsTheWholeRecordingUpToTwoMinutes() throws Exception {
        float[] spoken = new float[S]; for (int i = 0; i < spoken.length; i++) spoken[i] = (i % 200) / 400f;
        Dictation.Recorder r = new Dictation.Recorder(spoken, Dictation.MAX_SECONDS, v -> {});
        while (r.length() < 2 * S) Thread.sleep(20);
        r.forget(r.length() - S / 2); // As Listen does: the recorder lets go of what's transcribed...
        float[] tape = r.stop(); tape = r.tape(); // ...but the tape keeps it all from the first sample.
        assertTrue(tape.length >= 2 * S); assertEquals(r.length(), tape.length);
        for (int i = 0; i < spoken.length; i++) assertEquals(Math.round(spoken[i] * 32768) / 32768f, tape[i], 1f / 32768);
        assertEquals(0, r.lostSeconds(), 0); // Debug audio loses nothing.
    }
}
