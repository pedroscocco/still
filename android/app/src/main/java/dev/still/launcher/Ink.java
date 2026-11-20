package dev.still.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Random;

/**
 * Still's look: one ink on paper. By day, cobalt ink on pale paper; at night the print inverts to a deep ink ground
 * with paper-white words and periwinkle controls. Colours come from res/values(-night)/colors.xml, type is Recursive
 * (bundled, OFL) in three voices, and controls are chunky pills and pebbles with a soft shadow. See DESIGN.md.
 */
final class Ink {
    /** paper: ground. sheet: raised cards and dialogs. wash: tonal panels. ink: words. soft: secondary words. hint: placeholders. accent: controls and icons. */
    final int paper, wash, ink, soft, hint, accent, onAccent, rule, marker, sheet;
    /** mono: numbers and data. casual: spoken words (greeting, answers, titles). sans/medium: body and controls. */
    final Typeface mono, casual, sans, medium;
    final boolean night;
    private final Context context;

    Ink(Context c) {
        context = c;
        paper = c.getColor(R.color.paper); wash = c.getColor(R.color.wash); ink = c.getColor(R.color.ink); soft = c.getColor(R.color.soft);
        hint = c.getColor(R.color.hint); accent = c.getColor(R.color.accent); onAccent = c.getColor(R.color.on_accent); rule = c.getColor(R.color.rule); marker = c.getColor(R.color.marker); sheet = c.getColor(R.color.sheet);
        mono = c.getResources().getFont(R.font.still_mono_casual); casual = c.getResources().getFont(R.font.still_sans_casual);
        sans = c.getResources().getFont(R.font.still_sans); medium = c.getResources().getFont(R.font.still_sans_medium);
        night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    int dp(float n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }
    static int alpha(int color, float a) { return (color & 0x00FFFFFF) | (Math.round(a * 255) << 24); }

    TextView text(String value, float size, int color, Typeface face) {
        TextView view = new TextView(context); view.setText(value); view.setTextColor(color); view.setTextSize(size); view.setTypeface(face);
        view.setPadding(0, dp(6), 0, dp(6)); view.setLineSpacing(0, 1.12f); return view;
    }

    /** Rounded shape in one colour; {@code stroke} draws an outline instead of a fill. */
    GradientDrawable shape(int color, float radiusDp, boolean stroke) {
        GradientDrawable d = new GradientDrawable(); d.setCornerRadius(dp(radiusDp));
        if (stroke) d.setStroke(dp(1.5f), color); else d.setColor(color); return d;
    }
    /** A pressed state that darkens the ink slightly, clipped to the control's shape. Pills and pebbles also press in (see Motion.pressable). */
    Drawable pressable(Drawable shape) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(night ? paper : ink, 0.14f)), shape, null);
    }
    /** A soft shadow tinted with the ink, offset below the control. */
    void lift(View view, float elevationDp) {
        view.setElevation(dp(elevationDp)); view.setOutlineAmbientShadowColor(alpha(night ? Color.BLACK : ink, 0.5f)); view.setOutlineSpotShadowColor(alpha(night ? Color.BLACK : ink, 0.6f));
    }

    /** Plain text action, for rows and secondary choices. */
    Button link(String title, Runnable action) {
        Button view = new Button(context); view.setText(title); view.setAllCaps(false); view.setTextColor(accent); view.setTextSize(16); view.setTypeface(medium);
        view.setMinHeight(dp(48)); view.setMinimumHeight(dp(48)); view.setMinWidth(0); view.setMinimumWidth(0); view.setStateListAnimator(null);
        TypedValue ripple = new TypedValue(); context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        view.setBackgroundResource(ripple.resourceId); view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); view.setPadding(0, 0, dp(12), 0); // Text lines up with the body text above it.
        view.setOnClickListener(v -> action.run()); return view;
    }
    /** Chunky pill: filled with the ink for the main action, a tonal wash for the others. */
    Button pill(String title, boolean filled, Runnable action) {
        Button view = new Button(context); view.setText(title); view.setAllCaps(false); view.setTextSize(16); view.setTypeface(medium); view.setStateListAnimator(null);
        view.setMinHeight(dp(52)); view.setMinimumHeight(dp(52)); view.setMinWidth(dp(96)); view.setMinimumWidth(dp(96)); view.setPadding(dp(22), 0, dp(22), 0);
        paintPill(view, filled); Motion.pressable(view, false); view.setOnClickListener(v -> action.run()); return view;
    }
    void paintPill(TextView view, boolean filled) {
        view.setBackground(pressable(shape(filled ? accent : wash, 26, false))); view.setTextColor(filled ? onAccent : accent);
        if (filled) lift(view, 3); else view.setElevation(0);
    }
    /** Pebble: a squarish rounded icon button. Filled for an action that's ready (send, stop), tonal while waiting (mic). */
    ImageButton pebble(int icon, String description, boolean filled, Runnable action) {
        ImageButton b = new ImageButton(context); b.setImageResource(icon); b.setContentDescription(description); b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        paintPebble(b, filled); Motion.pressable(b, true); b.setOnClickListener(v -> action.run()); return b;
    }
    void paintPebble(ImageButton b, boolean filled) {
        b.setBackground(pressable(shape(filled ? accent : wash, 26, false))); b.setImageTintList(ColorStateList.valueOf(filled ? onAccent : accent)); lift(b, filled ? 4 : 1.5f);
    }
    /** Text field on a rounded panel, with an ink caret. {@code onWash} puts it on paper so it stands out on a wash panel. */
    EditText field(String hintText, boolean onWash) {
        EditText view = new EditText(context); view.setHint(hintText); view.setTextColor(ink); view.setHintTextColor(hint); view.setTextSize(17); view.setTypeface(sans);
        view.setBackground(shape(onWash ? paper : wash, 16, false)); view.setPadding(dp(16), dp(13), dp(16), dp(13)); caret(view); return view;
    }
    /**
     * A search field (finding an app): the field with the ink magnifier at its start and a hairline rule edge, so it
     * reads as something to type into rather than a tonal pill. Single line, Search on the keyboard.
     */
    EditText search(String hintText) {
        EditText view = field(hintText, false); view.setSingleLine(true);
        view.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); view.setTypeface(sans);
        view.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH); view.setContentDescription(hintText);
        GradientDrawable face = shape(wash, 16, false); face.setStroke(dp(1), rule); view.setBackground(face);
        Drawable lens = context.getDrawable(R.drawable.ic_search).mutate(); lens.setTint(accent); lens.setBounds(0, 0, dp(20), dp(20));
        view.setCompoundDrawablesRelative(lens, null, null, null); view.setCompoundDrawablePadding(dp(10)); view.setPaddingRelative(dp(14), dp(13), dp(16), dp(13));
        return view;
    }
    void caret(EditText view) {
        GradientDrawable c = new GradientDrawable(); c.setColor(accent); c.setSize(dp(2), dp(1)); view.setTextCursorDrawable(c);
        view.setHighlightColor(alpha(accent, 0.25f));
    }

    /**
     * Shows a system dialog in Still's voices. Material's alert fixes its title and message faces in its own layout,
     * past the theme's reach, so they're set once it's on screen: casual title, sans message, medium buttons.
     */
    @android.annotation.SuppressLint("DiscouragedApi") // The alert's title view has no public id; looked up once per dialog.
    static android.app.AlertDialog show(android.app.AlertDialog.Builder builder, Ink ink) {
        android.app.AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            int titleId = dialog.getContext().getResources().getIdentifier("alertTitle", "id", "android");
            TextView title = titleId == 0 ? null : dialog.findViewById(titleId), message = dialog.findViewById(android.R.id.message);
            if (title != null) { title.setTypeface(ink.casual); title.setTextSize(22); title.setTextColor(ink.ink); } if (message != null) { message.setTypeface(ink.sans); message.setTextColor(ink.ink); }
            for (int which : new int[]{android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE, android.app.AlertDialog.BUTTON_NEUTRAL}) {
                Button b = dialog.getButton(which); if (b != null) b.setTypeface(ink.medium);
            }
        });
        dialog.show(); return dialog;
    }

    /** Weather doodle for a line from {@link Weather}, or 0 when there's no weather. */
    static int weatherIcon(String line) {
        if (line == null || line.isEmpty()) return 0;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY); boolean dark = hour >= 19 || hour < 6;
        if (line.contains("Thunder")) return R.drawable.ic_w_storm; if (line.contains("Snow")) return R.drawable.ic_w_snow;
        if (line.contains("Rain") || line.contains("Drizzle") || line.contains("Showers")) return R.drawable.ic_w_rain;
        if (line.contains("Fog")) return R.drawable.ic_w_fog; if (line.contains("Partly")) return dark ? R.drawable.ic_w_cloud : R.drawable.ic_w_partly;
        if (line.contains("Cloudy")) return R.drawable.ic_w_cloud; return dark ? R.drawable.ic_w_moon : R.drawable.ic_w_sun;
    }

    /**
     * Still water: a hand-drawn ink line across the home screen, edge to edge (past the page's gutters), a slightly
     * different shape each day. On the first look of the day it draws itself in like a pen; afterwards it is already
     * there. While home is in view the water drifts slowly and breathes, the echo the other way; coming into view adds a
     * short tide on top, a ripple runs from the pebble when you come back from the assistant, and touching it sends a
     * ripple from your finger. While Still listens on home the water becomes the voice: it wakes a little, then rises and
     * quickens as you speak and settles in your pauses, on top of the drift. Nothing runs while home is out of view or the
     * screen is off, and with animations off it simply holds its shape. See DESIGN.md, The water line.
     */
    @android.annotation.SuppressLint("ViewConstructor") // Built in code with its palette; never inflated from XML.
    static final class WaterLine extends View {
        private static final int STEPS = 120; private static final long TIDE_MS = 14_000, RIPPLE_MS = 2_200;
        private static final float DRIFT = 0.12f, ECHO_DRIFT = 0.08f; // rad/s: the constant drift, slow enough to read as water, not a loop.
        private static final float BREATH_S = 11f, ECHO_BREATH_S = 13f; // The swell rises and falls a little, the echo out of step.
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG), faint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path(), echo = new Path(), drawn = new Path(), drawnEcho = new Path();
        private final float[][] shape = new float[2][3]; // Per wave: phase, waves, tremor (from the day's seed).
        private final List<float[]> ripples = new ArrayList<>(); // {x as 0–1, born ms, strength}
        private float progress = 1, drift, echoDrift, breath = 1, echoBreath = 1; private long tideStart, lastFrame; private ValueAnimator pen0, clock;
        private final float penWidth, faintWidth; private volatile float heard; private float voice, awake; private boolean listening; // The voice: target, smoothed, and how awake the water is.

        WaterLine(Context c, Ink ink) {
            super(c); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            for (Paint p : new Paint[]{pen, faint}) { p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); }
            penWidth = ink.dp(2.2f); faintWidth = ink.dp(1.6f);
            pen.setColor(ink.accent); pen.setStrokeWidth(penWidth); faint.setColor(ink.accent); faint.setAlpha(110); faint.setStrokeWidth(faintWidth);
            Random r = new Random(Calendar.getInstance().get(Calendar.DAY_OF_YEAR) * 31L + Calendar.getInstance().get(Calendar.YEAR));
            for (float[] w : shape) { w[0] = r.nextFloat() * 6.3f; w[1] = 1.6f + r.nextFloat() * 0.8f; w[2] = r.nextFloat() * 6.3f; }
            // The drift is slow, so 30 fps is plenty; asking for it lets the display drop from its high rate while home sits idle.
            if (android.os.Build.VERSION.SDK_INT >= 35) setRequestedFrameRate(30f);
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { super.onLayout(changed, l, t, r, b); retrace(SystemClock.uptimeMillis()); } // Size or place in the page (the span depends on both).

        /** One wave, wobbling like a pen line: two slow swells and a faint tremor, plus any ripples passing through. */
        private void trace(Path path, float[] w, float shift, float from, float to, float y, float swell, float breath, float rippleScale, float voice, long now) {
            path.reset(); float rise = 1 + 0.12f * awake + 1.1f * voice; // Awake while listening; rising with the voice.
            for (int i = 0; i <= STEPS; i++) {
                float t = i / (float) STEPS, x = from + (to - from) * t;
                float yy = y + swell * (float) (Math.sin(t * w[1] * 2 * Math.PI + w[0] + shift) * 0.8 * breath * rise + Math.sin(t * 9 + w[2]) * 0.12
                    + Math.sin(t * w[1] * 11 + w[2] - shift * 2.6) * 0.3 * voice); // The voice's grain: shorter waves, only while speaking.
                float u = x / Math.max(1, getWidth());
                for (float[] r : ripples) yy += rippleScale * ripple(u - r[0], (now - r[1]) / 1000f, r[2]);
                if (i == 0) path.moveTo(x, yy); else path.lineTo(x, yy);
            }
        }
        /** A ring of water passing through: a small packet of waves travelling out both ways from where it started, fading as it goes. */
        private float ripple(float dx, float age, float strength) {
            if (age < 0) return 0; float front = 0.5f * age, d = Math.abs(dx) - front, envelope = (float) Math.exp(-d * d / 0.009f);
            return getHeight() * 0.13f * strength * envelope * (float) Math.exp(-age * 1.6f) * (float) Math.sin(d * 40);
        }
        private void retrace(long now) {
            int w = getWidth(), h = getHeight(); if (w == 0) return;
            // Edge to edge: from the parent's left edge to its right, a stroke-width past each so the round caps sit off screen.
            View parent = getParent() instanceof View v ? v : null; float over = pen.getStrokeWidth(), from = -getLeft() - over, to = (parent == null ? w : parent.getWidth() - getLeft()) + over;
            trace(line, shape[0], drift, from, to, h * 0.42f, h * 0.22f, breath, 1, voice, now); trace(echo, shape[1], echoDrift, from, to, h * 0.78f, h * 0.12f, echoBreath, 0.5f, voice * 0.55f, now);
            drawn.reset(); drawnEcho.reset();
            if (progress >= 1) { drawn.addPath(line); drawnEcho.addPath(echo); }
            else {
                PathMeasure m = new PathMeasure(line, false); m.getSegment(0, m.getLength() * progress, drawn, true);
                float q = Math.max(0, (progress - 0.25f) / 0.75f); PathMeasure e = new PathMeasure(echo, false); e.getSegment(0, e.getLength() * q, drawnEcho, true);
            }
            invalidate();
        }

        /** Draw the line in, left to right, like a pen: the day's first look at home. The tide follows. */
        void draw() {
            if (!Motion.on()) return;
            pen0 = ValueAnimator.ofFloat(0, 1); pen0.setDuration(1600); pen0.setStartDelay(150); pen0.setInterpolator(new DecelerateInterpolator(1.6f));
            pen0.addUpdateListener(v -> { progress = (float) v.getAnimatedValue(); retrace(SystemClock.uptimeMillis()); }); progress = 0; pen0.start(); stir();
        }
        /** A tide for a few seconds on top of the drift, easing in and back to it. */
        void stir() {
            if (!Motion.on()) return; tideStart = SystemClock.uptimeMillis(); run();
        }
        /** A ripple from a point along the line (0 = left, 1 = right). */
        void ripple(float at, float strength) {
            if (!Motion.on()) return; ripples.add(new float[]{at, SystemClock.uptimeMillis(), strength}); if (tideStart == 0) tideStart = SystemClock.uptimeMillis() - TIDE_MS + RIPPLE_MS; run();
        }
        /** Listening on home (or not): the water wakes and follows {@link #voice}; when it stops, it settles back into the drift. */
        void listen(boolean on) { listening = on; if (!on) heard = 0; run(); }
        /** The 0–1 microphone level, from any thread. */
        void voice(float level) { heard = level; }

        /** Out of view or screen off: everything stops where it is, costing nothing until home is back. */
        void rest() { if (clock != null) { clock.cancel(); clock = null; } if (pen0 != null && pen0.isRunning()) pen0.end(); ripples.clear(); tideStart = 0; }

        private void run() {
            if (clock != null || !Motion.on() || !isAttachedToWindow()) return; lastFrame = 0;
            clock = ValueAnimator.ofFloat(0, 1); clock.setDuration(1000); clock.setRepeatCount(ValueAnimator.INFINITE); clock.addUpdateListener(a -> tick()); clock.start();
        }
        private void tick() {
            long now = SystemClock.uptimeMillis(); boolean lively = !ripples.isEmpty() || listening || voice > 0.005f || (awake > 0 && awake < 1);
            if (lastFrame != 0 && now - lastFrame < 30 && !lively) return; // The tide is slow; ~30 fps is plenty. A voice gets every frame.
            float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f); lastFrame = now;
            float target = listening ? heard : 0; // Fast attack, slow release, like the listening rings: words land, pauses settle.
            voice += (target - voice) * Math.min(1, target > voice ? dt / 0.07f : dt / 0.45f); if (voice < 0.002f) voice = 0;
            awake = listening ? Math.min(1, awake + dt / 0.6f) : Math.max(0, awake - dt / 0.9f);
            pen.setStrokeWidth(penWidth * (1 + 0.14f * awake)); faint.setStrokeWidth(faintWidth * (1 + 0.14f * awake));
            float age = tideStart == 0 ? 1 : (now - tideStart) / (float) TIDE_MS, ease = age < 0.15f ? age / 0.15f : age > 0.6f ? Math.max(0, (1 - age) / 0.4f) : 1; // In over 2 s, out over the last 5 s.
            ease = ease * ease * (3 - 2 * ease); if (age >= 1) tideStart = 0;
            drift += (DRIFT + 0.22f * ease + 0.25f * awake + 1.8f * voice) * dt; echoDrift -= (ECHO_DRIFT + 0.15f * ease + 0.15f * awake + 1.0f * voice) * dt; // The echo drifts the other way, a little slower; a voice quickens both.
            double s = now / 1000.0; breath = 1 + 0.07f * (float) Math.sin(s * 2 * Math.PI / BREATH_S); echoBreath = 1 + 0.07f * (float) Math.sin(s * 2 * Math.PI / ECHO_BREATH_S + 2);
            ripples.removeIf(r -> now - r[1] > RIPPLE_MS);
            retrace(now);
        }
        /** In view, the water drifts; out of view (another page, the screen off) it stops. */
        @Override public void onVisibilityAggregated(boolean visible) { super.onVisibilityAggregated(visible); if (visible) run(); else rest(); }
        @Override protected void onDetachedFromWindow() { rest(); super.onDetachedFromWindow(); }
        /**
         * Touching the water sends a ripple from your finger. It never takes the touch (a long-press still opens Settings),
         * except while home listens, when the water is a target of its own: tapping it sends the words.
         */
        @android.annotation.SuppressLint("ClickableViewAccessibility") // super.onTouchEvent performs the click when it's clickable.
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && getWidth() > 0) ripple(e.getX() / getWidth(), 0.8f);
            return isClickable() && super.onTouchEvent(e);
        }
        @Override protected void onDraw(Canvas canvas) { canvas.drawPath(drawn, pen); canvas.drawPath(drawnEcho, faint); }
    }
}
