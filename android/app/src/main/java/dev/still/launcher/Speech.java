package dev.still.launcher;

/**
 * Where a recording holds speech. Silero VAD ({@link Vad}) scores each 32 ms window from 0 to 1; one instance turns
 * those scores, in order, into speech segments. A window at {@link #THRESHOLD} or more is speech; a segment ends after
 * {@link #MIN_SILENCE} below {@link #NEGATIVE}, and counts only with {@link #MIN_VOICED} windows of speech in it, so a
 * tap on the glass or a breath is never speech. That matters: Parakeet, given near-silence, invents short phrases
 * ("Oh, that's—yeah.", report b311c0c6), so nothing outside a counted segment is ever transcribed.
 *
 * <p>Whispers are why it's a model and not a level: a whisper at the phone's microphone is around -50 dBFS, below the
 * old level gate (0.035, about -44 dBFS RMS), which threw most of Pedro's quiet speech away. Silero tells speech from
 * quiet at any level. {@link #level} is still the recorder's scale (the button and the wave), kept for diagnostics and
 * for the fallback if the model can't load. Pure arithmetic, for tests.
 */
final class Speech {
    /** Silero's window at 16 kHz: 512 samples, 32 ms. */
    static final int WINDOW = 512;
    /** Speech at 0.3 (as T3 Code uses it: sensitive enough for whispers; noise stays near 0). Silence below 0.15. */
    static final float THRESHOLD = 0.3f, NEGATIVE = 0.15f;
    /** 250 ms of speech windows (8 × 32 ms): a short word, not a tap or a breath. */
    static final int MIN_VOICED = 8;
    /** 600 ms of silence ends a segment (and a phrase on home). */
    static final int MIN_SILENCE = Dictation.RATE * 6 / 10;
    /** Kept before and after each segment, so soft starts and endings of words aren't clipped. */
    static final int PAD = Dictation.RATE * 45 / 100;

    /** The recorder's level scale, used by the level fallback and diagnostics (see {@link #level}). About -44 dBFS RMS. */
    static final float VOICE = 0.035f;

    /** What one window changed: nothing, a possible start, a counted segment, a counted segment ended, or a too-short one dropped. */
    static final int NONE = 0, ONSET = 1, CONFIRMED = 2, END = 3, DROPPED = 4;

    /** Samples scored so far. */
    int position;
    /** The current candidate segment's start, or -1 in silence. */
    int start = -1;
    /** Where the silence that may end the current segment began, or -1. */
    int silentSince = -1;
    /** Whether the current segment has enough speech to count. */
    boolean confirmed;
    /** The last segment that ended and counted: [endedStart, endedEnd). */
    int endedStart = -1, endedEnd = -1;
    /** Samples inside counted segments. */
    long speech;
    private int voiced; private volatile boolean heard;

    /** Scores the next window ({@link #WINDOW} samples); returns what it changed. */
    int window(float score) {
        int from = position; position += WINDOW;
        if (start < 0) {
            if (score < THRESHOLD) return NONE;
            start = from; voiced = 1; silentSince = -1; confirmed = false; return ONSET;
        }
        if (score >= THRESHOLD) {
            silentSince = -1;
            if (++voiced >= MIN_VOICED && !confirmed) { confirmed = true; heard = true; return CONFIRMED; }
            return NONE;
        }
        if (score < NEGATIVE && silentSince < 0) silentSince = from;
        return silentSince >= 0 && position - silentSince >= MIN_SILENCE ? close(silentSince) : NONE;
    }
    /** The recording ended: a segment still open ends here. */
    int finish() { return start < 0 ? NONE : close(silentSince >= 0 ? silentSince : position); }
    private int close(int end) {
        int event = DROPPED;
        if (confirmed) { endedStart = start; endedEnd = end; speech += end - start; event = END; }
        start = -1; silentSince = -1; confirmed = false; voiced = 0; return event;
    }

    /** In a counted segment right now. */
    boolean speaking() { return start >= 0 && confirmed; }
    /** Whether any speech has been heard so far (safe from any thread). */
    boolean heard() { return heard; }
    float seconds() { return speech / (float) Dictation.RATE; }

    /** Whether a whole clip holds speech, scored by {@code scorer}. */
    static boolean in(Vad.Scorer scorer, float[] samples) {
        Speech s = new Speech();
        for (int at = 0; at + WINDOW <= samples.length; at += WINDOW) s.window(scorer.score(java.util.Arrays.copyOfRange(samples, at, at + WINDOW)));
        s.finish(); return s.heard();
    }

    /** The level of samples [from, to): RMS on the recorder's scale (full level at about -15 dBFS). */
    static float level(float[] samples, int from, int to) {
        if (to <= from) return 0; double sum = 0;
        for (int i = from; i < to; i++) sum += samples[i] * (double) samples[i];
        return (float) Math.min(1, Math.sqrt(sum / (to - from)) * 32768 / 6000);
    }
}
