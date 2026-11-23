package dev.still.launcher;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.security.MessageDigest;

/**
 * On-device dictation with NVIDIA Parakeet TDT 0.6B v3 (int8) via sherpa-onnx: fast, accurate, and
 * multilingual (25 European languages, including English, Portuguese, and Spanish). Audio never leaves the phone.
 * The model (~670 MB) is downloaded once from a pinned Hugging Face revision and verified by SHA-256. What it hears is
 * only the speech Silero found ({@link Vad}), boosted by one fixed gain ({@link Conditioning}).
 */
final class Dictation {
    private static final String BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/ed5d745623472f97cfc2e6c2916ee248798fc5a8/";
    private static final String[][] FILES = {
        {"tokens.txt", "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d", "93939"},
        {"decoder.int8.onnx", "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5", "11845274"},
        {"joiner.int8.onnx", "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98", "6355277"},
        {"encoder.int8.onnx", "1afbe69c1ffdabee94755f42e4daf1d93549131a3da11356bda84fcef0f2c479", "652282294"},
    };
    static final long TOTAL_BYTES = 670_576_784L;
    static final int RATE = 16000;
    /** The default recording limit (the composer and dictate-anywhere transcribe the whole clip at once). */
    static final int MAX_SECONDS = 120;
    /** The report's limit: it keeps only the speech ({@link Vad.Clip}), so a long account fits. */
    static final int LONG_SECONDS = 600;

    interface Progress { void update(long done, long total); void finished(String error); }
    private static volatile boolean downloading; private static volatile long downloaded;
    private static volatile OfflineRecognizer recognizer;

    static File dir(Context c) { File d = new File(c.getFilesDir(), "models/parakeet-tdt-0.6b-v3-int8"); d.mkdirs(); return d; }
    static boolean ready(Context c) { return new File(dir(c), "verified").exists() || fakeFile(c) != null; }
    /**
     * Debug builds only: {@code files/fake-parakeet.txt} stands in for the speech model, so smoke tests reach every
     * dictation path without the 670 MB download. Its text is what "Parakeet" hears in any audio (Silero still decides
     * whether there was speech at all).
     */
    static final String DEBUG_FAKE_MODEL = "fake-parakeet.txt";
    private static volatile String fakeText;
    private static File fakeFile(Context c) {
        if (!BuildConfig.DEBUG) return null; File f = new File(c.getFilesDir(), DEBUG_FAKE_MODEL); return f.exists() ? f : null;
    }
    static boolean downloading() { return downloading; }
    static long downloaded() { return downloaded; }

    /** Resumable download: partial files survive interruptions and continue with an HTTP Range request. */
    static void download(Context c, Progress progress) {
        if (downloading) return; downloading = true;
        new Thread(() -> {
            String error = null;
            try {
                long base = 0;
                for (String[] f : FILES) {
                    File target = new File(dir(c), f[0]), part = new File(dir(c), f[0] + ".part"); long size = Long.parseLong(f[2]);
                    if (!target.exists()) {
                        for (int attempt = 0; ; attempt++) {
                            try { fetch(f[0], part, size, base, progress); break; }
                            catch (java.io.IOException e) { if (attempt >= 4) throw e; Thread.sleep(2000L * (attempt + 1)); }
                        }
                        if (!sha256(part).equals(f[1])) { part.delete(); throw new Exception("Speech model failed verification. Try again."); }
                        if (!part.renameTo(target)) throw new Exception("Couldn’t save the speech model.");
                    }
                    base += size; downloaded = base; progress.update(base, TOTAL_BYTES);
                }
                new File(dir(c), "verified").createNewFile(); Diagnostics.action("speech_model_ready", "");
            } catch (Exception e) {
                error = e.getMessage() == null || e instanceof java.io.IOException ? "Download interrupted. It will resume where it stopped." : e.getMessage();
                Diagnostics.error("speech_model_download", e);
            } finally { downloading = false; }
            progress.finished(error);
        }, "still-model-download").start();
    }

    private static void fetch(String name, File part, long size, long base, Progress progress) throws Exception {
        long have = part.length(); if (have >= size) return;
        HttpURLConnection conn = (HttpURLConnection) new URI(BASE + name).toURL().openConnection();
        try {
            conn.setConnectTimeout(20000); conn.setReadTimeout(60000);
            if (have > 0) conn.setRequestProperty("Range", "bytes=" + have + "-");
            int code = conn.getResponseCode();
            if (code == 200) have = 0; else if (code != 206) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(part, have > 0)) {
                byte[] buffer = new byte[1 << 16]; int n; long last = 0;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n); have += n; downloaded = base + have;
                    if (downloaded - last > 4_000_000) { last = downloaded; progress.update(downloaded, TOTAL_BYTES); }
                }
            }
            if (have != size) throw new java.io.IOException("Incomplete download.");
        } finally { conn.disconnect(); }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = new FileInputStream(file)) { byte[] b = new byte[1 << 16]; int n; while ((n = in.read(b)) != -1) digest.update(b, 0, n); }
        StringBuilder hex = new StringBuilder(); for (byte x : digest.digest()) hex.append(String.format("%02x", x & 255)); return hex.toString();
    }

    static void delete(Context c) {
        release(); File[] files = dir(c).listFiles(); if (files != null) for (File f : files) f.delete();
    }

    /** Loading takes a second or two; callers do it off the main thread, ideally while recording. */
    static synchronized void load(Context c) {
        if (recognizer != null || fakeText != null || !ready(c)) return;
        File fake = fakeFile(c);
        if (fake != null) { try { fakeText = new String(java.nio.file.Files.readAllBytes(fake.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim(); } catch (java.io.IOException e) { throw new IllegalStateException(e); } return; }
        File d = dir(c);
        OfflineTransducerModelConfig transducer = new OfflineTransducerModelConfig();
        transducer.setEncoder(new File(d, "encoder.int8.onnx").getPath()); transducer.setDecoder(new File(d, "decoder.int8.onnx").getPath()); transducer.setJoiner(new File(d, "joiner.int8.onnx").getPath());
        OfflineModelConfig model = new OfflineModelConfig(); model.setTransducer(transducer); model.setTokens(new File(d, "tokens.txt").getPath());
        model.setModelType("nemo_transducer"); model.setNumThreads(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2))); model.setDebug(false);
        OfflineRecognizerConfig config = new OfflineRecognizerConfig(); config.setModelConfig(model); config.setFeatConfig(new FeatureConfig());
        long started = System.currentTimeMillis();
        recognizer = new OfflineRecognizer(null, config);
        Diagnostics.action("speech_model_loaded", (System.currentTimeMillis() - started) + " ms");
    }
    /** Whether the model is in memory (never waits for a load in progress). */
    static boolean loaded() { return recognizer != null || fakeText != null; }
    static synchronized void release() { fakeText = null; if (recognizer != null) { recognizer.release(); recognizer = null; } }

    /** Chunks for the model: at most 30 s, cut at pauses ({@link Vad.Clip#chunks}). */
    static final int LONGEST_CHUNK = RATE * 30;

    /**
     * A whole recording (the composer, dictate anywhere): Silero finds the speech ({@link Vad#trim}), and a clip without
     * any comes back empty without loading or running the model, since given silence it invents words (logged as
     * {@code dictation_silent}). Otherwise see {@link #transcribe(Context, Vad.Clip, String)}.
     */
    static String transcribe(Context c, float[] samples) {
        Vad.Clip clip = Vad.trim(c, samples);
        if (clip.empty()) { Diagnostics.action("dictation_silent", String.format(java.util.Locale.ROOT, "%.1f s audio, vad %s", samples.length / (float) RATE, clip.vad)); return ""; }
        return transcribe(c, clip, "dictation");
    }

    /**
     * The kept speech of a recording, as one clip: one fixed gain for all of it ({@link Conditioning}, from the whole
     * clip), decoded in chunks of at most 30 s cut at pauses, the texts joined. The clip itself stays raw. Logs
     * {@code name} with the seconds of speech, the gain and the time taken; never words or audio.
     */
    static String transcribe(Context c, Vad.Clip clip, String name) {
        if (clip.empty()) return "";
        long started = System.currentTimeMillis(); float gain = clip.gain(); StringBuilder text = new StringBuilder();
        java.util.List<int[]> chunks = clip.chunks(LONGEST_CHUNK);
        for (int[] chunk : chunks) {
            String part = decode(c, Conditioning.apply(clip.samples(chunk[0], chunk[1]), gain));
            if (!part.isEmpty()) { if (text.length() > 0) text.append(' '); text.append(part); }
        }
        Diagnostics.action(name, String.format(java.util.Locale.ROOT, "%.1f s kept, speech %.1f s, gain %.1fx, %d chunks, %d ms, vad %s",
            clip.seconds(), clip.speechSeconds, gain, chunks.size(), System.currentTimeMillis() - started, clip.vad));
        return text.toString();
    }

    /** Runs the model on conditioned audio, nothing else: no voice check, no logging (the running guesses on home use it too). */
    static synchronized String decode(Context c, float[] samples) {
        load(c); if (fakeText != null) return samples.length == 0 ? "" : fakeText;
        if (recognizer == null || samples.length == 0) return "";
        OfflineStream stream = recognizer.createStream();
        try { stream.acceptWaveform(samples, RATE); recognizer.decode(stream); return recognizer.getResult(stream).getText().trim(); }
        finally { stream.release(); }
    }

    /**
     * Optional LLM clean-up of a transcript (see {@link Cleanup}): calls {@code done} once on the main thread with the
     * cleaned text, or the raw transcript when it's off, signed out, slow (3 s, longer for long text; see Cleanup.budget) or failing. Returns a canceller.
     */
    static Runnable cleanUp(Context c, String raw, String fieldBefore, Cleanup.Done done) { return Cleanup.run(c, raw, fieldBefore, done); }

    /** Debug/test hook: transcribe a 16 kHz mono 16-bit WAV file. */
    static float[] readWav(File file) throws Exception {
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath()); int offset = 12;
        while (offset + 8 <= bytes.length) {
            String id = new String(bytes, offset, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int len = (bytes[offset + 4] & 255) | (bytes[offset + 5] & 255) << 8 | (bytes[offset + 6] & 255) << 16 | (bytes[offset + 7] & 255) << 24;
            if (id.equals("data")) { float[] out = new float[Math.min(len, bytes.length - offset - 8) / 2]; for (int i = 0; i < out.length; i++) out[i] = (short) ((bytes[offset + 8 + 2 * i] & 255) | bytes[offset + 9 + 2 * i] << 8) / 32768f; return out; }
            offset += 8 + len;
        }
        throw new Exception("Not a WAV file.");
    }

    /**
     * Records 16 kHz mono until stopped (or {@link #MAX_SECONDS} by default), reporting a 0–1 level for the button. Sample
     * positions count from the start of the recording; a caller that keeps the speech as it goes ({@link Listen}) can
     * {@link #forget} what it's done with, so a long recording holds only a few seconds.
     */
    static final class Recorder {
        interface Level { void level(float value); }
        private final AudioRecord record; private final Thread thread; private volatile boolean running = true; private final int max;
        private final Buffer audio = new Buffer();
        /** When the microphone started (real recordings only) and stopped, for {@link #lostSeconds}. */
        private long startedNanos, stoppedNanos;
        Recorder(Level level) { this(MAX_SECONDS, level); }
        @SuppressLint("MissingPermission") // Callers check RECORD_AUDIO first.
        Recorder(int maxSeconds, Level level) {
            max = RATE * maxSeconds;
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
            if (record.getState() != AudioRecord.STATE_INITIALIZED) { record.release(); throw new IllegalStateException("Microphone unavailable."); }
            record.startRecording(); startedNanos = System.nanoTime();
            thread = new Thread(() -> {
                short[] chunk = new short[RATE / 10];
                while (running && audio.length() < max) { int n = record.read(chunk, 0, chunk.length); if (n > 0) add(chunk, n, level); }
            }, "still-recorder");
            thread.start();
        }
        Recorder(float[] samples, Level level) { this(samples, MAX_SECONDS, level); }
        /** Debug builds only: plays {@code samples} in as if spoken into the microphone, in real time, then silence. */
        Recorder(float[] samples, int maxSeconds, Level level) {
            record = null; max = RATE * maxSeconds;
            thread = new Thread(() -> {
                short[] chunk = new short[RATE / 10]; int at = 0;
                while (running && audio.length() < max) {
                    for (int i = 0; i < chunk.length; i++, at++) chunk[i] = at < samples.length ? (short) Math.max(-32768, Math.min(32767, samples[at] * 32768)) : 0;
                    add(chunk, chunk.length, level); try { Thread.sleep(100); } catch (InterruptedException e) { return; }
                }
            }, "still-recorder-debug");
            thread.start();
        }
        private void add(short[] chunk, int n, Level level) {
            audio.add(chunk, n); tape(chunk, n);
            double sum = 0; for (int i = 0; i < n; i++) sum += chunk[i] * (double) chunk[i];
            level.level((float) Math.min(1, Math.sqrt(sum / n) / 6000));
        }
        /**
         * The raw recording from its first sample, for a voice sample made from this dictation ({@link LastTake}): the
         * recorder may {@link #forget} what's been transcribed, so it keeps its own copy of the first
         * {@link #MAX_SECONDS} (a sample's limit). Null once the recording is longer than that.
         */
        float[] tape() {
            synchronized (tapeLock) {
                if (tapeLength < 0) return null; float[] out = new float[tapeLength];
                for (int i = 0; i < out.length; i++) out[i] = tape[i] / 32768f; return out;
            }
        }
        private final Object tapeLock = new Object(); private short[] tape = new short[RATE * 10]; private int tapeLength;
        private void tape(short[] chunk, int n) {
            synchronized (tapeLock) {
                if (tapeLength < 0) return;
                if (tapeLength + n > RATE * MAX_SECONDS) { tapeLength = -1; tape = null; return; } // Too long for a sample.
                if (tapeLength + n > tape.length) tape = java.util.Arrays.copyOf(tape, Math.min(RATE * MAX_SECONDS, Math.max(tape.length * 2, tapeLength + n)));
                System.arraycopy(chunk, 0, tape, tapeLength, n); tapeLength += n;
            }
        }
        /** Samples recorded so far (16 kHz), including any forgotten. */
        int length() { return audio.length(); }
        /** Whether it stopped by itself at its limit. */
        boolean full() { return audio.length() >= max; }
        /** A copy of samples [from, to) as floats, while recording goes on (forgotten ones are left out). */
        float[] samples(int from, int to) { return audio.samples(from, to); }
        /** Drops the samples before {@code before}; they're no longer needed. */
        void forget(int before) { audio.forget(before); }
        /**
         * Seconds the microphone ran beyond the audio read from it: audio Android dropped because the recorder thread fell
         * behind (an overrun), plus a little start-up latency. 0 for debug audio. Logged with each listen and sample, so a
         * busy phone (live previews decode while you speak) losing words would show.
         */
        float lostSeconds() {
            if (startedNanos == 0) return 0; long end = stoppedNanos != 0 ? stoppedNanos : System.nanoTime();
            return Math.max(0, (end - startedNanos) / 1e9f - audio.length() / (float) RATE);
        }
        float[] stop() {
            if (stoppedNanos == 0) stoppedNanos = System.nanoTime(); running = false; try { thread.join(1000); } catch (InterruptedException ignored) {}
            if (record != null) { record.stop(); record.release(); }
            return samples(0, length());
        }
    }

    /** Recorded audio, addressed by position since the start; the start can be dropped. Pure, for tests. */
    static final class Buffer {
        private short[] audio = new short[RATE * 10]; private volatile int length; private int first; // audio[0] is sample `first`.
        synchronized void add(short[] chunk, int n) {
            int held = length - first;
            if (held + n > audio.length) audio = java.util.Arrays.copyOf(audio, Math.max(audio.length * 2, held + n));
            System.arraycopy(chunk, 0, audio, held, n); length += n;
        }
        int length() { return length; }
        /** The first sample still held. */
        synchronized int first() { return first; }
        synchronized float[] samples(int from, int to) {
            from = Math.max(first, Math.min(from, length)); to = Math.max(from, Math.min(to, length));
            float[] out = new float[to - from]; for (int i = 0; i < out.length; i++) out[i] = audio[from - first + i] / 32768f; return out;
        }
        synchronized void forget(int before) {
            int drop = Math.min(before, length) - first; if (drop <= 0) return;
            int held = length - first - drop; System.arraycopy(audio, drop, audio, 0, held); first += drop;
            if (audio.length > RATE * 20 && held < audio.length / 4) audio = java.util.Arrays.copyOf(audio, Math.max(RATE * 10, held * 2)); // Give back what a long phrase grew.
        }
    }
}
