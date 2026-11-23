package dev.still.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.text.InputType;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Shake-to-report: a note first (typed or dictated), and the screenshot taken before this opened, waiting as a
 * thumbnail. Tapped, it grows to fill the page with the markup tools, and Done (or Back) shrinks it back so the words
 * have the room again. The screenshot is sent only if it was marked: an unmarked one stays on the phone.
 */
final class ReportDialog extends Dialog {
    /** Every report from this page has the same kind; the note says what it is. (Older builds sent bug, request, design or other.) */
    static final String KIND = "report";
    static final int ASK_MIC = 3;
    private static final long MORPH_MS = 300;
    private final Activity activity; private final Bitmap shot; private final String page; private final Consumer<String> toast; private final Runnable offerDownload;
    private final Ink ink; private boolean expanded = false;
    private LinearLayout root, writing, marking, tray; private FrameLayout body, thumb; private TextView trayTitle, trayNote;
    private int bars, room, reserve; private android.animation.ValueAnimator morph; private Runnable untrace = () -> {}, untraceTalk = () -> {}, dropReserve;
    private Markup markup; private EditText note; private TextView status; private ImageButton talk; private Dictation.Recorder recorder; private Listen listen; private boolean transcribing; private Runnable tidying; private Motion.Listening rings; private android.animation.ValueAnimator breath;
    private final List<String> dictated = new ArrayList<>(); // Each dictation's final words as they landed, for learned corrections (Corrections).
    /** sampleAfter: the stop button was held, so the take opens as a voice sample once its words land. */
    private String dictatedBefore = ""; private boolean keyboardOnce, sampleAfter; private final android.window.OnBackInvokedCallback foldBack = this::fold;

    /** {@code offerDownload} is the assistant's speech-model prompt; MainActivity forwards download progress and the mic permission result. */
    ReportDialog(Activity activity, Bitmap shot, String page, Consumer<String> toast, Runnable offerDownload) {
        super(activity, R.style.AppTheme); ink = new Ink(activity);
        this.activity = activity; this.shot = shot; this.page = page; this.toast = toast; this.offerDownload = offerDownload;
    }
    private int dp(float n) { return ink.dp(n); }
    private Button button(String title, Runnable action) { Button b = ink.link(title, action); b.setGravity(Gravity.CENTER); b.setPadding(dp(12), 0, dp(12), 0); return b; }
    /** The assistant's pebble mic: tonal while idle, filled with a stop icon while listening. */
    private void styleTalk(boolean listening) {
        ink.paintPebble(talk, listening);
        talk.setImageResource(listening ? R.drawable.ic_stop : R.drawable.ic_mic); talk.setContentDescription(listening ? "Stop dictating" : "Dictate");
    }
    /** Changes of layout ease in place (and simply happen with animations off). */
    private void ease() { if (body != null && Motion.on()) android.transition.TransitionManager.beginDelayedTransition(body, new android.transition.AutoTransition().setDuration(220).setInterpolator(Motion.SETTLE)); }

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        Context c = getContext(); Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); // The keyboard is raised by hand (showKeyboard), so dictation and marking can keep it down. window.setStatusBarColor(ink.paper); window.setNavigationBarColor(ink.paper);
        root = new LinearLayout(c); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper); root.setClipChildren(false); root.setClipToPadding(false);
        // The page sits inside the system bars; only the words make room for the keyboard (see keyboardRoom), so the
        // screenshot, open for marking, never moves with the keyboard leaving or coming back.
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var b = insets.getInsets(WindowInsets.Type.systemBars()); bars = b.bottom;
            view.setPadding(dp(20) + b.left, dp(8) + b.top, dp(20) + b.right, dp(10) + b.bottom);
            room = Math.max(0, insets.getInsets(WindowInsets.Type.ime()).bottom - b.bottom); keyboardRoom(); return insets;
        });

        LinearLayout header = new LinearLayout(c); header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ink.text("Report", 30, ink.ink, ink.casual); title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); header.addView(button("Cancel", this::dismiss)); root.addView(header);

        // Writing: the note takes the page; under it the screenshot's thumbnail, the status line and one row of controls.
        body = new FrameLayout(c); body.setClipChildren(false);
        writing = new LinearLayout(c); writing.setOrientation(LinearLayout.VERTICAL); writing.setClipChildren(false); writing.setClipToPadding(false);
        note = ink.field("What happened, or what should change?", false);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); note.setGravity(Gravity.TOP | Gravity.START);
        note.setVerticalScrollBarEnabled(true); note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12000)});
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, 0, 1); nl.setMargins(0, dp(6), 0, 0); writing.addView(note, nl);

        tray = new LinearLayout(c); tray.setGravity(Gravity.CENTER_VERTICAL);
        if (shot != null) {
            markup = new Markup(c, shot, ink.marker, ink.rule, dp(16)); markup.setContentDescription("Screenshot. Draw to mark it.");
            thumb = new FrameLayout(c); thumb.setContentDescription("Screenshot. Tap to mark it."); thumb.setOnClickListener(v -> unfold());
            thumb.setForeground(ink.pressable(ink.shape(android.graphics.Color.TRANSPARENT, 10, false)));
            int high = dp(104); tray.addView(thumb, new LinearLayout.LayoutParams(Math.round(high * shot.getWidth() / (float) shot.getHeight()), high));
            LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(14), 0, 0, 0);
            trayTitle = ink.text("", 16, ink.ink, ink.sans); words.addView(trayTitle); trayNote = ink.text("", 14, ink.soft, ink.sans); trayNote.setPadding(0, 0, 0, 0); words.addView(trayNote);
            words.setOnClickListener(v -> unfold()); words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tray.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.setMargins(0, dp(12), 0, 0); writing.addView(tray, tl);
            placeThumb(); paintTray();
        }

        status = ink.text("", 14, ink.soft, ink.sans); status.setVisibility(View.GONE); writing.addView(status);
        Corrections.Pair offer = Corrections.offer(c); // A correction seen twice in what you sent: Add puts it in the vocabulary.
        if (offer != null) {
            View[] row = new View[1];
            row[0] = Corrections.offerView(c, ink, offer, true, added -> { ease(); row[0].setVisibility(View.GONE); if (added) status("Added to your vocabulary."); });
            writing.addView(row[0]);
        }

        LinearLayout controls = new LinearLayout(c); controls.setGravity(Gravity.CENTER_VERTICAL); controls.setClipChildren(false); controls.setPadding(0, dp(8), 0, 0);
        controls.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        talk = new ImageButton(c); talk.setScaleType(ImageView.ScaleType.CENTER_INSIDE); talk.setPadding(dp(13), dp(13), dp(13), dp(13)); styleTalk(false);
        talk.setOnClickListener(v -> toggleDictation()); Motion.pressable(talk, true);
        talk.setOnLongClickListener(v -> { if (recorder == null || transcribing) return false; sampleAfter = true; stopDictation(true); return true; }); // Hold stop: stop, and make what you said a voice sample.
        LinearLayout.LayoutParams talkSize = new LinearLayout.LayoutParams(dp(50), dp(50)); talkSize.setMargins(dp(8), 0, dp(10), 0); controls.addView(talk, talkSize);
        Button send = ink.pill("Send", true, () -> {}); send.setMinWidth(dp(84)); send.setMinimumWidth(dp(84)); send.setPadding(dp(18), 0, dp(18), 0);
        controls.addView(send, new LinearLayout.LayoutParams(-2, dp(50))); writing.addView(controls);
        send.setOnClickListener(v -> {
            String text = note.getText().toString().trim();
            if (text.isEmpty()) { note.setError("Add a short note."); return; }
            if (recorder != null || transcribing) { status("Wait for the words to land, then send."); return; }
            send.setEnabled(false); submit(text);
        });
        body.addView(writing, new FrameLayout.LayoutParams(-1, -1));

        // Marking: the screenshot fills the page, the tools under it; Done folds it back into the thumbnail.
        marking = new LinearLayout(c); marking.setOrientation(LinearLayout.VERTICAL); marking.setVisibility(View.GONE);
        if (markup != null) {
            LinearLayout tools = new LinearLayout(c); tools.setGravity(Gravity.CENTER_VERTICAL);
            Button pen = button("Pen", () -> {}), circle = button("Circle", () -> {});
            Runnable paintTools = () -> { // The chosen tool is a small tonal pill.
                pen.setTextColor(markup.circle ? ink.soft : ink.accent); circle.setTextColor(markup.circle ? ink.accent : ink.soft);
                pen.setBackground(markup.circle ? null : ink.shape(ink.wash, 20, false)); circle.setBackground(markup.circle ? ink.shape(ink.wash, 20, false) : null); };
            pen.setOnClickListener(v -> { markup.circle = false; paintTools.run(); }); circle.setOnClickListener(v -> { markup.circle = true; paintTools.run(); });
            paintTools.run(); tools.addView(pen); tools.addView(circle); tools.addView(button("Undo", () -> { markup.undo(); paintTray(); }));
            tools.addView(button("Clear", () -> { markup.clear(); paintTray(); })); // No marks: the screenshot stays on the phone.
            tools.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            Button done = ink.pill("Done", false, this::fold); done.setMinWidth(dp(84)); done.setMinimumWidth(dp(84)); tools.addView(done, new LinearLayout.LayoutParams(-2, dp(50)));
            tools.setPadding(0, dp(10), 0, 0); marking.addView(tools);
        }
        body.addView(marking, new FrameLayout.LayoutParams(-1, -1));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override public WindowInsets onProgress(WindowInsets insets, List<WindowInsetsAnimation> running) { imeNow = insets.getInsets(WindowInsets.Type.ime()).bottom; return insets; }
            @Override public void onEnd(WindowInsetsAnimation animation) { WindowInsets now = root.getRootWindowInsets(); if (now != null) imeNow = now.getInsets(WindowInsets.Type.ime()).bottom; }
        });
        setContentView(root); root.requestApplyInsets(); note.requestFocus(); // The words come first: the keyboard rises once the window has focus (onStart, Keyboard).
    }

    /**
     * The keyboard comes up with the page, once: asked as the dialog starts, raised by {@link Keyboard} when its window
     * gains focus (a shake or the report button, from any screen). Later focus changes (the mic permission, the
     * speech-model offer) leave it alone.
     */
    @Override protected void onStart() {
        super.onStart();
        if (!keyboardOnce) { keyboardOnce = true; showKeyboard(); } // Keyboard waits for the window's focus, and checks the keyboard really came.
    }
    /** Focuses the note and raises the keyboard, unless the screenshot is open for marking or dictation is running. */
    private void showKeyboard() {
        if (expanded || recorder != null || transcribing || !note.isEnabled()) return;
        note.setSelection(note.length()); Keyboard.show(note, "report");
        Diagnostics.action("report_keyboard", "shown"); // Asked for; if it doesn't come, Keyboard logs ime_show_failed.
    }

    // ---- Screenshot: a thumbnail while writing, the whole page while marking; sent only if marked. ----

    private void paintTray() {
        if (trayNote == null) return; boolean marked = markup.hasMarks();
        trayTitle.setText(marked ? "Marked · will be sent" : "Screenshot");
        trayNote.setText(marked ? "Tap to change it or clear the marks." : "Tap to mark it up. Only sent if marked.");
        thumb.setContentDescription(marked ? "Screenshot, marked, will be sent. Tap to change it." : "Screenshot. Tap to mark it.");
    }
    private void placeThumb() {
        if (markup.getParent() instanceof ViewGroup g) g.removeView(markup);
        markup.corner(dp(10)); markup.setEnabled(false); markup.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); thumb.addView(markup, new FrameLayout.LayoutParams(-1, -1));
    }
    /**
     * The room the words keep for the keyboard, under the controls. Folding back from marking reserves the keyboard's
     * last height before it rises (it rises with the words), so the thumbnail lands once where it will stay.
     */
    private void keyboardRoom() {
        if (writing == null) return;
        if (room > 0) lastRoom = room;
        if (reserve > 0 && room >= reserve) { reserve = 0; if (dropReserve != null) { root.removeCallbacks(dropReserve); dropReserve = null; } }
        int bottom = Math.max(room, reserve); if (writing.getPaddingBottom() != bottom) writing.setPadding(0, 0, 0, bottom);
    }
    private int lastRoom, imeNow;
    private void unfold() {
        if (markup == null || expanded || morph != null) return;
        RectF from = markup.boxIn(root); float fromCorner = dp(10);
        expanded = true; Keyboard.hide(note); note.clearFocus();
        thumb.removeView(markup); markup.corner(dp(16)); markup.setEnabled(true); markup.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, 0, 1); ml.setMargins(0, dp(6), 0, 0); marking.addView(markup, 0, ml);
        marking.setVisibility(View.VISIBLE);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, foldBack);
        Diagnostics.action("report_screenshot", "open");
        morph(from, fromCorner, dp(16), marking, writing, null);
    }
    private void fold() {
        if (!expanded) return;
        if (morph != null) morph.end();
        RectF from = markup.boxIn(root);
        expanded = false; getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(foldBack);
        // The keyboard comes back with the words: keep its room now, so the thumbnail is placed where it will rest.
        if (note.isEnabled() && recorder == null && !transcribing && lastRoom > 0) {
            reserve = lastRoom; keyboardRoom();
            dropReserve = () -> { dropReserve = null; if (reserve > 0) { reserve = 0; ease(); keyboardRoom(); } }; // No keyboard came (a hardware one): give the room back.
            root.postDelayed(dropReserve, 1000);
        }
        placeThumb(); paintTray(); writing.setVisibility(View.VISIBLE);
        Diagnostics.action("report_screenshot", markup.hasMarks() ? "marked" : "unmarked");
        morph(from, dp(16), dp(10), writing, marking, () -> note.post(this::showKeyboard));
        if (!Motion.on()) note.post(this::showKeyboard);
    }
    /**
     * One motion between the thumbnail and the page: the screenshot itself is drawn on the page's overlay, moving from
     * where it was to where its view now is (read every frame), decelerating to rest; the page it leaves fades out
     * under it and the one it lands on fades in. Without animations it simply swaps.
     */
    private void morph(RectF from, float fromCorner, float toCorner, View arriving, View leaving, Runnable started) {
        if (!Motion.on()) { leaving.setVisibility(View.GONE); arriving.setAlpha(1); leaving.setAlpha(1); return; }
        markup.setAlpha(0); arriving.setAlpha(0);
        RectF at = new RectF(from); float[] corner = {fromCorner};
        android.graphics.drawable.Drawable ghost = new android.graphics.drawable.Drawable() {
            @Override public void draw(Canvas canvas) { markup.drawAt(canvas, at, corner[0]); }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
        ghost.setBounds(0, 0, root.getWidth(), root.getHeight()); root.getOverlay().add(ghost);
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1); morph = a;
        a.setDuration(MORPH_MS); a.setInterpolator(Motion.SETTLE);
        a.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue(), f = v.getAnimatedFraction();
            if (markup.getWidth() > 0) { RectF to = markup.boxIn(root); at.set(lerp(from.left, to.left, t), lerp(from.top, to.top, t), lerp(from.right, to.right, t), lerp(from.bottom, to.bottom, t)); }
            corner[0] = lerp(fromCorner, toCorner, t);
            leaving.setAlpha(Math.max(0, 1 - f / 0.45f)); arriving.setAlpha(Math.max(0, (f - 0.35f) / 0.65f));
            ghost.invalidateSelf();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animator) {
                morph = null; root.getOverlay().remove(ghost); markup.setAlpha(1); arriving.setAlpha(1);
                leaving.setVisibility(View.GONE); leaving.setAlpha(1);
            }
        });
        untrace.run();
        untrace = Motion.trace(root, new String[]{"shot_top", "shot_bottom", "shot_left", "keyboard_top"}, new java.util.function.IntSupplier[]{
            () -> traced(morph != null ? at.top : -1, true), () -> traced(morph != null ? at.bottom : -1, false), () -> morph != null ? Math.round(at.left) : traceBox().left,
            () -> root.getRootView().getHeight() - imeNow});
        root.postDelayed(() -> { untrace.run(); untrace = () -> {}; }, 1500);
        // Start once the new layout exists, so the first frame already knows where the screenshot is going.
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() { root.getViewTreeObserver().removeOnPreDrawListener(this); if (morph == a) { a.start(); if (started != null) started.run(); } return true; }
        });
    }
    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    /** For the motion trace: the screenshot's edges in the window, whether it's moving (the overlay) or at rest (its view). */
    private int traced(float overlayValue, boolean top) {
        int[] r = new int[2]; root.getLocationInWindow(r);
        if (overlayValue >= 0) return r[1] + Math.round(overlayValue);
        android.graphics.Rect b = traceBox(); return top ? b.top : b.bottom;
    }
    private android.graphics.Rect traceBox() {
        int[] r = new int[2]; root.getLocationInWindow(r); RectF b = markup.boxIn(root);
        return new android.graphics.Rect(r[0] + Math.round(b.left), r[1] + Math.round(b.top), r[0] + Math.round(b.right), r[1] + Math.round(b.bottom));
    }

    // ---- Dictation: tap to start, tap to stop. Words land in the note phrase by phrase as you speak (as on home), the screen stays on, and it runs up to ten minutes. ----

    void status(String text) { if (status == null) return; status.setText(text); status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE); }
    void micPermission(boolean granted) { if (granted) toggleDictation(); else status("Dictation needs microphone access."); }
    private void toggleDictation() {
        if (transcribing || !isShowing()) return;
        if (recorder != null) { stopDictation(); return; }
        if (!Dictation.ready(activity)) { if (Dictation.downloading()) status("Downloading speech model… " + Dictation.downloaded() * 100 / Dictation.TOTAL_BYTES + "%"); else offerDownload.run(); return; }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC); return; }
        Dictation.Recorder r; Motion.Listening listening = rings();
        try { r = new Dictation.Recorder(Dictation.LONG_SECONDS, listening::level); }
        catch (Exception e) { Diagnostics.error("dictation_start", e); status("The microphone isn’t available."); return; }
        startDictation(r, listening);
    }
    private Motion.Listening rings() { if (rings == null) rings = new Motion.Listening(talk, ink.accent, dp(26), dp(14), ink.dp(1.8f)); return rings; }
    private void startDictation(Dictation.Recorder r, Motion.Listening listening) {
        recorder = r; sampleAfter = false; LastTake.drop(activity);
        untraceTalk.run(); ImageButton b = talk; // check-motion: the stop button's scale and alpha (x1000), pressed, held and released.
        untraceTalk = Motion.trace(root, new String[]{"talk_scale", "talk_alpha"}, new java.util.function.IntSupplier[]{() -> Math.round(b.getScaleX() * 1000), () -> Math.round(b.getAlpha() * 1000)}); if (tidying != null) { tidying.run(); tidying = null; }
        dictatedBefore = note.getText().toString().trim();
        Keyboard.hide(note);
        note.setEnabled(false); keepScreenOn(true); styleTalk(true); listening.start();
        status(Dictation.loaded() ? "Listening…" : "Getting ready…");
        listen = new Listen(activity, r, "report_listen", new Listen.Ui() {
            public void ready() { if (recorder != null) status("Listening…"); }
            public void words(String text) { showWords(Listen.join(dictatedBefore, text)); }
            public void full() { if (recorder != null) { stopDictation(); Diagnostics.action("report_dictation_full", Dictation.LONG_SECONDS + " s"); } }
        });
    }
    private void showWords(String text) {
        if (text.length() > 12000) text = text.substring(0, 12000);
        note.setText(text); note.setSelection(note.length()); note.setError(null);
        note.post(() -> { if (note.getLayout() != null) note.scrollTo(0, Math.max(0, note.getLayout().getHeight() + note.getTotalPaddingTop() + note.getTotalPaddingBottom() - note.getHeight())); });
    }
    /** After the words land and before the sample page opens: long enough to see them arrive. */
    static final long SAMPLE_BEAT_MS = 450;
    private void stopDictation() { stopDictation(false); }
    /** {@code held}: the finger is still on the button, and lifting it springs it back (no snap to full size here). */
    private void stopDictation(boolean held) {
        Listen l = listen; boolean full = recorder != null && recorder.full(); recorder = null; listen = null; transcribing = true;
        if (rings != null) rings.stop(); if (!held) { talk.setScaleX(1); talk.setScaleY(1); } styleTalk(false); breath = Motion.breathe(talk, 0.4f, 0.75f);
        status(full ? "Ten minutes is the most at once. Transcribing…" : sampleAfter ? "Transcribing for a voice sample…" : "Transcribing…");
        l.finish(this::insertDictation);
    }
    private void keepScreenOn(boolean on) {
        Window window = getWindow(); if (window == null) return;
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    /**
     * The final words of a dictation (the tier's transcript): the vocabulary pass, then, with clean-up on, "Tidying up…"
     * while the preview stays (the note is still locked, as while transcribing), then one change to the final text.
     * One wait and one swap, never the raw transcript flashing before the tidied one.
     */
    private void insertDictation(String text) {
        text = Vocabulary.apply(activity, text); // The vocabulary pass, right after speech-to-text (Cleanup runs it again after tidying).
        String before = dictatedBefore;
        if (text == null) { landWords(before, null, false); status("Couldn’t transcribe that. Try again."); return; }
        Diagnostics.action("report_dictation", text.length() + " chars");
        if (text.isEmpty()) { landWords(before, null, false); status("Didn’t catch anything."); return; }
        if (!Cleanup.enabled(activity) || !isShowing()) { landWords(before, text, true); status(""); return; }
        status("Tidying up…"); String raw = text;
        tidying = Dictation.cleanUp(activity, raw, before, (tidied, cleaned) -> {
            tidying = null; if (!isShowing()) return;
            boolean swapped = cleaned && !tidied.equals(raw);
            landWords(before, tidied, true); status(swapped ? "Tidied up." : "");
        });
    }
    /** The wait ends: the note shows what was there plus the final words (softly, if they differ from the preview) and unlocks. */
    private void landWords(String before, String words, boolean soft) {
        transcribing = false; dictatedBefore = ""; keepScreenOn(false); note.setEnabled(true); Motion.stop(breath); Motion.settle(talk);
        String text = words == null ? before : Listen.join(before, words);
        if (words != null && !words.isBlank()) dictated.add(words.trim());
        if (!text.equals(note.getText().toString())) { showWords(text); if (soft && Motion.on()) { note.setAlpha(0.55f); note.animate().alpha(1f).setDuration(260).start(); } }
        root.postDelayed(() -> { untraceTalk.run(); untraceTalk = () -> {}; }, 1200);
        if (sampleAfter) { sampleAfter = false; note.postDelayed(() -> { if (isShowing()) SampleActivity.open(activity, LastTake.REPORT); }, SAMPLE_BEAT_MS); } // The words land, a beat to see them, then the sample page over the report.
    }
    @Override protected void onStop() {
        if (listen != null) { listen.cancel(); listen = null; } recorder = null; transcribing = false; keepScreenOn(false);
        if (tidying != null) { tidying.run(); tidying = null; }
        if (rings != null) { rings.clear(); rings = null; } Motion.stop(breath); if (morph != null) morph.end(); untrace.run(); untraceTalk.run();
        if (dropReserve != null) { root.removeCallbacks(dropReserve); dropReserve = null; }
        Keyboard.cancel(); super.onStop();
    }

    /**
     * Debug/test hook: plays a 16 kHz WAV from the app's files in as if spoken (through the same phrase-by-phrase
     * listening as the microphone), then stops once it has played and a second of quiet has passed.
     */
    void debugTranscribe(String wav) {
        if (recorder != null || transcribing) return;
        float[] samples; try { samples = Dictation.readWav(new java.io.File(activity.getFilesDir(), wav)); } catch (Exception e) { Diagnostics.error("dictation", e); status("Couldn’t read " + wav); return; }
        Motion.Listening listening = rings(); Dictation.Recorder r = new Dictation.Recorder(samples, Dictation.LONG_SECONDS, listening::level);
        startDictation(r, listening);
        Runnable[] check = new Runnable[1]; // Stops by the samples played, not the clock: a busy emulator plays them in slower than real time.
        check[0] = () -> { if (recorder != r) return; if (r.length() >= samples.length + Dictation.RATE) stopDictation(); else talk.postDelayed(check[0], 500); };
        talk.postDelayed(check[0], 500);
    }

    private void submit(String text) {
        // Only a marked screenshot is sent: the plain one (to see under the marks) and the marked copy. Unmarked, neither.
        boolean withShot = markup != null && markup.hasMarks(); Bitmap marked = withShot ? markup.render() : null;
        Corrections.learn(activity, new ArrayList<>(dictated), text); dictated.clear();
        dismiss(); toast.accept("Sending report…");
        new Thread(() -> {
            try {
                JSONObject report = new JSONObject().put("id", UUID.randomUUID().toString()).put("at", System.currentTimeMillis()).put("kind", KIND).put("note", text)
                    .put("device", Diagnostics.device()).put("session", Diagnostics.session).put("build", BuildConfig.VERSION_NAME).put("screen", page)
                    .put("events", Diagnostics.trail()).put("log", Diagnostics.ownLogs());
                if (withShot) report.put("screenshot", jpeg(shot)); if (marked != null) report.put("annotated", jpeg(marked));
                Diagnostics.action("report_filed", withShot ? "marked screenshot" : "words only");
                WhatsNew.rememberReport(activity, report.getString("id"), report.getLong("at"), text);
                Diagnostics.submitReport(report, sent -> activity.runOnUiThread(() -> { if (sent) Motion.confirm(activity.getWindow().getDecorView()); toast.accept(sent ? "Report sent to your Mac." : "Report saved. It will send when your Mac is reachable."); }));
            } catch (Exception e) { Diagnostics.error("report_build", e); activity.runOnUiThread(() -> toast.accept("Could not create the report.")); }
        }, "still-report").start();
    }

    /** JPEG, at most 1080 px wide, stepping quality down to stay well under the companion's 2 MB limit. */
    private static String jpeg(Bitmap source) {
        Bitmap image = source.getWidth() > 1080 ? Bitmap.createScaledBitmap(source, 1080, Math.round(source.getHeight() * 1080f / source.getWidth()), true) : source;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int quality = 80; ; quality -= 20) { out.reset(); image.compress(Bitmap.CompressFormat.JPEG, quality, out); if (out.size() < 1_500_000 || quality <= 20) break; }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    /** Freehand pen and circles, stored in screenshot pixels so the export matches what was drawn. */
    @android.annotation.SuppressLint("ViewConstructor") // Built in code with its screenshot; never inflated from XML.
    static final class Markup extends View {
        private final Bitmap shot; private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG); private float radius; private final RectF box = new RectF(); private final Path clip = new Path();
        private final List<Object> marks = new ArrayList<>(); private Path path; private RectF oval; private float startX, startY;
        private float scale = 1, dx, dy; boolean circle;
        /** {@code pen} is the correction-pen colour, {@code edge} the frame's; {@code radius} rounds the screenshot's corners. */
        Markup(Context c, Bitmap shot, int pen, int edge, int radius) {
            super(c); this.shot = shot; this.radius = radius;
            stroke.setColor(pen); stroke.setStyle(Paint.Style.STROKE); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeWidth(Math.max(6, shot.getWidth() / 110f)); frame.setColor(edge); frame.setStyle(Paint.Style.STROKE); frame.setStrokeWidth(Math.max(1, radius / 6f));
        }
        boolean hasMarks() { return !marks.isEmpty(); }
        /** Rounds the screenshot's corners by {@code px} (smaller as a thumbnail). */
        void corner(float px) { radius = px; frame.setStrokeWidth(Math.max(1, px / 6f)); if (getWidth() > 0) onSizeChanged(getWidth(), getHeight(), getWidth(), getHeight()); invalidate(); }
        void undo() { if (!marks.isEmpty()) { marks.remove(marks.size() - 1); invalidate(); } }
        void clear() { marks.clear(); invalidate(); }
        /** Where the screenshot is drawn inside this view, in {@code ancestor}'s coordinates. */
        RectF boxIn(View ancestor) {
            int[] a = new int[2], b = new int[2]; getLocationInWindow(a); ancestor.getLocationInWindow(b);
            RectF r = new RectF(box); r.offset(a[0] - b[0], a[1] - b[1]); return r;
        }
        private final Path at = new Path(); private final RectF atBox = new RectF();
        /** Draws the screenshot and its marks into {@code where} (any size, same aspect), as this view would at that size. */
        void drawAt(Canvas canvas, RectF where, float r) {
            float s = where.width() / shot.getWidth(); atBox.set(where); at.reset(); at.addRoundRect(atBox, r, r, Path.Direction.CW);
            canvas.save(); canvas.clipPath(at); canvas.translate(where.left, where.top); canvas.scale(s, s); canvas.drawBitmap(shot, 0, 0, null); drawMarks(canvas); canvas.restore();
            float w = frame.getStrokeWidth(); frame.setStrokeWidth(Math.max(1, r / 6f)); canvas.drawRoundRect(atBox, r, r, frame); frame.setStrokeWidth(w);
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            scale = Math.min(w / (float) shot.getWidth(), h / (float) shot.getHeight()); dx = (w - shot.getWidth() * scale) / 2; dy = (h - shot.getHeight() * scale) / 2;
            box.set(dx, dy, dx + shot.getWidth() * scale, dy + shot.getHeight() * scale); clip.reset(); clip.addRoundRect(box, radius, radius, Path.Direction.CW);
        }
        private void drawMarks(Canvas canvas) {
            for (Object mark : marks) { if (mark instanceof Path p) canvas.drawPath(p, stroke); else canvas.drawOval((RectF) mark, stroke); }
            if (path != null) canvas.drawPath(path, stroke); if (oval != null) canvas.drawOval(oval, stroke);
        }
        @Override protected void onDraw(Canvas canvas) {
            canvas.save(); canvas.clipPath(clip); canvas.translate(dx, dy); canvas.scale(scale, scale); canvas.drawBitmap(shot, 0, 0, null); drawMarks(canvas); canvas.restore();
            canvas.drawRoundRect(box, radius, radius, frame);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) return false;
            float x = (e.getX() - dx) / scale, y = (e.getY() - dy) / scale;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    if (!box.contains(e.getX(), e.getY())) return false; // Marks start on the screenshot: a touch beside it marks nothing (and so sends nothing).
                    getParent().requestDisallowInterceptTouchEvent(true); startX = x; startY = y;
                    if (circle) oval = new RectF(x, y, x, y); else { path = new Path(); path.moveTo(x, y); }
                }
                case MotionEvent.ACTION_MOVE -> { if (oval != null) oval.set(Math.min(startX, x), Math.min(startY, y), Math.max(startX, x), Math.max(startY, y)); else if (path != null) path.lineTo(x, y); }
                case MotionEvent.ACTION_UP -> {
                    if (path != null) { path.lineTo(x + 0.1f, y); marks.add(path); }
                    if (oval != null && oval.width() + oval.height() > 12) marks.add(oval);
                    path = null; oval = null; performClick();
                }
                case MotionEvent.ACTION_CANCEL -> { path = null; oval = null; }
                default -> { return true; }
            }
            invalidate(); return true;
        }
        @Override public boolean performClick() { return super.performClick(); }
        Bitmap render() {
            Bitmap out = shot.copy(Bitmap.Config.ARGB_8888, true); drawMarks(new Canvas(out)); return out;
        }
    }
}
