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

/** Shake-to-report: the screenshot taken before this opened, markup, a type, and a note (typed or dictated). */
final class ReportDialog extends Dialog {
    private static final String[][] KINDS = {{"bug", "Bug"}, {"request", "Request"}, {"design", "Design"}, {"other", "Other"}};
    static final int ASK_MIC = 3;
    private final Activity activity; private final Bitmap shot; private final String page; private final Consumer<String> toast; private final Runnable offerDownload;
    private final Ink ink; private String kind = "bug"; private boolean includeShot = true;
    private Markup markup; private EditText note; private TextView status; private ImageButton talk; private Dictation.Recorder recorder; private boolean transcribing; private Runnable tidying; private Motion.Listening rings; private android.animation.ValueAnimator breath;

    /** {@code offerDownload} is the assistant's speech-model prompt; MainActivity forwards download progress and the mic permission result. */
    ReportDialog(Activity activity, Bitmap shot, String page, Consumer<String> toast, Runnable offerDownload) {
        super(activity, R.style.AppTheme); ink = new Ink(activity);
        this.activity = activity; this.shot = shot; this.page = page; this.toast = toast; this.offerDownload = offerDownload;
    }
    private int dp(int n) { return ink.dp(n); }
    private Button button(String title, Runnable action) { Button b = ink.link(title, action); b.setGravity(Gravity.CENTER); b.setPadding(dp(12), 0, dp(12), 0); return b; }
    /** The assistant's pebble mic: tonal while idle, filled with a stop icon while listening. */
    private void styleTalk(boolean listening) {
        ink.paintPebble(talk, listening);
        talk.setImageResource(listening ? R.drawable.ic_stop : R.drawable.ic_mic); talk.setContentDescription(listening ? "Stop dictating" : "Dictate");
    }

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        Context c = getContext(); Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); window.setStatusBarColor(ink.paper); window.setNavigationBarColor(ink.paper);
        LinearLayout root = new LinearLayout(c); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            view.setPadding(dp(28) + bars.left, dp(8) + bars.top, dp(28) + bars.right, dp(12) + bars.bottom); return insets;
        });

        LinearLayout header = new LinearLayout(c); header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ink.text("Report", 30, ink.ink, ink.casual); title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); header.addView(button("Cancel", this::dismiss)); root.addView(header);

        LinearLayout kinds = new LinearLayout(c); List<Button> kindButtons = new ArrayList<>(); // A chunky segmented control: one pill sits in a tonal track.
        kinds.setBackground(ink.shape(ink.wash, 24, false)); kinds.setPadding(dp(4), dp(4), dp(4), dp(4)); kinds.setClipChildren(false); kinds.setClipToPadding(false);
        for (String[] k : KINDS) {
            Button b = button(k[1], () -> {}); b.setTextSize(15); b.setStateListAnimator(null); Motion.pressable(b, false); kindButtons.add(b);
            kinds.addView(b, new LinearLayout.LayoutParams(0, dp(44), 1));
        }
        Runnable paintKinds = () -> { for (int i = 0; i < KINDS.length; i++) { boolean on = KINDS[i][0].equals(kind); Button b = kindButtons.get(i);
            b.setBackground(on ? ink.shape(ink.accent, 20, false) : ink.pressable(ink.shape(ink.wash, 20, false))); b.setTextColor(on ? ink.onAccent : ink.accent); b.setSelected(on); if (on) ink.lift(b, 2); else b.setElevation(0); } };
        for (int i = 0; i < KINDS.length; i++) { String value = KINDS[i][0]; kindButtons.get(i).setOnClickListener(v -> { kind = value; paintKinds.run(); }); }
        paintKinds.run(); LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(-1, -2); kl.setMargins(0, dp(6), 0, dp(14)); root.addView(kinds, kl);

        if (shot != null) {
            markup = new Markup(c, shot, ink.marker, ink.rule, dp(16)); markup.setContentDescription("Screenshot. Draw to mark it.");
            root.addView(markup, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout tools = new LinearLayout(c); tools.setGravity(Gravity.CENTER_VERTICAL);
            Button pen = button("Pen", () -> {}), circle = button("Circle", () -> {});
            Runnable paintTools = () -> { // The chosen tool is a small tonal pill.
                pen.setTextColor(markup.circle ? ink.soft : ink.accent); circle.setTextColor(markup.circle ? ink.accent : ink.soft);
                pen.setBackground(markup.circle ? null : ink.shape(ink.wash, 20, false)); circle.setBackground(markup.circle ? ink.shape(ink.wash, 20, false) : null); };
            pen.setOnClickListener(v -> { markup.circle = false; paintTools.run(); }); circle.setOnClickListener(v -> { markup.circle = true; paintTools.run(); });
            paintTools.run(); tools.addView(pen); tools.addView(circle); tools.addView(button("Undo", markup::undo));
            tools.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            Button include = button("", () -> {});
            include.setOnClickListener(v -> { includeShot = !includeShot; include.setText(includeShot ? "Screenshot on" : "Screenshot off"); markup.setAlpha(includeShot ? 1f : 0.25f); markup.setEnabled(includeShot); });
            include.setText("Screenshot on"); tools.addView(include); tools.setPadding(0, dp(8), 0, dp(4)); root.addView(tools);
        } else {
            TextView missing = ink.text("Screenshot unavailable. Describe what you saw.", 16, ink.soft, ink.sans); missing.setPadding(0, dp(12), 0, dp(12));
            root.addView(missing); root.addView(new View(c), new LinearLayout.LayoutParams(-1, 0, 1));
        }

        status = ink.text("", 14, ink.soft, ink.sans); status.setVisibility(View.GONE); root.addView(status);
        note = ink.field("What happened, or what should change?", false);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); note.setMinLines(2); note.setMaxLines(5);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4000)});
        LinearLayout compose = new LinearLayout(c); compose.setGravity(Gravity.BOTTOM); compose.setBaselineAligned(false); compose.setClipChildren(false); root.setClipChildren(false); root.setClipToPadding(false); // Mic and Send stay at the bottom as the note grows; the mic pulses past the row.
        compose.setPadding(0, dp(6), 0, dp(6)); compose.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        talk = new ImageButton(c); talk.setScaleType(ImageView.ScaleType.CENTER_INSIDE); talk.setPadding(dp(13), dp(13), dp(13), dp(13)); styleTalk(false);
        talk.setOnClickListener(v -> toggleDictation()); Motion.pressable(talk, true);
        LinearLayout.LayoutParams talkSize = new LinearLayout.LayoutParams(dp(50), dp(50)); talkSize.setMargins(dp(8), 0, dp(8), 0); compose.addView(talk, talkSize);
        Button send = ink.pill("Send", true, () -> {}); send.setMinWidth(dp(84)); send.setMinimumWidth(dp(84)); send.setPadding(dp(18), 0, dp(18), 0);
        compose.addView(send, new LinearLayout.LayoutParams(-2, dp(50))); root.addView(compose);
        send.setOnClickListener(v -> {
            String text = note.getText().toString().trim();
            if (text.isEmpty()) { note.setError("Add a short note."); return; }
            send.setEnabled(false); submit(text);
        });
        setContentView(root); root.requestApplyInsets();
    }

    // ---- Dictation, as in the assistant: tap to start, tap to stop, and the text is appended to the note. ----

    void status(String text) { if (status == null) return; status.setText(text); status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE); }
    void micPermission(boolean granted) { if (granted) toggleDictation(); else status("Dictation needs microphone access."); }
    private void toggleDictation() {
        if (transcribing || !isShowing()) return;
        if (recorder != null) { stopDictation(); return; }
        if (!Dictation.ready(activity)) { if (Dictation.downloading()) status("Downloading speech model… " + Dictation.downloaded() * 100 / Dictation.TOTAL_BYTES + "%"); else offerDownload.run(); return; }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC); return; }
        if (rings == null) rings = new Motion.Listening(talk, ink.accent, dp(26), dp(14), ink.dp(1.8f)); Motion.Listening listening = rings;
        try { recorder = new Dictation.Recorder(listening::level); }
        catch (Exception e) { Diagnostics.error("dictation_start", e); status("The microphone isn’t available."); return; }
        new Thread(() -> Dictation.load(activity), "still-model-load").start(); // Load the model while you speak.
        getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(note.getWindowToken(), 0);
        styleTalk(true); status("Listening…"); listening.start();
    }
    private void stopDictation() {
        Dictation.Recorder r = recorder; recorder = null; transcribing = true;
        if (rings != null) rings.stop(); talk.setScaleX(1); talk.setScaleY(1); styleTalk(false); breath = Motion.breathe(talk, 0.4f, 0.75f); status("Transcribing…");
        new Thread(() -> {
            String text; try { text = Dictation.transcribe(activity, r.stop()); } catch (Exception e) { Diagnostics.error("dictation", e); text = null; }
            String result = text; activity.runOnUiThread(() -> { transcribing = false; Motion.stop(breath); Motion.settle(talk); insertDictation(result); });
        }, "still-report-dictation").start();
    }
    private void insertDictation(String text) {
        if (text == null) { status("Couldn’t transcribe that. Try again."); return; }
        status(text.isEmpty() ? "Didn’t catch anything." : "");
        if (!text.isEmpty()) {
            String before = note.getText().toString().trim(); note.setText(before.isEmpty() ? text : before + " " + text); note.setSelection(note.length()); note.setError(null);
            tidy(note.length() - text.length(), text, before);
        }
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
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; new Thread(r::stop, "still-recorder-stop").start(); }
        if (tidying != null) { tidying.run(); tidying = null; }
        if (rings != null) { rings.clear(); rings = null; } Motion.stop(breath);
        super.onStop();
    }

    /** Debug/test hook: dictate a 16 kHz WAV from the app's files into the note. */
    void debugTranscribe(String wav) {
        transcribing = true; breath = Motion.breathe(talk, 0.4f, 0.75f); status("Transcribing…");
        new Thread(() -> {
            String text; try { text = Dictation.transcribe(activity, Dictation.readWav(new java.io.File(activity.getFilesDir(), wav))); } catch (Exception e) { Diagnostics.error("dictation", e); text = null; }
            String result = text; activity.runOnUiThread(() -> { transcribing = false; Motion.stop(breath); Motion.settle(talk); insertDictation(result); });
        }, "still-report-dictation").start();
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
        private final Bitmap shot; private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG); private final float radius; private final RectF box = new RectF(); private final Path clip = new Path();
        private final List<Object> marks = new ArrayList<>(); private Path path; private RectF oval; private float startX, startY;
        private float scale = 1, dx, dy; boolean circle;
        /** {@code pen} is the correction-pen colour, {@code edge} the frame's; {@code radius} rounds the screenshot's corners. */
        Markup(Context c, Bitmap shot, int pen, int edge, int radius) {
            super(c); this.shot = shot; this.radius = radius;
            stroke.setColor(pen); stroke.setStyle(Paint.Style.STROKE); stroke.setStrokeCap(Paint.Cap.ROUND); stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeWidth(Math.max(6, shot.getWidth() / 110f)); frame.setColor(edge); frame.setStyle(Paint.Style.STROKE); frame.setStrokeWidth(radius / 6f);
        }
        boolean hasMarks() { return !marks.isEmpty(); }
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
