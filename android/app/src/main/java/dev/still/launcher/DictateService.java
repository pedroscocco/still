package dev.still.launcher;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dictate anywhere: a small mic pebble over other apps, shown only while an editable, non-password text field has
 * input focus. Tap it to listen, tap again to stop; the words are transcribed on the phone ({@link Dictation}) and
 * inserted at the field's cursor. It never records or acts without that tap, and reads nothing on screen beyond the
 * focused field's own text (needed to insert without losing it). Diagnostics hold app packages, lengths and timings,
 * never text. See docs/implementation.md#dictate-anywhere.
 */
public final class DictateService extends AccessibilityService {
    private enum State { HIDDEN, READY, LISTENING, WORKING }
    private static final long RELEASE_AFTER_MS = 90_000, MAX_LISTEN_MS = 120_000;
    /** Debug builds only: if this file is in the app's files directory, a tap "hears" it instead of the microphone (tests). */
    static final String DEBUG_WAV = "dictate-anywhere.wav";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WindowManager windows; private Ink ink; private SharedPreferences prefs;
    private FrameLayout frame; private ImageButton pebble; private WindowManager.LayoutParams params; private ValueAnimator pulse;
    private boolean added; private State state = State.HIDDEN; private AccessibilityNodeInfo field; private Dictation.Recorder recorder; private boolean debugListening; private long startedAt;
    private Runnable cancelTidy;
    private final Runnable release = () -> worker.execute(Dictation::release), autoStop = this::stop;

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class); ink = new Ink(this); prefs = getSharedPreferences("still", 0);
        Diagnostics.action("dictate_anywhere_on", ""); check();
    }
    @Override public boolean onUnbind(Intent intent) { teardown(); Diagnostics.action("dictate_anywhere_off", ""); return super.onUnbind(intent); }
    @Override public void onDestroy() { teardown(); worker.shutdown(); super.onDestroy(); }
    @Override public void onInterrupt() {}
    private void teardown() {
        handler.removeCallbacksAndMessages(null); stopPulse(); if (cancelTidy != null) { cancelTidy.run(); cancelTidy = null; }
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; worker.execute(r::stop); }
        if (added) windows.removeViewImmediate(frame); added = false; frame = null; state = State.HIDDEN; field = null;
    }

    /** Focus moved or a window changed: show the bubble for an editable field, hide it otherwise. Event content isn't read. */
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        check(); // Fields in Still itself are skipped in eligible(); the composer has its own mic.
    }
    private void check() {
        if (state == State.LISTENING || state == State.WORKING) return; // The field was captured at the tap; finish that first.
        AccessibilityNodeInfo focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (eligible(focus)) { field = focus; show(); } else { field = null; hide(); }
    }
    private boolean eligible(AccessibilityNodeInfo node) {
        return node != null && node.isEditable() && node.isEnabled() && !secret(node) && node.getPackageName() != null && !getPackageName().contentEquals(node.getPackageName());
    }
    /** Password fields (including ones toggled to visible) never get the bubble or an insertion. */
    static boolean secret(AccessibilityNodeInfo node) {
        if (node.isPassword()) return true;
        int type = node.getInputType(), cls = type & InputType.TYPE_MASK_CLASS, variation = type & InputType.TYPE_MASK_VARIATION;
        return cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            || cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }

    // ---- The bubble ----

    private void show() {
        if (frame == null) build();
        if (!added) {
            try { windows.addView(frame, params); added = true; } catch (RuntimeException e) { Diagnostics.error("dictate_bubble", e); return; }
        }
        if (state == State.HIDDEN) { state = State.READY; paint(); }
    }
    private void hide() {
        state = State.HIDDEN; stopPulse();
        if (added) windows.removeViewImmediate(frame); added = false;
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility") // Drag calls performClick() for a tap, so TalkBack's click still works.
    private void build() {
        int size = ink.dp(48), margin = ink.dp(10);
        pebble = new ImageButton(this); pebble.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER); pebble.setPadding(ink.dp(12), ink.dp(12), ink.dp(12), ink.dp(12));
        frame = new FrameLayout(this); frame.setClipChildren(false); frame.setClipToPadding(false); frame.setPadding(margin, margin, margin, margin); // Room for the ink shadow.
        frame.addView(pebble, new FrameLayout.LayoutParams(size, size));
        params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START; params.setTitle("Still dictation");
        Rect screen = windows.getCurrentWindowMetrics().getBounds();
        boolean left = prefs.getBoolean("dictateLeft", false);
        params.x = left ? 0 : screen.width() - size - 2 * margin;
        params.y = Math.round(prefs.getFloat("dictateY", 0.42f) * screen.height());
        pebble.setOnTouchListener(new Drag());
        pebble.setOnClickListener(v -> tap());
    }
    private void paint() {
        if (pebble == null) return;
        boolean listening = state == State.LISTENING;
        pebble.setImageResource(listening ? R.drawable.ic_stop : R.drawable.ic_mic);
        pebble.setContentDescription(listening ? "Stop and insert" : state == State.WORKING ? "Transcribing" : "Dictate into this field");
        // Waiting: a tonal pebble, a little sheer so it doesn't sit heavily on someone else's screen. Listening: filled ink.
        pebble.setBackground(ink.pressable(ink.shape(listening ? ink.accent : ink.wash, 18, false)));
        pebble.setImageTintList(android.content.res.ColorStateList.valueOf(listening ? ink.onAccent : ink.accent)); ink.lift(pebble, listening ? 4 : 1.5f);
        pebble.setScaleX(1); pebble.setScaleY(1); pebble.setAlpha(state == State.READY ? 0.92f : 1f);
        if (state == State.WORKING) startPulse(); else stopPulse();
        pebble.setEnabled(state != State.WORKING);
    }
    private void startPulse() {
        if (pulse != null || !ValueAnimator.areAnimatorsEnabled()) { if (pulse == null) pebble.setAlpha(0.55f); return; }
        pulse = ValueAnimator.ofFloat(1f, 0.45f); pulse.setDuration(700); pulse.setRepeatMode(ValueAnimator.REVERSE); pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.addUpdateListener(a -> pebble.setAlpha((float) a.getAnimatedValue())); pulse.start();
    }
    private void stopPulse() { if (pulse != null) { pulse.cancel(); pulse = null; } }

    /** Drag anywhere; on release the bubble glides to the nearer side and remembers where it sits. */
    private final class Drag implements View.OnTouchListener {
        private float downX, downY; private int startX, startY; private boolean dragging; private final int slop = ViewConfiguration.get(DictateService.this).getScaledTouchSlop();
        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: downX = e.getRawX(); downY = e.getRawY(); startX = params.x; startY = params.y; dragging = false; v.setPressed(true); return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop) { dragging = true; v.setPressed(false); }
                    if (dragging && added) { params.x = startX + Math.round(e.getRawX() - downX); params.y = startY + Math.round(e.getRawY() - downY); windows.updateViewLayout(frame, params); }
                    return true;
                case MotionEvent.ACTION_UP: v.setPressed(false); if (dragging) snap(); else v.performClick(); return true;
                case MotionEvent.ACTION_CANCEL: v.setPressed(false); if (dragging) snap(); return true;
                default: return false;
            }
        }
    }
    private void snap() {
        Rect screen = windows.getCurrentWindowMetrics().getBounds(); int w = frame.getWidth(), h = frame.getHeight();
        boolean left = params.x + w / 2 < screen.width() / 2; int target = left ? 0 : screen.width() - w;
        params.y = Math.max(ink.dp(24), Math.min(params.y, screen.height() - h - ink.dp(24)));
        prefs.edit().putBoolean("dictateLeft", left).putFloat("dictateY", params.y / (float) screen.height()).apply();
        ValueAnimator glide = ValueAnimator.ofInt(params.x, target); glide.setDuration(ValueAnimator.areAnimatorsEnabled() ? 220 : 0); glide.setInterpolator(new DecelerateInterpolator(1.6f));
        glide.addUpdateListener(a -> { if (added) { params.x = (int) a.getAnimatedValue(); windows.updateViewLayout(frame, params); } });
        glide.start();
    }

    // ---- Listening, only after a tap ----

    private void tap() {
        if (state == State.LISTENING) { stop(); return; }
        if (state != State.READY || field == null) return;
        if (!field.refresh() || !field.isFocused() || !eligible(field)) { check(); return; } // Focus moved without an event.
        boolean debug = BuildConfig.DEBUG && new File(getFilesDir(), DEBUG_WAV).exists();
        if (!Dictation.ready(this)) { toast("Download the speech model in Still’s settings first."); Diagnostics.action("dictate_anywhere_no_model", ""); return; }
        if (!debug && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Allow the microphone for Still in its settings, then tap again."); Diagnostics.action("dictate_anywhere_no_mic", ""); return;
        }
        handler.removeCallbacks(release);
        if (cancelTidy != null) { cancelTidy.run(); cancelTidy = null; } // A new dictation supersedes the last one's tidy-up.
        if (debug) debugListening = true;
        else {
            try { recorder = new Dictation.Recorder(level -> handler.post(() -> { if (state == State.LISTENING && pebble != null) { float s = 1 + level * 0.18f; pebble.setScaleX(s); pebble.setScaleY(s); } })); }
            catch (Exception e) { Diagnostics.error("dictate_anywhere_mic", e); toast("The microphone isn’t available."); return; }
        }
        state = State.LISTENING; startedAt = System.currentTimeMillis(); paint();
        worker.execute(() -> Dictation.load(this)); // Load the model while you speak.
        handler.postDelayed(autoStop, MAX_LISTEN_MS);
        Diagnostics.action("dictate_anywhere_listen", String.valueOf(field.getPackageName()));
    }
    private void stop() {
        if (state != State.LISTENING) return;
        handler.removeCallbacks(autoStop);
        Dictation.Recorder r = recorder; recorder = null; boolean debug = debugListening; debugListening = false;
        state = State.WORKING; paint();
        AccessibilityNodeInfo target = field; String app = String.valueOf(target.getPackageName());
        worker.execute(() -> {
            String raw;
            try { raw = Dictation.transcribe(this, debug ? Dictation.readWav(new File(getFilesDir(), DEBUG_WAV)) : r.stop()); }
            catch (Exception e) { Diagnostics.error("dictate_anywhere_transcribe", e); raw = null; }
            String heard = raw;
            handler.post(() -> {
                if (heard == null) { done("Couldn’t transcribe that. Try again."); return; }
                if (heard.isEmpty()) { done("Didn’t catch anything."); return; }
                Placed placed = insert(target, heard, app); done(null);
                if (placed != null) tidy(target, placed, app);
            });
        });
    }
    private void done(String message) {
        if (message != null) toast(message);
        handler.postDelayed(release, RELEASE_AFTER_MS); // ~700 MB; dropped once dictation has gone quiet for a while.
        state = State.HIDDEN; check();
    }

    /**
     * The clean-up pass ({@link Cleanup}, when switched on and signed in): the raw words are already in the field; the
     * tidy version replaces them only if they're still there unchanged. Unlike Still's own composer, no field text is
     * sent (fieldBefore/fieldAfter stay empty): the field belongs to another app, so only the dictated words leave the phone.
     */
    private void tidy(AccessibilityNodeInfo node, Placed placed, String app) {
        if (!Cleanup.enabled(this)) return;
        cancelTidy = Cleanup.run(this, placed.words, "", "", (text, cleaned) -> {
            cancelTidy = null;
            String outcome = !cleaned ? "kept" : text.trim().equals(placed.words) ? "same" : swap(node, placed, text.trim()) ? "swapped" : "changed";
            Diagnostics.action("dictate_anywhere_tidy", app + " " + outcome);
        });
    }
    /** Replaces the inserted raw words with {@code cleaned}, only if they're still exactly where they were put. */
    private static boolean swap(AccessibilityNodeInfo node, Placed placed, String cleaned) {
        if (!node.refresh() || !node.isEditable() || secret(node) || !node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) return false;
        CharSequence current = node.isShowingHintText() || node.getText() == null ? "" : node.getText();
        int at = placed.at >= 0 ? placed.at : node.getTextSelectionEnd() - placed.words.length() - placed.trailing, end = at + placed.words.length();
        if (at < 0 || end > current.length() || !current.subSequence(at, end).toString().equals(placed.words)) return false; // Edited since: leave it.
        int cursor = node.getTextSelectionEnd(); boolean after = cursor >= end;
        Bundle args = new Bundle(); args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current.subSequence(0, at) + cleaned + current.subSequence(end, current.length()));
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false;
        if (after) { Bundle sel = new Bundle(); int c = cursor + cleaned.length() - placed.words.length(); sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, c); sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, c); node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel); }
        return true;
    }

    // ---- Insertion ----

    /** Where the words went: their start in the field ({@code -1} when pasted, found from the cursor) and the space typed after them. */
    record Placed(String words, int at, int trailing) {}

    /** Inserts at the cursor (replacing any selection) and keeps the rest of the field; pastes when the app won't take SET_TEXT. Null when only copied. */
    private Placed insert(AccessibilityNodeInfo node, String text, String app) {
        String method; Placed placed = null;
        if (!node.refresh() || !node.isEditable() || secret(node)) {
            copy(text); toast("The text box closed. Your words are copied; paste them where you like."); method = "copied";
        } else {
            CharSequence current = node.isShowingHintText() || node.getText() == null ? "" : node.getText();
            int length = current.length(), a = node.getTextSelectionStart(), b = node.getTextSelectionEnd();
            if (a < 0 || b < 0 || a > length || b > length) { a = length; b = length; } // No cursor reported: add to the end.
            int start = Math.min(a, b), end = Math.max(a, b);
            String before = current.subSequence(0, start).toString(), after = current.subSequence(end, length).toString(), piece = join(before, text, after), words = text.trim();
            int lead = piece.indexOf(words), trailing = piece.length() - lead - words.length();
            if (setText(node, before, piece, after)) { method = "set_text"; placed = new Placed(words, start + lead, trailing); }
            else if (copy(piece) && node.performAction(AccessibilityNodeInfo.ACTION_PASTE)) { method = "paste"; placed = new Placed(words, -1, trailing); }
            else { toast("Couldn’t type here. Your words are copied; paste them in."); method = "copied"; }
        }
        Diagnostics.action("dictate_anywhere_insert", String.format(java.util.Locale.ROOT, "%s %s, %d chars, %d ms", app, method, text.length(), System.currentTimeMillis() - startedAt));
        return placed;
    }
    private static boolean setText(AccessibilityNodeInfo node, String before, String piece, String after) {
        if (!node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) return false;
        Bundle args = new Bundle(); args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, before + piece + after);
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false;
        Bundle cursor = new Bundle(); int at = before.length() + piece.length();
        cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at); cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at);
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, cursor);
        return true;
    }
    /** Spaces the words from their neighbours: "Hi|there" + "so" becomes "Hi so there". */
    static String join(String before, String text, String after) {
        String piece = text.trim();
        if (!before.isEmpty() && !Character.isWhitespace(before.charAt(before.length() - 1))) piece = " " + piece;
        if (!after.isEmpty() && !Character.isWhitespace(after.charAt(0)) && ",.;:!?)".indexOf(after.charAt(0)) < 0) piece = piece + " ";
        return piece;
    }
    private boolean copy(String text) {
        try { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Dictation", text)); return true; }
        catch (RuntimeException e) { Diagnostics.error("dictate_anywhere_clipboard", e); return false; }
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    // ---- Settings (in Still's Dictation panel) ----

    static boolean enabled(Context c) {
        ComponentName me = new ComponentName(c, DictateService.class);
        for (var info : c.getSystemService(AccessibilityManager.class).getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK))
            if (me.equals(ComponentName.unflattenFromString(info.getId()))) return true;
        return false;
    }

    /** Adds "Dictate in any app" to a settings panel: what it does, its state, and the way to Android's switch. */
    static void settingsRows(Activity activity, Ink ink, LinearLayout panel) {
        TextView title = ink.text("Dictate in any app", 17, ink.ink, ink.medium); title.setPadding(0, ink.dp(14), 0, 0); panel.addView(title);
        TextView about = ink.text("", 15, ink.soft, ink.sans); panel.addView(about);
        LinearLayout rows = new LinearLayout(activity); rows.setOrientation(LinearLayout.VERTICAL); panel.addView(rows);
        Runnable refresh = () -> {
            boolean on = enabled(activity), mic = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            about.setText(on ? "On. A small mic appears at the edge of the screen when a text box is focused (never in password fields). Tap it, speak, tap again; the words go in at the cursor. Drag it to either side."
                : "A small mic appears over any app when a text box is focused. Tap it, speak, and the words are typed in. Still uses Android’s accessibility permission only to find that text box and type into it. It doesn’t read anything else on screen, and listens only after you tap.");
            rows.removeAllViews();
            if (!mic) rows.addView(ink.link("Allow the microphone", () -> activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7)));
            rows.addView(ink.link(on ? "Turn off in Android settings" : "Turn on in Android settings", () -> openSettings(activity)));
            if (!on) {
                rows.addView(ink.text("If Android says it’s a restricted setting: open App info, tap the three-dot menu, choose Allow restricted settings, then turn it on again.", 14, ink.soft, ink.sans));
                rows.addView(ink.link("Open App info", () -> activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.getPackageName())))));
            }
        };
        refresh.run();
        // Coming back from Android's settings refreshes the state in place.
        panel.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { if (focused && panel.isAttachedToWindow()) refresh.run(); });
    }
    /** Accessibility settings, scrolled to and highlighting Still's entry (the details page itself is a system-only action). */
    private static void openSettings(Activity activity) {
        String key = new ComponentName(activity, DictateService.class).flattenToString(); Bundle args = new Bundle(); args.putString(":settings:fragment_args_key", key);
        activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", key).putExtra(":settings:show_fragment_args", args));
    }
}
