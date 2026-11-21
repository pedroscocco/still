package dev.still.launcher;

/**
 * One fixed gain for what the on-device model hears, never automatic gain control (AGC pumps, and pumping is worse
 * for a recognizer than a quiet signal). The idea is VocaPhone's (ideas only; their code is AGPL), written fresh:
 *
 * <ul>
 *   <li>The level is the 98th percentile of 20 ms frame peaks over audible frames, so one tap on the glass doesn't set it.
 *   A frame's peak is half its peak-to-peak swing, which ignores any DC offset.</li>
 *   <li>Gain = min(8, 0.85 / level), and never below 1; nothing is boosted when the level is under {@link #SILENT}.</li>
 *   <li>Applying it removes the DC offset, multiplies, and rounds peaks off with a tanh limiter above 0.7.</li>
 * </ul>
 *
 * Only copies are conditioned: the raw recording ({@link Vad.Clip}) stays untouched. Pure, for tests.
 */
final class Conditioning {
    static final int FRAME = Dictation.RATE / 50;
    static final float TARGET = 0.85f, MAX_GAIN = 8f, KNEE = 0.7f;
    /**
     * Below this level (-60 dBFS peak) it's silence and nothing is boosted. VocaPhone uses 0.005 (-46 dBFS), but that
     * leaves a whisper at -50 dBFS unboosted, and Silero can't hear one that quiet. Whether it's speech is Silero's call,
     * not the level's: noise boosted 8× still scores as noise.
     */
    static final float SILENT = 0.001f;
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

    /**
     * Frame peaks gathered as audio arrives, in a histogram of 400 log-spaced bins from {@link #SILENT} to 1 (each
     * about 1.7% wide), so the level of "everything so far" is cheap to ask for at every 32 ms window, even ten
     * minutes in. Memory is fixed.
     */
    static final class Meter {
        private static final int BINS = 400; private static final double DECADES = 3; // SILENT (1e-3) to 1.
        private final int[] bins = new int[BINS]; private int count, audible;
        private float hi = Float.NEGATIVE_INFINITY, lo = Float.POSITIVE_INFINITY; private int inFrame;

        void add(float[] samples, int from, int to) {
            for (int i = from; i < to; i++) {
                float v = samples[i]; if (v > hi) hi = v; if (v < lo) lo = v;
                if (++inFrame == FRAME) { push((hi - lo) / 2); hi = Float.NEGATIVE_INFINITY; lo = Float.POSITIVE_INFINITY; inFrame = 0; }
            }
        }
        private void push(float peak) {
            count++; if (peak < SILENT) return;
            int bin = (int) (Math.log10(peak / SILENT) / DECADES * BINS); bins[Math.min(BINS - 1, bin)]++; audible++;
        }
        /** The 98th percentile of audible frame peaks so far (the middle of its bin), or 0 when nothing is audible. */
        float level() {
            if (audible == 0) return 0;
            int rank = (int) Math.floor(PERCENTILE * (audible - 1)), seen = 0;
            for (int b = 0; b < BINS; b++) { seen += bins[b]; if (seen > rank) return (float) (SILENT * Math.pow(10, (b + 0.5) * DECADES / BINS)); }
            return 1;
        }
        int frames() { return count; }
    }
}
