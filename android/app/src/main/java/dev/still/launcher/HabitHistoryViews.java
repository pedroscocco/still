package dev.still.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The quieter half of the Habits page, under today's list: each habit's last five weeks as a small grid of ink squares
 * with how many of the last 30 days it was done ({@link HabitHistory}), and the week's screen time per app
 * ({@link ScreenTime}). No streaks, scores or colours: the same ink squares as today's list, smaller. See DESIGN.md, Habits.
 */
final class HabitHistoryViews {
    private HabitHistoryViews() {}

    /** Adds the history section to {@code parent}; the returned runnable redraws it (on habitsChanged). */
    static Runnable history(Activity a, Ink ink, LinearLayout parent, Habits habits) {
        parent.addView(title(ink, "The last five weeks"));
        LinearLayout list = new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); parent.addView(list);
        DayOfWeek first = WeekFields.of(Locale.getDefault()).getFirstDayOfWeek();
        Runnable render = () -> {
            list.removeAllViews(); LocalDate today = habits.today();
            Map<LocalDate, Map<String, Habits.Entry>> days = habits.history(HabitHistory.firstShown(today, first), today);
            for (Habit h : habits.all()) list.addView(row(a, ink, h, HabitHistory.of(h, today, days, first), today));
        };
        render.run(); return render;
    }

    private static View row(Activity a, Ink ink, Habit h, HabitHistory history, LocalDate today) {
        LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, ink.dp(8), 0, ink.dp(8));
        LinearLayout words = new LinearLayout(a); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(0, 0, ink.dp(14), 0);
        TextView name = ink.text(h.name, 18, ink.ink, ink.casual); name.setPadding(0, 0, 0, 0); name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END); words.addView(name);
        TextView count = ink.text(history.summary(), 14, ink.soft, ink.mono); count.setPadding(0, ink.dp(4), 0, 0); words.addView(count);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(new Grid(a, ink, history, today), new LinearLayout.LayoutParams(-2, -2));
        row.setFocusable(true); row.setContentDescription(h.name + ", " + history.summary());
        return row;
    }

    /**
     * Five weeks of a habit, a week per row with today in the last: an empty wash square for a missed day, ink rising
     * from the bottom for a partly counted one, a solid ink square for a done one, nothing at all before the habit
     * began or for days to come. Today wears a thin ink ring. Still, like the page.
     */
    @SuppressLint("ViewConstructor") // Built in code with its data; never inflated.
    static final class Grid extends View {
        private final Ink ink; private final HabitHistory history; private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cell = new RectF(); private final float size, gap, r; private final LocalDate today;

        Grid(Activity a, Ink ink, HabitHistory history, LocalDate today) {
            super(a); this.ink = ink; this.history = history; this.today = today; size = ink.dp(13); gap = ink.dp(4); r = ink.dp(4);
            ring.setStyle(Paint.Style.STROKE); ring.setStrokeWidth(ink.dp(1.5f)); ring.setColor(ink.accent);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // The row speaks for it.
        }
        @Override protected void onMeasure(int w, int h) {
            int pad = ink.dp(3); // Room for today's ring.
            setMeasuredDimension(Math.round(7 * size + 6 * gap) + 2 * pad, Math.round(HabitHistory.WEEKS * size + (HabitHistory.WEEKS - 1) * gap) + 2 * pad);
        }
        @Override protected void onDraw(Canvas canvas) {
            float pad = ink.dp(3);
            for (int w = 0; w < history.weeks.size(); w++) for (int d = 0; d < 7; d++) {
                HabitHistory.Day day = history.weeks.get(w).get(d); if (day.state() == HabitHistory.State.BLANK) continue;
                float x = pad + d * (size + gap), y = pad + w * (size + gap); cell.set(x, y, x + size, y + size);
                if (day.state() == HabitHistory.State.DONE) { fill.setColor(ink.accent); canvas.drawRoundRect(cell, r, r, fill); }
                else {
                    fill.setColor(ink.wash); canvas.drawRoundRect(cell, r, r, fill);
                    if (day.level() > 0) {
                        canvas.save(); canvas.clipRect(x, y + size * (1 - day.level()), x + size, y + size);
                        fill.setColor(Ink.alpha(ink.accent, 0.38f)); canvas.drawRoundRect(cell, r, r, fill); canvas.restore();
                    }
                }
                if (day.date().equals(today)) {
                    float o = ink.dp(2.25f); canvas.drawRoundRect(x - o, y - o, x + size + o, y + size + o, r + o, r + o, ring);
                }
            }
        }
    }

    // ---- Screen time ----

    /**
     * Adds "Screen time this week" to {@code parent}: the top apps of the last 7 days in minutes a day, blocked ones
     * marked with a soft "blocked". Without usage access, one line and a link that asks for it (the same flow as a
     * time-in-an-app habit). The returned runnable re-checks access (call it on habitsChanged and on resume) and reads
     * the week again once access arrives.
     */
    static Runnable screenTime(Activity a, Ink ink, LinearLayout parent) {
        parent.addView(title(ink, "Screen time this week"));
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); parent.addView(box);
        Boolean[] shownWith = {null}; // Whether the box shows the list (access on) or the ask; null before the first look.
        Runnable[] check = new Runnable[1];
        check[0] = () -> {
            boolean on = ScreenTime.available(a);
            if (shownWith[0] != null && shownWith[0] == on) return;
            shownWith[0] = on; box.removeAllViews();
            if (!on) {
                box.addView(ink.text("See which apps had most of your week. It needs usage access, and stays on this phone.", 15, ink.soft, ink.sans));
                box.addView(ink.link("Allow usage access", () -> AppTimeSource.INSTANCE.requestAccess(a, () -> {})));
                return;
            }
            TextView status = ink.text("Counting…", 14, ink.soft, ink.mono); box.addView(status);
            ScreenTime.load(a, top -> {
                if (!box.isAttachedToWindow()) return;
                box.removeAllViews();
                if (top.isEmpty()) { box.addView(ink.text("Nothing counted this week yet.", 15, ink.soft, ink.sans)); return; }
                TextView note = ink.text("Last 7 days, on average.", 14, ink.soft, ink.mono); note.setPadding(0, 0, 0, ink.dp(4)); box.addView(note);
                Set<String> blocked = Blocks.get(a).blockedPackages();
                for (ScreenTime.Usage u : top) box.addView(usage(a, ink, u, blocked.contains(u.pkg())));
            });
        };
        check[0].run(); return check[0];
    }

    private static View usage(Activity a, Ink ink, ScreenTime.Usage u, boolean blocked) {
        LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(40));
        TextView name = ink.text(u.label(), 16, ink.ink, ink.sans); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); name.setMaxWidth(ink.dp(180)); row.addView(name);
        if (blocked) { TextView mark = ink.text("blocked", 13, ink.soft, ink.mono); mark.setPadding(ink.dp(10), ink.dp(2), 0, 0); row.addView(mark); } // Said once, quietly, beside the name.
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        TextView time = ink.text(ScreenTime.perDay(u.perDay()), 14, ink.soft, ink.mono); time.setPadding(ink.dp(12), 0, 0, 0); row.addView(time);
        row.setFocusable(true); row.setContentDescription(u.label() + ", " + ScreenTime.perDay(u.perDay()) + (blocked ? ", blocked" : ""));
        return row;
    }

    private static TextView title(Ink ink, String text) {
        TextView t = ink.text(text, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(30), 0, ink.dp(8)); t.setAccessibilityHeading(true); return t;
    }
}
