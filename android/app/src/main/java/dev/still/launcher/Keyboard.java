package dev.still.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/**
 * The on-screen keyboard, raised and lowered the same way everywhere in Still (report 36c604f6: it stopped coming up
 * anywhere, even on the report page).
 *
 * <p>{@link #show} focuses the field and asks for the keyboard through the window's insets controller once the
 * window has input focus (a request made before that can be dropped). It then watches for about a second: if no
 * keyboard insets arrive, it logs {@code ime_show_failed} (where, whether the window had focus, whether the field was
 * served; never any text) and tries once more through {@link InputMethodManager#showSoftInput}. If the window still had
 * no input focus while Still was in front, it also asks the system to bring Still's task to the front again, which
 * hands focus back to it. What happened next is logged as {@code ime_show_recovered} or a second
 * {@code ime_show_failed}. {@link #hide} cancels any pending show, so Still never fights its own hides.
 *
 * <p>Only one request is pending at a time: a newer show or any hide replaces it. A request is dropped when its field
 * loses focus, leaves the screen, or the keyboard was seen up at any moment (so a keyboard you dismiss stays down).
 */
final class Keyboard {
    private Keyboard() {}
    static final long CHECK_MS = 1000, POLL_MS = 100;
    /** Debug builds (smoke-keyboard.py): drop the next N insets requests, as if the system lost them, to test the recovery. */
    static int debugDrop = 0;
    private static Pending pending;
    private static Activity resumed;

    /** MainActivity reports when it's in front, so a missing window focus can be told from a page simply out of view. */
    static void resumed(Activity activity, boolean on) { if (on) resumed = activity; else if (resumed == activity) resumed = null; }

    /** Focuses {@code field} and raises the keyboard for it; {@code where} names the place for diagnostics. */
    static void show(EditText field, String where) {
        if (field == null) return; cancel();
        field.requestFocus();
        Pending p = new Pending(field, where); pending = p; p.start();
    }
    /** Lowers the keyboard for {@code field}'s window (if it has one) and drops any pending show. */
    static void hide(View field) {
        cancel(); if (field == null) return;
        WindowInsetsController c = field.getWindowInsetsController(); if (c != null) c.hide(WindowInsets.Type.ime());
    }
    /** Drops a pending show without touching the keyboard. */
    static void cancel() { Pending p = pending; pending = null; if (p != null) p.stop(); }

    static boolean up(View view) { WindowInsets w = view == null ? null : view.getRootWindowInsets(); return w != null && w.isVisible(WindowInsets.Type.ime()); }

    private static final class Pending implements Runnable, ViewTreeObserver.OnWindowFocusChangeListener {
        final EditText field; final String where; final long at = SystemClock.uptimeMillis();
        boolean asked, retried, nudged, stopped, listening; long deadline;
        Pending(EditText field, String where) { this.field = field; this.where = where; }

        void start() {
            if (field.hasWindowFocus()) ask();
            else { field.getViewTreeObserver().addOnWindowFocusChangeListener(this); listening = true; } // Asked once the window has input focus.
            deadline = at + CHECK_MS * Math.max(1, Math.round(android.animation.ValueAnimator.getDurationScale()));
            field.postDelayed(this, POLL_MS);
        }
        void stop() { stopped = true; field.removeCallbacks(this); unlisten(); }
        private void unlisten() { if (listening && field.getViewTreeObserver().isAlive()) field.getViewTreeObserver().removeOnWindowFocusChangeListener(this); listening = false; }

        @Override public void onWindowFocusChanged(boolean hasFocus) { if (hasFocus && !stopped && !asked) { unlisten(); ask(); } }

        private void ask() {
            asked = true;
            if (BuildConfig.DEBUG && debugDrop > 0) { debugDrop--; return; } // As if the request were lost.
            WindowInsetsController c = field.getWindowInsetsController(); if (c != null) c.show(WindowInsets.Type.ime());
        }

        @Override public void run() {
            if (stopped || pending != this) return;
            if (!field.isAttachedToWindow() || !field.isShown() || !field.isFocused() || !field.isEnabled()) { done(); return; } // Moved on.
            if (up(field)) { if (retried) Diagnostics.action("ime_show_recovered", where + (nudged ? ", after refocus" : ", after fallback") + ", " + (SystemClock.uptimeMillis() - at) + " ms"); done(); return; }
            if (hardwareKeyboard(field.getContext())) { done(); return; } // A physical keyboard: none on screen is expected.
            if (SystemClock.uptimeMillis() < deadline) { field.postDelayed(this, POLL_MS); return; }
            if (retried) { Diagnostics.action("ime_show_failed", where + ", gave up, " + state()); done(); return; }
            retried = true; Diagnostics.action("ime_show_failed", where + ", " + state());
            Activity activity = activity(field.getContext());
            if (!field.hasWindowFocus() && activity != null && resumed == activity && !activity.isFinishing()) {
                // In front but without input focus: nothing can raise a keyboard here. Bring the task forward again
                // (no lifecycle change when it's already in front), which gives its top window the focus back.
                nudged = true;
                try { activity.getSystemService(ActivityManager.class).moveTaskToFront(activity.getTaskId(), 0); } catch (RuntimeException e) { Diagnostics.error("ime_refocus", e); }
            }
            if (!asked) { unlisten(); ask(); }
            else { WindowInsetsController c = field.getWindowInsetsController(); if (c != null) c.show(WindowInsets.Type.ime()); }
            InputMethodManager imm = field.getContext().getSystemService(InputMethodManager.class);
            if (imm != null) {
                if (!imm.isActive(field)) imm.restartInput(field); // The input method lost track of the field: connect it again. (Not while it's served: a slow keyboard would restart.)
                imm.showSoftInput(field, 0);
            }
            deadline = SystemClock.uptimeMillis() + CHECK_MS; field.postDelayed(this, POLL_MS);
        }
        private void done() { if (pending == this) pending = null; stop(); }
        /** For diagnostics only: whether the window had input focus and whether the input method served the field. No text. */
        private String state() {
            InputMethodManager imm = field.getContext().getSystemService(InputMethodManager.class);
            return "window " + (field.hasWindowFocus() ? "focused" : "unfocused") + ", field " + (imm != null && imm.isActive(field) ? "served" : "not served") + (asked ? "" : ", never asked");
        }
    }

    private static boolean hardwareKeyboard(Context c) {
        Configuration config = c.getResources().getConfiguration();
        return config.keyboard != Configuration.KEYBOARD_NOKEYS && config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO;
    }
    private static Activity activity(Context c) {
        while (c instanceof ContextWrapper w) { if (c instanceof Activity a) return a; c = w.getBaseContext(); }
        return null;
    }
}
