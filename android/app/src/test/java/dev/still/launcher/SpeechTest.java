package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.util.Random;
import org.junit.Test;

/** Near-silence, taps and breaths are never speech (Speech), and a late transcript never overwrites what you typed (Listen.late). Report b311c0c6. */
public class SpeechTest {
    private static final int S = Dictation.RATE;

    /** A recording whose every sample is the score Silero would give it, so {@link #SCRIPT} replays a score script. */
    static final Vad.Scorer SCRIPT = w -> w[0];
    /** Pairs of (seconds, score) as such a recording. */
    static float[] script(double... pairs) {
        int n = 0; for (int i = 0; i < pairs.length; i += 2) n += (int) Math.round(pairs[i] * S);
        float[] out = new float[n]; int at = 0;
        for (int i = 0; i < pairs.length; i += 2) { int len = (int) Math.round(pairs[i] * S); java.util.Arrays.fill(out, at, at + len, (float) pairs[i + 1]); at += len; }
        return out;
    }
    /** {@code seconds} of noise at {@code rms}, then {@code voiceSeconds} of a 200 Hz tone at {@code voice} (0 for none). */
    private static float[] clip(double seconds, float rms, double voiceSeconds, float voice) {
        Random random = new Random(7); float[] out = new float[(int) ((seconds + voiceSeconds) * S)];
        for (int i = 0; i < out.length; i++) out[i] = (float) (random.nextGaussian() * rms) + (i >= seconds * S ? (float) (voice * Math.sqrt(2) * Math.sin(i * 2 * Math.PI * 200 / S)) : 0);
        return out;
    }
    private static Speech run(float[] samples) {
        Speech s = new Speech();
        for (int at = 0; at + Speech.WINDOW <= samples.length; at += Speech.WINDOW) s.window(SCRIPT.score(java.util.Arrays.copyOfRange(samples, at, at + Speech.WINDOW)));
        s.finish(); return s;
    }

    // Score scripts shaped like Silero's output on the fixtures (see androidTest VadFixtureTest for the real model).

    @Test public void digitalSilenceAndRoomNoiseAreNotSpeech() {
        assertFalse(run(new float[3 * S]).heard()); assertFalse(Speech.in(SCRIPT, new float[0]));
        Random random = new Random(3); float[] noise = new float[5 * S]; // Noise: Silero scores it 0.0–0.2, never 0.3.
        for (int at = 0; at < noise.length; at += Speech.WINDOW) java.util.Arrays.fill(noise, at, Math.min(noise.length, at + Speech.WINDOW), (float) (random.nextDouble() * 0.25));
        assertFalse(run(noise).heard());
    }

    @Test public void aTapOrABreathIsNotSpeech() {
        assertFalse("a tap: two windows over the threshold", run(script(2, 0, 0.064, 0.95, 2, 0)).heard());
        assertFalse("a few clicks in a row are still less than 250 ms of speech", run(script(1, 0, 0.1, 0.9, 0.2, 0.05, 0.1, 0.9, 1, 0)).heard());
        assertFalse("a breath scores between silence and speech", run(script(1, 0, 1.5, 0.22, 1, 0)).heard());
        Speech s = new Speech(); int event = 0;
        for (int i = 0; i < 3; i++) event = s.window(0.9f);
        for (int i = 0; i < 30 && event != Speech.DROPPED; i++) event = s.window(0f);
        assertEquals(Speech.DROPPED, event); assertEquals(0, s.speech);
    }

    @Test public void aWhisperIsSpeechWithItsBounds() {
        Speech s = new Speech(); int[] events = new int[5];
        float[] w = script(1.024, 0, 1.024, 0.45, 1.024, 0); // A soft second of speech.
        for (int at = 0; at + Speech.WINDOW <= w.length; at += Speech.WINDOW) events[s.window(w[at])]++;
        assertEquals(1, events[Speech.ONSET]); assertEquals(1, events[Speech.CONFIRMED]); assertEquals(1, events[Speech.END]);
        assertEquals(S * 1024 / 1000, s.endedStart); assertEquals(2 * S * 1024 / 1000, s.endedEnd); assertEquals(1.024f, s.seconds(), 1e-3);
        assertTrue(s.heard()); assertFalse(s.speaking());
    }

    @Test public void shortDipsAndBorderlineScoresDontEndSpeech() {
        Speech s = run(script(1, 0.6, 0.4, 0.05, 1, 0.6, 0.5, 0.2, 1, 0.6, 1, 0)); // 400 ms dip, and 500 ms just under the threshold.
        assertEquals(s.seconds(), 1 + 0.4 + 1 + 0.5 + 1, 0.05);
    }

    @Test public void aSegmentStillOpenEndsWhenTheRecordingDoes() {
        Speech s = run(script(0.5, 0, 1, 0.8)); assertTrue(s.heard()); assertEquals(1f, s.seconds(), 0.05);
    }

    @Test public void theLevelFallbackStillGatesLikeTheOldGate() {
        assertFalse(Speech.in(Vad.LEVEL, new float[3 * S]));
        assertFalse("a quiet room (about -50 dBFS) for three seconds", Speech.in(Vad.LEVEL, clip(3, 0.003f, 0, 0)));
        assertFalse("0.2 s of sound is less than a word", Speech.in(Vad.LEVEL, clip(2, 0.002f, 0.2, 0.05f)));
        assertTrue("half a second of voice at -30 dBFS", Speech.in(Vad.LEVEL, clip(2, 0.002f, 0.5, 0.03f)));
    }

    @Test public void levelMatchesTheRecorderScale() {
        float[] full = new float[1600]; java.util.Arrays.fill(full, 6000 / 32768f);
        assertEquals(1f, Speech.level(full, 0, full.length), 1e-4); assertEquals(0f, Speech.level(full, 5, 5), 0);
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

    @Test public void theCloudsPunctuationStillMatchesThePreview() {
        Listen.Late late = Listen.late("play some jazz on", "play some jazz on now", "Play some jazz on Spotify, please.");
        assertNull(late.fill()); assertEquals("Spotify, please.", late.offer());
        assertEquals(Listen.Late.NOTHING, Listen.late("play some jazz", "play some jazz!", "Play some jazz.")); // Nothing new.
        assertEquals(Listen.Late.NOTHING, Listen.late("play some jams", "play some jams x", "Play some jazz on Spotify.")); // Changed: dropped.
        assertEquals("untouched, the cloud text fills it", "Play some jazz on Spotify, please.", Listen.late("play some jazz on", "play some jazz on", "Play some jazz on Spotify, please.").fill());
    }

    @Test public void nothingHeardDoesNothing() {
        assertEquals(Listen.Late.NOTHING, Listen.late("", "te", "")); assertEquals(Listen.Late.NOTHING, Listen.late("", "te", null));
        assertEquals(Listen.Late.NOTHING, Listen.late("Hi", "Hi", "Hi"));
    }
}
