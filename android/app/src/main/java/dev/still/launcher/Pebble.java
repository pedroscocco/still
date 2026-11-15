package dev.still.launcher;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageButton;
import android.widget.ImageView;

/**
 * The dictate-anywhere pebble: a paper pebble with a hand-drawn cobalt wave, floating over other apps. Tapped, it opens
 * into a pill: cancel (X) on the left, the wave in the middle, now live and moving with your voice, and confirm (a filled
 * ink tick) on the right. While the words are transcribed it is a pebble again and its wave flows slowly, then settles.
 *
 * It is always printed in the day palette (cobalt on paper, with an ink-tinted shadow and a faint ink edge) so it reads
 * the same over light and dark apps. The wave is drawn here rather than as a vector icon because it moves; it has the
 * same pen as the water line on home (a stroke and a fainter, shorter echo, a slow swell with a tremor).
 * {@link DictateService} owns the states; this view only draws them. With Remove animations on nothing moves: the pill
 * opens and closes at once and the wave holds still.
 */
@SuppressLint("ViewConstructor") // Built in code with its palette; never inflated.
final class Pebble extends ViewGroup {
    enum Mode { MARK, LIVE, FLOWING }

    private final Ink ink; private final int size, wide, inset;
    private final GradientDrawable paper = new GradientDrawable();
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG), echoPen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path(), echo = new Path();
    final ImageButton cancel, confirm;

    private float open; private ValueAnimator opening, clock;
    private Mode mode = Mode.MARK; private volatile float target; private float level, phase, echoPhase, speed, echoSpeed, rest, echoRest, waveAlpha = 1; private long lastFrame, flowStart;

    Pebble(Context c, Ink ink) {
        super(c); this.ink = ink; size = ink.dp(52); wide = ink.dp(196); inset = ink.dp(13);
        setWillNotDraw(false); setClipChildren(false);
        paper.setColor(ink.paper); paper.setStroke(Math.max(1, ink.dp(0.8f)), Ink.alpha(ink.ink, 0.16f)); // A faint printed edge, so paper still reads on a white app.
        setBackground(paper); // Press feedback is the press into the paper (DictateService.Drag); a ripple would grey the whole pill as it opens.
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius()); }
        });
        ink.lift(this, 4); // Pressable, so it lifts: the ink-tinted shadow of Still's pebbles.
        for (Paint p : new Paint[]{pen, echoPen}) { p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(ink.accent); }
        pen.setStrokeWidth(ink.dp(2.2f)); echoPen.setStrokeWidth(ink.dp(1.6f));

        cancel = new ImageButton(c); cancel.setImageResource(R.drawable.ic_close); cancel.setContentDescription("Cancel");
        cancel.setImageTintList(ColorStateList.valueOf(ink.accent)); cancel.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(Ink.alpha(ink.ink, 0.14f)), null, ink.shape(ink.paper, 26, false))); // Ripple only: the pill's own paper and edge show through.
        confirm = new ImageButton(c); confirm.setImageResource(R.drawable.ic_check); confirm.setContentDescription("Insert your words");
        confirm.setImageTintList(ColorStateList.valueOf(ink.onAccent)); confirm.setBackground(ink.pressable(ink.shape(ink.accent, 22, false)));
        for (ImageButton b : new ImageButton[]{cancel, confirm}) {
            b.setScaleType(ImageView.ScaleType.FIT_CENTER); int p = ink.dp(b == cancel ? 15 : 11); b.setPadding(p, p, p, p); Motion.pressable(b, true); addView(b); // Both marks 22dp.
        }
        apply();
    }

    // ---- Open (pill) and closed (pebble) ----

    float open() { return open; }
    int expandedWidth() { return wide; }
    int height() { return size; }

    /** Opens into the pill or closes back to the pebble; {@code then} runs once it's there. Opening settles in; closing is quicker. */
    void openTo(boolean pill, Runnable then) {
        if (opening != null) { opening.removeAllListeners(); opening.cancel(); opening = null; }
        float to = pill ? 1 : 0;
        if (!pill) for (ImageButton b : new ImageButton[]{cancel, confirm}) { b.animate().cancel(); b.setTranslationZ(0); } // The press spring would fight the close for the buttons' scale.
        if (!Motion.on() || open == to) { open = to; apply(); if (then != null) then.run(); return; }
        opening = ValueAnimator.ofFloat(open, to); opening.setDuration(pill ? 340 : 240); opening.setInterpolator(pill ? Motion.SETTLE : new android.view.animation.AccelerateDecelerateInterpolator());
        opening.addUpdateListener(a -> { open = (float) a.getAnimatedValue(); apply(); });
        opening.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { opening = null; if (then != null) then.run(); }
        });
        opening.start(); tick();
    }
    private float radius() { return lerp(ink.dp(19), size / 2f, open); }
    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Size, corners, and the cancel and confirm buttons growing in from the ends: they're only pressable once the pill is fully open. */
    private void apply() {
        paper.setCornerRadius(radius());
        float shown = Math.max(0, (open - 0.45f) / 0.55f), s = 0.6f + 0.4f * shown;
        for (ImageButton b : new ImageButton[]{cancel, confirm}) {
            b.setAlpha(shown); b.setScaleX(s); b.setScaleY(s); b.setVisibility(open > 0.45f ? VISIBLE : INVISIBLE); b.setEnabled(open >= 1);
        }
        setClickable(open == 0); // Closed: the whole pebble is the button. Open: only cancel and confirm are.
        setImportantForAccessibility(open == 0 ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
        requestLayout(); invalidateOutline(); invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        int each = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), inner = MeasureSpec.makeMeasureSpec(size - ink.dp(8), MeasureSpec.EXACTLY);
        cancel.measure(each, each); confirm.measure(inner, inner);
        setMeasuredDimension(Math.round(lerp(size, wide, open)), size);
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, gap = ink.dp(4);
        cancel.layout(0, 0, size, size); confirm.layout(w - size + gap, gap, w - gap, size - gap);
    }

    // ---- The wave ----

    /** MARK: the still mark. LIVE: moving with the voice. FLOWING: drifting slowly while the words are transcribed. */
    void mode(Mode m) {
        if (mode == m) return;
        Mode was = mode; mode = m; target = 0; flowStart = SystemClock.uptimeMillis();
        if (m == Mode.MARK) { rest = restFor(phase, speed); echoRest = restFor(echoPhase, echoSpeed); } // Where the water will come to rest, chosen once.
        if (m == Mode.MARK && was == Mode.FLOWING && Motion.on()) { // The words landed: the wave settles back to full ink.
            ValueAnimator back = ValueAnimator.ofFloat(waveAlpha, 1); back.setDuration(380); back.setInterpolator(Motion.SETTLE);
            back.addUpdateListener(a -> { waveAlpha = (float) a.getAnimatedValue(); invalidate(); }); back.start();
        } else waveAlpha = !Motion.on() && m == Mode.FLOWING ? 0.55f : 1;
        tick(); invalidate();
    }
    /** The 0–1 microphone level, from any thread. */
    void level(float value) { target = value; }

    private void tick() {
        if (!Motion.on() && mode == Mode.MARK) { phase = 0; echoPhase = 0; speed = 0; echoSpeed = 0; rest = 0; echoRest = 0; }
        boolean moving = Motion.on() && (mode != Mode.MARK || opening != null || level > 0.01f || phase != rest || echoPhase != echoRest);
        if (moving && clock == null) {
            lastFrame = 0; clock = ValueAnimator.ofFloat(0, 1); clock.setDuration(1000); clock.setRepeatCount(ValueAnimator.INFINITE);
            clock.addUpdateListener(a -> frame()); clock.start();
        } else if (!moving && clock != null) { clock.cancel(); clock = null; }
    }
    private void frame() {
        long now = SystemClock.uptimeMillis(); float dt = lastFrame == 0 ? 0.016f : Math.min(0.064f, (now - lastFrame) / 1000f); lastFrame = now;
        float t = mode == Mode.LIVE ? target : 0;
        level += (t - level) * Math.min(1, dt / (t > level ? 0.06f : 0.28f)); // Fast attack, slow release, like the rings on the talk pebble.
        if (mode == Mode.MARK) { // The water runs on to its next resting shape and slows into it: never back, never a jump.
            phase = settle(phase, speed, rest, dt); speed = settled; echoPhase = settle(echoPhase, echoSpeed, echoRest, dt); echoSpeed = settled;
        } else {
            float v = (float) Math.sqrt(Math.min(1, level * 2f)); // Your voice pushes the water along quickly; transcribing, it drifts.
            speed = ease(speed, mode == Mode.LIVE ? 3f + 30f * v : 1.6f, dt); echoSpeed = ease(echoSpeed, mode == Mode.LIVE ? -2f - 16f * v : -1.0f, dt);
            phase += speed * dt; echoPhase += echoSpeed * dt;
        }
        if (mode == Mode.FLOWING) {
            float age = (now - flowStart) / 1100f; waveAlpha = 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.cos(age * Math.PI)); // A slow breath, 1.1 s each way.
        }
        invalidate(); tick();
    }

    private static final float TURN = (float) (2 * Math.PI);
    /** The water's speed changes over a moment, not at once (fast voice to slow drift, or to rest). */
    private static float ease(float from, float to, float dt) { return from + (to - from) * Math.min(1, dt / 0.12f); }
    private static final float CALM = 6f; // rad/s: the spring that brings the water to rest, critically damped (about 0.8 s).
    /**
     * The whole turn the water settles on (so the mark rests in the same shape every time): ahead of it, in the direction
     * it's moving, and at least as far as its speed would carry it, so a critically damped spring glides into it without
     * overshooting, stopping dead or winding back, however fast the voice had pushed it.
     */
    private static float restFor(float p, float v) {
        if (v == 0) return Math.round(p / TURN) * TURN;
        float reach = (p + v / CALM) / TURN; return (float) (v > 0 ? Math.ceil(reach) : Math.floor(reach)) * TURN;
    }
    private float settled;
    /** One step of the spring from {@code p} (speed {@code v}) towards {@code rest}; the new speed is left in {@link #settled}. */
    private float settle(float p, float v, float rest, float dt) {
        float off = p - rest;
        v += (-CALM * CALM * off - 2 * CALM * v) * dt; float next = p + v * dt;
        if ((next - rest) * off <= 0 || Math.abs(next - rest) < 0.003f && Math.abs(v) < 0.05f) { settled = 0; return rest; } // There: hold the shape exactly.
        settled = v; return next;
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight(); if (w == 0) return;
        // Closed, the wave is the mark across the pebble; open, it widens into the space between cancel and confirm.
        // Two strokes like the water line on home: the wave, and under it a shorter, fainter echo that never crosses it at rest.
        float left = lerp(inset, size - ink.dp(4), open), right = w - lerp(inset, size + ink.dp(2), open), mid = h * lerp(0.42f, 0.44f, open);
        float live = Motion.on() ? level : mode == Mode.LIVE ? 0.35f : 0; // The voice's swell falls away with the level (slow release), not at once.
        float swell = h * lerp(0.085f, 0.07f + 0.17f * live, open), cycles = lerp(1.5f, 2.4f, open), span = right - left;
        trace(line, left, right, left, span, mid, swell, cycles, phase, open);
        trace(echo, left + span * lerp(0.2f, 0.12f, open), right - span * lerp(0.04f, 0.14f, open), left, span, mid + h * 0.2f, swell * 0.6f, cycles, echoPhase, open);
        pen.setAlpha(Math.round(255 * waveAlpha)); echoPen.setAlpha(Math.round(110 * waveAlpha));
        canvas.drawPath(line, pen); canvas.drawPath(echo, echoPen);
    }
    /**
     * A pen line: a swell, a faint tremor so it isn't a perfect sine, and (open) tapered ends that fade into the paper.
     * The swell is measured along the main wave's span ({@code origin}, {@code span}), so the echo runs parallel to it.
     */
    private static void trace(Path path, float from, float to, float origin, float span, float y, float swell, float cycles, float shift, float taper) {
        path.reset(); int steps = 48;
        for (int i = 0; i <= steps; i++) {
            float u = i / (float) steps, x = from + (to - from) * u, v = (x - origin) / span;
            float envelope = lerp(1, (float) Math.pow(Math.sin(Math.PI * u), 0.7), taper);
            float yy = y - swell * envelope * (float) (Math.sin(v * cycles * 2 * Math.PI + 0.3 + shift) + 0.14 * Math.sin(v * 11 + 1.2));
            if (i == 0) path.moveTo(x, yy); else path.lineTo(x, yy);
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (clock != null) { clock.cancel(); clock = null; } if (opening != null) { opening.removeAllListeners(); opening.cancel(); opening = null; }
        super.onDetachedFromWindow();
    }
}
