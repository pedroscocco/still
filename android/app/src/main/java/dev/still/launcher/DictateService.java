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
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dictate anywhere: a small paper pebble with an ink wave over other apps, shown only while you're typing into an
 * editable, non-password text field (the keyboard is up and that field, in the window you're using, has input focus).
 * Tap it and it opens into a pill and listens: cancel on the left, your voice as a moving wave, confirm on the right.
 * Confirm transcribes ({@link Transcribe}: on the phone, or by ChatGPT when Better transcription is on) and inserts the words at the field's cursor. It never records or
 * acts without that tap, and reads nothing on screen beyond the focused field's own text (needed to insert without
 * losing it) and which windows are showing (only their type and bounds, to know whether a keyboard is up and where).
 * Diagnostics hold app packages, lengths and timings, never text. See docs/implementation.md#dictate-anywhere.
 *
 * The same service also covers blocked apps opened outside Still ({@link BlockWatch}); that reads only package names.
 * The two are independent: the pebble has its own switch ({@link #pebbleOn}), so turning the service on for blocks
 * doesn't bring the pebble.
 */
@android.annotation.SuppressLint("RtlHardcoded") // The pebble sits on a physical screen edge, positioned in screen pixels: left and right, not start and end.
public final class DictateService extends AccessibilityService {
    private enum State { HIDDEN, READY, LISTENING, WORKING }
    private static final long RELEASE_AFTER_MS = 90_000, MAX_LISTEN_MS = 120_000;
    /** Debug builds only: if this file is in the app's files directory, a tap "hears" it instead of the microphone (tests). */
    static final String DEBUG_WAV = "dictate-anywhere.wav";
    /** The one overlay in this process. A new connection removes any left by an earlier one, so there's never a second pebble. */
    private static WeakReference<View> live = new WeakReference<>(null);
    /** The connected service, so Still can switch it off from its own settings (disableSelf; see AccessibilityDisclosure). */
    private static WeakReference<DictateService> connected = new WeakReference<>(null);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WindowManager windows; private Ink ink; private SharedPreferences prefs;
    private FrameLayout frame; private Pebble pebble; private WindowManager.LayoutParams params; private int margin;
    private boolean added, dragging, left; private State state = State.HIDDEN; private AccessibilityNodeInfo field; private Dictation.Recorder recorder; private long startedAt;
    private float[] debugAudio; private Runnable debugLevels; // Debug builds: the test WAV stands in for the microphone, levels included.
    private Runnable cancelTidy, cancelTranscribe; // A pending clean-up pass; a pending transcription (Transcribe).
    /** True while the pill is open and recording, so Still's home doesn't open the microphone a second time. */
    static volatile boolean listening;
    private BlockWatch blockWatch; // Blocked apps opened outside Still; independent of the pebble.
    private final Runnable release = () -> worker.execute(Dictation::release), autoStop = this::confirm;

    @Override protected void onServiceConnected() {
        windows = getSystemService(WindowManager.class); prefs = getSharedPreferences("still", 0);
        restyle(); prefs.registerOnSharedPreferenceChangeListener(themeWatch);
        removeStray(); connected = new WeakReference<>(this);
        // Someone who had the service on before blocks existed has no pebble choice stored: record "on" now, so later
        // reading the switch (Catch them everywhere) can't mistake them for a blocks-only setup. Blocks-only writes false first.
        choosePebbleOnConnect(prefs);
        blockWatch = new BlockWatch(this, handler);
        Diagnostics.action("dictate_anywhere_on", pebbleOn(this) ? "pebble" : "blocks only"); check();
    }
    /**
     * The day print, cobalt on paper, unless the theme is set to Dark: it sits on other apps, light or dark, not on
     * Still's own ground, so System keeps the day print whatever the system says. A pebble on screen keeps its print
     * until it goes; the next one is drawn in the new one.
     */
    private void restyle() {
        ink = new Ink(Appearance.print(this, Appearance.choice(this) == Appearance.Choice.DARK)); margin = ink.dp(12);
        if (added || state != State.HIDDEN) stale = true; else { frame = null; pebble = null; }
    }
    private boolean stale; // The theme changed while the pebble was up: build it afresh once it's taken down.
    private final SharedPreferences.OnSharedPreferenceChangeListener themeWatch = (p, key) -> { if ("theme".equals(key)) restyle(); }; // Held here: prefs keep listeners weakly.
    @Override public boolean onUnbind(Intent intent) { teardown(); Diagnostics.action("dictate_anywhere_off", ""); return super.onUnbind(intent); }
    @Override public void onDestroy() { teardown(); worker.shutdown(); super.onDestroy(); }
    @Override public void onInterrupt() {}
    private void teardown() {
        if (connected.get() == this) connected = new WeakReference<>(null);
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(themeWatch);
        if (blockWatch != null) { blockWatch.stop(); blockWatch = null; }
        handler.removeCallbacksAndMessages(null); if (cancelTidy != null) { cancelTidy.run(); cancelTidy = null; } if (cancelTranscribe != null) { cancelTranscribe.run(); cancelTranscribe = null; }
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; worker.execute(r::stop); }
        detach(); frame = null; pebble = null; state = State.HIDDEN; listening = false; field = null; debugAudio = null;
    }
    /** An overlay still attached from an earlier connection of this service (it should have gone with it): take it down. */
    private void removeStray() {
        View old = live.get();
        if (old != null && old != frame && old.isAttachedToWindow()) {
            try { windows.removeViewImmediate(old); Diagnostics.action("dictate_bubble_stray", ""); } catch (RuntimeException e) { Diagnostics.error("dictate_bubble", e); }
        }
    }

    /**
     * Focus moved, a window changed, or the keyboard came or went. Event content isn't read; each event just re-asks
     * whether you're typing into an eligible field. Fields in Still itself are skipped; the composer has its own mic.
     */
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (blockWatch != null) try { blockWatch.onEvent(event); } catch (RuntimeException e) { Diagnostics.error("block_watch", e); }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return; // Asked for only by blocked websites (BlockWatch); dictation doesn't need them.
        check();
    }
    private void check() {
        if (windows == null) return;
        if ((state == State.HIDDEN || state == State.READY) && !pebbleOn(this)) { field = null; hide(); return; } // On only for blocks: no pebble, nothing read.
        if ((state == State.HIDDEN || state == State.READY) && VoiceKeyboard.shown) { field = null; hide(); return; } // Still's own voice keyboard is up: it has the wave already.
        Rect keyboard = keyboard();
        if (state == State.LISTENING || state == State.WORKING) { place(keyboard); return; } // The field was captured at the tap; finish that first.
        AccessibilityNodeInfo focus = keyboard == null ? null : findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (eligible(focus) && inUse(focus)) { field = focus; show(keyboard); } else { field = null; hide(); }
    }
    /**
     * Where the on-screen keyboard is, or null when none is showing. Input focus alone isn't enough: a field keeps it
     * after the keyboard is dismissed (a chat box, a launcher's search), and no focus event says so. Only window types
     * and bounds are read here, never their contents (this is why the service asks for the interactive-window list).
     */
    private Rect keyboard() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
                Rect r = new Rect(); w.getBoundsInScreen(r); if (!r.isEmpty()) return r;
            }
        } catch (RuntimeException e) { Diagnostics.error("dictate_windows", e); }
        return null;
    }
    /** The field is in the window you're using, not a background or stale one (a search box left focused behind something else). */
    private static boolean inUse(AccessibilityNodeInfo node) {
        AccessibilityWindowInfo w = node.getWindow();
        return w != null && (w.isActive() || w.isFocused());
    }
    private boolean eligible(AccessibilityNodeInfo node) {
        return node != null && node.isEditable() && node.isEnabled() && node.isFocused() && !secret(node) && node.getPackageName() != null && !getPackageName().contentEquals(node.getPackageName());
    }
    /** Password fields (including ones toggled to visible) never get the bubble or an insertion. */
    static boolean secret(AccessibilityNodeInfo node) {
        if (node.isPassword()) return true;
        int type = node.getInputType(), cls = type & InputType.TYPE_MASK_CLASS, variation = type & InputType.TYPE_MASK_VARIATION;
        return cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
            || cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }

    // ---- The pebble ----

    private void show(Rect keyboard) {
        if (frame == null) build();
        if (!added) {
            removeStray();
            try { windows.addView(frame, params); added = true; live = new WeakReference<>(frame); } catch (RuntimeException e) { Diagnostics.error("dictate_bubble", e); return; }
            if (Motion.on()) { pebble.setAlpha(0); pebble.setScaleX(0.85f); pebble.setScaleY(0.85f); }
        }
        if (state == State.HIDDEN) {
            state = State.READY; pebble.setContentDescription("Dictate into this field"); pebble.setEnabled(true);
            pebble.animate().alpha(1).scaleX(1).scaleY(1).setDuration(Motion.on() ? 200 : 0).setInterpolator(Motion.SETTLE).start(); // Arrives like a drop settling.
        }
        place(keyboard);
    }
    /** Goes quietly (a quick fade) and leaves the screen to the app. */
    private void hide() {
        if (state == State.HIDDEN) return;
        state = State.HIDDEN;
        if (!added) return;
        pebble.animate().alpha(0).scaleX(0.9f).scaleY(0.9f).setDuration(Motion.on() ? 120 : 0).setInterpolator(Motion.GIVE)
            .withEndAction(() -> { if (state == State.HIDDEN) detach(); }).start();
    }
    private void detach() {
        if (added) { try { windows.removeViewImmediate(frame); } catch (RuntimeException e) { Diagnostics.error("dictate_bubble", e); } }
        added = false;
        if (stale && state == State.HIDDEN) { stale = false; frame = null; pebble = null; }
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility") // Drag calls performClick() for a tap, so TalkBack's click still works.
    private void build() {
        pebble = new Pebble(this, ink);
        frame = new FrameLayout(this); frame.setClipChildren(false); frame.setClipToPadding(false); frame.setPadding(margin, margin, margin, margin); // Room for the ink shadow.
        params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        params.setTitle("Still dictation");
        // The pill and pebble share this window, pinned at an edge: opening and closing move its far edge, and dragging moves it
        // all. Android would animate each move of the window's corner on its own, so the closed pebble slid across from where
        // the pill's end had been (and opening slid in from the edge). Our own animations already show the change.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) params.setCanPlayMoveAnimation(false);
        left = prefs.getBoolean("dictateLeft", false); anchor();
        frame.addView(pebble, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, (left ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL));
        pebble.setOnTouchListener(new Drag());
        pebble.setOnClickListener(v -> tap());
        // Hold the pebble soon after its words land: that dictation opens as a voice sample (report 3a3ff5dc). Touch holds
        // come from Drag; this listener also answers the accessibility action, offered only while there's a take to save.
        pebble.setOnLongClickListener(v -> { if (!canSave()) return false; Diagnostics.action("dictate_anywhere_sample", ""); SampleActivity.open(this, LastTake.PEBBLE); return true; });
        pebble.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info);
            if (canSave()) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Save the last dictation as a voice sample")); } });
        pebble.cancel.setOnClickListener(v -> cancel());
        pebble.confirm.setOnClickListener(v -> confirm());
    }
    /** Pinned to its edge: the window grows away from the edge as the pill opens, so the pebble's end stays put. */
    private void anchor() {
        params.gravity = Gravity.TOP | (left ? Gravity.LEFT : Gravity.RIGHT); params.x = 0;
        if (pebble != null) { FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) pebble.getLayoutParams(); if (lp != null) { lp.gravity = (left ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL; pebble.setLayoutParams(lp); } }
    }
    /** The remembered height, lifted above the keyboard when it would sit on it, and kept on screen. */
    private void place(Rect keyboard) {
        if (!added || dragging) return;
        Rect screen = windows.getCurrentWindowMetrics().getBounds(); int h = pebble.height() + 2 * margin, top = ink.dp(40);
        int y = Math.round(prefs.getFloat("dictateY", 0.42f) * screen.height()), floor = (keyboard != null ? keyboard.top : screen.height() - ink.dp(48)) - h + margin - ink.dp(8);
        y = Math.max(top, Math.min(y, floor));
        if (y != params.y) { params.y = y; windows.updateViewLayout(frame, params); }
    }

    /** How long after its words land a hold on the pebble saves that dictation as a voice sample. */
    static final long SAMPLE_WINDOW_MS = 2 * 60_000L;
    /** The pebble is resting and its last dictation is recent enough to hold for a sample. */
    private boolean canSave() { return state == State.READY && LastTake.recent(LastTake.PEBBLE, SAMPLE_WINDOW_MS); }

    /**
     * Drag the closed pebble anywhere; on release it glides to the nearer side and remembers where it sits. Held still
     * for a long press within {@link #SAMPLE_WINDOW_MS} of a dictation, it opens that dictation as a voice sample.
     */
    private final class Drag implements View.OnTouchListener {
        private float downX, downY; private int startX, startY; private boolean held; private View pressed;
        private final int slop = ViewConfiguration.get(DictateService.this).getScaledTouchSlop();
        private final Runnable hold = () -> { View v = pressed; if (v == null || dragging) return; held = true; v.setPressed(false); release(v); v.performLongClick(); };
        @Override public boolean onTouch(View v, MotionEvent e) {
            if (state != State.READY) return false; // Open or working: the pill stays where it is.
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downX = e.getRawX(); downY = e.getRawY(); v.setPressed(true); held = false; pressed = v;
                    handler.removeCallbacks(hold); if (canSave()) handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                    if (Motion.on()) v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).setInterpolator(Motion.GIVE).start(); // Pressed into the paper.
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (!dragging && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop) {
                        dragging = true; v.setPressed(false); handler.removeCallbacks(hold); if (!held) release(v);
                        Rect screen = windows.getCurrentWindowMetrics().getBounds(); // Free movement: measure from the left while dragging.
                        startX = left ? params.x : screen.width() - frame.getWidth() - params.x; startY = params.y; params.gravity = Gravity.TOP | Gravity.LEFT; params.x = startX;
                    }
                    if (dragging && added) { params.x = startX + Math.round(e.getRawX() - downX); params.y = startY + Math.round(e.getRawY() - downY); windows.updateViewLayout(frame, params); }
                }
                case MotionEvent.ACTION_UP -> { handler.removeCallbacks(hold); pressed = null; v.setPressed(false); if (!held) release(v); if (dragging) snap(); else if (!held) v.performClick(); }
                case MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(hold); pressed = null; v.setPressed(false); if (!held) release(v); if (dragging) snap(); }
                default -> { return false; }
            }
            return true;
        }
        private void release(View v) { if (Motion.on()) v.animate().scaleX(1).scaleY(1).setDuration(320).setInterpolator(Motion.SPRING).start(); }
    }
    private void snap() {
        Rect screen = windows.getCurrentWindowMetrics().getBounds(); int w = frame.getWidth(), h = frame.getHeight();
        left = params.x + w / 2 < screen.width() / 2; int target = left ? 0 : screen.width() - w;
        params.y = Math.max(ink.dp(40), Math.min(params.y, screen.height() - h - ink.dp(40)));
        prefs.edit().putBoolean("dictateLeft", left).putFloat("dictateY", params.y / (float) screen.height()).apply();
        ValueAnimator glide = ValueAnimator.ofInt(params.x, target); glide.setDuration(Motion.on() ? 220 : 0); glide.setInterpolator(Motion.SETTLE);
        glide.addUpdateListener(a -> { if (added) { params.x = (int) a.getAnimatedValue(); windows.updateViewLayout(frame, params); } });
        glide.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                dragging = false; anchor(); if (added) windows.updateViewLayout(frame, params); check(); // Back on its edge, above the keyboard if it's up.
            }
        });
        glide.start();
    }
    /** Opens the window to the pill's width first (anchored at the edge, so nothing jumps), then the pill grows into it. */
    private void open() {
        params.width = pebble.expandedWidth() + 2 * margin; windows.updateViewLayout(frame, params);
        pebble.mode(Pebble.Mode.LIVE); pebble.openTo(true, null);
    }
    /** Back to a pebble; the window shrinks to fit once the pill has closed, so it never covers more of the app than it shows. */
    private void close(Runnable then) {
        pebble.openTo(false, () -> {
            if (frame != null) { params.width = WindowManager.LayoutParams.WRAP_CONTENT; if (added) windows.updateViewLayout(frame, params); }
            if (then != null) then.run();
        });
    }

    // ---- Listening, only after a tap ----

    private void tap() {
        if (state != State.READY || field == null) return;
        if (!field.refresh() || !field.isFocused() || !eligible(field)) { check(); return; } // Focus moved without an event.
        boolean debug = BuildConfig.DEBUG && new File(getFilesDir(), DEBUG_WAV).exists();
        if (!Dictation.ready(this)) { toast("Download the speech model in Still’s settings first."); Diagnostics.action("dictate_anywhere_no_model", ""); return; }
        if (!debug && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Allow the microphone for Still in its settings, then tap again."); Diagnostics.action("dictate_anywhere_no_mic", ""); return;
        }
        handler.removeCallbacks(release);
        if (cancelTidy != null) { cancelTidy.run(); cancelTidy = null; } // A new dictation supersedes the last one's tidy-up.
        LastTake.drop(this); // And the last one's recording goes.
        if (debug) startDebugAudio();
        else {
            try { Pebble p = pebble; recorder = new Dictation.Recorder(p::level); }
            catch (Exception e) { Diagnostics.error("dictate_anywhere_mic", e); toast("The microphone isn’t available."); return; }
        }
        state = State.LISTENING; listening = true; startedAt = System.currentTimeMillis(); pebble.setContentDescription("Listening");
        place(keyboard()); open();
        worker.execute(() -> Dictation.load(this)); // Load the model while you speak.
        handler.postDelayed(autoStop, MAX_LISTEN_MS);
        Diagnostics.action("dictate_anywhere_listen", String.valueOf(field.getPackageName()));
    }
    /** X: the recording is dropped, nothing is transcribed or typed, and the pill closes back to the pebble. */
    private void cancel() {
        if (state != State.LISTENING) return;
        handler.removeCallbacks(autoStop); stopDebugAudio();
        Dictation.Recorder r = recorder; recorder = null; if (r != null) worker.execute(r::stop);
        pebble.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        Diagnostics.action("dictate_anywhere_cancel", String.valueOf(field.getPackageName()));
        state = State.WORKING; listening = false; pebble.mode(Pebble.Mode.MARK); // Closing: not tappable until it's a pebble again.
        close(() -> { handler.postDelayed(release, RELEASE_AFTER_MS); idle(); });
    }
    /** Tick (or two minutes): stop, transcribe while the pebble's wave flows, insert, then the clean-up swap. */
    private void confirm() {
        if (state != State.LISTENING) return;
        handler.removeCallbacks(autoStop);
        Dictation.Recorder r = recorder; recorder = null; boolean debug = debugAudio != null; stopDebugAudio();
        pebble.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        state = State.WORKING; listening = false; pebble.setContentDescription("Transcribing"); pebble.mode(Pebble.Mode.FLOWING); close(null);
        AccessibilityNodeInfo target = field; String app = String.valueOf(target.getPackageName());
        worker.execute(() -> {
            java.util.function.Consumer<String> land = raw -> {
                cancelTranscribe = null;
                String heard = Vocabulary.apply(this, raw); // The vocabulary pass, right after speech-to-text (Cleanup runs it again after tidying).
                if (heard == null) { done("Couldn’t transcribe that. Try again."); return; }
                if (heard.isEmpty()) { done("Didn’t catch anything."); return; }
                Placed placed = insert(target, heard, app); done(null);
                if (placed != null) tidy(target, placed, app);
            };
            try {
                float[] samples = debug ? Dictation.readWav(new File(getFilesDir(), DEBUG_WAV)) : r.stop();
                Runnable cancel = Transcribe.recording(this, samples, "dictate_anywhere", result -> land.accept(result.textOrNull())); // The tier's text: the cloud when Better transcription is on and available, else Parakeet.
                handler.post(() -> { if (state == State.WORKING) cancelTranscribe = cancel; });
            } catch (Exception | OutOfMemoryError e) { Diagnostics.error("dictate_anywhere_transcribe", e); handler.post(() -> land.accept(null)); }
        });
    }
    private void done(String message) {
        if (message != null) toast(message);
        handler.postDelayed(release, RELEASE_AFTER_MS); // ~700 MB; dropped once dictation has gone quiet for a while.
        if (pebble != null) pebble.mode(Pebble.Mode.MARK);
        idle();
    }
    /** Back to an idle pebble that's on screen, then the usual check: it stays for a field you're typing in, or goes. */
    private void idle() {
        state = added ? State.READY : State.HIDDEN; if (pebble != null) pebble.setContentDescription("Dictate into this field");
        check();
    }

    /** Debug builds: the test WAV plays the part of the microphone, so the wave moves with real speech levels. */
    private void startDebugAudio() {
        try { debugAudio = Dictation.readWav(new File(getFilesDir(), DEBUG_WAV)); } catch (Exception e) { debugAudio = new float[0]; }
        long start = System.currentTimeMillis(); float[] audio = debugAudio; Pebble p = pebble;
        debugLevels = new Runnable() {
            @Override public void run() {
                int at = (int) ((System.currentTimeMillis() - start) * 16), n = 1600; double sum = 0; int count = 0;
                for (int i = at; i < Math.min(audio.length, at + n); i++) { sum += audio[i] * audio[i]; count++; }
                p.level(count == 0 ? 0 : (float) Math.min(1, Math.sqrt(sum / count) * 32768 / 6000)); handler.postDelayed(this, 100);
            }
        };
        handler.post(debugLevels);
    }
    private void stopDebugAudio() { if (debugLevels != null) handler.removeCallbacks(debugLevels); debugLevels = null; debugAudio = null; }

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
        CharSequence current = contents(node);
        int at = placed.at >= 0 ? placed.at : node.getTextSelectionEnd() - placed.words.length() - placed.trailing, end = at + placed.words.length();
        if (at < 0 || end > current.length() || !current.subSequence(at, end).toString().equals(placed.words)) return false; // Edited since: leave it.
        int cursor = node.getTextSelectionEnd(); boolean after = cursor >= end;
        Bundle args = new Bundle(); args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current.subSequence(0, at) + cleaned + current.subSequence(end, current.length()));
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false;
        if (after) { Bundle sel = new Bundle(); int c = cursor + cleaned.length() - placed.words.length(); sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, c); sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, c); node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel); }
        return true;
    }

    // ---- Insertion ----

    /** What's really typed in the field, without its placeholder ({@link #typed}). */
    static CharSequence contents(AccessibilityNodeInfo node) {
        return typed(node.getText(), node.isShowingHintText(), node.getHintText(), node.getContentDescription(), node.getTooltipText(), node.getTextSelectionStart(), node.getTextSelectionEnd());
    }
    /**
     * The field's real text, or "" when what it reports is only its placeholder. Some apps (WhatsApp's "Message") report
     * the hint as the text without setting showingHintText. So it's a placeholder when: Android says so; or the text is
     * the hint (unless the cursor sits past the start, which only real text allows); or, for apps that expose no hint,
     * the text is the field's content description or tooltip and the cursor is reported at 0. No hint words are guessed.
     */
    static CharSequence typed(CharSequence text, boolean showingHint, CharSequence hint, CharSequence description, CharSequence tooltip, int selStart, int selEnd) {
        if (text == null || showingHint) return "";
        String t = text.toString().trim(); if (t.isEmpty()) return text;
        boolean pastStart = selStart > 0 || selEnd > 0, atStart = selStart == 0 && selEnd == 0;
        if (!pastStart && same(t, hint)) return "";
        if (atStart && (same(t, description) || same(t, tooltip))) return "";
        return text;
    }
    private static boolean same(String trimmed, CharSequence other) { return other != null && trimmed.equals(other.toString().trim()); }


    /** Where the words went: their start in the field ({@code -1} when pasted, found from the cursor) and the space typed after them. */
    record Placed(String words, int at, int trailing) {}

    /** Inserts at the cursor (replacing any selection) and keeps the rest of the field; pastes when the app won't take SET_TEXT. Null when only copied. */
    private Placed insert(AccessibilityNodeInfo node, String text, String app) {
        String method; Placed placed = null;
        if (!node.refresh() || !node.isEditable() || secret(node)) {
            copy(text); toast("The text box closed. Your words are copied; paste them where you like."); method = "copied";
        } else {
            CharSequence current = contents(node);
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

    /** Whether the pebble shows while you type. On by default (as before blocks used this service); off when the service was first turned on from Blocked apps. */
    static boolean pebbleOn(Context c) { return c.getSharedPreferences("still", 0).getBoolean("dictatePebble", true); }
    static void setPebble(Context c, boolean on) { c.getSharedPreferences("still", 0).edit().putBoolean("dictatePebble", on).apply(); }
    /** On connecting: a service turned on with no pebble choice stored (set up before blocks) keeps the pebble. */
    static void choosePebbleOnConnect(SharedPreferences p) { if (!p.contains("dictatePebble")) p.edit().putBoolean("dictatePebble", true).apply(); }

    /** From Blocked apps: Android's switch, without bringing the pebble unless it was already chosen. */
    static void turnOnForBlocks(Activity activity) {
        SharedPreferences p = activity.getSharedPreferences("still", 0);
        // Android's own switch, not the bound list: a service that's on but not bound yet (just upgraded, or after a crash) still counts.
        // Only on Agree: No thanks changes nothing.
        AccessibilityDisclosure.openSettings(activity, () -> {
            if (!switchedOn(activity) && !p.contains("dictatePebble")) setPebble(activity, false);
            Diagnostics.action("block_watch_enable", "");
        });
    }
    /** Switches Android's switch for this service off from inside Still. False if the service isn't connected to do it. */
    static boolean turnOffSelf() {
        DictateService s = connected.get(); if (s == null) return false;
        s.disableSelf(); return true;
    }

    /** Whether Android's accessibility switch for this service is on (Settings.Secure), bound or not. */
    static boolean switchedOn(Context c) {
        return listed(Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), c.getPackageName(), DictateService.class.getName());
    }
    /** Whether {@code setting} (Settings.Secure's colon-separated "package/class" list, class maybe ".Short") names this service. */
    static boolean listed(String setting, String pkg, String cls) {
        if (setting == null) return false;
        for (String entry : setting.split(":")) {
            int slash = entry.indexOf('/'); if (slash <= 0 || !entry.substring(0, slash).trim().equals(pkg)) continue;
            String c = entry.substring(slash + 1).trim(); if (c.startsWith(".")) c = pkg + c;
            if (c.equals(cls)) return true;
        }
        return false;
    }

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
        Runnable[] again = new Runnable[1];
        Runnable refresh = () -> {
            boolean service = enabled(activity), on = service && pebbleOn(activity), mic = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            about.setText(on ? "On. While you’re typing, a small wave appears at the edge of the screen (never in password fields). Tap it and speak, then tap the tick; the words go in at the cursor. The X throws the recording away. Drag it to either side."
                : "While you’re typing in any app, a small wave appears at the edge of the screen. Tap it, speak, and the words are typed in. Still uses Android’s accessibility permission only to see whether a keyboard is up, find the text box you’re typing in, and type into it. It doesn’t read anything else on screen, and listens only after you tap. (Blocked apps use the same switch, and see only which app is in front.)");
            rows.removeAllViews();
            if (!mic) rows.addView(ink.link("Allow the microphone", () -> activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7)));
            boolean blocking = !Blocks.get(activity).all().isEmpty();
            if (on && blocking) rows.addView(ink.link("Turn off", () -> { setPebble(activity, false); again[0].run(); })); // Android's switch stays on for blocked apps.
            else if (service && !on) rows.addView(ink.link("Turn on", () -> { setPebble(activity, true); again[0].run(); })); // Already on for blocked apps.
            else if (!service) rows.addView(ink.link("Turn on in Android settings", () -> AccessibilityDisclosure.openSettings(activity, () -> setPebble(activity, true)))); // The disclosure first; the pebble only on Agree.
            if (service) AccessibilityDisclosure.bankNote(activity, ink, rows, again[0]); // Also the way to switch it off altogether.
            if (!service) {
                rows.addView(ink.text("If Android says it’s a restricted setting: open App info, tap the three-dot menu, choose Allow restricted settings, then turn it on again.", 14, ink.soft, ink.sans));
                rows.addView(ink.link("Open App info", () -> activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.getPackageName())))));
            }
        };
        again[0] = refresh; refresh.run();
        // Coming back from Android's settings refreshes the state in place.
        panel.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { if (focused && panel.isAttachedToWindow()) refresh.run(); });
    }
    /**
     * Accessibility settings, scrolled to and highlighting Still's entry (the details page itself is a system-only action).
     * Never call this to turn the switch on: go through {@link AccessibilityDisclosure#openSettings}, which asks first.
     */
    static void showSettings(Activity activity) {
        String key = new ComponentName(activity, DictateService.class).flattenToString(); Bundle args = new Bundle(); args.putString(":settings:fragment_args_key", key);
        activity.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", key).putExtra(":settings:show_fragment_args", args));
    }
}
