package dev.still.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * Listening on home: the words appear as you speak. Parakeet is an offline model (it hears a whole clip, not a stream),
 * so the recording is cut into phrases at your pauses: each phrase is transcribed as it ends, and while you're mid-phrase
 * a running guess of it is redone every ~1.2 s. The first tap loads the model (a few seconds the first time) while the
 * microphone already records, so nothing said meanwhile is lost. Audio never leaves the phone.
 *
 * <p>Callbacks arrive on the main thread, and none after {@link #cancel}. The recorder reports its own levels.
 */
final class Listen {
    interface Ui {
        /** The model is loaded: words will follow speech. */
        void ready();
        /** Everything heard so far (finished phrases, then the guess at the one in progress). */
        void words(String text);
        /** The recorder reached its limit and stopped by itself. */
        void full();
    }
    interface Done { void done(String raw); } // null if transcription failed

    private static final long GUESS_MS = 1200, STEP_MS = 150;
    private final Context context; private final Dictation.Recorder recorder; private final Ui ui; private final String name;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Cutter cutter = new Cutter(); private final StringBuilder heard = new StringBuilder();
    private volatile boolean cancelled; private volatile Done finishing; private String shown = "";

    Listen(Context context, Dictation.Recorder recorder, Ui ui) { this(context, recorder, "home_listen", ui); }
    /** {@code name} is the diagnostics name: errors log under it, and {@code <name>_heard} sums up each listen. */
    Listen(Context context, Dictation.Recorder recorder, String name, Ui ui) {
        this.context = context.getApplicationContext(); this.recorder = recorder; this.ui = ui; this.name = name;
        new Thread(this::run, "still-listen").start();
    }

    /** Stop recording, transcribe what's left, and call {@code done} once on the main thread (unless cancelled first). */
    void finish(Done done) { finishing = done; }
    /** Stop and drop everything: nothing more is transcribed or reported. */
    void cancel() { cancelled = true; }

    private void run() {
        String failure = null;
        try {
            Dictation.load(context);
            post(ui::ready);
            long lastGuess = 0; boolean full = false;
            while (!cancelled && finishing == null) {
                scan();
                int length = recorder.length(), cut = cutter.cut(length);
                if (cut >= 0) { phrase(cut); lastGuess = System.currentTimeMillis(); }
                else if (cutter.speech() && System.currentTimeMillis() - lastGuess >= GUESS_MS) {
                    lastGuess = System.currentTimeMillis(); publish(Dictation.transcribe(context, recorder.samples(cutter.start, length), false));
                }
                recorder.forget(forgettable(cutter));
                if (!full && recorder.full()) { full = true; post(ui::full); }
                try { Thread.sleep(STEP_MS); } catch (InterruptedException e) { break; }
            }
        } catch (Exception | OutOfMemoryError e) { Diagnostics.error(name, e); failure = "error"; }
        recorder.stop();
        if (cancelled) return;
        while (finishing == null && !cancelled) { try { Thread.sleep(STEP_MS); } catch (InterruptedException e) { return; } } // An error before finish: wait for the tap.
        if (cancelled) return;
        String raw = null;
        if (failure == null) {
            try {
                scan(); int length = recorder.length();
                // The last phrase, if it has voice in it. Quiet is never transcribed: given near-silence the model invents words.
                if (cutter.voiced) phrase(length);
                raw = heard.toString().trim();
            } catch (Exception | OutOfMemoryError e) { Diagnostics.error(name, e); }
        }
        Diagnostics.action(name + "_heard", String.format(java.util.Locale.ROOT, "%.1f s audio, %d chars, voice %.1f s, peak %.3f", recorder.length() / (float) Dictation.RATE, raw == null ? -1 : raw.length(), cutter.voicedTotal / 10f, cutter.loudest));
        String result = raw; Done done = finishing; post(() -> done.done(result));
    }

    /** Levels for the 100 ms chunks recorded since the last look. */
    private void scan() {
        int length = recorder.length();
        while (cutter.scanned + Cutter.CHUNK <= length) {
            float[] chunk = recorder.samples(cutter.scanned, cutter.scanned + Cutter.CHUNK);
            cutter.chunk(Speech.level(chunk, 0, chunk.length), cutter.scanned + Cutter.CHUNK);
        }
    }
    /** Transcribes the phrase up to {@code at} and keeps it; a phrase with too little voice (a tap, a cough) is dropped unheard. */
    private void phrase(int at) {
        String text = cutter.speech() ? Dictation.transcribe(context, recorder.samples(cutter.start, at), false).trim() : "";
        cutter.cutAt(at); if (!text.isEmpty()) { if (heard.length() > 0) heard.append(' '); heard.append(text); }
        publish("");
    }
    private void publish(String guess) {
        String text = join(heard.toString(), guess.trim()); if (text.equals(shown) || text.isEmpty()) return; shown = text;
        post(() -> ui.words(text));
    }
    private void post(Runnable r) { main.post(() -> { if (!cancelled) r.run(); }); }

    /**
     * Audio before this is done with: phrases already transcribed, and quiet already scanned (quiet is never
     * transcribed). So a long recording holds about one phrase, never the whole of it.
     */
    static int forgettable(Cutter cutter) { return Math.min(cutter.start, cutter.scanned); }

    /**
     * What the last of a home listen does to the composer that T opened, once it's transcribed. Typed text wins: if
     * the field is still exactly the words carried over ({@code soFar}), the transcript fills it; if it was edited,
     * the field is left alone and only words beyond {@code soFar} are offered, never put in.
     */
    record Late(String fill, String offer) {
        static final Late NOTHING = new Late(null, null);
    }
    static Late late(String soFar, String now, String raw) {
        if (raw == null || raw.isBlank()) return Late.NOTHING;
        raw = raw.trim();
        if (now.equals(soFar)) return raw.equals(soFar) ? Late.NOTHING : new Late(raw, null);
        if (!raw.startsWith(soFar)) return Late.NOTHING; // The guess at the words you saw changed under you: drop it.
        String rest = raw.substring(soFar.length()).trim();
        return rest.isEmpty() ? Late.NOTHING : new Late(null, rest);
    }

    static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + " " + b; }

    /**
     * Where phrases end: a phrase starts with a little of the quiet before it and ends ~0.7 s after the voice stops (or
     * at 14 s, so a long breathless sentence still shows up). Pure arithmetic on sample counts, for tests.
     */
    static final class Cutter {
        static final int CHUNK = Dictation.RATE / 10, PAUSE = Dictation.RATE * 7 / 10, TAIL = Dictation.RATE / 4, PREROLL = Dictation.RATE * 3 / 10,
            QUIET_KEPT = Dictation.RATE, LONGEST = Dictation.RATE * 14;
        static final float VOICE = Speech.VOICE;
        int start, lastVoice = -1, scanned, voicedChunks, voicedTotal; boolean voiced; float loudest;

        /** One 100 ms chunk's level, ending at sample {@code end}. */
        void chunk(float level, int end) {
            scanned = end; loudest = Math.max(loudest, level);
            if (level >= VOICE) { voiced = true; lastVoice = end; voicedChunks++; voicedTotal++; }
            else if (!voiced && end - start > QUIET_KEPT) start = end - PREROLL; // Quiet before speech: keep only a little of it.
        }
        /** Where to end the phrase now, or -1 to keep listening. */
        int cut(int length) {
            if (!voiced) return -1;
            if (length - lastVoice >= PAUSE) return Math.min(length, lastVoice + TAIL);
            return length - start >= LONGEST ? length : -1;
        }
        void cutAt(int at) { start = at; voiced = false; lastVoice = -1; voicedChunks = 0; }
        /** Whether the phrase in progress has enough voice to transcribe ({@link Speech#MIN_CHUNKS}). */
        boolean speech() { return voicedChunks >= Speech.MIN_CHUNKS; }
    }
}
