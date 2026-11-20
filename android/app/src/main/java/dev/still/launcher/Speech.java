package dev.still.launcher;

/**
 * Whether a recording holds speech at all. Parakeet, given near-silence, invents short phrases ("Oh, that's—yeah.",
 * report b311c0c6), so nothing is transcribed unless at least {@link #MIN_CHUNKS} 100 ms chunks reach the voice level
 * that {@link Listen.Cutter} uses for phrases. Pure arithmetic on levels, for tests.
 *
 * <p>Use one instance as a running count (fed the recorder's levels, which are on the same scale), or
 * {@link #in(float[])} for a finished clip.
 */
final class Speech {
    static final int CHUNK = Dictation.RATE / 10;
    /** About -45 dBFS: speech at arm's length, well above a quiet room. */
    static final float VOICE = 0.035f;
    /** A third of a second of voice: a short word, but not a tap on the glass or a breath. */
    static final int MIN_CHUNKS = 3;

    private volatile int voiced; private volatile float loudest;

    /** One chunk's level (0–1, the recorder's scale). Called from the recording thread. */
    void level(float level) { if (level >= VOICE) voiced++; if (level > loudest) loudest = level; }
    boolean heard() { return voiced >= MIN_CHUNKS; }
    int voiced() { return voiced; }
    float loudest() { return loudest; }

    /** The level of samples [from, to): RMS on the recorder's scale (full level at about -15 dBFS). */
    static float level(float[] samples, int from, int to) {
        if (to <= from) return 0; double sum = 0;
        for (int i = from; i < to; i++) sum += samples[i] * (double) samples[i];
        return (float) Math.min(1, Math.sqrt(sum / (to - from)) * 32768 / 6000);
    }

    /** Whether a whole clip has enough voice to be worth transcribing. */
    static boolean in(float[] samples) {
        Speech s = new Speech();
        for (int at = 0; at < samples.length; at += CHUNK) s.level(level(samples, at, Math.min(samples.length, at + CHUNK)));
        return s.heard();
    }
}
