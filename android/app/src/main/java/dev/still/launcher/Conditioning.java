package dev.still.launcher;

/**
 * One fixed gain for what the on-device model hears, never automatic gain control (AGC pumps, and pumping is worse
 * for a recognizer than a quiet signal). The idea is VocaPhone's (ideas only; their code is AGPL), written fresh:
 *
 * <ul>
 *   <li>The level is the 98th percentile of 20 ms frame peaks over audible frames, so one tap on the glass doesn't set it.
 *   A frame's peak is half its peak-to-peak swing, which ignores any DC offset.</li>
 *   <li>Gain = min(8, 0.85 / level), and never below 1; nothing is boosted when the level is under 0.005 (silence).</li>
 *   <li>Applying it removes the DC offset, multiplies, and rounds peaks off with a tanh limiter above 0.7.</li>
 * </ul>
 *
 * Only copies are conditioned: the raw recording ({@link Vad.Clip}) stays untouched. Pure, for tests.
 */
final class Conditioning {
    static final int FRAME = Dictation.RATE / 50;
    static final float TARGET = 0.85f, MAX_GAIN = 8f, SILENT = 0.005f, KNEE = 0.7f;
    private static final float PERCENTILE = 0.98f;

    private Conditioning() {}

    /** The gain for a level from {@link #level} or {@link Meter#level}. */
    static float gain(float level) { return level < SILENT ? 1f : Math.max(1f, Math.min(MAX_GAIN, TARGET / level)); }

    /** The level of a whole clip (see the class comment). */
    static float level(float[] samples) { Meter m = new Meter(); m.add(samples, 0, samples.length); return m.level(); }

    /** A copy of {@code samples} with the DC offset removed, {@code gain} applied and peaks limited. */
    static float[] apply(float[] samples, float gain) {
        double sum = 0; for (float v : samples) sum += v; float dc = samples.length == 0 ? 0 : (float) (sum / samples.length);
        float[] out = new float[samples.length];
        for (int i = 0; i < out.length; i++) out[i] = limit((samples[i] - dc) * gain);
        return out;
    }

    /** Unchanged up to {@link #KNEE}, then a tanh curve that meets 1.0 smoothly (slope 1 at the knee). */
    static float limit(float v) {
        float a = Math.abs(v); if (a <= KNEE) return v;
        float r = 1 - KNEE; return Math.copySign(KNEE + r * (float) Math.tanh((a - KNEE) / r), v);
    }

    /** Frame peaks gathered as audio arrives, so a running level ("the speech so far") is cheap. */
    static final class Meter {
        private float[] peaks = new float[256]; private int count;
        private float hi = Float.NEGATIVE_INFINITY, lo = Float.POSITIVE_INFINITY; private int inFrame;

        void add(float[] samples, int from, int to) {
            for (int i = from; i < to; i++) {
                float v = samples[i]; if (v > hi) hi = v; if (v < lo) lo = v;
                if (++inFrame == FRAME) { push((hi - lo) / 2); hi = Float.NEGATIVE_INFINITY; lo = Float.POSITIVE_INFINITY; inFrame = 0; }
            }
        }
        private void push(float peak) {
            if (count == peaks.length) peaks = java.util.Arrays.copyOf(peaks, count * 2);
            peaks[count++] = peak;
        }
        /** The 98th percentile of audible frame peaks so far, or 0 when nothing is audible. */
        float level() {
            float[] audible = new float[count]; int n = 0;
            for (int i = 0; i < count; i++) if (peaks[i] >= SILENT) audible[n++] = peaks[i];
            if (n == 0) return 0;
            java.util.Arrays.sort(audible, 0, n);
            return audible[Math.min(n - 1, (int) Math.floor(PERCENTILE * (n - 1)))];
        }
        int frames() { return count; }
    }
}
