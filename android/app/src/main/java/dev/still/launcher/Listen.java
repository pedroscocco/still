package dev.still.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * Listening on home and in the report: the words appear as you speak. Silero ({@link Vad}) finds the speech as it's
 * recorded, from the first moment (the model loads alongside, a few seconds the first time, and nothing said meanwhile
 * is lost). Parakeet is an offline model (it hears a whole clip, not a stream), so the live words come from phrases cut
 * at your pauses: each phrase is transcribed as it ends, and while you're mid-phrase a running guess of it is redone
 * every ~1.2 s. Those are only previews, and they never leave the phone. When you finish, the speech kept from the
 * whole recording ({@link Vad.Clip}: only speech, so ten minutes fit) is transcribed again as one clip, which hears
 * words across phrase edges, and that is the result: by the cloud when Better transcription is on and available,
 * otherwise on the phone ({@link Transcribe}).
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
    private volatile boolean cancelled, loaded; private volatile Throwable loadFailure; private volatile Done finishing; private String shown = "";
    private volatile Runnable cancelTranscribe;

    Listen(Context context, Dictation.Recorder recorder, Ui ui) { this(context, recorder, "home_listen", ui); }
    /** {@code name} is the diagnostics name: errors log under it, and {@code <name>_heard} sums up each listen. */
    Listen(Context context, Dictation.Recorder recorder, String name, Ui ui) {
        this.context = context.getApplicationContext(); this.recorder = recorder; this.ui = ui; this.name = name;
        new Thread(this::run, "still-listen").start();
    }

    /** Stop recording, transcribe the speech, and call {@code done} once on the main thread (unless cancelled first). */
    void finish(Done done) { finishing = done; }
    /** Stop and drop everything: nothing more is transcribed or reported. */
    void cancel() { cancelled = true; Runnable c = cancelTranscribe; if (c != null) c.run(); }
    /** Whether Silero has heard any speech yet (works while the model is still loading). Any thread. */
    boolean heard() { return cutter.tracker.heard(); }
    /**
     * The speech kept from this recording, raw (never conditioned) and trimmed to what Silero heard: complete once
     * {@code done} has been called. For whoever needs the audio itself, such as cloud transcription.
     */
    Vad.Clip speech() { return cutter.tracker.clip; }

    private void run() {
        String failure = null; Vad vad = Vad.open(context); Vad.Scorer scorer = vad.scorer();
        Thread loader = new Thread(() -> {
            try { Dictation.load(context); } catch (Throwable e) { loadFailure = e; }
            loaded = true; if (loadFailure == null) post(ui::ready);
        }, "still-listen-load");
        loader.start();
        try {
            long lastGuess = 0; boolean full = false;
            while (!cancelled && finishing == null) {
                cutter.scan(recorder::samples, recorder.length(), scorer);
                if (loadFailure != null) throw new IllegalStateException("speech model", loadFailure);
                if (loaded) {
                    int[] phrase = cutter.ready.poll();
                    if (phrase != null) { phrase(phrase); lastGuess = System.currentTimeMillis(); }
                    else if (cutter.speech() && System.currentTimeMillis() - lastGuess >= GUESS_MS) {
                        lastGuess = System.currentTimeMillis(); publish(decode(cutter.start(), recorder.length()));
                    }
                }
                recorder.forget(cutter.forgettable());
                if (!full && recorder.full()) { full = true; post(ui::full); }
                try { Thread.sleep(STEP_MS); } catch (InterruptedException e) { break; }
            }
        } catch (Exception | OutOfMemoryError e) { Diagnostics.error(name, e); failure = "error"; }
        recorder.stop();
        if (cancelled) { vad.close(); return; }
        while (finishing == null && !cancelled) { try { Thread.sleep(STEP_MS); } catch (InterruptedException e) { vad.close(); return; } } // An error before finish: wait for the tap.
        if (cancelled) { vad.close(); return; }
        long started = System.currentTimeMillis(); Vad.Tracker t = cutter.tracker; Done done = finishing;
        if (failure == null) {
            try {
                int length = recorder.length();
                cutter.scan(recorder::samples, length, scorer); t.finish(recorder::samples, length);
            } catch (Exception | OutOfMemoryError e) { Diagnostics.error(name, e); failure = "error"; }
        }
        vad.close();
        if (failure != null) { heard(null, null, started, vad.kind()); post(() -> done.done(null)); return; }
        // The whole clip of kept speech, not the phrases stitched together: the cloud tier when it's on and available,
        // else Parakeet. Without speech, nothing (given near-silence either one invents words).
        Transcribe.Device device = samples -> {
            loader.join();
            if (loadFailure != null) throw new IllegalStateException("speech model", loadFailure);
            return Dictation.transcribe(context, t.clip, name + "_final");
        };
        String kind = vad.kind();
        cancelTranscribe = Transcribe.transcribe(context, t.clip, name, device, r -> {
            heard(r.textOrNull(), r, started, kind);
            if (cancelled) return;
            LastTake.keep(context, name, recorder.tape(), t.clip, r); // Kept briefly, to become a voice sample if asked (the raw recording, not just the speech).
            done.done(r.textOrNull());
        });
        if (cancelled) cancelTranscribe.run();
    }

    /** {@code <name>_heard}: one line per listen, never words. */
    private void heard(String raw, Transcribe.Result r, long started, String kind) {
        Vad.Tracker t = cutter.tracker;
        Diagnostics.action(name + "_heard", String.format(java.util.Locale.ROOT, "%.1f s audio, %d chars, speech %.1f s, kept %.1f s, voice %.1f s, peak %.3f, gain %.1fx, final %d ms, vad %s, tier %s, lost %.1f s",
            recorder.length() / (float) Dictation.RATE, raw == null ? -1 : raw.length(), t.speech.seconds(), t.clip.seconds(), t.levelSeconds(), t.loudest, t.clip.gain(), System.currentTimeMillis() - started, kind,
            r == null ? "none" : r.tier.name().toLowerCase(java.util.Locale.ROOT) + (r.fallback == null ? "" : " (" + r.fallback + ")"), recorder.lostSeconds()));
    }

    /** A preview of recording [from, to), boosted by the gain of the speech so far. */
    private String decode(int from, int to) { return Dictation.decode(context, Conditioning.apply(recorder.samples(from, to), cutter.tracker.clip.gain())); }
    /** Transcribes a finished phrase for the live words. */
    private void phrase(int[] range) {
        String text = decode(range[0], range[1]);
        if (!text.isEmpty()) { if (heard.length() > 0) heard.append(' '); heard.append(text); }
        publish("");
    }
    private void publish(String guess) {
        String text = join(heard.toString(), guess.trim()); if (text.equals(shown) || text.isEmpty()) return; shown = text;
        post(() -> ui.words(text));
    }
    private void post(Runnable r) { main.post(() -> { if (!cancelled) r.run(); }); }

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
        String rest = after(soFar, raw);
        if (rest == null) return Late.NOTHING; // The guess at the words you saw changed under you: drop it.
        return rest.isEmpty() ? Late.NOTHING : new Late(null, rest);
    }
    /**
     * What {@code raw} says after the words {@code soFar}, or null if it doesn't start with them. Punctuation and case
     * don't count: the cloud transcript ("Play some jazz on Spotify, please.") writes the preview's words ("play some jazz
     * on spotify") its own way.
     */
    static String after(String soFar, String raw) {
        if (raw.startsWith(soFar)) return raw.substring(soFar.length()).trim();
        String want = Transcribe.words(soFar); String[] tokens = raw.trim().split("\\s+"); StringBuilder head = new StringBuilder();
        for (int k = 0; k < tokens.length; k++) {
            head.append(k == 0 ? "" : " ").append(tokens[k]); String got = Transcribe.words(head.toString());
            if (got.equals(want)) return String.join(" ", java.util.Arrays.copyOfRange(tokens, k + 1, tokens.length));
            if (got.length() > want.length()) return null;
        }
        return null;
    }

    static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + " " + b; }

    /**
     * The live phrases: one per stretch of speech Silero heard (a counted segment, with {@link Speech#PAD} around it),
     * ending when {@link Speech#MIN_SILENCE} of quiet follows it, or at 14 s so a long breathless sentence still shows
     * up. Finished phrases wait in {@link #ready} (the model may still be loading). Pure arithmetic, for tests.
     */
    static final class Cutter {
        static final int LONGEST = Dictation.RATE * 14;
        final Vad.Tracker tracker = new Vad.Tracker();
        final java.util.ArrayDeque<int[]> ready = new java.util.ArrayDeque<>();
        int lastCut;

        void scan(Vad.Source source, int length, Vad.Scorer scorer) {
            tracker.scan(source, length, scorer, (start, end) -> cut(Math.max(lastCut, start - Speech.PAD), Math.min(tracker.scanned, end + Speech.PAD)));
            while (speech() && length - start() >= LONGEST) cut(start(), start() + LONGEST);
        }
        private void cut(int from, int to) { if (to > from) ready.add(new int[]{from, to}); lastCut = Math.max(lastCut, to); }
        /** In a phrase with enough speech to transcribe. */
        boolean speech() { return tracker.speech.speaking(); }
        /** Where the phrase in progress starts. */
        int start() { return Math.max(lastCut, tracker.speech.start - Speech.PAD); }
        /**
         * Audio before this is done with: phrases already transcribed, quiet already scanned, and speech already kept
         * in the clip. So the recorder itself holds a few seconds, never the whole recording.
         */
        int forgettable() {
            int at = tracker.needed();
            int[] waiting = ready.peek(); if (waiting != null) at = Math.min(at, waiting[0]);
            if (speech()) at = Math.min(at, start());
            return at;
        }
    }
}
