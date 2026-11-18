package dev.still.launcher;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * The focus view: one habit's focus timer, full screen on paper. Ready: the length (25 min, or your own) and Start.
 * Running: a hand-drawn ink ring that drains clockwise as the time goes, the time left in the middle, and Stop.
 * Done: the ring fills with ink like the habit square, a check presses in and one ring spreads. Back leaves a running
 * session running ({@link Focus} keeps it; the notification shows the time). See DESIGN.md, Focus.
 */
public final class FocusActivity extends Activity {
    static final String EXTRA_HABIT = "habit", EXTRA_DONE = "done";

    static Intent intent(Context c, String habitId, boolean done) {
        Intent i = new Intent(c, FocusActivity.class).putExtra(EXTRA_DONE, done); if (habitId != null) i.putExtra(EXTRA_HABIT, habitId); return i;
    }
    /** Opens the focus view for a FOCUS_MINUTES habit (or the session already running, whichever habit it's for). */
    static void open(Activity from, Habit habit) { from.startActivity(intent(from, habit.id, false)); }

    private static final int ASK_NOTIFICATIONS = 7201;
    private enum State { READY, RUNNING, DONE }

    private Ink ink; private final Handler handler = new Handler(Looper.getMainLooper()); private final Runnable tick = this::render;
    private Habit habit; private boolean showDone, resumed; private State state; private int minutes = Focus.DEFAULT_MINUTES;
    private TextView about, time, caption, below; private Ring ring; private LinearLayout choice, foot;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); Diagnostics.init(this); ink = new Ink(this);
        getWindow().setStatusBarColor(ink.paper); getWindow().setNavigationBarColor(ink.paper);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper);
        root.setClipChildren(false); root.setClipToPadding(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(ink.dp(28) + bars.left, ink.dp(16) + bars.top, ink.dp(28) + bars.right, ink.dp(20) + bars.bottom); return insets;
        });
        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(0, ink.dp(8), 0, ink.dp(8));
        TextView title = ink.text("Focus", 32, ink.ink, ink.casual); title.setAccessibilityHeading(true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); head.addView(ink.link("Back", this::finish)); root.addView(head);
        about = ink.text("", 16, ink.soft, ink.mono); root.addView(about);

        FrameLayout middle = new FrameLayout(this); middle.setClipChildren(false); middle.setClipToPadding(false);
        ring = new Ring(this, ink); middle.addView(ring, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout centre = new LinearLayout(this); centre.setOrientation(LinearLayout.VERTICAL); centre.setGravity(Gravity.CENTER_HORIZONTAL);
        time = ink.text("", 56, ink.ink, ink.mono); time.setFontFeatureSettings("'tnum'"); time.setIncludeFontPadding(false); time.setLetterSpacing(-0.02f); time.setGravity(Gravity.CENTER);
        caption = ink.text("", 14, ink.soft, ink.mono); caption.setGravity(Gravity.CENTER);
        centre.addView(time); centre.addView(caption);
        middle.addView(centre, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));

        below = ink.text("", 15, ink.soft, ink.sans); below.setGravity(Gravity.CENTER); below.setPadding(0, ink.dp(10), 0, ink.dp(4)); root.addView(below, new LinearLayout.LayoutParams(-1, -2));
        choice = new LinearLayout(this); choice.setGravity(Gravity.CENTER); choice.setClipChildren(false); choice.setClipToPadding(false);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2); cp.gravity = Gravity.CENTER_HORIZONTAL; cp.topMargin = ink.dp(6); root.addView(choice, cp);
        foot = new LinearLayout(this); foot.setGravity(Gravity.CENTER_VERTICAL); foot.setPadding(0, ink.dp(22), 0, ink.dp(4)); foot.setClipChildren(false); foot.setClipToPadding(false);
        root.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root); root.requestApplyInsets();
        read(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); read(intent); render(); }
    private void read(Intent intent) {
        String id = intent.getStringExtra(EXTRA_HABIT); Habit h = id == null ? null : Habits.get(this).find(id);
        habit = h != null && h.kind == Habit.Kind.FOCUS_MINUTES ? h : null; showDone = intent.getBooleanExtra(EXTRA_DONE, false); state = null;
    }

    @Override protected void onResume() { super.onResume(); resumed = true; Diagnostics.screen("focus"); render(); }
    @Override protected void onPause() { resumed = false; handler.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy(); }

    /** Brings the view up to date with the session; while one runs, once a second. */
    private void render() {
        handler.removeCallbacks(tick);
        Focus.Session s = Focus.current(this);
        if (s != null && System.currentTimeMillis() >= s.end()) { Focus.Result r = Focus.settle(this); s = null; if (r != null) { showDone = true; if (state == State.RUNNING) { done(r, true); return; } } }
        if (s != null) { running(s); return; }
        if (state == State.RUNNING) showDone = true; // Stopped from the notification while this was open.
        Focus.Result last = Focus.last(this);
        if (showDone && last != null) { if (state != State.DONE) done(last, false); return; }
        if (habit == null) { if (last != null) done(last, false); else finish(); return; }
        ready();
    }

    // ---- Ready ----

    private void ready() {
        boolean fresh = state != State.READY; state = State.READY;
        about.setText(habit.name + " · " + today(habit));
        time.setVisibility(View.VISIBLE); time.setText(clock(minutes * 60_000L)); time.setContentDescription(minutes + " minutes");
        caption.setText("minutes"); below.setText(""); below.setVisibility(View.GONE);
        if (fresh) ring.show(1, false, false);
        choice.removeAllViews(); choice.setVisibility(View.VISIBLE);
        LinearLayout track = new LinearLayout(this); track.setPadding(ink.dp(4), ink.dp(4), ink.dp(4), ink.dp(4)); track.setBackground(ink.shape(ink.wash, 24, false)); track.setClipChildren(false); track.setClipToPadding(false);
        int custom = Focus.customMinutes(this);
        track.addView(segment(Focus.DEFAULT_MINUTES + " min", minutes == Focus.DEFAULT_MINUTES, () -> { minutes = Focus.DEFAULT_MINUTES; ready(); }));
        boolean own = minutes != Focus.DEFAULT_MINUTES;
        track.addView(segment(custom > 0 && custom != Focus.DEFAULT_MINUTES ? custom + " min" : "Other…", own,
            () -> { if (own || custom <= 0 || custom == Focus.DEFAULT_MINUTES) askLength(); else { minutes = custom; ready(); } }));
        choice.addView(track);
        foot.removeAllViews();
        TextView hint = ink.text(own ? "Tap again to change it." : "", 14, ink.soft, ink.sans);
        foot.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
        foot.addView(ink.pill("Start", true, this::start), new LinearLayout.LayoutParams(-2, ink.dp(52)));
    }
    private View segment(String label, boolean selected, Runnable pick) {
        TextView t = ink.text(label, 16, selected ? ink.onAccent : ink.accent, ink.medium); t.setGravity(Gravity.CENTER); t.setMinWidth(ink.dp(104)); t.setMinHeight(ink.dp(48)); t.setPadding(ink.dp(18), 0, ink.dp(18), 0);
        if (selected) { t.setBackground(ink.pressable(ink.shape(ink.accent, 20, false))); ink.lift(t, 2); } else t.setBackground(ink.pressable(ink.shape(ink.wash, 20, false)));
        t.setOnClickListener(v -> pick.run()); t.setContentDescription(label + (selected ? ", selected" : ""));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, ink.dp(48)); t.setLayoutParams(lp); return t;
    }
    private void askLength() {
        EditText field = ink.field("Minutes", true); field.setInputType(InputType.TYPE_CLASS_NUMBER); field.setTypeface(ink.mono); field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)}); int custom = Focus.customMinutes(this); if (custom > 0) field.setText(String.valueOf(custom));
        FrameLayout box = new FrameLayout(this); box.setPadding(ink.dp(24), ink.dp(8), ink.dp(24), 0); box.addView(field);
        AlertDialog d = Ink.show(new AlertDialog.Builder(this).setTitle("How long?").setMessage("Minutes, 1 to " + Focus.MAX_MINUTES + ".").setView(box)
            .setNegativeButton("Cancel", null).setPositiveButton("Set", (x, w) -> {
                int m; try { m = Integer.parseInt(field.getText().toString().trim()); } catch (NumberFormatException e) { m = 0; }
                if (m < 1 || m > Focus.MAX_MINUTES) { Toast.makeText(this, "Choose 1 to " + Focus.MAX_MINUTES + " minutes.", Toast.LENGTH_SHORT).show(); return; }
                Focus.customMinutes(this, m); minutes = m; ready();
            }), ink);
        field.requestFocus(); d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void start() {
        if (habit == null) return;
        Focus.start(this, habit, minutes); Motion.confirm(foot);
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !getSharedPreferences("focus", 0).getBoolean("askedNotifications", false)) {
            getSharedPreferences("focus", 0).edit().putBoolean("askedNotifications", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ASK_NOTIFICATIONS); // For the countdown and the chime; the timer runs either way.
        }
        render();
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == ASK_NOTIFICATIONS) { Focus.renotify(this); if (state == State.RUNNING) state = null; render(); } // Redraw the running words: the chime line may no longer apply.
    }

    // ---- Running ----

    private void running(Focus.Session s) {
        boolean fresh = state != State.RUNNING; state = State.RUNNING;
        long left = Math.max(0, s.end() - System.currentTimeMillis());
        about.setText(s.habitName() + " · " + todayOf(s.habitId()));
        time.setVisibility(View.VISIBLE); time.setText(clock(left)); int m = (int) Math.ceil(left / 60_000.0); time.setContentDescription(m + (m == 1 ? " minute" : " minutes") + " left");
        caption.setText("left");
        ring.show(left / (float) s.length(), false, false);
        if (fresh) {
            choice.removeAllViews(); choice.setVisibility(View.GONE);
            String ends = "Ends at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(s.end())) + ".";
            below.setText(Focus.notificationsOn(this) ? ends : ends + " Notifications are off, so it ends without a chime."); below.setVisibility(View.VISIBLE);
            foot.removeAllViews();
            TextView hint = ink.text("Back keeps it running.", 14, ink.soft, ink.sans); foot.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
            foot.addView(ink.pill("Stop", false, this::askStop), new LinearLayout.LayoutParams(-2, ink.dp(52)));
        }
        if (resumed) handler.postDelayed(tick, Math.max(50, left % 1000 + 20));
    }
    private void askStop() {
        Focus.Session s = Focus.current(this); if (s == null) { render(); return; }
        int m = FocusSource.counted(s.start(), System.currentTimeMillis(), s.length());
        String counts = m == 0 ? "Less than a minute so far, so nothing counts yet." : m + (m == 1 ? " minute counts" : " minutes count") + " toward " + s.habitName() + ".";
        Ink.show(new AlertDialog.Builder(this).setTitle("Stop focusing?").setMessage(counts).setNegativeButton("Keep going", null)
            .setPositiveButton("Stop", (d, w) -> { Focus.Result r = Focus.stop(this); if (r != null) { showDone = true; done(r, true); } }), ink);
    }

    // ---- Done ----

    private void done(Focus.Result r, boolean witnessed) {
        handler.removeCallbacks(tick); state = State.DONE;
        Habit h = Habits.get(this).find(r.habitId()); if (h != null && h.kind == Habit.Kind.FOCUS_MINUTES) habit = h;
        about.setText(r.habitName() + " · " + todayOf(r.habitId()));
        time.setVisibility(View.GONE); caption.setText("");
        boolean counted = r.minutes() > 0;
        ring.show(counted ? 1 : 0, counted, witnessed && counted);
        if (witnessed && counted) Motion.confirm(ring);
        below.setVisibility(View.VISIBLE);
        below.setText(!counted ? "Stopped before a whole minute." : r.minutes() + " min toward " + r.habitName() + (r.completed() ? "." : ", stopped early."));
        choice.removeAllViews(); choice.setVisibility(View.GONE);
        foot.removeAllViews();
        if (habit != null) foot.addView(ink.link("Again", () -> { showDone = false; state = null; ready(); }), new LinearLayout.LayoutParams(-2, -2));
        foot.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        foot.addView(ink.pill("Done", true, this::finish), new LinearLayout.LayoutParams(-2, ink.dp(52)));
    }

    // ---- Words ----

    private String today(Habit h) { return todayOf(h.id); }
    private String todayOf(String habitId) {
        Habit h = Habits.get(this).find(habitId); int m = FocusSource.today(this, habitId);
        if (h == null || h.kind != Habit.Kind.FOCUS_MINUTES) return m + " min today";
        return String.format(Locale.getDefault(), "%d of %d min today", m, h.target);
    }
    /** "24:59", rounding up so it reads 25:00 at the start and 0:01 in the last second. */
    static String clock(long ms) {
        long s = (ms + 999) / 1000; return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /**
     * The ring: a hand-drawn ink circle (the pen's slight wobble, a different shape each session view) over its faint
     * echo. Running, the ink drains clockwise from the top as time goes. Done, ink pours into the circle from the
     * bottom, a check presses in and one ring spreads, like a habit ticked off; then it is still.
     */
    @android.annotation.SuppressLint("ViewConstructor") // Built in code with its palette; never inflated from XML.
    static final class Ring extends View {
        private final Ink ink; private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG), faint = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), drop = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path circle = new Path(), arc = new Path(); private PathMeasure measure; private final Drawable check;
        private final float[] wobble = new float[4]; private float left = 1, level, checkScale, ringAge = -1, radius, cx, cy; private ValueAnimator pour, spread;

        Ring(Context c, Ink ink) {
            super(c); this.ink = ink; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            for (Paint p : new Paint[]{pen, faint, drop}) { p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(ink.accent); }
            pen.setStrokeWidth(ink.dp(3.2f)); faint.setStrokeWidth(ink.dp(1.6f)); faint.setAlpha(110);
            check = c.getDrawable(R.drawable.ic_check).mutate(); check.setTintList(ColorStateList.valueOf(ink.onAccent));
            Random r = new Random(); for (int i = 0; i < wobble.length; i++) wobble[i] = r.nextFloat() * 6.3f;
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            cx = w / 2f; cy = h / 2f; radius = Math.min(Math.min(w, h) / 2f - ink.dp(22), ink.dp(150));
            circle.reset(); int steps = 180;
            for (int i = 0; i <= steps; i++) { // From the top, clockwise; the radius breathes a little, like a pen going round.
                double a = -Math.PI / 2 + 2 * Math.PI * i / steps;
                float r = radius * (1 + 0.0035f * (float) Math.sin(3 * a + wobble[0]) + 0.002f * (float) Math.sin(7 * a + wobble[1]));
                float x = cx + r * (float) Math.cos(a), y = cy + r * (float) Math.sin(a);
                if (i == 0) circle.moveTo(x, y); else circle.lineTo(x, y);
            }
            measure = new PathMeasure(circle, false); retrace();
        }

        /** {@code remaining}: the share of the ring still inked (0–1). {@code full}: filled with ink (done). {@code animate}: pour, check and ring. */
        void show(float remaining, boolean full, boolean animate) {
            if (pour != null) pour.cancel(); if (spread != null) spread.cancel();
            left = Math.max(0, Math.min(1, remaining)); retrace();
            if (!full) { level = 0; checkScale = 0; ringAge = -1; invalidate(); return; }
            if (!animate || !Motion.on()) { level = 1; checkScale = 1; ringAge = -1; invalidate(); return; }
            level = 0; checkScale = 0;
            pour = ValueAnimator.ofFloat(0, 1); pour.setDuration(520); pour.setInterpolator(Motion.SETTLE);
            pour.addUpdateListener(v -> { level = (float) v.getAnimatedValue(); invalidate(); }); pour.start();
            spread = ValueAnimator.ofFloat(0, 1); spread.setStartDelay(260); spread.setDuration(900);
            spread.addUpdateListener(v -> { float t = (float) v.getAnimatedValue(); checkScale = Motion.SPRING.getInterpolation(Math.min(1, t * 2.2f)); ringAge = t; invalidate(); });
            spread.addListener(new android.animation.AnimatorListenerAdapter() { @Override public void onAnimationEnd(android.animation.Animator x) { ringAge = -1; checkScale = 1; invalidate(); } });
            spread.start();
        }
        private void retrace() {
            arc.reset(); if (measure == null) return; float len = measure.getLength();
            if (left > 0) measure.getSegment(len * (1 - left), len, arc, true); // The head moves clockwise; what's left runs on to the top.
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (measure == null) return;
            canvas.drawPath(circle, faint);
            if (level > 0) {
                canvas.save(); canvas.clipPath(circle); fill.setColor(ink.accent);
                canvas.drawRect(cx - radius - ink.dp(4), cy + radius - 2 * radius * level, cx + radius + ink.dp(4), cy + radius + ink.dp(4), fill); canvas.restore();
            }
            canvas.drawPath(arc, pen);
            if (checkScale > 0) { int s = Math.round(radius * 0.62f * checkScale); check.setBounds(Math.round(cx - s / 2f), Math.round(cy - s / 2f), Math.round(cx + s / 2f), Math.round(cy + s / 2f)); check.draw(canvas); }
            if (ringAge >= 0) {
                float eased = 1 - (1 - ringAge) * (1 - ringAge) * (1 - ringAge), grow = ink.dp(2) + ink.dp(16) * eased;
                drop.setStrokeWidth(ink.dp(2.4f) * (1 - 0.5f * ringAge)); drop.setAlpha(Math.round(255 * 0.5f * (1 - ringAge) * (1 - ringAge)));
                canvas.drawCircle(cx, cy, radius + grow, drop);
            }
        }
        @Override protected void onDetachedFromWindow() { if (pour != null) pour.cancel(); if (spread != null) spread.cancel(); super.onDetachedFromWindow(); }
    }
}
