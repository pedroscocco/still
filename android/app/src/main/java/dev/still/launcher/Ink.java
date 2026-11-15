package dev.still.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import java.util.Calendar;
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
    /** A pressed state that darkens the ink slightly, clipped to the control's shape. */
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
        paintPill(view, filled); view.setOnClickListener(v -> action.run()); return view;
    }
    void paintPill(TextView view, boolean filled) {
        view.setBackground(pressable(shape(filled ? accent : wash, 26, false))); view.setTextColor(filled ? onAccent : accent);
        if (filled) lift(view, 3); else view.setElevation(0);
    }
    /** Pebble: a squarish rounded icon button. Filled for an action that's ready (send, stop), tonal while waiting (mic). */
    ImageButton pebble(int icon, String description, boolean filled, Runnable action) {
        ImageButton b = new ImageButton(context); b.setImageResource(icon); b.setContentDescription(description); b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        paintPebble(b, filled); b.setOnClickListener(v -> action.run()); return b;
    }
    void paintPebble(ImageButton b, boolean filled) {
        b.setBackground(pressable(shape(filled ? accent : wash, 26, false))); b.setImageTintList(ColorStateList.valueOf(filled ? onAccent : accent)); lift(b, filled ? 4 : 1.5f);
    }
    /** Text field on a rounded panel, with an ink caret. {@code onWash} puts it on paper so it stands out on a wash panel. */
    EditText field(String hintText, boolean onWash) {
        EditText view = new EditText(context); view.setHint(hintText); view.setTextColor(ink); view.setHintTextColor(hint); view.setTextSize(17); view.setTypeface(sans);
        view.setBackground(shape(onWash ? paper : wash, 16, false)); view.setPadding(dp(16), dp(13), dp(16), dp(13)); caret(view); return view;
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
     * Still water: a hand-drawn ink line across the home screen, a slightly different shape each day. It draws itself in
     * once when home appears (unless animations are off) and then stays still.
     */
    @android.annotation.SuppressLint("ViewConstructor") // Built in code with its palette; never inflated from XML.
    static final class WaterLine extends View {
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG), faint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path(), echo = new Path(), drawn = new Path(), drawnEcho = new Path();
        private float progress = 1;
        WaterLine(Context c, Ink ink) {
            super(c); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            for (Paint p : new Paint[]{pen, faint}) { p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); }
            pen.setColor(ink.accent); pen.setStrokeWidth(ink.dp(2.2f)); faint.setColor(ink.accent); faint.setAlpha(110); faint.setStrokeWidth(ink.dp(1.6f));
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            Random r = new Random(Calendar.getInstance().get(Calendar.DAY_OF_YEAR) * 31L + Calendar.getInstance().get(Calendar.YEAR));
            trace(line, r, 0, w, h * 0.42f, h * 0.22f); trace(echo, r, w * 0.08f, w * 0.62f, h * 0.78f, h * 0.12f); reveal(progress);
        }
        /** One wave, wobbling like a pen line: two slow swells and a faint tremor. */
        private static void trace(Path path, Random r, float from, float to, float y, float swell) {
            path.reset(); float phase = r.nextFloat() * 6.3f, waves = 1.6f + r.nextFloat() * 0.8f, tremor = r.nextFloat() * 6.3f;
            int steps = 80; float pad = 4;
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps, x = from + pad + (to - from - 2 * pad) * t;
                float yy = y + swell * (float) (Math.sin(t * waves * 2 * Math.PI + phase) * 0.8 + Math.sin(t * 9 + tremor) * 0.12);
                if (i == 0) path.moveTo(x, yy); else path.lineTo(x, yy);
            }
        }
        private void reveal(float p) {
            progress = p; drawn.reset(); drawnEcho.reset();
            PathMeasure m = new PathMeasure(line, false); m.getSegment(0, m.getLength() * p, drawn, true);
            float q = Math.max(0, (p - 0.25f) / 0.75f); PathMeasure e = new PathMeasure(echo, false); e.getSegment(0, e.getLength() * q, drawnEcho, true);
            invalidate();
        }
        /** Draw the line in, left to right, like a pen. */
        void draw() {
            if (!ValueAnimator.areAnimatorsEnabled()) return;
            ValueAnimator a = ValueAnimator.ofFloat(0, 1); a.setDuration(1600); a.setStartDelay(150); a.setInterpolator(new DecelerateInterpolator(1.6f));
            a.addUpdateListener(v -> reveal((float) v.getAnimatedValue())); progress = 0; a.start();
        }
        @Override protected void onDraw(Canvas canvas) { canvas.drawPath(drawn, pen); canvas.drawPath(drawnEcho, faint); }
    }
}
