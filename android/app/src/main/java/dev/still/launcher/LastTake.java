package dev.still.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * The last dictation's recording, kept briefly so it can become a voice sample (report 3a3ff5dc: hold the stop button,
 * or the dictation pebble after its words land). Only one: each new dictation drops the one before, and it's dropped
 * after {@link #LIFE_MS} anyway. It stays in the app's private no-backup storage and never leaves the phone unless
 * Pedro presses Send on the sample screen ({@link SampleActivity}), which posts it to his Mac like any voice sample.
 *
 * <p>The audio is the raw recording ({@code raw}): the recorder's {@link Dictation.Recorder#tape tape}, or the whole
 * recording for the composer and the pebble. A report longer than two minutes keeps only Silero's kept speech
 * ({@code speech}) if that fits, else nothing. The heard text is the tier's transcript before the vocabulary pass and
 * clean-up, stored beside it and dropped with it. Writes and reads run in order on one thread, so a take kept as the
 * words land is there when the sample screen asks for it.
 */
final class LastTake {
    private LastTake() {}
    /** Ten minutes. */
    static final long LIFE_MS = 10 * 60_000L;
    /** Where it came from, for the sample's metadata: which surface, and which tier heard it. */
    static final String REPORT = "report", COMPOSER = "composer", HOME = "home", PEBBLE = "pebble", KEYBOARD = "keyboard";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> new Thread(r, "still-last-take"));
    private static Handler main; // Made on first use, so the pure parts load in JVM tests.
    private static synchronized Handler main() { if (main == null) main = new Handler(Looper.getMainLooper()); return main; }
    private static Runnable expiry;
    /** The kept take's time and surface, in memory, so the pebble can ask without touching the disk. */
    private static volatile long keptAt; private static volatile String keptFrom;

    /** One kept dictation. {@code audio} is "raw" (the recording) or "speech" (only what Silero kept). */
    static final class Take {
        final long at; final String surface, tier, fallback, audio, heard; final float[] samples;
        Take(long at, String surface, String tier, String fallback, String audio, String heard, float[] samples) {
            this.at = at; this.surface = surface; this.tier = tier; this.fallback = fallback; this.audio = audio; this.heard = heard == null ? "" : heard; this.samples = samples;
        }
        float seconds() { return samples.length / (float) Dictation.RATE; }
        /** For the companion's sidecar ({@code origin}): never the audio or the words. */
        JSONObject origin() throws org.json.JSONException {
            JSONObject o = new JSONObject().put("surface", surface).put("tier", tier).put("audio", audio).put("at", at);
            if (fallback != null) o.put("fallback", fallback); return o;
        }
    }

    /** The surface a dictation's diagnostics name stands for ({@code report_listen} → report), or null for anything else. */
    static String surface(String name) {
        return switch (name) {
            case "report_listen" -> REPORT; case "home_listen" -> HOME; case "dictation" -> COMPOSER; case "dictate_anywhere" -> PEBBLE; case "voice_keyboard" -> KEYBOARD;
            default -> null;
        };
    }
    /** The audio worth keeping: the raw recording if it's a sample's length, else the kept speech if that is, else none. */
    static float[] pick(float[] raw, Vad.Clip clip, String[] kind) {
        int most = Dictation.RATE * Dictation.MAX_SECONDS;
        if (raw != null && raw.length >= VoiceSamples.MIN_SAMPLES && raw.length <= most) { kind[0] = "raw"; return raw; }
        if (clip != null && clip.length() >= VoiceSamples.MIN_SAMPLES && clip.length() <= most) { kind[0] = "speech"; return clip.samples(0, clip.length()); }
        return null;
    }
    static boolean expired(long at, long now) { return now - at > LIFE_MS || at > now + 60_000; }

    private static File dir(Context c) { return new File(c.getNoBackupFilesDir(), "last-take"); }

    /** A new dictation started: the one before goes. */
    static void drop(Context c) { keptAt = 0; keptFrom = null; Context app = c.getApplicationContext(); IO.execute(() -> delete(app)); }
    private static void delete(Context c) { File[] files = dir(c).listFiles(); if (files != null) for (File f : files) f.delete(); }

    /** Keeps a finished dictation (any thread). {@code name} is its diagnostics name; other names keep nothing. */
    static void keep(Context c, String name, float[] raw, Vad.Clip clip, Transcribe.Result r) {
        String surface = surface(name); if (surface == null) return;
        String[] kind = {null}; float[] samples = pick(raw, clip, kind); Context app = c.getApplicationContext();
        String tier = r == null ? "none" : r.tier.name().toLowerCase(java.util.Locale.ROOT), fallback = r == null ? null : r.fallback, heard = r == null ? "" : r.text;
        long at = System.currentTimeMillis(); keptAt = samples == null ? 0 : at; keptFrom = samples == null ? null : surface;
        IO.execute(() -> {
            delete(app); if (samples == null) return;
            try {
                File d = dir(app); d.mkdirs();
                java.nio.file.Files.write(new File(d, "take.wav").toPath(), VoiceSamples.wav(samples));
                JSONObject meta = new JSONObject().put("at", at).put("surface", surface).put("tier", tier).put("audio", kind[0]).put("heard", heard);
                if (fallback != null) meta.put("fallback", fallback);
                java.nio.file.Files.write(new File(d, "take.json").toPath(), meta.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception e) { Diagnostics.error("last_take", e.getClass().getSimpleName()); delete(app); }
        });
        main().post(() -> { // Gone after ten minutes even if nothing asks for it; a process that dies first sweeps at the next start.
            if (expiry != null) main().removeCallbacks(expiry);
            expiry = () -> { expiry = null; IO.execute(() -> sweep(app)); }; main().postDelayed(expiry, LIFE_MS + 1000);
        });
    }

    /** Drops a take that has outlived {@link #LIFE_MS} (app start, and after ten minutes). Any thread. */
    static void sweep(Context c) {
        if (expired(keptAt, System.currentTimeMillis())) { keptAt = 0; keptFrom = null; }
        File meta = new File(dir(c), "take.json");
        try { if (!meta.exists()) { delete(c); return; } if (expired(new JSONObject(read(meta)).getLong("at"), System.currentTimeMillis())) delete(c); }
        catch (Exception e) { delete(c); }
    }
    static void sweepLater(Context c) { Context app = c.getApplicationContext(); IO.execute(() -> sweep(app)); }

    interface Loaded { void take(Take take); } // null when there's none, or it's too old
    /** Reads the last take, after any keep or drop already asked for; {@code done} runs on the main thread. */
    static void load(Context c, Loaded done) {
        Context app = c.getApplicationContext();
        IO.execute(() -> {
            Take take = null;
            try {
                File d = dir(app), meta = new File(d, "take.json"), wav = new File(d, "take.wav");
                if (meta.exists() && wav.exists()) {
                    JSONObject m = new JSONObject(read(meta)); long at = m.getLong("at");
                    if (expired(at, System.currentTimeMillis())) delete(app);
                    else take = new Take(at, m.getString("surface"), m.optString("tier", "none"), m.has("fallback") ? m.getString("fallback") : null, m.optString("audio", "raw"), m.optString("heard", ""), Dictation.readWav(wav));
                }
            } catch (Exception e) { Diagnostics.error("last_take", e.getClass().getSimpleName()); delete(app); }
            Take found = take; main().post(() -> done.take(found));
        });
    }
    /** Whether this process kept a take from {@code surface} within the last {@link #LIFE_MS} and within {@code withinMs} (the pebble's long press). Any thread. */
    static boolean recent(String surface, long withinMs) { long now = System.currentTimeMillis(); return surface.equals(keptFrom) && !expired(keptAt, now) && now - keptAt <= withinMs; }
    private static String read(File f) throws java.io.IOException { return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8); }
}
