package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import java.util.Random;
import org.junit.Test;

/**
 * Report 3a3ff5dc: the report page (and home) hear speech through {@link Listen}, which scans the recording as it
 * arrives and lets the recorder forget what it's done with; the voice-sample draft, the composer and the dictation
 * pebble trim a whole recording at once ({@link Vad#trim}). Both must hand the model exactly the same clip. This
 * streams random whispery recordings through Listen's loop (random chunk timing, phrases taken late as if the model
 * were still loading, the recorder forgetting) and checks the clip, its pauses, speech and gain against the
 * whole-recording path, sample for sample. The scorer is stateful like Silero's (it hears a copy boosted by the gain
 * so far), so any difference in the order or extent of what it scores would show.
 */
public class DictationParityTest {
    private static final int S = Dictation.RATE, C = Dictation.RATE / 10;

    /** Like {@link Vad#scorer}: the window boosted by the gain of everything scored so far, then scored by level. */
    private static Vad.Scorer boostedLevel() {
        Conditioning.Meter meter = new Conditioning.Meter();
        return w -> {
            meter.add(w, 0, w.length); float gain = Conditioning.gain(meter.level()); float[] b = new float[w.length];
            for (int i = 0; i < w.length; i++) b[i] = Conditioning.limit(w[i] * gain);
            float level = Speech.level(b, 0, b.length); return Math.min(1f, level / 0.12f); // Speech from about a third of full voice; noise near 0.
        };
    }

    /** Quiet room noise with whispered phrases of random length and pauses from a breath to several seconds. */
    private static short[] recording(Random r, int seconds) {
        short[] out = new short[seconds * S]; int at = S / 2 + r.nextInt(2 * S);
        for (int i = 0; i < out.length; i++) out[i] = (short) (r.nextGaussian() * 25); // About -62 dBFS.
        while (at < out.length) {
            int len = (int) (S * (0.15 + r.nextDouble() * (r.nextInt(5) == 0 ? 16 : 3))); double amp = 300 + r.nextDouble() * 1500; // -40 to -27 dBFS peaks.
            for (int i = at; i < Math.min(out.length, at + len); i++) out[i] += (short) (amp * Math.sin(i * 0.07 + r.nextDouble() * 0.3) * (0.6 + 0.4 * Math.sin(i / 900.0)));
            at += len + (int) (S * (r.nextInt(4) == 0 ? 2 + r.nextDouble() * 5 : 0.1 + r.nextDouble() * 1.2));
        }
        return out;
    }

    private static Vad.Clip listened(short[] audio, Random r) {
        Dictation.Buffer recorder = new Dictation.Buffer(); Listen.Cutter cutter = new Listen.Cutter(); Vad.Scorer scorer = boostedLevel();
        boolean loaded = false; short[] chunk = new short[C];
        for (int at = 0; at < audio.length; ) {
            int n = Math.min(C, audio.length - at); System.arraycopy(audio, at, chunk, 0, n); recorder.add(chunk, n); at += n;
            if (r.nextInt(3) != 0) continue; // The listen thread steps every 150 ms, not in time with the recorder.
            cutter.scan(recorder::samples, recorder.length(), scorer);
            if (!loaded) loaded = r.nextInt(40) == 0; // Parakeet loads while you speak: phrases wait in `ready`.
            if (loaded) cutter.ready.poll();
            recorder.forget(cutter.forgettable());
        }
        int length = recorder.length(); cutter.scan(recorder::samples, length, scorer); cutter.tracker.finish(recorder::samples, length);
        return cutter.tracker.clip;
    }

    private static float[] floats(short[] audio) { float[] f = new float[audio.length]; for (int i = 0; i < f.length; i++) f[i] = audio[i] / 32768f; return f; }

    @Test public void listeningKeepsExactlyWhatTheWholeRecordingPathKeeps() {
        int withSpeech = 0;
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed); short[] audio = recording(r, 8 + r.nextInt(50));
            Vad.Clip whole = Vad.track(floats(audio), boostedLevel(), "level").clip, live = listened(audio, r);
            String at = "seed " + seed;
            assertEquals(at, whole.length(), live.length()); assertArrayEquals(at, whole.pcm(), live.pcm());
            assertEquals(at, whole.pauses.size(), live.pauses.size());
            for (int i = 0; i < whole.pauses.size(); i++) assertArrayEquals(at, whole.pauses.get(i), live.pauses.get(i));
            assertEquals(at, whole.speechSeconds, live.speechSeconds, 0); assertEquals(at, whole.gain(), live.gain(), 0);
            assertEquals(at, whole.chunks(Dictation.LONGEST_CHUNK).size(), live.chunks(Dictation.LONGEST_CHUNK).size());
            if (!whole.empty()) withSpeech++;
        }
        assertTrue("most recordings had speech: " + withSpeech, withSpeech > 45);
    }
}
