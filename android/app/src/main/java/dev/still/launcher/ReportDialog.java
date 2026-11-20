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
 * Shake-to-report: a note first (typed or dictated), a compact kind, and the screenshot taken before this opened, left
 * out until the owner adds it with the picture icon. Added, it waits as a thumbnail; tapped, it opens to fill the
 * screen with the markup tools, and Done (or Back) folds it back so the words have the room again.
 */
final class ReportDialog extends Dialog {
    private static final String[][] KINDS = {{"bug", "Bug"}, {"request", "Request"}, {"design", "Design"}, {"other", "Other"}};
    static final int ASK_MIC = 3;
    private final Activity activity; private final Bitmap shot; private final String page; private final Consumer<String> toast; private final Runnable offerDownload;
    private final Ink ink; private String kind = "bug"; private boolean includeShot = false, expanded = false;
    private LinearLayout root, writing, marking, tray; private FrameLayout thumb; private TextView trayNote; private Button kindChip; private ImageButton shotToggle;
    private Markup markup; private EditText note; private TextView status; private ImageButton talk; private Dictation.Recorder recorder; private Listen listen; private boolean transcribing; private Runnable tidying; private Motion.Listening rings; private android.animation.ValueAnimator breath;
    private String dictatedBefore = ""; private boolean keyboardOnce; private final android.window.OnBackInvokedCallback foldBack = this::fold;

    /** {@code offerDownload} is the assistant's speech-model prompt; MainActivity forwards download progress and the mic permission result. */
    ReportDialog(Activity activity, Bitmap shot, String page, Consumer<String> toast, Runnable offerDownload) {
        super(activity, R.style.AppTheme); ink = new Ink(activity);
        this.activity = activity; this.shot = shot; this.page = page; this.toast = toast; this.offerDownload = offerDownload;
    }
    private int dp(float n) { return ink.dp(n); }
    private Button button(String title, Runnable action) { Button b = ink.link(title, action); b.setGravity(Gravity.CENTER); b.setPadding(dp(12), 0, dp(12), 0); return b; }
    private static String label(String kind) { for (String[] k : KINDS) if (k[0].equals(kind)) return k[1]; return kind; }
    /** The assistant's pebble mic: tonal while idle, filled with a stop icon while listening. */
    private void styleTalk(boolean listening) {
        ink.paintPebble(talk, listening);
        talk.setImageResource(listening ? R.drawable.ic_stop : R.drawable.ic_mic); talk.setContentDescription(listening ? "Stop dictating" : "Dictate");
    }
    /** Changes of layout ease in place (and simply happen with animations off). */
    private void ease() { if (root != null && Motion.on()) android.transition.TransitionManager.beginDelayedTransition(root, new android.transition.AutoTransition().setDuration(220).setInterpolator(Motion.SETTLE)); }

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        Context c = getContext(); Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); // The keyboard is raised by hand (showKeyboard), so dictation and marking can keep it down. window.setStatusBarColor(ink.paper); window.setNavigationBarColor(ink.paper);
        root = new LinearLayout(c); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper); root.setClipChildren(false); root.setClipToPadding(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            view.setPadding(dp(20) + bars.left, dp(8) + bars.top, dp(20) + bars.right, dp(10) + bars.bottom); return insets;
        });

        LinearLayout header = new LinearLayout(c); header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ink.text("Report", 30, ink.ink, ink.casual); title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); header.addView(button("Cancel", this::dismiss)); root.addView(header);

        // Writing: the note takes the page; under it the screenshot's thumbnail (once added), the status line and one row of controls.
        writing = new LinearLayout(c); writing.setOrientation(LinearLayout.VERTICAL); writing.setClipChildren(false); writing.setClipToPadding(false);
        note = ink.field("What happened, or what should change?", false);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); note.setGravity(Gravity.TOP | Gravity.START);
        note.setVerticalScrollBarEnabled(true); note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12000)});
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, 0, 1); nl.setMargins(0, dp(6), 0, 0); writing.addView(note, nl);

        tray = new LinearLayout(c); tray.setGravity(Gravity.CENTER_VERTICAL); tray.setVisibility(View.GONE);
        if (shot != null) {
            markup = new Markup(c, shot, ink.marker, ink.rule, dp(16)); markup.setContentDescription("Screenshot. Draw to mark it.");
            thumb = new FrameLayout(c); thumb.setContentDescription("Screenshot. Tap to mark it."); thumb.setOnClickListener(v -> unfold());
            thumb.setForeground(ink.pressable(ink.shape(android.graphics.Color.TRANSPARENT, 10, false)));
            int high = dp(104); tray.addView(thumb, new LinearLayout.LayoutParams(Math.round(high * shot.getWidth() / (float) shot.getHeight()), high));
            LinearLayout words = new LinearLayout(c); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(14), 0, 0, 0);
            words.addView(ink.text("Screenshot added", 16, ink.ink, ink.sans)); trayNote = ink.text("", 14, ink.soft, ink.sans); trayNote.setPadding(0, 0, 0, 0); words.addView(trayNote);
            words.setOnClickListener(v -> unfold()); words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tray.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2); tl.setMargins(0, dp(12), 0, 0); writing.addView(tray, tl);
            placeThumb();
        }

        status = ink.text("", 14, ink.soft, ink.sans); status.setVisibility(View.GONE); writing.addView(status);

        LinearLayout controls = new LinearLayout(c); controls.setGravity(Gravity.CENTER_VERTICAL); controls.setClipChildren(false); controls.setPadding(0, dp(8), 0, 0);
        kindChip = new Button(c); kindChip.setAllCaps(false); kindChip.setTypeface(ink.medium); kindChip.setTextSize(16); kindChip.setTextColor(ink.accent); kindChip.setStateListAnimator(null);
        kindChip.setBackground(ink.pressable(ink.shape(ink.wash, 24, false))); kindChip.setMinHeight(dp(48)); kindChip.setMinimumHeight(dp(48)); kindChip.setMinWidth(0); kindChip.setMinimumWidth(0);
        kindChip.setPadding(dp(16), 0, dp(10), 0); kindChip.setCompoundDrawablePadding(dp(2));
        android.graphics.drawable.Drawable chevron = c.getDrawable(R.drawable.ic_chevron_down).mutate(); chevron.setTint(ink.accent); chevron.setBounds(0, 0, dp(18), dp(18)); kindChip.setCompoundDrawables(null, null, chevron, null);
        Motion.pressable(kindChip, false); kindChip.setOnClickListener(v -> chooseKind()); paintKind(); controls.addView(kindChip, new LinearLayout.LayoutParams(-2, dp(48)));
        if (shot != null) {
            shotToggle = new ImageButton(c); shotToggle.setImageResource(R.drawable.ic_shot); shotToggle.setScaleType(ImageView.ScaleType.CENTER_INSIDE); shotToggle.setPadding(dp(12), dp(12), dp(12), dp(12));
            shotToggle.setOnClickListener(v -> includeShot(!includeShot)); LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(48), dp(48)); sl.setMargins(dp(8), 0, 0, 0);
            controls.addView(shotToggle, sl); paintShotToggle();
        }
        controls.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        talk = new ImageButton(c); talk.setScaleType(ImageView.ScaleType.CENTER_INSIDE); talk.setPadding(dp(13), dp(13), dp(13), dp(13)); styleTalk(false);
        talk.setOnClickListener(v -> toggleDictation()); Motion.pressable(talk, true);
        LinearLayout.LayoutParams talkSize = new LinearLayout.LayoutParams(dp(50), dp(50)); talkSize.setMargins(dp(8), 0, dp(10), 0); controls.addView(talk, talkSize);
        Button send = ink.pill("Send", true, () -> {}); send.setMinWidth(dp(84)); send.setMinimumWidth(dp(84)); send.setPadding(dp(18), 0, dp(18), 0);
        controls.addView(send, new LinearLayout.LayoutParams(-2, dp(50))); writing.addView(controls);
        send.setOnClickListener(v -> {
            String text = note.getText().toString().trim();
            if (text.isEmpty()) { note.setError("Add a short note."); return; }
            if (recorder != null || transcribing) { status("Wait for the words to land, then send."); return; }
            send.setEnabled(false); submit(text);
        });
        root.addView(writing, new LinearLayout.LayoutParams(-1, 0, 1));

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
            tools.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            Button done = ink.pill("Done", false, this::fold); done.setMinWidth(dp(84)); done.setMinimumWidth(dp(84)); tools.addView(done, new LinearLayout.LayoutParams(-2, dp(50)));
            tools.setPadding(0, dp(10), 0, 0); marking.addView(tools);
        }
        root.addView(marking, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root); root.requestApplyInsets(); note.requestFocus(); // The words come first: the keyboard rises once the window has focus (onWindowFocusChanged).
    }

    /**
     * The keyboard comes up with the page, once: the first time the dialog's window gains focus (a shake or the report
     * button, from any screen). Later focus changes (the mic permission, the speech-model offer) leave it alone.
     */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !keyboardOnce) { keyboardOnce = true; showKeyboard(); }
    }
    /** Focuses the note and raises the keyboard, unless the screenshot is open for marking or dictation is running. */
    private void showKeyboard() {
        if (expanded || recorder != null || transcribing || !note.isEnabled()) return;
        note.requestFocus(); note.setSelection(note.length());
        WindowInsetsController insets = getWindow().getInsetsController(); if (insets != null) insets.show(WindowInsets.Type.ime());
        Diagnostics.action("report_keyboard", "shown");
    }

    // ---- Kind: one chip with the current kind; tapping it shows the four as a small segmented choice above it. ----

    private void paintKind() { kindChip.setText(label(kind)); kindChip.setContentDescription("Kind: " + label(kind) + ". Change"); }
    private void chooseKind() {
        Context c = getContext(); LinearLayout list = new LinearLayout(c); list.setOrientation(LinearLayout.VERTICAL);
        list.setBackground(ink.shape(ink.sheet, 24, false)); list.setPadding(dp(4), dp(4), dp(4), dp(4)); ink.lift(list, 6);
        PopupWindow popup = new PopupWindow(list, -2, -2, true); popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)); popup.setElevation(dp(6));
        for (String[] k : KINDS) {
            boolean on = k[0].equals(kind); Button b = button(k[1], () -> { kind = k[0]; paintKind(); popup.dismiss(); });
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); b.setPadding(dp(18), 0, dp(18), 0); b.setMinWidth(dp(150)); b.setMinimumWidth(dp(150)); b.setStateListAnimator(null);
            b.setBackground(on ? ink.shape(ink.accent, 20, false) : ink.pressable(ink.shape(ink.sheet, 20, false))); b.setTextColor(on ? ink.onAccent : ink.accent); b.setSelected(on);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(48)); bl.setMargins(0, dp(1), 0, dp(1)); list.addView(b, bl);
        }
        list.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.showAsDropDown(kindChip, 0, -kindChip.getHeight() - list.getMeasuredHeight() - dp(8), Gravity.START);
    }

    // ---- Screenshot: off until added; a thumbnail while writing, the whole page while marking. ----

    private void includeShot(boolean on) {
        if (markup == null || expanded) return;
        ease(); includeShot = on; tray.setVisibility(on ? View.VISIBLE : View.GONE); paintShotToggle(); paintTray();
        Diagnostics.action("report_screenshot", on ? "on" : "off");
    }
    private void paintShotToggle() {
        shotToggle.setBackground(includeShot ? ink.pressable(ink.shape(ink.wash, 24, false)) : ink.pressable(ink.shape(ink.paper, 24, false)));
        shotToggle.setImageTintList(android.content.res.ColorStateList.valueOf(ink.accent)); shotToggle.setSelected(includeShot);
        shotToggle.setContentDescription(includeShot ? "Remove screenshot" : "Add screenshot");
    }
    private void paintTray() { if (trayNote != null) trayNote.setText(markup.hasMarks() ? "Marked. Tap to change it." : "Tap it to mark what’s wrong."); }
    private void placeThumb() {
        if (markup.getParent() instanceof ViewGroup g) g.removeView(markup);
        markup.corner(dp(10)); markup.setEnabled(false); markup.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); thumb.addView(markup, new FrameLayout.LayoutParams(-1, -1));
    }
    private void unfold() {
        if (markup == null || expanded) return;
        expanded = true; getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(note.getWindowToken(), 0); note.clearFocus();
        ease(); thumb.removeView(markup); markup.corner(dp(16)); markup.setEnabled(true); markup.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, 0, 1); ml.setMargins(0, dp(6), 0, 0); marking.addView(markup, 0, ml);
        writing.setVisibility(View.GONE); marking.setVisibility(View.VISIBLE);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, foldBack);
    }
    private void fold() {
        if (!expanded) return;
        expanded = false; getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(foldBack);
        ease(); placeThumb(); paintTray(); marking.setVisibility(View.GONE); writing.setVisibility(View.VISIBLE);
        note.post(this::showKeyboard); // Back to the words: the keyboard returns with them.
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
        recorder = r; if (tidying != null) { tidying.run(); tidying = null; }
        dictatedBefore = note.getText().toString().trim();
        getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(note.getWindowToken(), 0);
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
    private void stopDictation() {
        Listen l = listen; boolean full = recorder != null && recorder.full(); recorder = null; listen = null; transcribing = true;
        if (rings != null) rings.stop(); talk.setScaleX(1); talk.setScaleY(1); styleTalk(false); breath = Motion.breathe(talk, 0.4f, 0.75f);
        status(full ? "Ten minutes is the most at once. Transcribing…" : "Transcribing…");
        l.finish(raw -> { transcribing = false; keepScreenOn(false); note.setEnabled(true); Motion.stop(breath); Motion.settle(talk); insertDictation(raw); });
    }
    private void keepScreenOn(boolean on) {
        Window window = getWindow(); if (window == null) return;
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void insertDictation(String text) {
        if (text == null) { status("Couldn’t transcribe that. Try again."); return; }
        String before = dictatedBefore; dictatedBefore = "";
        Diagnostics.action("report_dictation", text.length() + " chars");
        if (text.isEmpty()) { showWords(before); status("Didn’t catch anything."); return; }
        status(""); showWords(Listen.join(before, text)); tidy(note.length() - text.length(), text, before);
    }
    /** As in the assistant: the raw transcript is in the note; swap in the cleaned-up text if it arrives in time and is still untouched. */
    private void tidy(int start, String raw, String before) {
        if (!Cleanup.enabled(activity)) return;
        if (tidying != null) tidying.run();
        status("Tidying up…");
        tidying = Dictation.cleanUp(activity, raw, before, (text, cleaned) -> {
            tidying = null; if (!isShowing()) return;
            boolean swapped = cleaned && Cleanup.replace(note, start, raw, text);
            if (swapped) { note.setAlpha(0.55f); note.animate().alpha(1f).setDuration(260).start(); }
            if ("Tidying up…".contentEquals(status.getText())) status(swapped ? "Tidied up." : "");
        });
    }
    @Override protected void onStop() {
        if (listen != null) { listen.cancel(); listen = null; } recorder = null; transcribing = false; keepScreenOn(false);
        if (tidying != null) { tidying.run(); tidying = null; }
        if (rings != null) { rings.clear(); rings = null; } Motion.stop(breath);
        super.onStop();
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
        boolean withShot = includeShot && shot != null; Bitmap marked = withShot && markup.hasMarks() ? markup.render() : null;
        String reportKind = kind;
        dismiss(); toast.accept("Sending report…");
        new Thread(() -> {
            try {
                JSONObject report = new JSONObject().put("id", UUID.randomUUID().toString()).put("at", System.currentTimeMillis()).put("kind", reportKind).put("note", text)
                    .put("device", Diagnostics.device()).put("session", Diagnostics.session).put("build", BuildConfig.VERSION_NAME).put("screen", page)
                    .put("events", Diagnostics.trail()).put("log", Diagnostics.ownLogs());
                if (withShot) report.put("screenshot", jpeg(shot)); if (marked != null) report.put("annotated", jpeg(marked));
                Diagnostics.action("report_filed", reportKind);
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
