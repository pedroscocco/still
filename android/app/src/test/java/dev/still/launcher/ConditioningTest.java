package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** One fixed gain for the on-device model (Conditioning). */
public class ConditioningTest {
    private static final int S = Dictation.RATE;

    private static float[] tone(double seconds, float peak) {
        float[] out = new float[(int) (seconds * S)]; for (int i = 0; i < out.length; i++) out[i] = (float) (peak * Math.sin(i * 2 * Math.PI * 220 / S)); return out;
    }

    @Test public void aWhisperIsBoostedUpToEightTimes() {
        float[] whisper = tone(2, 0.004f * 1.5f); // About -45 dBFS peak.
        assertEquals(0.006f, Conditioning.level(whisper), 2e-4); assertEquals(8f, Conditioning.gain(Conditioning.level(whisper)), 0);
        float[] quiet = tone(2, 0.2f); assertEquals(0.85f / 0.2f, Conditioning.gain(Conditioning.level(quiet)), 0.05f);
        assertEquals("loud speech is never turned down", 1f, Conditioning.gain(Conditioning.level(tone(1, 0.95f))), 0);
    }

    @Test public void silenceIsLeftAlone() {
        assertEquals(0f, Conditioning.level(new float[S]), 0); assertEquals(1f, Conditioning.gain(0), 0);
        assertEquals("under a 0.001 peak (-60 dBFS) is silence", 1f, Conditioning.gain(Conditioning.level(tone(1, 0.0008f))), 0);
    }

    @Test public void aTapDoesntSetTheLevel() {
        float[] speech = tone(5, 0.02f); for (int i = S; i < S + Conditioning.FRAME; i++) speech[i] = 0.9f; // One 20 ms click.
        assertEquals(0.02f, Conditioning.level(speech), 1e-3);
    }

    @Test public void dcIsRemovedAndPeaksAreRoundedOff() {
        float[] offset = tone(1, 0.1f); for (int i = 0; i < offset.length; i++) offset[i] += 0.05f;
        assertEquals("DC doesn't count as level", 0.1f, Conditioning.level(offset), 2e-3);
        float[] copy = offset.clone(); float[] out = Conditioning.apply(offset, 8);
        assertArrayEquals("the raw audio is never changed", copy, offset, 0);
        double mean = 0; float max = 0; for (float v : out) { mean += v; max = Math.max(max, Math.abs(v)); }
        assertEquals(0, mean / out.length, 1e-3); assertTrue(max < 1f && max > 0.7f);
    }

    @Test public void theLimiterIsSmooth() {
        assertEquals(0.5f, Conditioning.limit(0.5f), 0); assertEquals(-0.7f, Conditioning.limit(-0.7f), 0);
        assertTrue(Conditioning.limit(4f) <= 1f); assertTrue(Conditioning.limit(1.5f) > Conditioning.limit(1f));
        assertEquals(1e-3f, Conditioning.limit(Conditioning.KNEE + 1e-3f) - Conditioning.KNEE, 1e-5f); // Slope 1 at the knee.
    }

    @Test public void theMeterAddsUpAcrossCalls() {
        float[] whole = tone(3, 0.05f); Conditioning.Meter m = new Conditioning.Meter();
        m.add(whole, 0, 1000); m.add(whole, 1000, whole.length);
        assertEquals(Conditioning.level(whole), m.level(), 0); assertEquals(whole.length / Conditioning.FRAME, m.frames());
    }
}
