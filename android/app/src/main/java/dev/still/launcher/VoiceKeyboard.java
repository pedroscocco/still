package dev.still.launcher;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.SpannableString;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Still's voice keyboard: an input method you switch to (Android's keyboard switcher, or the globe) when you want to
 * talk instead of type. One big wave to tap, the words as you speak, stop to put them in, and T back to your own
 * keyboard. It's the same dictation as everywhere else in Still ({@link Listen}: Silero, one gain, the whole clip
 * decoded at the end, by the cloud when Better transcription is on; then {@link Vocabulary} and the optional
 * {@link Cleanup}), and the words go in through the field's own {@link InputConnection}: live words as composing text
 * where they'll land, then the final text committed once. No accessibility service, no overlay, nothing read on screen:
 * so banking apps don't count it as an app that "could control the device" (docs/notes/2026-11-30-why-banks-flag-still.md).
 *
 * <p>It never listens in password, PIN or private fields ({@link #refusal}). It reads at most one character on each
 * side of the cursor, only to space the words; it never learns from, logs or sends the field's text. Diagnostics hold
 * the app's package, lengths and timings, never words. See docs/implementation.md#voice-keyboard.
 */
public final class VoiceKeyboard extends InputMethodService {
    private enum State { IDLE, LISTENING, WAITING }
    /** Debug builds only: if this file is in the app's files directory, it plays in as the microphone (tests). */
    static final String DEBUG_WAV = "voice-keyboard.wav";
    private static final long RELEASE_AFTER_MS = 90_000, SAMPLE_BEAT_MS = 450, NOTE_MS = 2600;
    /** The panel's height above the navigation bar. */
    private static final int PANEL_DP = 248;
    /** True while the keyboard is recording, so the dictation pebble doesn't open the microphone a second time. */
    static volatile boolean listening;
    /** True while the panel is on screen: the dictation pebble stays away (it would sit on top of it). */
    static volatile boolean shown;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable release = () -> new Thread(Dictation::release, "still-release").start();
    private Ink ink; private FrameLayout root; private TextView words, status; private ImageButton talk, back, delete; private Button action;
    private Motion.Listening rings; private ValueAnimator inking, breath; private Runnable untrace = () -> {};
    private State state = State.IDLE; private Listen listen, waiting; private Runnable tidying;
    /** Bumped whenever the field goes: a transcription that finishes later lands nowhere. */
    private int session;
    private String refusal, app = "", before = "", after = "", shownWords = "";
    private boolean composing, confirmed, lost, sample; private long startedAt;
    private AudioManager.OnModeChangedListener callWatch;

    // ---- Where it listens ----

    /** Password and PIN-like words in a field's hint or label (English and Portuguese). */
    private static final Pattern SENSITIVE = Pattern.compile("\\b(password|passcode|passphrase|pin|cvv|cvc|otp|senha|token)\\b|security code|verification code|one[- ]time|card number|n[uú]mero do cart[aã]o|c[oó]digo de (seguran[cç]a|verifica[cç][aã]o)");

    /**
     * Why the keyboard won't listen in a field, or null when it will: password variations (text, visible, web, number),
     * a field that asks keyboards not to learn from it ({@code IME_FLAG_NO_PERSONALIZED_LEARNING}, incognito tabs and
     * private chats), a hint or label naming a password, PIN or card code, or anything that isn't a text field
     * (numbers, phone numbers, dates). Pure, for tests.
     */
    static String refusal(int inputType, int imeOptions, CharSequence hint, CharSequence label) {
        int cls = inputType & InputType.TYPE_MASK_CLASS, variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            || cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return "password";
        if ((imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return "private";
        if (sensitive(hint) || sensitive(label)) return "sensitive";
        if (cls != InputType.TYPE_CLASS_TEXT) return "not_text";
        return null;
    }
    static boolean sensitive(CharSequence text) { return text != null && SENSITIVE.matcher(text.toString().toLowerCase(Locale.ROOT)).find(); }
    /** What the panel says where it won't listen. */
    static String refusalText(String reason) {
        return switch (reason) {
            case "private" -> "This box asked keyboards to keep it private, so Still won’t listen here.";
            case "not_text" -> "Still dictates into text boxes, not numbers or dates.";
            default -> "Still never listens in password or PIN boxes.";
        };
    }

    /**
     * The field's Enter: its action ("Search", "Go", "Send"…), or null. None in a box of several lines (a chat box has its
     * own send button, and a new line is rarely what you mean after speaking): T brings the full keyboard for that. Pure, for tests.
     */
    static String actionLabel(int inputType, int imeOptions, CharSequence custom) {
        if ((inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT && (inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) return null;
        if ((imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return null;
        if (custom != null && custom.length() > 0) return custom.toString();
        return switch (imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_GO -> "Go"; case EditorInfo.IME_ACTION_SEARCH -> "Search"; case EditorInfo.IME_ACTION_SEND -> "Send";
            case EditorInfo.IME_ACTION_NEXT -> "Next"; case EditorInfo.IME_ACTION_DONE -> "Done"; case EditorInfo.IME_ACTION_PREVIOUS -> "Previous";
            default -> null;
        };
    }

    /** At most ~90 characters of the live words, cut at a word: the latest matter most. */
    static String tail(String text) {
        if (text.length() <= 90) return text; int cut = text.indexOf(' ', text.length() - 90); return "…" + text.substring(cut < 0 ? text.length() - 90 : cut + 1);
    }

    // ---- The input method ----

    @Override public void onCreate() { super.onCreate(); Diagnostics.init(this); }
    @Override public boolean onEvaluateFullscreenMode() { return false; } // Landscape too: the app stays in view above the panel.

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        app = info.packageName == null ? "" : info.packageName;
        refusal = refusal(info.inputType, info.imeOptions, info.hintText, info.label);
    }
    /** The field went (focus moved, the app closed): whatever was being heard or transcribed for it is dropped. */
    @Override public void onFinishInput() { drop("field"); super.onFinishInput(); }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (refusal != null) Diagnostics.action("voice_keyboard_refused", app + " " + refusal);
        if (state == State.IDLE) rest(null);
    }
    /** The panel is put away (Back, the app hid it): listening stops and drops; words already being transcribed still land. */
    @Override public void onFinishInputView(boolean finishingInput) {
        if (state == State.LISTENING) cancel("hidden");
        super.onFinishInputView(finishingInput);
    }
    @Override public void onWindowShown() { super.onWindowShown(); shown = true; }
    @Override public void onWindowHidden() { shown = false; handler.removeCallbacks(release); handler.postDelayed(release, RELEASE_AFTER_MS); super.onWindowHidden(); }
    @Override public void onDestroy() { drop("destroyed"); shown = false; untrace.run(); handler.removeCallbacksAndMessages(null); new Thread(Dictation::release, "still-release").start(); super.onDestroy(); }

    /**
     * The app took the composing words as typed text while we were still working on them (a tap elsewhere in the box,
     * the app resetting it): the final text mustn't be typed a second time.
     */
    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (!composing) return;
        if (candidatesStart >= 0) confirmed = true; else if (confirmed) lost = true;
    }

    // ---- The panel ----

    @Override public View onCreateInputView() {
        if (state != State.IDLE) { clearComposing(); drop("rebuilt"); } // A theme change mid-dictation: let it go rather than keep a recording the new panel doesn't show.
        untrace.run(); ink = new Ink(this); // Built afresh on a theme change: the panel follows Still's Light, Dark or System.
        fading = false; root = new FrameLayout(this); root.setBackgroundColor(ink.paper); root.setClipChildren(false); root.setClipToPadding(false);
        root.setMinimumHeight(ink.dp(PANEL_DP)); // Fixed: the app above never shifts as words come and go.
        root.setOnApplyWindowInsetsListener((v, insets) -> { // The navigation bar (and its keyboard switcher) sits under the panel, not in it.
            int bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom; v.setPadding(0, 0, 0, bottom); v.setMinimumHeight(ink.dp(PANEL_DP) + bottom); return insets; });

        View edge = new View(this); edge.setBackgroundColor(ink.rule); root.addView(edge, new FrameLayout.LayoutParams(-1, Math.max(1, ink.dp(1)), Gravity.TOP)); // A hairline where the panel meets the app (over Still's own paper it would otherwise blend in).

        LinearLayout top = new LinearLayout(this); top.setOrientation(LinearLayout.VERTICAL); top.setGravity(Gravity.CENTER_HORIZONTAL);
        words = ink.text("", 20, ink.soft, ink.casual); words.setGravity(Gravity.CENTER); words.setMaxLines(2); words.setMinLines(2); words.setLineSpacing(0, 1.05f);
        words.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // "Listening", "Transcribing", what went wrong; never the words themselves (they're in the field).
        status = ink.text("", 14, ink.soft, ink.sans); status.setGravity(Gravity.CENTER); status.setSingleLine(true);
        top.addView(words, new LinearLayout.LayoutParams(-1, -2)); top.addView(status, new LinearLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP); topLp.setMargins(ink.dp(32), ink.dp(36), ink.dp(32), 0); // Under the action link's row.
        root.addView(top, topLp);

        action = ink.link("", this::editorAction); action.setPadding(ink.dp(12), 0, ink.dp(12), 0); action.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams actionLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END); actionLp.setMargins(0, 0, ink.dp(12), 0);
        root.addView(action, actionLp);

        talk = ink.pebble(R.drawable.ic_wave, "Talk", true, this::talkPressed); int p = ink.dp(23); talk.setPadding(p, p, p, p);
        talk.setOnLongClickListener(v -> { if (state != State.LISTENING) return false; sample = true; Diagnostics.action("voice_keyboard_sample_hold", ""); stop(); return true; }); // Hold stop: the words land, then the sample page.
        FrameLayout.LayoutParams talkLp = new FrameLayout.LayoutParams(ink.dp(76), ink.dp(76), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); talkLp.bottomMargin = ink.dp(22);
        root.addView(talk, talkLp);

        back = ink.pebble(R.drawable.ic_type, "Back to your keyboard", false, this::backToKeyboard); side(back, Gravity.START);
        back.setOnLongClickListener(v -> { picker(); return true; }); // Hold T: Android's list of keyboards.
        delete = ink.pebble(R.drawable.ic_backspace, "Delete", false, this::deletePressed); side(delete, Gravity.END);
        delete.setOnLongClickListener(v -> { if (state != State.IDLE) return false; repeatDelete.run(); return true; });

        untrace = Motion.trace(root, new String[]{"keyboard_top", "keyboard_words_alpha", "keyboard_talk_scale"}, new java.util.function.IntSupplier[]{ // check-motion: the panel arriving with the system's slide, the words, the talk pebble.
            () -> { int[] at = new int[2]; root.getLocationOnScreen(at); return at[1]; }, () -> Math.round(words.getAlpha() * 1000), () -> Math.round(talk.getScaleX() * 1000)});
        rest(null);
        return root;
    }
    private void side(ImageButton b, int gravity) {
        int p = ink.dp(15); b.setPadding(p, p, p, p);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ink.dp(52), ink.dp(52), Gravity.BOTTOM | gravity); lp.bottomMargin = ink.dp(34); lp.setMarginStart(ink.dp(28)); lp.setMarginEnd(ink.dp(28));
        root.addView(b, lp);
    }

    /** At rest: what the wave will do here, or why it won't, in the words' place. {@code note} shows for a moment first. */
    private void rest(String note) {
        if (root == null) return;
        state = State.IDLE; listening = false; stopBreath();
        EditorInfo info = getCurrentInputEditorInfo();
        String label = refusal == null && info != null ? actionLabel(info.inputType, info.imeOptions, info.actionLabel) : null;
        action.setText(label == null ? "" : label); action.setVisibility(label == null ? View.GONE : View.VISIBLE);
        boolean ready = Dictation.ready(this) || debugAudio() != null, mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED || debugAudio() != null;
        talk.setEnabled(refusal == null); talk.setAlpha(refusal == null ? 1 : 0.35f); talk.setContentDescription(!ready ? "Get the speech model in Still’s settings" : !mic ? "Allow the microphone" : "Talk");
        ink.paintPebble(back, refusal != null); // Where Still won't listen, T is the way on.
        String line = refusal != null ? refusalText(refusal) : !ready ? "Still’s speech model isn’t on this phone yet." : !mic ? "Still needs the microphone to hear you." : "Tap the wave and speak.";
        String under = refusal != null ? "Tap T for your keyboard." : !ready ? "Tap the wave to get it in Still’s settings." : !mic ? "Tap the wave to allow it." : "";
        show(note != null ? note : line, ink.soft); status.setText(note != null ? "" : under);
        if (note != null) { String n = note; handler.postDelayed(() -> { if (state == State.IDLE && root != null && n.contentEquals(words.getText())) rest(null); }, NOTE_MS); }
    }

    /** The words' line changes softly: a quick fade out, the new text, a settle in (at once with Remove animations). */
    private void show(String text, int color) {
        if (inking != null) { inking.cancel(); inking = null; } shownWords = "";
        landing = text; landingColor = color; // A change mid-fade only changes what lands: one fade, never two in a row.
        if (fading) return;
        if (text.contentEquals(words.getText()) && words.getCurrentTextColor() == color && words.getAlpha() == 1) return;
        if (!Motion.on() || !words.isAttachedToWindow()) { words.animate().cancel(); words.setText(text); words.setTextColor(color); words.setAlpha(1); return; }
        TextView view = words; view.animate().cancel();
        if (view.getAlpha() < 1) { land(view); return; } // Already fading in: the new words take over and settle from here.
        fading = true;
        view.animate().alpha(0).setDuration(120).setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f)).withEndAction(() -> { fading = false; if (view == words) land(view); }).start();
    }
    private String landing = ""; private int landingColor; private boolean fading;
    private void land(TextView view) {
        view.setText(landing); view.setTextColor(landingColor); view.animate().alpha(1).setDuration(240).setInterpolator(Motion.SETTLE).start();
    }

    /** The live words in the panel: the newest ink in, as on home. */
    private void heardWords(String text) {
        String shown = tail(text), old = shownWords;
        if (old.isEmpty()) { // First words: "Listening…" may still be fading; they settle in from wherever it is, never snap.
            words.animate().cancel(); fading = false; words.setTextColor(ink.ink);
            if (Motion.on() && words.getAlpha() < 1) words.animate().alpha(1).setDuration(240).setInterpolator(Motion.SETTLE).start(); else words.setAlpha(1);
        }
        shownWords = shown;
        int same = 0; while (same < old.length() && same < shown.length() && old.charAt(same) == shown.charAt(same)) same++;
        if (!Motion.on() || same >= shown.length()) { words.setText(shown); words.setTextColor(ink.ink); return; }
        if (inking != null) inking.cancel();
        int from = same; ValueAnimator a = ValueAnimator.ofFloat(0.25f, 1f); a.setDuration(420); a.setInterpolator(Motion.SETTLE); inking = a;
        a.addUpdateListener(v -> { SpannableString styled = new SpannableString(shown);
            styled.setSpan(new android.text.style.ForegroundColorSpan(Ink.alpha(ink.ink, (float) v.getAnimatedValue())), from, shown.length(), 0); words.setText(styled); });
        a.start();
    }

    /** A pebble's mark changes in place: a quick dip, the new mark, back up (as on home). */
    private void swap(ImageButton b, int icon, boolean filled, String description) { swap(b, icon, filled, description, null); }
    /** {@code then} runs once the pebble is back at rest (the listening pulse starts there, so two things never drive its scale at once). */
    private void swap(ImageButton b, int icon, boolean filled, String description, Runnable then) {
        b.setContentDescription(description);
        Runnable change = () -> { b.setImageResource(icon); ink.paintPebble(b, filled); };
        b.animate().cancel();
        if (!Motion.on()) { change.run(); b.setScaleX(1); b.setScaleY(1); if (then != null) then.run(); return; }
        b.animate().scaleX(0.86f).scaleY(0.86f).setDuration(110).setInterpolator(Motion.GIVE).withEndAction(() -> { change.run();
            b.animate().scaleX(1).scaleY(1).setDuration(320).setInterpolator(Motion.SPRING).withEndAction(then).start(); }).start();
    }
    private void breathe(String text) {
        if (breath != null && text != null) { status.setText(text); return; } // "Transcribing…" becomes "Tidying up…" in the same breath: one wait.
        stopBreath(); status.setText(text); breath = Motion.breathe(status, 0.5f, 1f);
    }
    private void stopBreath() { Motion.stop(breath); breath = null; if (status != null) status.setAlpha(1); }

    // ---- Talking ----

    private File debugAudio() { if (!BuildConfig.DEBUG) return null; File f = new File(getFilesDir(), DEBUG_WAV); return f.exists() ? f : null; }

    /** The wave: listen. While listening it's stop (the words go in). Where something's missing, it goes to fix it. */
    private void talkPressed() {
        if (state == State.LISTENING) { stop(); return; }
        if (state != State.IDLE || refusal != null) return;
        File fake = debugAudio();
        if (!Dictation.ready(this) && fake == null) { Diagnostics.action("voice_keyboard_no_model", ""); openStill(); return; }
        if (fake == null && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { Diagnostics.action("voice_keyboard_no_mic", ""); MicActivity.open(this); return; }
        if (BlockWatch.inCall(this)) { rest("Not during a call."); return; }
        if (DictateService.listening) { rest("Your dictation pebble is listening."); return; }
        InputConnection ic = getCurrentInputConnection(); if (ic == null) return;
        CharSequence b = ic.getTextBeforeCursor(1, 0), a = ic.getTextAfterCursor(1, 0); // One character each side, only to space the words.
        before = b == null ? "" : b.toString(); after = a == null ? "" : a.toString();
        Motion.Listening r = new Motion.Listening(talk, ink.accent, ink.dp(26), ink.dp(30), ink.dp(2f));
        Dictation.Recorder recorder;
        try { recorder = fake != null ? new Dictation.Recorder(Dictation.readWav(fake), r::level) : new Dictation.Recorder(r::level); }
        catch (Exception e) { Diagnostics.error("voice_keyboard_mic", e); rest("The microphone isn’t available."); return; }
        handler.removeCallbacks(release); LastTake.drop(this); if (tidying != null) { tidying.run(); tidying = null; }
        state = State.LISTENING; listening = true; composing = false; confirmed = false; lost = false; sample = false; startedAt = System.currentTimeMillis(); int mine = session;
        listen = new Listen(this, recorder, "voice_keyboard", new Listen.Ui() {
            public void ready() { if (state == State.LISTENING && session == mine && shownWords.isEmpty()) show("Listening…", ink.soft); }
            public void words(String text) { if (state == State.LISTENING && session == mine) heard(text); }
            public void full() { if (state == State.LISTENING && session == mine) stop(); } // Two minutes: as if you'd tapped stop.
        });
        rings = r;
        swap(talk, R.drawable.ic_stop, true, "Stop and put the words in", () -> { if (rings == r && state == State.LISTENING) r.start(); }); // The rings spread once stop has settled.
        swap(delete, R.drawable.ic_close, false, "Throw this away");
        action.setVisibility(View.GONE); status.setText("");
        show(Dictation.loaded() ? "Listening…" : "Getting ready…", ink.soft);
        watchCalls();
        Diagnostics.action("voice_keyboard_listen", app + (fake != null ? " debug audio" : ""));
    }
    /** Everything heard so far: in the panel, and in the field as composing text where it will land. */
    private void heard(String text) {
        heardWords(text); if (status.getText().length() == 0) status.setText("Tap stop when you’re done.");
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && !lost) { ic.setComposingText(DictateService.join(before, text, ""), 1); composing = true; }
    }
    /** Stop: the whole clip is transcribed (and tidied when that's on), and the words go in once. */
    private void stop() {
        Listen l = listen; if (l == null) return; listen = null; waiting = l; state = State.WAITING; listening = false; endListening();
        swap(talk, R.drawable.ic_wave, true, "Transcribing"); talk.setEnabled(false); delete.setEnabled(false);
        breathe("Transcribing…"); int mine = session; boolean keep = sample;
        l.finish(raw -> {
            waiting = null; if (session != mine || state != State.WAITING) return;
            String heard = Vocabulary.apply(this, raw); // The vocabulary pass, right after speech-to-text (Cleanup runs it again after tidying).
            if (heard == null) { clearComposing(); settle("Couldn’t transcribe that. Try again."); return; }
            if (heard.isEmpty()) { clearComposing(); settle("Didn’t catch anything."); return; }
            if (!Cleanup.enabled(this)) { land(heard, heard, false, keep); return; }
            breathe("Tidying up…");
            // Only the dictated words go: the field belongs to another app, so none of its text is sent (as with the pebble).
            tidying = Cleanup.run(this, heard, "", "", (text, cleaned) -> { tidying = null; if (session == mine && state == State.WAITING) land(text.trim(), heard, cleaned, keep); });
        });
    }
    /** The final words replace the live ones in one change, spaced from their neighbours. */
    private void land(String text, String raw, boolean cleaned, boolean keep) {
        InputConnection ic = getCurrentInputConnection(); String method;
        if (ic == null || lost) { copy(text); method = ic == null ? "copied (no field)" : "copied (box changed)"; }
        else { ic.commitText(DictateService.join(before, text, after), 1); method = "commit"; }
        composing = false;
        Diagnostics.action("voice_keyboard_insert", String.format(Locale.ROOT, "%s %s, %d chars, %d ms%s", app, method, text.length(), System.currentTimeMillis() - startedAt, cleaned && !text.equals(raw) ? ", tidied" : ""));
        settle(method.startsWith("copied") ? "The text box changed meanwhile. Your words are copied." : cleaned && !text.equals(raw) ? "Tidied up." : null);
        if (keep) handler.postDelayed(() -> SampleActivity.open(this, LastTake.KEYBOARD), SAMPLE_BEAT_MS); // The words are in; then the sample page over the app.
    }
    private void settle(String note) {
        talk.setEnabled(true); delete.setEnabled(true); swap(delete, R.drawable.ic_backspace, false, "Delete");
        handler.removeCallbacks(release); handler.postDelayed(release, RELEASE_AFTER_MS); // ~700 MB; dropped once dictation has gone quiet for a while.
        rest(note);
    }
    /** X: the recording and the live words go; nothing is typed. */
    private void cancel(String why) {
        Listen l = listen; if (l == null) return; listen = null; l.cancel(); clearComposing(); endListening();
        Diagnostics.action("voice_keyboard_cancel", app + " " + why);
        swap(talk, R.drawable.ic_wave, true, "Talk"); settle(null);
    }
    /** Drops whatever is in flight, silently (the field went). */
    private void drop(String why) {
        session++;
        if (listen != null) { listen.cancel(); listen = null; Diagnostics.action("voice_keyboard_cancel", app + " " + why); }
        if (waiting != null) { waiting.cancel(); waiting = null; }
        if (tidying != null) { tidying.run(); tidying = null; }
        if (state != State.IDLE) { endListening(); if (talk != null) { talk.animate().cancel(); talk.setImageResource(R.drawable.ic_wave); ink.paintPebble(talk, true); talk.setEnabled(true); delete.setImageResource(R.drawable.ic_backspace); delete.setEnabled(true); } }
        state = State.IDLE; listening = false; composing = false; lost = false;
    }
    private void endListening() {
        unwatchCalls(); if (rings != null) { rings.stop(); rings = null; }
        if (talk != null) { talk.setScaleX(1); talk.setScaleY(1); }
    }
    private void clearComposing() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && composing && !lost) { ic.setComposingText("", 1); ic.finishComposingText(); }
        composing = false;
    }

    // ---- The other keys ----

    /** T: back to the keyboard you came from; with none to go back to, Android's list of keyboards. Listening, it lets go first. */
    private void backToKeyboard() {
        if (state == State.LISTENING) cancel("keyboard");
        Diagnostics.action("voice_keyboard_back", "");
        if (!switchToPreviousInputMethod()) picker();
    }
    private void picker() { InputMethodManager imm = getSystemService(InputMethodManager.class); if (imm != null) imm.showInputMethodPicker(); }
    /** ⌫ deletes one character (or the selection); while listening the same key is X, which throws the recording away. */
    private void deletePressed() {
        if (state == State.LISTENING) { cancel("x"); return; }
        if (state == State.IDLE) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
    }
    private final Runnable repeatDelete = new Runnable() { @Override public void run() {
        if (delete == null || !delete.isPressed() || state != State.IDLE) return;
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL); handler.postDelayed(this, 60);
    } };
    /** The field's Enter: its own action (Search, Go, Send…). */
    private void editorAction() {
        if (state != State.IDLE) return;
        EditorInfo info = getCurrentInputEditorInfo(); InputConnection ic = getCurrentInputConnection(); if (info == null || ic == null) return;
        int id = info.actionId != 0 ? info.actionId : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        if (!ic.performEditorAction(id)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    /** Still's settings, where the speech model downloads. */
    private void openStill() {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("still://settings"), this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private void copy(String text) {
        try { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Dictation", text)); }
        catch (RuntimeException e) { Diagnostics.error("voice_keyboard_clipboard", e); }
    }
    /** A call (ringing or answered) takes the microphone: listening lets go. */
    private void watchCalls() {
        AudioManager audio = getSystemService(AudioManager.class); if (audio == null) return;
        callWatch = mode -> { if (BlockWatch.callMode(mode)) handler.post(() -> cancel("call")); };
        audio.addOnModeChangedListener(getMainExecutor(), callWatch);
    }
    private void unwatchCalls() {
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio != null && callWatch != null) audio.removeOnModeChangedListener(callWatch); callWatch = null;
    }

    // ---- Settings (in Still's Dictation panel) ----

    static String id(Context c) { return new ComponentName(c, VoiceKeyboard.class).flattenToShortString(); }
    /** Whether it's turned on in Android's keyboard list. */
    static boolean enabled(Context c) {
        InputMethodManager imm = c.getSystemService(InputMethodManager.class); if (imm == null) return false;
        for (InputMethodInfo info : imm.getEnabledInputMethodList()) if (info.getPackageName().equals(c.getPackageName()) && info.getServiceName().equals(VoiceKeyboard.class.getName())) return true;
        return false;
    }

    /**
     * Adds "Voice keyboard" to the Dictation panel: what it is, why it's the one to use (banking apps don't mind it), the
     * steps to turn it on in Android's keyboard settings, and how to switch to it. Comes back from Android's settings
     * refreshed in place.
     */
    static void settingsRows(android.app.Activity activity, Ink ink, LinearLayout panel) {
        TextView title = ink.text("Voice keyboard", 17, ink.ink, ink.medium); title.setPadding(0, ink.dp(14), 0, 0); panel.addView(title);
        TextView about = ink.text("", 15, ink.soft, ink.sans); panel.addView(about);
        LinearLayout rows = new LinearLayout(activity); rows.setOrientation(LinearLayout.VERTICAL); panel.addView(rows);
        Runnable refresh = () -> {
            boolean on = enabled(activity), mic = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            about.setText(on ? "On. While you’re typing in any app, tap the keyboard button at the bottom corner of the screen and choose Still voice. Tap the wave, speak, then tap stop: your words go in where you’re typing. T takes you back to your own keyboard."
                : "The best way to dictate in other apps. Switch to Still’s voice keyboard while you’re typing, tap the wave and speak, and your words go in where you’re typing. It doesn’t use accessibility, so banking apps like Nubank don’t object to it, and it never listens in password boxes.");
            rows.removeAllViews();
            if (!mic) rows.addView(ink.link("Allow the microphone", () -> activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7)));
            if (!on) {
                rows.addView(ink.text("1. Open Android’s keyboard list and turn on Still voice.\n2. While typing anywhere, tap the keyboard button at the bottom corner of the screen and choose Still voice.\n3. T on Still’s keyboard brings your own keyboard back.", 14, ink.soft, ink.sans));
                rows.addView(ink.link("Open Android’s keyboard list", () -> { Diagnostics.action("voice_keyboard_setup", ""); activity.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); }));
            } else {
                EditText trial = ink.field("Try it here", true); trial.setSingleLine(false); trial.setMinLines(2); trial.setGravity(Gravity.TOP); // Never saved: a place to practise switching.
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, ink.dp(8), 0, ink.dp(2)); rows.addView(trial, lp);
                rows.addView(ink.link("Switch keyboard", () -> {
                    trial.requestFocus(); InputMethodManager imm = activity.getSystemService(InputMethodManager.class);
                    if (imm != null) { imm.showSoftInput(trial, 0); imm.showInputMethodPicker(); }
                }));
                rows.addView(ink.link("Android’s keyboard list", () -> activity.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
            }
        };
        refresh.run();
        boolean[] was = {enabled(activity), activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED};
        panel.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { // Back from Android's settings or a permission dialog: refreshed in place.
            if (!focused || !panel.isAttachedToWindow()) return;
            boolean now = enabled(activity), mic = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            if (now == was[0] && mic == was[1]) return; // Unchanged (back from the keyboard picker): the trial field keeps its words.
            if (now != was[0]) Diagnostics.action("voice_keyboard_" + (now ? "on" : "off"), "");
            was[0] = now; was[1] = mic; refresh.run();
        });
    }
}
