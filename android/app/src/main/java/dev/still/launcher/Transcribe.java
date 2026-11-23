package dev.still.launcher;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.net.HttpURLConnection;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Which engine turns a finished recording into text. Tier 1 is ChatGPT's dictation endpoint ({@link ChatGpt#transcribe}),
 * used only when Settings › Dictation › "Better transcription" is on (off by default), Still is signed in to ChatGPT, the
 * phone is online and the voice detector heard speech. Tier 2 is on-device Parakeet ({@link Dictation#transcribe}): used
 * when the cloud is off or unavailable, and as the fallback after any cloud error, a reply slower than {@link #budget},
 * or a reply {@link #guard} rejects. When the cloud tier is off, audio never leaves the phone.
 *
 * <p>Callers pass speech-only audio (the voice detector's trimmed speech, 16 kHz mono floats in -1..1) and the seconds of
 * speech it measured, and get one {@link Result} on the main thread: the text and the tier that produced it. The result is
 * text to insert, never a command. See docs/notes/2026-11-21-voice-research.md (Phase 2).
 */
final class Transcribe {
    static final String PREF_ON = "dictationCloud";
    /** How long to wait for the cloud before falling back: 2 s plus 30 ms per second of audio (measured 0.6–1.4 s for 6–14 s clips, ~2.5 s for 110 s of AAC). */
    static final long BUDGET_MS = 2000, BUDGET_PER_SECOND_MS = 30;
    /** Less speech than this is no speech: nothing is uploaded (the endpoint makes up text from near-silence). */
    static final float MIN_VOICE_SECONDS = 0.3f;
    /** With less speech than this, a transcript that is only a sign-off ("Thank you.") is treated as made up. */
    static final float SIGN_OFF_VOICE_SECONDS = 3f;
    /** Fluent speech is ~14 characters a second; more than 25 a second (plus a little) can't have been said. */
    static final int MAX_CHARS_PER_SECOND = 25, CHARS_SLACK = 20;
    private static final Set<String> SIGN_OFFS = Set.of("you", "thank you", "thanks", "thank you very much", "thank you so much", "thanks for watching", "thank you for watching",
        "thanks for listening", "thank you for listening", "bye", "bye bye", "goodbye", "see you", "see you next time", "subscribe", "please subscribe",
        "like and subscribe", "cheers", "okay", "ok", "hmm", "mm", "um", "uh", "oh");

    enum Tier { CLOUD, DEVICE }

    static final class Result {
        final String text; final Tier tier; final String fallback; // fallback: why the cloud wasn't used (null when it was).
        final boolean failed; // The on-device tier threw (the model failed to load or decode): "Couldn't transcribe that."
        Result(String text, Tier tier, String fallback) { this(text, tier, fallback, false); }
        Result(String text, Tier tier, String fallback, boolean failed) { this.text = text == null ? "" : text.trim(); this.tier = tier; this.fallback = fallback; this.failed = failed; }
        /** For callers that take null as failure. */
        String textOrNull() { return failed ? null : text; }
    }
    /** Called exactly once, on the main thread, unless cancelled first. */
    interface Done { void done(Result result); }
    /** The on-device tier, swappable for tests. Called off the main thread. */
    interface Device { String transcribe(float[] speech) throws Exception; }

    private static final class Main { static final Handler HANDLER = new Handler(Looper.getMainLooper()); }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("still", 0); }
    /** The Settings toggle (off by default: it sends audio to OpenAI). */
    static boolean switchedOn(Context c) { return prefs(c).getBoolean(PREF_ON, false); }
    static void switchedOn(Context c, boolean on) { prefs(c).edit().putBoolean(PREF_ON, on).apply(); }

    static boolean online(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class); if (cm == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    // ---- Pure rules, for tests ----

    /** Why the cloud tier isn't tried, or null to try it. "off" is the setting; the rest are logged. */
    static String skip(boolean switchedOn, boolean signedIn, boolean online, float voiceSeconds) {
        if (!switchedOn) return "off";
        if (!(voiceSeconds >= MIN_VOICE_SECONDS)) return "no_speech";
        if (!signedIn) return "signed_out";
        if (!online) return "offline";
        return null;
    }

    static long budget(float audioSeconds) { return BUDGET_MS + Math.round(Math.max(0, audioSeconds) * BUDGET_PER_SECOND_MS); }

    /**
     * Why a cloud transcript looks made up, or null to accept it. The endpoint invents text from near-silence (in testing,
     * the account holder's full name), so: empty, only the account's name, only a sign-off when little speech was heard,
     * or longer than anyone could say in the speech measured.
     */
    static String guard(String text, float voiceSeconds, String accountName) {
        String said = words(text);
        if (said.isEmpty()) return "empty";
        String name = words(accountName);
        if (!name.isEmpty() && (said.equals(name) || said.equals(name.split(" ")[0]))) return "account_name";
        if (voiceSeconds < SIGN_OFF_VOICE_SECONDS && SIGN_OFFS.contains(said)) return "sign_off";
        if (text.trim().length() > MAX_CHARS_PER_SECOND * Math.max(0, voiceSeconds) + CHARS_SLACK) return "too_long";
        return null;
    }

    /** Lowercase letters and digits separated by single spaces. */
    static String words(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    // ---- The tiers ----

    /** {@link #transcribe(Context, float[], float, Device, Done)} with on-device Parakeet as tier 2. */
    static Runnable transcribe(Context context, float[] speech, float voiceSeconds, Done done) {
        Context c = context.getApplicationContext();
        return transcribe(c, speech, voiceSeconds, samples -> Dictation.transcribe(c, samples), done);
    }

    /**
     * A whole recording (the composer, dictate anywhere): Silero finds the speech ({@link Vad#trim}), then
     * {@link #transcribe(Context, Vad.Clip, String, Device, Done)}. Run it off the main thread (the voice detector scans
     * the whole recording); {@code done} still arrives on the main thread.
     */
    static Runnable recording(Context context, float[] samples, String name, Done done) {
        Context c = context.getApplicationContext(); Vad.Clip clip = Vad.trim(c, samples);
        if (clip.empty()) Diagnostics.action("dictation_silent", String.format(Locale.ROOT, "%.1f s audio, vad %s", samples.length / (float) Dictation.RATE, clip.vad));
        return transcribe(c, clip, name, null, r -> { LastTake.keep(c, name, samples, clip, r); done.done(r); }); // Kept briefly, to become a voice sample if asked.
    }

    /**
     * The kept speech of one recording ({@link Vad.Clip}, already trimmed by the voice detector) through the tiers: the
     * cloud hears the raw clip, the on-device tier decodes the same clip ({@link Dictation#transcribe(Context, Vad.Clip, String)},
     * logged as {@code name}, or {@code device} when given). A clip without speech comes back empty at once: nothing is
     * uploaded and the model isn't run. Logs {@code <name>_tier} with the tier and why the cloud wasn't used, never words.
     */
    static Runnable transcribe(Context context, Vad.Clip clip, String name, Device device, Done done) {
        Context c = context.getApplicationContext();
        Done logged = r -> { logTier(name, r); done.done(r); };
        if (clip.empty()) {
            AtomicBoolean cancelled = new AtomicBoolean();
            Main.HANDLER.post(() -> { if (!cancelled.get()) logged.done(new Result("", Tier.DEVICE, "no_speech")); });
            return () -> cancelled.set(true);
        }
        Device onDevice = device != null ? device : samples -> Dictation.transcribe(c, clip, name);
        return transcribe(c, clip.samples(0, clip.length()), clip.speechSeconds, onDevice, logged);
    }

    /** {@code <name>_tier}: which tier gave the text and why the cloud wasn't used ({@code off}, {@code signed_out}, {@code timeout}…). Never words. */
    static void logTier(String name, Result r) {
        Diagnostics.action(name + "_tier", r.tier.name().toLowerCase(Locale.ROOT) + (r.fallback == null ? "" : ", " + r.fallback) + (r.failed ? ", failed" : "") + ", " + r.text.length() + " chars");
    }

    /**
     * Transcribes {@code speech} (speech-only 16 kHz mono, as the voice detector trimmed it) with the best tier available
     * and calls {@code done} once on the main thread. {@code voiceSeconds} is the speech the detector measured; with less
     * than {@link #MIN_VOICE_SECONDS} nothing is uploaded. Returns a canceller: after it runs, {@code done} is never
     * called. Safe to call from any thread.
     */
    static Runnable transcribe(Context context, float[] speech, float voiceSeconds, Device device, Done done) {
        Context c = context.getApplicationContext();
        float seconds = speech.length / (float) Dictation.RATE; long budget = budget(seconds), started = System.currentTimeMillis(); long[] uploading = {started};
        AtomicBoolean finished = new AtomicBoolean(), settled = new AtomicBoolean(); AtomicReference<HttpURLConnection> connection = new AtomicReference<>();
        java.util.function.Consumer<Result> finish = r -> { if (!finished.get()) Main.HANDLER.post(() -> { if (finished.compareAndSet(false, true)) done.done(r); }); };
        java.util.function.Consumer<String> onDevice = reason -> new Thread(() -> {
            if (finished.get()) return;
            String text; boolean failed = false;
            try { text = device.transcribe(speech); } catch (Exception | OutOfMemoryError e) { Diagnostics.error("dictation", e); text = ""; failed = true; }
            finish.accept(new Result(text, Tier.DEVICE, reason, failed));
        }, "still-transcribe-device").start();
        Runnable timeout = () -> {
            if (finished.get() || !settled.compareAndSet(false, true)) return;
            log("fallback: timeout", System.currentTimeMillis() - uploading[0], seconds, voiceSeconds, -1, "");
            HttpURLConnection conn = connection.get(); if (conn != null) new Thread(conn::disconnect, "still-transcribe-cancel").start();
            onDevice.accept("timeout");
        };
        Runnable cancel = () -> {
            finished.set(true); Main.HANDLER.removeCallbacks(timeout);
            HttpURLConnection conn = connection.get(); if (conn != null) new Thread(conn::disconnect, "still-transcribe-cancel").start();
        };
        new Thread(() -> {
            String skipped = skip(switchedOn(c), ChatGpt.signedIn(c), online(c), voiceSeconds);
            if (skipped != null) {
                if (!"off".equals(skipped)) log("skipped: " + skipped, 0, seconds, voiceSeconds, -1, "");
                settled.set(true); onDevice.accept(skipped); return;
            }
            String format = "";
            try {
                // The budget is for the round trip; encoding is local work (tens of ms on a phone) and is logged separately.
                Encoded audio = encode(c, speech); format = (audio.mime.equals("audio/mp4") ? "m4a" : "wav") + ", encoded in " + (System.currentTimeMillis() - started) + " ms";
                if (finished.get()) return;
                uploading[0] = System.currentTimeMillis(); Main.HANDLER.postDelayed(timeout, budget);
                int left = (int) budget;
                String text = ChatGpt.transcribe(c, audio.bytes, audio.mime, left, connection);
                if (!settled.compareAndSet(false, true)) return; // Timed out meanwhile: the device tier has it.
                Main.HANDLER.removeCallbacks(timeout);
                long ms = System.currentTimeMillis() - uploading[0];
                String rejected = guard(text, voiceSeconds, ChatGpt.fullName(c));
                if (rejected != null) { log("fallback: rejected " + rejected, ms, seconds, voiceSeconds, text.length(), format); onDevice.accept("rejected " + rejected); return; }
                log("ok", ms, seconds, voiceSeconds, text.length(), format);
                finish.accept(new Result(text, Tier.CLOUD, null));
            } catch (Exception e) {
                if (!settled.compareAndSet(false, true)) return;
                Main.HANDLER.removeCallbacks(timeout);
                String reason = e instanceof ChatGpt.TranscribeFailed f ? f.reason : "error " + e.getClass().getSimpleName();
                if (finished.get()) return; // Cancelled: the disconnect caused this.
                log("fallback: " + reason, System.currentTimeMillis() - uploading[0], seconds, voiceSeconds, -1, format);
                onDevice.accept(reason);
            }
        }, "still-transcribe").start();
        return cancel;
    }

    /** {@code dictation_cloud}: the outcome, the round trip's milliseconds (after encoding), audio and speech seconds, character count and format. Never words or audio. */
    private static void log(String status, long ms, float seconds, float voiceSeconds, int chars, String format) {
        Diagnostics.action("dictation_cloud", String.format(Locale.ROOT, "%s, %d ms, %.1f s audio, %.1f s voice%s%s", status, ms, seconds, voiceSeconds,
            chars >= 0 ? ", " + chars + " chars" : "", format.isEmpty() ? "" : ", " + format));
    }

    // ---- Encoding ----

    static final class Encoded { final byte[] bytes; final String mime; Encoded(byte[] bytes, String mime) { this.bytes = bytes; this.mime = mime; } }
    interface Encoder { Encoded encode(float[] speech) throws Exception; }

    /** AAC in M4A at 32 kbps (about 10× smaller than WAV, so a long clip uploads quickly), or WAV if the encoder fails. */
    static Encoded encode(Context c, float[] speech) {
        try { return new Aac(c.getCacheDir()).encode(speech); }
        catch (Exception e) { Diagnostics.error("dictation_cloud_encode", e.getClass().getSimpleName()); return Wav.wav(speech); }
    }

    static short sample(float v) { return (short) Math.max(-32768, Math.min(32767, Math.round(v * 32768))); }

    /** 16-bit mono WAV, the simple fallback. Pure, for tests. */
    static final class Wav implements Encoder {
        @Override public Encoded encode(float[] speech) { return wav(speech); }
        static Encoded wav(float[] speech) {
            int data = speech.length * 2; ByteBuffer b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
            b.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36 + data).put("WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            b.put("fmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1).putInt(Dictation.RATE).putInt(Dictation.RATE * 2).putShort((short) 2).putShort((short) 16);
            b.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(data);
            for (float v : speech) b.putShort(sample(v));
            return new Encoded(b.array(), "audio/wav");
        }
    }

    /** AAC-LC, 16 kHz mono, 32 kbps, in an MPEG-4 container, through the phone's own encoder (MediaCodec and MediaMuxer). */
    static final class Aac implements Encoder {
        static final int BIT_RATE = 32_000;
        private final File dir;
        Aac(File dir) { this.dir = dir; }
        @Override public Encoded encode(float[] speech) throws Exception {
            File out = File.createTempFile("still-cloud", ".m4a", dir);
            MediaCodec codec = null; MediaMuxer muxer = null; boolean muxing = false;
            try {
                MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Dictation.RATE, 1);
                format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE); format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024);
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start();
                muxer = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                int at = 0, track = -1; boolean inputDone = false; long deadline = System.currentTimeMillis() + 2000 + speech.length / Dictation.RATE * 20L; // Then WAV.
                while (true) {
                    if (System.currentTimeMillis() > deadline) throw new IllegalStateException("AAC encoder stalled");
                    if (!inputDone) {
                        int i = codec.dequeueInputBuffer(10_000);
                        if (i >= 0) {
                            ByteBuffer in = codec.getInputBuffer(i); in.clear(); in.order(ByteOrder.nativeOrder());
                            int n = Math.min(speech.length - at, in.remaining() / 2);
                            for (int k = 0; k < n; k++) in.putShort(sample(speech[at + k]));
                            long pts = at * 1_000_000L / Dictation.RATE; at += n; inputDone = at >= speech.length;
                            codec.queueInputBuffer(i, 0, n * 2, pts, inputDone ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        }
                    }
                    int o = codec.dequeueOutputBuffer(info, 10_000);
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.getOutputFormat()); muxer.start(); muxing = true; }
                    else if (o >= 0) {
                        ByteBuffer encoded = codec.getOutputBuffer(o);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxing) {
                            encoded.position(info.offset); encoded.limit(info.offset + info.size); muxer.writeSampleData(track, encoded, info);
                        }
                        codec.releaseOutputBuffer(o, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    }
                }
                muxer.stop(); muxing = false;
                return new Encoded(java.nio.file.Files.readAllBytes(out.toPath()), "audio/mp4");
            } finally {
                if (codec != null) { try { codec.stop(); } catch (Exception ignored) {} codec.release(); }
                if (muxer != null) { try { if (muxing) muxer.stop(); } catch (Exception ignored) {} try { muxer.release(); } catch (Exception ignored) {} }
                out.delete();
            }
        }
    }
}
