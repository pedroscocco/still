package dev.still.launcher;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/**
 * Hold and drag to reorder rows in a vertical list (the Habits page). A long-press lifts the row like a slip of paper
 * (scaled up a hair, the ink-tinted shadow under it); dragging slides it past its neighbours, which settle into the gap;
 * letting go drops it in place and reports the new index. A long-press released without moving does the row's ordinary
 * long-press instead (change the habit). Screen readers get "Move up" and "Move down" actions. Only the first
 * {@code count} children of the list move; anything after them (the foot) stays put.
 */
final class Reorder {
    private Reorder() {}

    private static final int MOVE_UP = View.generateViewId(), MOVE_DOWN = View.generateViewId();

    /**
     * @param longPress the row's ordinary long-press (when it isn't dragged)
     * @param moved called with the row's new index after it was dropped somewhere else
     */
    @SuppressLint("ClickableViewAccessibility") // Taps and long-presses still go through performClick / performLongClick; only the drag is consumed.
    static void attach(View row, LinearLayout list, int count, Ink ink, Runnable longPress, IntConsumer moved) {
        float[] y = new float[2]; // Last raw Y, and the raw Y the drag measures from.
        boolean[] state = new boolean[3]; // Finger down, dragging, moved.
        row.setOnLongClickListener(v -> {
            if (!state[0] || count < 2) { longPress.run(); return true; } // From a keyboard or screen reader, or nothing to reorder.
            state[1] = true; state[2] = false; y[1] = y[0];
            v.getParent().requestDisallowInterceptTouchEvent(true); // The scroll view leaves the finger to us now.
            ink.lift(v, 0); v.animate().scaleX(1.02f).scaleY(1.02f).translationZ(ink.dp(6)).setDuration(Motion.on() ? 150 : 0).setInterpolator(Motion.SETTLE).start();
            return true;
        });
        row.setOnTouchListener((v, e) -> {
            y[0] = e.getRawY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> { state[0] = true; state[1] = false; return false; }
                case MotionEvent.ACTION_MOVE -> {
                    if (!state[1]) return false;
                    float dy = y[0] - y[1]; v.setTranslationY(dy);
                    int i = list.indexOfChild(v);
                    if (dy > 0 && i + 1 < count) { View below = list.getChildAt(i + 1); if (dy > below.getHeight() / 2f) { swap(list, below, i, -v.getHeight()); y[1] += below.getHeight(); v.setTranslationY(dy - below.getHeight()); state[2] = true; } }
                    else if (dy < 0 && i > 0) { View above = list.getChildAt(i - 1); if (-dy > above.getHeight() / 2f) { swap(list, above, i, v.getHeight()); y[1] -= above.getHeight(); v.setTranslationY(dy + above.getHeight()); state[2] = true; } }
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    state[0] = false; if (!state[1]) return false;
                    state[1] = false; v.setPressed(false);
                    v.animate().translationY(0).scaleX(1).scaleY(1).translationZ(0).setDuration(Motion.on() ? 200 : 0).setInterpolator(Motion.SETTLE).start();
                    if (state[2]) { Motion.confirm(v); moved.accept(list.indexOfChild(v)); }
                    else if (e.getActionMasked() == MotionEvent.ACTION_UP) longPress.run();
                    return true;
                }
                default -> { return state[1]; }
            }
        });
        View.AccessibilityDelegate base = row.getAccessibilityDelegate(); // Keeps the row's own (checkable, "Change habit").
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                if (base != null) base.onInitializeAccessibilityNodeInfo(host, info); else super.onInitializeAccessibilityNodeInfo(host, info);
                int i = list.indexOfChild(host);
                if (i > 0) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(MOVE_UP, "Move up"));
                if (i >= 0 && i + 1 < count) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(MOVE_DOWN, "Move down"));
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                int i = list.indexOfChild(host), to = action == MOVE_UP ? i - 1 : action == MOVE_DOWN ? i + 1 : -1;
                if (to < 0 || to >= count || i < 0) return base != null ? base.performAccessibilityAction(host, action, args) : super.performAccessibilityAction(host, action, args);
                list.removeView(host); list.addView(host, to); moved.accept(to); return true;
            }
        });
    }

    /**
     * Moves {@code other} to the dragged row's index {@code i} (so the dragged row takes its place) and lets it settle
     * into its new spot from where it was drawn, {@code shift} pixels away.
     */
    private static void swap(LinearLayout list, View other, int i, float shift) {
        list.removeView(other); list.addView(other, i);
        other.setTranslationY(-shift); other.animate().translationY(0).setDuration(Motion.on() ? 200 : 0).setInterpolator(Motion.SETTLE).start();
    }
}
