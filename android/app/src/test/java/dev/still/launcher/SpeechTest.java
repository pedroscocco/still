package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.util.Random;
import org.junit.Test;

/** Near-silence is never transcribed (Speech), and a late transcript never overwrites what you typed (Listen.late). Report b311c0c6. */
public class SpeechTest {
    private static final int S = Dictation.RATE;

    /** {@code seconds} of noise at {@code rms}, then {@code voiceSeconds} of a 200 Hz tone at {@code voice} (0 for none). */
    private static float[] clip(double seconds, float rms, double voiceSeconds, float voice) {
        Random random = new Random(7); float[] out = new float[(int) ((seconds + voiceSeconds) * S)];
        for (int i = 0; i < out.length; i++) out[i] = (float) (random.nextGaussian() * rms) + (i >= seconds * S ? (float) (voice * Math.sqrt(2) * Math.sin(i * 2 * Math.PI * 200 / S)) : 0);
        return out;
    }

    @Test public void silenceAndRoomNoiseAreNotSpeech() {
        assertFalse(Speech.in(new float[3 * S]));
        assertFalse("a quiet room (about -50 dBFS) for three seconds", Speech.in(clip(3, 0.003f, 0, 0)));
        assertFalse(Speech.in(new float[0]));
    }

    @Test public void aTapOrABreathIsNotSpeech() {
        assertFalse("0.2 s of sound is less than a word", Speech.in(clip(2, 0.002f, 0.2, 0.05f)));
    }

    @Test public void aWordIsSpeech() {
        assertTrue("half a second of voice at -30 dBFS", Speech.in(clip(2, 0.002f, 0.5, 0.03f)));
    }

    @Test public void runningCountFollowsTheRecordersLevels() {
        Speech s = new Speech();
        for (int i = 0; i < 30; i++) s.level(0.02f); // Three seconds of quiet, as in the report.
        assertFalse(s.heard()); assertEquals(0, s.voiced());
        for (int i = 0; i < Speech.MIN_CHUNKS; i++) s.level(0.2f);
        assertTrue(s.heard()); assertEquals(0.2f, s.loudest(), 0);
        assertEquals(Speech.VOICE, Listen.Cutter.VOICE, 0); // One threshold for phrases and for whether anything was said.
    }

    @Test public void levelMatchesTheRecorderScale() {
        float[] full = new float[1600]; java.util.Arrays.fill(full, 6000 / 32768f);
        assertEquals(1f, Speech.level(full, 0, full.length), 1e-4); assertEquals(0f, Speech.level(full, 5, 5), 0);
    }

    @Test public void aPhraseWithoutEnoughVoiceIsNotTranscribed() {
        Listen.Cutter cutter = new Listen.Cutter(); int at = 0;
        for (int i = 0; i < 2; i++) { at += Speech.CHUNK; cutter.chunk(0.3f, at); } // A tap on the glass.
        assertTrue(cutter.voiced); assertFalse(cutter.speech());
        at += Speech.CHUNK; cutter.chunk(0.3f, at); assertTrue(cutter.speech());
        cutter.cutAt(at); assertFalse("each phrase counts afresh", cutter.speech());
    }

    // ---- Typed text wins ----

    @Test public void theReportedCaseKeepsWhatWasTyped() {
        Listen.Late late = Listen.late("", "te", "Oh, that's—yeah."); // T before any words, then typing.
        assertNull(late.fill()); assertEquals("only offered, never put in", "Oh, that's—yeah.", late.offer());
    }

    @Test public void anUntouchedComposerIsFilled() {
        assertEquals("Open Spotify and play something", Listen.late("Open Spotify", "Open Spotify", "Open Spotify and play something").fill());
        assertEquals("Open maps", Listen.late("", "", "Open maps").fill());
    }

    @Test public void anEditedComposerIsNeverChanged() {
        Listen.Late late = Listen.late("Open Spotify", "Open Spotify now", "Open Spotify and play something");
        assertNull(late.fill()); assertEquals("and play something", late.offer());
        assertEquals(Listen.Late.NOTHING, Listen.late("Open Spotify", "Open Sp", "Open Spotty and play")); // The guess changed: dropped.
        assertEquals(Listen.Late.NOTHING, Listen.late("Open Spotify", "Open Spotify!", "Open Spotify")); // Nothing new.
    }

    @Test public void nothingHeardDoesNothing() {
        assertEquals(Listen.Late.NOTHING, Listen.late("", "te", "")); assertEquals(Listen.Late.NOTHING, Listen.late("", "te", null));
        assertEquals(Listen.Late.NOTHING, Listen.late("Hi", "Hi", "Hi"));
    }
}
