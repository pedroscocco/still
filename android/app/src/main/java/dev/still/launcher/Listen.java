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
                else if (cutter.voiced && System.currentTimeMillis() - lastGuess >= GUESS_MS) {
                    lastGuess = System.currentTimeMillis(); publish(Dictation.transcribe(context, recorder.samples(cutter.start, length), false));
                }
                recorder.forget(forgettable(cutter, heard.length() > 0, recorder.length()));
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
                // The last phrase. If nothing ever sounded like speech but something was there (a quiet microphone), try the whole recording once.
                if (cutter.voiced || length - cutter.start > Dictation.RATE / 2) phrase(length);
                if (heard.length() == 0 && cutter.start > 0 && cutter.loudest >= Cutter.VOICE / 4) heard.append(Dictation.transcribe(context, recorder.samples(0, length), false).trim());
                raw = heard.toString().trim();
            } catch (Exception | OutOfMemoryError e) { Diagnostics.error(name, e); }
        }
        Diagnostics.action(name + "_heard", String.format(java.util.Locale.ROOT, "%.1f s audio, %d chars", recorder.length() / (float) Dictation.RATE, raw == null ? -1 : raw.length()));
        String result = raw; Done done = finishing; post(() -> done.done(result));
    }

    /** Levels for the 100 ms chunks recorded since the last look. */
    private void scan() {
        int length = recorder.length();
        while (cutter.scanned + Cutter.CHUNK <= length) {
            float[] chunk = recorder.samples(cutter.scanned, cutter.scanned + Cutter.CHUNK); double sum = 0;
            for (float v : chunk) sum += v * (double) v;
            cutter.chunk((float) Math.min(1, Math.sqrt(sum / chunk.length) * 32768 / 6000), cutter.scanned + Cutter.CHUNK);
        }
    }
    /** Transcribes the phrase up to {@code at} and keeps it. */
    private void phrase(int at) {
        String text = Dictation.transcribe(context, recorder.samples(cutter.start, at), false).trim();
        cutter.cutAt(at); if (!text.isEmpty()) { if (heard.length() > 0) heard.append(' '); heard.append(text); }
        publish("");
    }
    private void publish(String guess) {
        String text = join(heard.toString(), guess.trim()); if (text.equals(shown) || text.isEmpty()) return; shown = text;
        post(() -> ui.words(text));
    }
    private void post(Runnable r) { main.post(() -> { if (!cancelled) r.run(); }); }

    /**
     * Audio before this is done with: phrases already transcribed, and quiet already scanned. While nothing has been
     * heard, the last {@link #UNHEARD_KEPT} stays for the one try at a quiet microphone at the end. So a long recording
     * holds about one phrase, never the whole of it.
     */
    static int forgettable(Cutter cutter, boolean heardSomething, int length) {
        int done = Math.min(cutter.start, cutter.scanned);
        return heardSomething ? done : Math.min(done, length - UNHEARD_KEPT);
    }
    static final int UNHEARD_KEPT = Dictation.RATE * 120;

    static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + " " + b; }

    /**
     * Where phrases end: a phrase starts with a little of the quiet before it and ends ~0.7 s after the voice stops (or
     * at 14 s, so a long breathless sentence still shows up). Pure arithmetic on sample counts, for tests.
     */
    static final class Cutter {
        static final int CHUNK = Dictation.RATE / 10, PAUSE = Dictation.RATE * 7 / 10, TAIL = Dictation.RATE / 4, PREROLL = Dictation.RATE * 3 / 10,
            QUIET_KEPT = Dictation.RATE, LONGEST = Dictation.RATE * 14;
        static final float VOICE = 0.035f; // About -45 dBFS: speech at arm's length, well above a quiet room.
        int start, lastVoice = -1, scanned; boolean voiced; float loudest;

        /** One 100 ms chunk's level, ending at sample {@code end}. */
        void chunk(float level, int end) {
            scanned = end; loudest = Math.max(loudest, level);
            if (level >= VOICE) { voiced = true; lastVoice = end; }
            else if (!voiced && end - start > QUIET_KEPT) start = end - PREROLL; // Quiet before speech: keep only a little of it.
        }
        /** Where to end the phrase now, or -1 to keep listening. */
        int cut(int length) {
            if (!voiced) return -1;
            if (length - lastVoice >= PAUSE) return Math.min(length, lastVoice + TAIL);
            return length - start >= LONGEST ? length : -1;
        }
        void cutAt(int at) { start = at; voiced = false; lastVoice = -1; }
    }
}
