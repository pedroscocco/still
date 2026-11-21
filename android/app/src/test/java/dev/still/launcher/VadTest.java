package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import java.util.List;
import org.junit.Test;

/** What is kept of a recording (Vad.Clip, Vad.Tracker): only speech, quiet between phrases kept whole, chunks of 30 s or less. */
public class VadTest {
    private static final int S = Dictation.RATE, W = Speech.WINDOW;

    private static Vad.Tracker track(float[] samples) { return Vad.track(samples, SpeechTest.SCRIPT, "script"); }

    @Test public void digitalSilenceKeepsNothing() {
        assertTrue(track(new float[10 * S]).clip.empty()); assertTrue(track(SpeechTest.script(1, 0, 0.064, 0.95, 2, 0)).clip.empty());
    }

    @Test public void speechIsKeptWithPaddingAndTheRawAudioUntouched() {
        float[] audio = SpeechTest.script(3.072, 0, 1.024, 0.5, 3, 0);
        Vad.Clip clip = track(audio).clip;
        assertEquals(1024 * S / 1000 + 2 * Speech.PAD, clip.length());
        short[] pcm = clip.pcm(); assertEquals(0, pcm[0]); assertEquals(Math.round(0.5f * 32768), pcm[Speech.PAD + 10]);
        assertEquals(1.024f, clip.speechSeconds, 1e-3);
    }

    @Test public void quietBetweenPhrasesIsKeptWholeUpToTwoSeconds() {
        Vad.Clip clip = track(SpeechTest.script(1.024, 0, 1.024, 0.5, 1.6, 0.02, 1.024, 0.5, 2, 0)).clip;
        assertEquals("one stretch from the first padding to the last", (1024 + 1600 + 1024) * S / 1000 + 2 * Speech.PAD, clip.length(), W);
        assertEquals(1, clip.pauses.size());
    }

    @Test public void aLongSilenceIsShortened() {
        Vad.Clip clip = track(SpeechTest.script(1, 0, 1.024, 0.5, 20, 0, 1.024, 0.5, 1, 0)).clip;
        assertEquals(2 * (1024 * S / 1000 + 2 * Speech.PAD), clip.length(), W);
        assertEquals(1024 * S / 1000 + 2 * Speech.PAD, clip.pauses.get(0)[0], W);
    }

    @Test public void chunksAreThirtySecondsOrLessAndCutAtTheLongestPause() {
        Vad.Clip clip = new Vad.Clip(); clip.append(new float[70 * S], 70 * S);
        clip.pauses.add(new int[]{12 * S, S}); clip.pauses.add(new int[]{25 * S, 3 * S}); clip.pauses.add(new int[]{28 * S, S});
        List<int[]> chunks = clip.chunks(30 * S);
        assertEquals(25 * S, chunks.get(0)[1]); // The longest pause in the last two thirds.
        assertEquals(55 * S, chunks.get(1)[1]); // No pause: cut at 30 s.
        assertEquals(70 * S, chunks.get(2)[1]); assertEquals(3, chunks.size());
        for (int[] c : chunks) assertTrue(c[1] - c[0] <= 30 * S);
        Vad.Clip shortClip = new Vad.Clip(); shortClip.append(new float[5 * S], 5 * S); assertEquals(1, shortClip.chunks(30 * S).size());
    }

    @Test public void theGainComesFromTheSpeechSoFar() {
        Vad.Clip clip = new Vad.Clip(); float[] quiet = new float[S]; for (int i = 0; i < S; i++) quiet[i] = (float) (0.02 * Math.sin(i * 0.1));
        clip.append(quiet, S); assertEquals(0.85f / 0.02f > 8 ? 8f : 0.85f / 0.02f, clip.gain(), 0.05f);
    }
}
