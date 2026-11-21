package dev.still.launcher;

import android.content.Context;
import com.k2fsa.sherpa.onnx.SileroVadModelConfig;
import com.k2fsa.sherpa.onnx.VadModelConfig;
import java.util.ArrayList;
import java.util.List;

/**
 * Voice detection with Silero VAD (MIT) through sherpa-onnx, which Still already ships for Parakeet. The model
 * ({@code silero_vad.onnx}, 643,854 bytes) is fetched at build time at a pinned SHA-256 and bundled as an asset (see
 * android/app/build.gradle), so it needs no download. It scores each 32 ms window; {@link Speech} turns the scores into
 * segments, and {@link Tracker} keeps only the speech (plus a little around it) as a {@link Clip}.
 *
 * <p>One instance is one recording's detector (Silero carries state from window to window), used from one thread,
 * never the main one. If the model can't load it falls back to the old level gate, so a broken model can never
 * make Still transcribe silence.
 */
final class Vad implements AutoCloseable {
    /** Scores one {@link Speech#WINDOW} of 16 kHz audio: 0 (no speech) to 1 (speech). */
    interface Scorer { float score(float[] window); }
    /** Audio by recording position (a {@link Dictation.Recorder} or a whole clip). */
    interface Source { float[] samples(int from, int to); }

    /** The level fallback: a window is speech when it reaches the old voice level ({@link Speech#VOICE}, about -44 dBFS RMS). */
    static final Scorer LEVEL = w -> Speech.level(w, 0, w.length) >= Speech.VOICE ? 1f : 0f;

    private final com.k2fsa.sherpa.onnx.Vad silero;
    private Vad(com.k2fsa.sherpa.onnx.Vad silero) { this.silero = silero; }

    /** Loads the bundled model (a few milliseconds); on failure, the level fallback (logged as {@code vad_load}). */
    static Vad open(Context c) {
        try {
            SileroVadModelConfig model = new SileroVadModelConfig();
            model.setModel("silero_vad.onnx"); model.setThreshold(Speech.THRESHOLD); model.setWindowSize(Speech.WINDOW);
            model.setMinSilenceDuration(Speech.MIN_SILENCE / (float) Dictation.RATE); model.setMinSpeechDuration(0.25f);
            VadModelConfig config = new VadModelConfig(); config.setSileroVadModelConfig(model);
            config.setSampleRate(Dictation.RATE); config.setNumThreads(1); config.setDebug(false);
            return new Vad(new com.k2fsa.sherpa.onnx.Vad(c.getAssets(), config));
        } catch (Throwable e) { Diagnostics.error("vad_load", e); return new Vad(null); }
    }

    /**
     * The scorer: Silero, or the level fallback. Silero hears a boosted copy: on its own it scores a whisper at -50 dBFS
     * as silence (it heard 0 s of a 3.5 s whispered sentence; boosted, 3.9 s). The boost is the {@link Conditioning}
     * gain of everything heard so far, updated each second; noise boosted 8× still scores as noise. The level
     * fallback is never boosted: it is the old gate, exactly.
     */
    Scorer scorer() {
        com.k2fsa.sherpa.onnx.Vad s = silero; if (s == null) return LEVEL;
        Conditioning.Meter meter = new Conditioning.Meter(); float[] gain = {1}; int[] windows = {0};
        return w -> {
            meter.add(w, 0, w.length);
            if (windows[0]++ % 32 == 0) gain[0] = Conditioning.gain(meter.level());
            float[] boosted = new float[w.length]; for (int i = 0; i < w.length; i++) boosted[i] = Conditioning.limit(w[i] * gain[0]);
            return s.compute(boosted);
        };
    }
    /** For diagnostics: "silero" or "level". */
    String kind() { return silero == null ? "level" : "silero"; }
    @Override public void close() { if (silero != null) silero.release(); }

    /** The speech in a whole recording (the composer and dictate anywhere): empty when there is none. */
    static Clip trim(Context c, float[] samples) {
        try (Vad vad = open(c)) { return track(samples, vad.scorer(), vad.kind()).clip; }
    }
    /** {@link #trim} with any scorer, for tests. */
    static Tracker track(float[] samples, Scorer scorer, String kind) {
        Source source = (from, to) -> java.util.Arrays.copyOfRange(samples, from, Math.min(to, samples.length));
        Tracker t = new Tracker(); t.scan(source, samples.length, scorer, null); t.finish(source, samples.length); t.clip.vad = kind; return t;
    }

    /**
     * The speech of one recording, raw and untouched, with the quiet between phrases shortened: each counted segment
     * with {@link Speech#PAD} on both sides, and the quiet between two of them kept whole up to {@link #MAX_GAP}, or cut
     * down to the padding when longer. Quiet audio between phrases is never lost once speech has started, unless it's a
     * long silence; and since only speech is kept, a ten-minute report holds its speech, not ten minutes.
     *
     * <p>{@link #pcm()} is the accessor for anything that needs the recorded speech itself (cloud transcription
     * uploads it); {@link Dictation#transcribe(Context, Clip, String)} conditions a copy for the on-device model.
     */
    static final class Clip {
        /** Quiet up to two seconds between phrases is kept as it was (a whisper Silero scored low may be in it). */
        static final int MAX_GAP = Dictation.RATE * 2;
        private short[] audio = new short[Dictation.RATE * 4]; private int length;
        /** The recording position the clip has reached, or -1 before any speech. */
        int keptUpTo = -1;
        /** Where the chunks may be cut: {clip position, quiet length in the recording}. */
        final List<int[]> pauses = new ArrayList<>();
        final Conditioning.Meter meter = new Conditioning.Meter();
        /** Seconds of speech (counted segments) and the scorer used, for diagnostics. */
        float speechSeconds; String vad = "silero";

        /** A counted segment starting at recording position {@code start}: continue across a short gap, or jump a long one. */
        void begin(int start) {
            int from = Math.max(0, start - Speech.PAD);
            if (keptUpTo < 0) { keptUpTo = from; return; }
            if (from <= keptUpTo) return;
            int gap = from - keptUpTo;
            if (gap <= MAX_GAP) pauses.add(new int[]{length + gap / 2, gap + 2 * Speech.PAD});
            else { pauses.add(new int[]{length, gap + 2 * Speech.PAD}); keptUpTo = from; }
        }
        /** Recording samples [keptUpTo, to) arrive (fewer if the recorder already let some go). */
        void append(float[] samples, int to) {
            if (length + samples.length > audio.length) audio = java.util.Arrays.copyOf(audio, Math.max(audio.length * 2, length + samples.length));
            for (int i = 0; i < samples.length; i++) audio[length + i] = (short) Math.max(-32768, Math.min(32767, Math.round(samples[i] * 32768)));
            length += samples.length; meter.add(samples, 0, samples.length); keptUpTo = to;
        }

        boolean empty() { return length == 0; }
        int length() { return length; }
        float seconds() { return length / (float) Dictation.RATE; }
        /** The kept speech, raw: 16 kHz mono 16-bit PCM, never conditioned. A copy. */
        short[] pcm() { return java.util.Arrays.copyOf(audio, length); }
        /** Kept samples [from, to) as floats. */
        float[] samples(int from, int to) { float[] out = new float[to - from]; for (int i = 0; i < out.length; i++) out[i] = audio[from + i] / 32768f; return out; }
        /** The gain for the speech so far ({@link Conditioning}). */
        float gain() { return Conditioning.gain(meter.level()); }

        /**
         * Ranges [from, to) of at most {@code longest} samples covering the clip, cut at pauses: in each stretch, the
         * longest quiet in its last two thirds, or straight at {@code longest} when there's no pause there.
         */
        List<int[]> chunks(int longest) {
            List<int[]> out = new ArrayList<>(); int at = 0;
            while (length - at > longest) {
                int cut = at + longest, best = -1;
                for (int[] p : pauses) if (p[0] > at + longest / 3 && p[0] <= at + longest && p[1] > best) { best = p[1]; cut = p[0]; }
                out.add(new int[]{at, cut}); at = cut;
            }
            if (length > at) out.add(new int[]{at, length});
            return out;
        }
    }

    /**
     * Scores a recording as it arrives and keeps its speech: {@link Speech} decides, the {@link Clip} keeps. Also
     * counts the old level gate's voice, for diagnostics. Pure, for tests.
     */
    static final class Tracker {
        interface Ends { void ended(int start, int end); }
        final Speech speech = new Speech(); final Clip clip = new Clip();
        int scanned; int levelWindows; float loudest;

        /** Scores the whole windows recorded up to {@code length}; {@code ends} hears each counted segment that ends. */
        void scan(Source source, int length, Scorer scorer, Ends ends) {
            while (scanned + Speech.WINDOW <= length) {
                float[] w = source.samples(scanned, scanned + Speech.WINDOW);
                float level = Speech.level(w, 0, w.length); if (level >= Speech.VOICE) levelWindows++; if (level > loudest) loudest = level;
                int event = speech.window(scorer.score(w)); scanned += Speech.WINDOW;
                if (event == Speech.CONFIRMED) clip.begin(speech.start);
                if (event == Speech.END) ended(source, ends);
                else if (speech.speaking()) keep(source, speech.silentSince >= 0 ? Math.min(scanned, speech.silentSince + Speech.PAD) : scanned);
            }
        }
        /** The recording stopped at {@code length}: a segment still open ends there. */
        void finish(Source source, int length) {
            if (speech.finish() == Speech.END) keep(source, Math.min(length, speech.endedEnd + Speech.PAD));
            clip.speechSeconds = speech.seconds();
        }
        private void ended(Source source, Ends ends) {
            keep(source, Math.min(scanned, speech.endedEnd + Speech.PAD)); clip.speechSeconds = speech.seconds();
            if (ends != null) ends.ended(speech.endedStart, speech.endedEnd);
        }
        private void keep(Source source, int to) { if (to > clip.keptUpTo) clip.append(source.samples(clip.keptUpTo, to), to); }

        /** The earliest recording position still needed: before it, the recorder can let go. */
        int needed() {
            int need = Math.max(0, scanned - Speech.PAD - Speech.WINDOW);
            if (speech.start >= 0) need = Math.min(need, Math.max(0, speech.start - Speech.PAD));
            if (clip.keptUpTo >= 0 && clip.keptUpTo >= need - Clip.MAX_GAP) need = Math.min(need, clip.keptUpTo);
            return need;
        }
        boolean heard() { return speech.heard(); }
        float levelSeconds() { return levelWindows * Speech.WINDOW / (float) Dictation.RATE; }
    }
}
