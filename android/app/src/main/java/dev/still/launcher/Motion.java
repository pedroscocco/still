package dev.still.launcher;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import java.util.ArrayList;
import java.util.List;

/**
 * Still's motion: ink pressed into paper, and water that settles. Every motion ends at rest; nothing loops for longer
 * than the state it explains (listening, transcribing, thinking, and home in view for the water's slow drift). With the system's Remove animations setting
 * (animator duration scale 0) nothing moves: animators jump to their end and the loops below never start.
 * See DESIGN.md, Motion.
 */
final class Motion {
    private Motion() {}

    /** Arrivals: a confident deceleration. */
    static final Interpolator SETTLE = new DecelerateInterpolator(2f);
    /** A press giving way: quick and soft. */
    static final Interpolator GIVE = new DecelerateInterpolator(1.5f);
    /** Release: back to rest with the faintest overshoot, like a spring under the paper. */
    static final Interpolator SPRING = new OvershootInterpolator(1.6f);

    static boolean on() { return ValueAnimator.areAnimatorsEnabled(); }

    /**
     * Pressing a pill or pebble presses the ink into the paper: it shrinks a touch and its shadow lowers, then springs
     * back on release. Pebbles also tick under the thumb, like a key. The click itself is untouched (the listener returns false).
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility") // Returns false: the view still performs its own click.
    static void pressable(View view, boolean pebble) {
        float scale = pebble ? 0.92f : 0.96f;
        view.setOnTouchListener((v, e) -> {
            if (!v.isEnabled()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(scale).scaleY(scale).translationZ(-v.getElevation() * 0.75f).setDuration(90).setInterpolator(GIVE).start();
                    if (pebble) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1).scaleY(1).translationZ(0).setDuration(320).setInterpolator(SPRING).start();
                default -> {}
            }
            return false;
        });
    }

    /** A new page arrives along one axis: deeper pages rise a little from below, going back settles from above. */
    static void enter(View page, boolean deeper, float distancePx) {
        if (!on()) return;
        page.setAlpha(0); page.setTranslationY(deeper ? distancePx : -distancePx * 0.6f);
        page.animate().alpha(1).translationY(0).setDuration(deeper ? 240 : 200).setInterpolator(SETTLE).start();
    }

    /** A slow breath of opacity while something truthful is happening (thinking, transcribing). Cancel it when that ends. */
    static ValueAnimator breathe(View view, float low, float high) {
        if (!on()) { view.setAlpha(low); return null; }
        ObjectAnimator a = ObjectAnimator.ofFloat(view, View.ALPHA, high, low); a.setDuration(1100); a.setRepeatCount(ValueAnimator.INFINITE);
        a.setRepeatMode(ValueAnimator.REVERSE); a.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()); a.start(); return a;
    }
    static void stop(ValueAnimator a) { if (a != null) a.cancel(); }

    /** Lands something back at rest: a short settle from slightly small, at full ink. */
    static void settle(View view) {
        if (!on()) { view.setAlpha(1); return; }
        view.setScaleX(0.9f); view.setScaleY(0.9f);
        view.animate().alpha(1).scaleX(1).scaleY(1).setDuration(380).setInterpolator(SPRING).start();
    }

    /**
     * Debug builds only, and only after {@code adb shell setprop log.tag.StillMotion DEBUG}: logs "name frameTimeNanos value"
     * (tag StillMotion) for each named value on every frame while it runs, read just before the frame is drawn, so
     * scripts/motion-check.py --trace sees exactly what was drawn at each vsync. Returns what stops it.
     */
    static Runnable trace(View view, String[] names, java.util.function.IntSupplier[] values) {
        if (!BuildConfig.DEBUG || !android.util.Log.isLoggable(TRACE, android.util.Log.DEBUG)) return () -> {};
        android.view.Choreographer clock = android.view.Choreographer.getInstance(); boolean[] on = {true}; long[] vsync = {0};
        android.view.ViewTreeObserver.OnPreDrawListener log = () -> {
            long t = vsync[0]; if (t == 0) return true;
            for (int i = 0; i < names.length; i++) android.util.Log.d(TRACE, names[i] + " " + t + " " + values[i].getAsInt());
            return true;
        };
        android.view.Choreographer.FrameCallback tick = new android.view.Choreographer.FrameCallback() { // A frame every vsync, even when nothing in the window changes (the keyboard moving).
            @Override public void doFrame(long nanos) { if (on[0]) { vsync[0] = nanos; view.invalidate(); clock.postFrameCallback(this); } }
        };
        android.view.ViewTreeObserver observer = view.getViewTreeObserver(); observer.addOnPreDrawListener(log); clock.postFrameCallback(tick);
        return () -> { on[0] = false; if (observer.isAlive()) observer.removeOnPreDrawListener(log); };
    }
    private static final String TRACE = "StillMotion";

    /**
     * Debug builds only: a finger swipe from (x, y0) to (x, y1) over {@code ms}, at a steady speed, one move per
     * frame, delivered through the activity like a real touch, so the release has a real velocity (adb's
     * {@code input swipe} usually lets go at zero speed). Spec "x,y0,y1,ms". For checking motion with motion-check.py.
     */
    static void debugSwipe(android.app.Activity activity, String spec) {
        if (!BuildConfig.DEBUG) return;
        String[] v = spec.split(","); float x = Float.parseFloat(v[0]), y0 = Float.parseFloat(v[1]), y1 = Float.parseFloat(v[2]); long ms = Long.parseLong(v[3]);
        android.view.Choreographer clock = android.view.Choreographer.getInstance(); long[] down = {0};
        clock.postFrameCallback(new android.view.Choreographer.FrameCallback() {
            @Override public void doFrame(long nanos) {
                long now = nanos / 1_000_000L; // The frame's vsync, as a real touch is sampled (uptime and frame times share a clock).
                if (down[0] == 0) { down[0] = now; touch(activity, down[0], now, MotionEvent.ACTION_DOWN, x, y0); clock.postFrameCallback(this); return; }
                float f = (now - down[0]) / (float) ms, y = y0 + (y1 - y0) * f; // Steady to the last frame (it may pass y1 by a little), so the release keeps the speed.
                touch(activity, down[0], now, MotionEvent.ACTION_MOVE, x, y);
                if (f >= 1) touch(activity, down[0], now, MotionEvent.ACTION_UP, x, y); else clock.postFrameCallback(this);
            }
        });
    }
    private static void touch(android.app.Activity activity, long down, long now, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(down, now, action, x, y, 0); e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        activity.dispatchTouchEvent(e); e.recycle();
    }

    /** The phone confirms an outcome you can't see yet (an app opening, a report sent). Follows the system touch-feedback setting. */
    static void confirm(View view) { if (view != null) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM); }
    static void reject(View view) { if (view != null) view.performHapticFeedback(HapticFeedbackConstants.REJECT); }

    /**
     * Listening: ink rings spread from the pebble like water around a dropped stone, as many and as dark as your voice.
     * Drawn on the parent's overlay, so it costs no layout; it animates only while recording and fades out when stopped.
     */
    static final class Listening extends Drawable {
        private final View pebble, parent; private final float radius, spread, stroke; private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<float[]> rings = new ArrayList<>(); // {born ms, strength, life ms}
        private final RectF box = new RectF();
        private volatile float target; private float level; private long lastRing, lastFrame; private boolean listening; private ValueAnimator clock;

        Listening(View pebble, int color, float radiusPx, float spreadPx, float strokePx) {
            this.pebble = pebble; this.parent = (View) pebble.getParent(); radius = radiusPx; spread = spreadPx; stroke = strokePx;
            paint.setStyle(Paint.Style.STROKE); paint.setColor(color);
        }
        /** The 0–1 microphone level, from any thread. */
        void level(float value) { target = value; }

        void start() {
            if (listening || !on()) return; listening = true;
            if (clock == null) {
                setBounds(0, 0, parent.getWidth(), parent.getHeight()); parent.getOverlay().add(this);
                clock = ValueAnimator.ofFloat(0, 1); clock.setDuration(1000); clock.setRepeatCount(ValueAnimator.INFINITE);
                clock.addUpdateListener(a -> tick());
            }
            lastRing = 0; lastFrame = 0; if (!clock.isStarted()) clock.start();
        }
        /** Stops making rings; the last ones spread out and fade, then the drawing stops. */
        void stop() { listening = false; target = 0; }
        /** Gone at once (the page is going away). */
        void clear() { listening = false; rings.clear(); if (clock != null) { clock.cancel(); clock = null; parent.getOverlay().remove(this); } }

        private void tick() {
            long now = android.os.SystemClock.uptimeMillis(); float dt = lastFrame == 0 ? 16 : Math.min(64, now - lastFrame); lastFrame = now;
            float t = target; level += (t - level) * (t > level ? Math.min(1, dt / 60f) : Math.min(1, dt / 260f)); // Fast attack, slow release.
            if (listening) {
                long gap = level > 0.06f ? (long) (380 - 260 * Math.min(1, level * 1.6f)) : 1500; // A slow breath when you're quiet.
                if (now - lastRing >= gap) { rings.add(new float[]{now, level > 0.06f ? 0.35f + 0.65f * Math.min(1, level * 1.8f) : 0.4f, level > 0.06f ? 1100 - 450 * Math.min(1, level * 1.6f) : 1300}); lastRing = now; }
                if (!pebble.isPressed()) { float s = 1 + 0.06f * Math.min(1, level * 1.5f); pebble.setScaleX(s); pebble.setScaleY(s); } // A finger on it (a tap, or holding stop): the press owns the scale.
            }
            rings.removeIf(r -> now - r[0] > r[2]);
            if (!listening && rings.isEmpty()) { clock.cancel(); clock = null; parent.getOverlay().remove(this); return; }
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            long now = android.os.SystemClock.uptimeMillis();
            float cx = pebble.getLeft() + pebble.getWidth() / 2f, cy = pebble.getTop() + pebble.getHeight() / 2f, hw = pebble.getWidth() / 2f, hh = pebble.getHeight() / 2f;
            for (float[] r : rings) {
                float p = (now - r[0]) / r[2]; if (p < 0 || p > 1) continue;
                float eased = 1 - (1 - p) * (1 - p) * (1 - p), grow = 2 + spread * eased; // Spreads fast, then slows like water.
                paint.setStrokeWidth(stroke * (1 - 0.5f * p)); paint.setAlpha(Math.round(255 * 0.55f * r[1] * (1 - p) * (1 - p)));
                box.set(cx - hw - grow, cy - hh - grow, cx + hw + grow, cy + hh + grow); canvas.drawRoundRect(box, radius + grow, radius + grow, paint);
            }
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
