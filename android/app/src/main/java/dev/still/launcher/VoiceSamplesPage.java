package dev.still.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.File;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Settings › Dictation › Record voice samples: Pedro records himself the way he usually talks to the phone, types
 * what he actually said, and sends both to his Mac for the dictation benchmark ({@link VoiceSamples},
 * {@code scripts/voice-bench.mjs}). One sample at a time: the tags (normal / quiet / whisper, in hand / on a desk),
 * the big record pebble, the reference field, then Send, after which the page is ready for the next one with the
 * tags kept. The on-device transcript is offered as a draft to correct, clearly marked, never sent as the reference
 * unless he chose it. The recording is the raw microphone audio, never conditioned or trimmed.
 *
 * <p>Leaving the app while recording stops the recording and keeps it (to paste the reference from elsewhere);
 * leaving the page drops it. Debug builds play {@code files/voice-sample.wav} (16 kHz mono) in as the microphone.
 *
 * <p>From a dictation ({@link SampleActivity}, report 3a3ff5dc): the page opens with that dictation's recording as the
 * take ({@link LastTake}) and what it heard in the field, marked as a start to correct; sending it unchanged asks once
 * more, as with the draft. The sample carries its {@code origin} (surface, tier), so the Mac can tell it from a rehearsed one.
 */
final class VoiceSamplesPage {
    static final int ASK_MIC = 7301;
    private static final String PREF_VOICE = "voiceSampleVoice", PREF_PLACE = "voiceSamplePlace", PREF_SENT = "voiceSamplesSent";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> new Thread(r, "still-voice-samples"));

    private final Activity a; private final Ink ink; private final android.content.SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView count, hint, draftLine, status; private final ImageButton pebble; private final EditText reference;
    private final Button useDraft, discard, send; private final LinearLayout voices, places;
    private Motion.Listening rings; private Dictation.Recorder recorder;
    private float[] take; private long takeAt; private String draft = ""; private boolean fromDraft, sending, gone; private int generation;
    private String voice, place;
    private final Runnable tick = this::tick;
    /** The dictation this take came from, until a new recording replaces it; null for a take recorded here. */
    private LastTake.Take origin; private final Runnable onSent;

    VoiceSamplesPage(Activity a, Ink ink, LinearLayout content) { this(a, ink, content, null, null); }
    /** {@code from}: a dictation to turn into a sample (null for the plain page); {@code sent} runs after it's sent. */
    VoiceSamplesPage(Activity a, Ink ink, LinearLayout content, LastTake.Take from, Runnable sent) {
        this.a = a; this.ink = ink; this.onSent = sent; prefs = a.getSharedPreferences("still", 0);
        voice = choice(prefs.getString(PREF_VOICE, "normal"), VoiceSamples.VOICES); place = choice(prefs.getString(PREF_PLACE, "hand"), VoiceSamples.PLACES);

        TextView intro = ink.text(from != null ? "What you just dictated " + where(from.surface) + ". Fix the words to exactly what you said, tag how you were talking, and send it to your Mac to test how well dictation hears you."
            : "Say something the way you usually talk to the phone, then type exactly what you said. Each sample goes to your Mac, only to test how well dictation hears you.", 15, ink.soft, ink.sans);
        intro.setPadding(0, ink.dp(4), 0, ink.dp(2)); content.addView(intro);
        count = ink.text(VoiceSamples.count(prefs.getInt(PREF_SENT, 0)), 14, ink.soft, ink.mono); count.setPadding(0, ink.dp(8), 0, 0); content.addView(count);

        title(content, "How you’re talking");
        voices = track(new String[]{"Normal", "Quiet", "Whisper"}, VoiceSamples.VOICES, true); content.addView(voices);
        places = track(new String[]{"In hand", "On a desk"}, VoiceSamples.PLACES, false);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2); pl.topMargin = ink.dp(10); content.addView(places, pl);

        // The pebble sits in a roomy row so its rings (drawn on this row's overlay) have space to spread.
        LinearLayout stage = new LinearLayout(a); stage.setGravity(Gravity.CENTER); stage.setClipChildren(false); stage.setClipToPadding(false); stage.setPadding(0, ink.dp(30), 0, ink.dp(30)); // Rings spread 26dp.
        pebble = ink.pebble(R.drawable.ic_mic, "Record", true, this::pressed); pebble.setPadding(ink.dp(24), ink.dp(24), ink.dp(24), ink.dp(24));
        stage.addView(pebble, new LinearLayout.LayoutParams(ink.dp(84), ink.dp(84)));
        content.addView(stage, new LinearLayout.LayoutParams(-1, -2));
        hint = ink.text("Tap to record", 15, ink.soft, ink.sans); hint.setGravity(Gravity.CENTER); hint.setPadding(0, 0, 0, ink.dp(6)); content.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        title(content, "What you said");
        reference = ink.field("Type exactly what you said", false); reference.setMinLines(3); reference.setGravity(Gravity.TOP | Gravity.START);
        reference.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); reference.setTypeface(ink.sans);
        reference.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)}); content.addView(reference);
        reference.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {} public void onTextChanged(CharSequence s, int x, int y, int z) {}
            public void afterTextChanged(Editable e) { refresh(); }
        });
        draftLine = ink.text("", 14, ink.soft, ink.sans); draftLine.setPadding(0, ink.dp(8), 0, 0); content.addView(draftLine);
        useDraft = ink.link("Start from the draft", this::startFromDraft); content.addView(useDraft);

        LinearLayout foot = new LinearLayout(a); foot.setGravity(Gravity.CENTER_VERTICAL); foot.setPadding(0, ink.dp(14), 0, ink.dp(4)); foot.setClipChildren(false); foot.setClipToPadding(false);
        discard = ink.link("Discard", this::discard); foot.addView(discard);
        foot.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        send = ink.pill("Send", true, this::send); foot.addView(send, new LinearLayout.LayoutParams(-2, ink.dp(52)));
        content.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        status = ink.text("", 14, ink.soft, ink.sans); status.setPadding(0, ink.dp(6), 0, 0); content.addView(status);
        status.addTextChangedListener(new TextWatcher() { // What Send says ("That’s the draft as it was…") sits under it: bring it into view.
            public void beforeTextChanged(CharSequence t, int x, int y, int z) {} public void onTextChanged(CharSequence t, int x, int y, int z) {}
            public void afterTextChanged(Editable e) { if (e.length() > 0) status.post(() -> status.requestRectangleOnScreen(new android.graphics.Rect(0, 0, status.getWidth(), status.getHeight() + ink.dp(12)), !Motion.on())); }
        });

        if (from != null) { // The dictation's recording is the take; what it heard is the start of the reference, to correct.
            origin = from; take = from.samples; takeAt = from.at; draft = from.heard.trim();
            if (!draft.isEmpty()) { reference.setText(draft); reference.setSelection(reference.length()); fromDraft = true; }
            Diagnostics.action("voice_sample_take", String.format(java.util.Locale.ROOT, "%s, %.1f s, %s, %s", from.surface, from.seconds(), from.audio, from.tier));
        }
        refresh();
        WORKER.execute(() -> { // The Mac's own count, when it can be reached; otherwise what this phone has sent.
            try { int n = api().request("/v1/voice-samples?summary=1", null).getInt("count"); main.post(() -> { if (!gone) count.setText(VoiceSamples.count(n)); }); }
            catch (Exception e) { main.post(() -> { if (!gone && status.getText().length() == 0 && e.getMessage() != null && e.getMessage().startsWith("Use an HTTPS")) status.setText("Pair your Mac in Settings › Mac companion to send samples."); }); }
        });
    }

    // ---- Recording ----

    private void pressed() {
        if (sending) return;
        if (recorder != null) { stop(); return; }
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC); return; }
        start();
    }
    void micPermission(boolean granted) { if (gone) return; if (granted) start(); else status.setText("Recording needs microphone access."); }

    private void start() {
        if (rings == null) rings = new Motion.Listening(pebble, ink.accent, ink.dp(26), ink.dp(26), ink.dp(2f));
        Motion.Listening listening = rings;
        try {
            File debug = new File(a.getFilesDir(), "voice-sample.wav");
            recorder = BuildConfig.DEBUG && debug.exists() ? new Dictation.Recorder(Dictation.readWav(debug), Dictation.MAX_SECONDS, listening::level)
                : new Dictation.Recorder(Dictation.MAX_SECONDS, listening::level);
        } catch (Exception e) { Diagnostics.error("voice_sample_start", e); status.setText("The microphone isn’t available."); return; }
        generation++; take = null; origin = null; draft = ""; fromDraft = false; takeAt = System.currentTimeMillis();
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        pebble.setImageResource(R.drawable.ic_stop); pebble.setContentDescription("Stop"); listening.start();
        status.setText(""); refresh(); main.post(tick);
    }
    private void tick() {
        if (recorder == null) return;
        hint.setText(VoiceSamples.clock(recorder.length())); hint.setTextColor(ink.ink); hint.setTypeface(ink.mono);
        if (recorder.full()) { stop(); status.setText("Two minutes is the most for one sample."); return; }
        main.postDelayed(tick, 250);
    }
    /** Stops recording and keeps what was heard as the take; the on-device draft follows when the model is there. */
    private void stop() {
        Dictation.Recorder r = recorder; if (r == null) return; recorder = null; main.removeCallbacks(tick);
        a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (rings != null) rings.stop(); pebble.setScaleX(1); pebble.setScaleY(1); pebble.setImageResource(R.drawable.ic_mic); pebble.setContentDescription("Record again");
        int mine = generation;
        WORKER.execute(() -> {
            float[] samples = r.stop();
            main.post(() -> {
                if (gone || mine != generation) return;
                if (samples.length < VoiceSamples.MIN_SAMPLES) { take = null; status.setText("That was too short to keep."); refresh(); return; }
                take = samples; Diagnostics.action("voice_sample_recorded", String.format(java.util.Locale.ROOT, "%.1f s, %s, %s, lost %.1f s", samples.length / (float) Dictation.RATE, voice, place, r.lostSeconds()));
                refresh();
                if (Dictation.ready(a)) { draftLine.setText("Getting an on-device draft…"); draftLine.setVisibility(View.VISIBLE); WORKER.execute(() -> draft(samples, mine)); }
            });
        });
    }
    /** Today's on-device path on the whole take (Silero, gain, whole clip): a starting point to correct, never the reference. */
    private void draft(float[] samples, int mine) {
        String text;
        try { text = Dictation.transcribe(a, samples); } catch (Exception | OutOfMemoryError e) { Diagnostics.error("voice_sample_draft", e); text = null; }
        String result = text;
        main.post(() -> { if (gone || mine != generation) return; draft = result == null ? "" : result.trim(); refresh(); });
    }
    private void startFromDraft() {
        if (draft.isEmpty()) return;
        reference.setText(draft); reference.setSelection(reference.length()); fromDraft = true; Keyboard.show(reference, "voice_samples");
        refresh();
    }

    // ---- Sending ----

    private void send() {
        if (sending || take == null) return;
        String words = reference.getText().toString().trim();
        if (words.isEmpty()) { reference.requestFocus(); status.setText("Type what you said first."); return; }
        if (fromDraft && words.equals(draft)) { status.setText("That’s the draft as it was. Fix it to exactly what you said, or send again to keep it."); fromDraft = false; return; }
        sending = true; status.setText("Sending…"); refresh();
        float[] samples = take; long at = takeAt; String v = voice, p = place, d = draft; LastTake.Take o = origin; boolean chosen = fromDraft || (!d.isEmpty() && words.equals(d)); int mine = generation;
        WORKER.execute(() -> {
            String error = null; int n = -1;
            try {
                org.json.JSONObject body = VoiceSamples.payload(UUID.randomUUID().toString(), at, samples, words, v, p, d, chosen, Vocabulary.entries(a),
                    Transcribe.switchedOn(a), Cleanup.switchedOn(a), Diagnostics.device(), BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", android.os.Build.MODEL, o == null ? null : o.origin());
                n = api().request("/v1/voice-samples", body).optInt("count", -1);
                Diagnostics.action("voice_sample_sent", String.format(java.util.Locale.ROOT, "%.1f s, %s, %s%s", samples.length / (float) Dictation.RATE, v, p, o == null ? "" : ", from " + o.surface));
            } catch (Exception e) { error = e.getMessage() == null ? "Couldn’t reach your Mac. Try again." : e.getMessage(); Diagnostics.error("voice_sample_send", e.getClass().getSimpleName()); }
            String failure = error; int total = n;
            main.post(() -> {
                sending = false; if (gone) return;
                if (failure != null) { status.setText(failure.startsWith("Use an HTTPS") ? "Pair your Mac in Settings › Mac companion to send samples." : failure); refresh(); return; }
                int sent = prefs.getInt(PREF_SENT, 0) + 1; prefs.edit().putInt(PREF_SENT, sent).apply();
                count.setText(VoiceSamples.count(total >= 0 ? total : sent)); Motion.confirm(send);
                if (o != null) LastTake.drop(a); // Sent: it's on the Mac now, and not offered again.
                if (mine == generation) clear();
                status.setText(o != null && onSent != null ? "Sent to your Mac." : "Sent. Ready for the next one.");
                if (o != null && onSent != null) main.postDelayed(() -> { if (!gone) onSent.run(); }, 900); // Back to what you were doing.
            });
        });
    }
    private void discard() { if (sending) return; if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; stopQuietly(r); } generation++; clear(); status.setText(""); }
    private void clear() {
        take = null; draft = ""; fromDraft = false; reference.setText(""); reference.clearFocus();
        Keyboard.hide(reference);
        pebble.setContentDescription("Record"); refresh();
    }

    /** The app went out of view: a recording in progress stops and is kept (to paste the reference from elsewhere). */
    void pause() { if (recorder != null) stop(); }
    /** The page is going away: everything is dropped. */
    void leave() {
        gone = true; main.removeCallbacks(tick);
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; stopQuietly(r); a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); }
        if (rings != null) { rings.clear(); rings = null; }
    }
    private void stopQuietly(Dictation.Recorder r) {
        main.removeCallbacks(tick); a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (rings != null) rings.stop(); pebble.setScaleX(1); pebble.setScaleY(1); pebble.setImageResource(R.drawable.ic_mic);
        WORKER.execute(r::stop);
    }

    // ---- The page ----

    /** Brings the hint, the draft and the actions in line with the state. */
    private void refresh() {
        boolean recording = recorder != null, have = take != null;
        if (!recording) { hint.setTypeface(ink.sans); hint.setTextColor(ink.soft); hint.setText(!have ? "Tap to record" : VoiceSamples.clock(take.length) + (origin != null ? " dictated " + where(origin.surface) : " recorded") + ". Tap to record again."); }
        boolean showDraft = have && !draft.isEmpty();
        if (have && !draft.isEmpty()) draftLine.setText(fromDraft ? (origin != null ? "Started from what dictation heard." : "Started from the on-device draft.") + " Fix every word that isn’t what you said."
            : (origin != null ? "Dictation heard, not checked: “" : "On-device draft, not checked: “") + draft + "”");
        else if (have && origin != null) draftLine.setText("Dictation didn’t catch anything here. Type what you said.");
        else if (!(have && draftLine.getText().toString().startsWith("Getting"))) draftLine.setText("");
        draftLine.setVisibility(draftLine.getText().length() > 0 ? View.VISIBLE : View.GONE);
        useDraft.setVisibility(showDraft && !fromDraft ? View.VISIBLE : View.GONE);
        boolean ready = have && !sending && !recording && reference.getText().toString().trim().length() > 0;
        send.setEnabled(ready); send.setAlpha(ready ? 1f : 0.45f); if (ready) ink.lift(send, 3); else send.setElevation(0); // Only pressables lift.
        discard.setVisibility(have || recording ? View.VISIBLE : View.INVISIBLE);
        pebble.setEnabled(!sending);
    }

    private void title(LinearLayout content, String text) {
        TextView t = ink.text(text, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(26), 0, ink.dp(8)); t.setAccessibilityHeading(true); content.addView(t);
    }
    /** A segmented control on a wash track (DESIGN.md: Segmented control); the choice is kept for the next sample. */
    private LinearLayout track(String[] labels, String[] values, boolean isVoice) {
        LinearLayout t = new LinearLayout(a); t.setBackground(ink.shape(ink.wash, 24, false)); t.setPadding(ink.dp(4), ink.dp(4), ink.dp(4), ink.dp(4)); t.setClipChildren(false); t.setClipToPadding(false);
        for (int i = 0; i < values.length; i++) {
            String value = values[i], label = labels[i];
            Button b = ink.link(label, () -> { if (isVoice) voice = value; else place = value; prefs.edit().putString(isVoice ? PREF_VOICE : PREF_PLACE, value).apply(); paint(t, values, isVoice ? voice : place); });
            b.setTextSize(15); b.setGravity(Gravity.CENTER); b.setPadding(0, 0, 0, 0); b.setStateListAnimator(null); Motion.pressable(b, false);
            b.setContentDescription(label + (isVoice ? " voice" : ""));
            t.addView(b, new LinearLayout.LayoutParams(0, ink.dp(44), 1));
        }
        paint(t, values, isVoice ? voice : place); return t;
    }
    private void paint(LinearLayout t, String[] values, String chosen) {
        for (int i = 0; i < values.length; i++) {
            Button b = (Button) t.getChildAt(i); boolean on = values[i].equals(chosen);
            b.setBackground(on ? ink.shape(ink.accent, 20, false) : ink.pressable(ink.shape(ink.wash, 20, false))); b.setTextColor(on ? ink.onAccent : ink.accent); b.setSelected(on);
            if (on) ink.lift(b, 2); else b.setElevation(0);
        }
    }
    /** "on the report page", for the page's lines. */
    static String where(String surface) {
        return switch (surface) { case LastTake.REPORT -> "on the report page"; case LastTake.HOME -> "on home"; case LastTake.COMPOSER -> "to the assistant"; case LastTake.KEYBOARD -> "with the voice keyboard"; default -> "with the dictation pebble"; };
    }
    private static String choice(String value, String[] allowed) { for (String v : allowed) if (v.equals(value)) return v; return allowed[0]; }
    private Api api() throws Exception { return new Api(prefs.getString("url", ""), Secrets.read(a)); }
}
