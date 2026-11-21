package dev.still.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The habits surfaces: the one quiet line on home, the Habits page (today's habits; tap to tick one off, long-press
 * to change it) and the add/edit page. Built into MainActivity's page root; all reads and writes go through
 * {@link Habits}. See DESIGN.md, Habits.
 */
final class HabitsPage {
    private HabitsPage() {}

    /**
     * Home's habit lines: each habit's number against its goal ("Steps   6,240 / 8,000"), done ones quieter with a
     * check, a long list folded into "+2 more" (see {@link HomeHabits}). Null when there are no habits, so home stays
     * as it was. Tapping opens Habits; {@link #renderHome} redraws it when habits change.
     */
    static TextView homeLine(Activity a, Ink ink, Habits habits, Runnable open) {
        if (habits.count() == 0) return null;
        TextView line = ink.text("", 16, ink.soft, ink.mono);
        line.setPadding(0, ink.dp(4), 0, ink.dp(4)); line.setMinHeight(ink.dp(48)); line.setGravity(Gravity.CENTER_VERTICAL); line.setOnClickListener(v -> open.run());
        line.setFontFeatureSettings("'tnum'"); line.setLineSpacing(ink.dp(3), 1.12f); // Numbers line up from row to row.
        renderHome(line, ink, habits); return line;
    }
    /** Fills home's habit lines from today's progress. */
    static void renderHome(TextView line, Ink ink, Habits habits) {
        List<HomeHabits.Item> items = new ArrayList<>();
        for (Habit h : habits.all()) items.add(new HomeHabits.Item(h, habits.progressToday(h.id), habits.isDoneToday(h.id), h.kind == Habit.Kind.MANUAL || habits.available(h.kind)));
        if (items.isEmpty()) { line.setText(""); line.setContentDescription("Open habits."); return; }
        HomeHabits.Shown shown = HomeHabits.of(items, Locale.getDefault());
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        int quiet = Ink.alpha(ink.soft, 0.62f);
        if (shown.summary() != null) { span(b, shown.summary(), ink.ink); check(b, line, ink); }
        for (HomeHabits.Line l : shown.lines()) {
            if (b.length() > 0) b.append('\n');
            span(b, l.name() + "  ", l.done() ? quiet : ink.soft); // Open: the name soft, the number in ink. Done: the whole line steps back; the check carries it.
            if (!l.value().isEmpty()) span(b, l.value(), l.done() ? quiet : ink.ink);
            if (l.done()) check(b, line, ink);
        }
        if (shown.more() != null) { b.append('\n'); span(b, shown.more(), ink.soft); }
        line.setText(b); line.setContentDescription(shown.spoken() + " Open habits.");
    }
    private static void span(android.text.SpannableStringBuilder b, String text, int color) {
        int at = b.length(); b.append(text); b.setSpan(new android.text.style.ForegroundColorSpan(color), at, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    /** The hand-drawn check in the accent (Recursive has no ✓), sized to the line. */
    private static void check(android.text.SpannableStringBuilder b, TextView line, Ink ink) {
        Drawable d = line.getContext().getDrawable(R.drawable.ic_check).mutate(); d.setTint(ink.accent); int size = ink.dp(15); d.setBounds(0, 0, size, size);
        if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
        int at = b.length(); b.append('\u2713'); // A real character underneath, so copied text still reads.
        b.setSpan(new android.text.style.ImageSpan(d, android.text.style.DynamicDrawableSpan.ALIGN_BASELINE), at, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    /** The Habits page's and widget's count ("1 of 3 done today"). */
    static String summary(Habits habits) {
        int done = habits.doneCount(), total = habits.count();
        if (total > 0 && done == total) return "All done for today.";
        return done + " of " + total + " done today";
    }

    // ---- Today ----

    /** Fills {@code root} (under its heading) with today's habits. Returns the listener that keeps it current; the caller registers it. */
    static Habits.Listener today(Activity a, Ink ink, LinearLayout root, Habits habits, Consumer<Habit> edit, Runnable add) { return today(a, ink, root, habits, edit, add, null); }
    /** As above, with a "Blocked apps" link under the list ({@code blocks} may be null). */
    static Habits.Listener today(Activity a, Ink ink, LinearLayout root, Habits habits, Consumer<Habit> edit, Runnable add, Runnable blocks) {
        TextView summary = ink.text("", 16, ink.soft, ink.mono); summary.setPadding(0, 0, 0, ink.dp(14)); root.addView(summary);
        ScrollView scroll = new ScrollView(a); LinearLayout rows = new LinearLayout(a); rows.setOrientation(LinearLayout.VERTICAL); rows.setClipChildren(false); rows.setClipToPadding(false);
        // The list reaches 12dp past the gutters so each mark's ring has room, while the marks themselves line up with the text above.
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, 0, 1); wide.leftMargin = wide.rightMargin = -ink.dp(12);
        rows.setPadding(ink.dp(12), 0, ink.dp(12), 0); scroll.addView(rows); root.addView(scroll, wide);
        List<Habit> all = habits.all();
        if (all.isEmpty()) {
            summary.setVisibility(View.GONE);
            rows.addView(ink.text("Nothing yet.", 24, ink.ink, ink.casual));
            rows.addView(ink.text("Add the few things you want done each day. Home shows how many are done.", 16, ink.soft, ink.sans));
            LinearLayout row = new LinearLayout(a); row.setPadding(0, ink.dp(18), 0, ink.dp(6)); row.setClipChildren(false); row.setClipToPadding(false);
            row.addView(ink.pill("Add a habit", true, add), new LinearLayout.LayoutParams(-2, ink.dp(52))); rows.addView(row);
            return () -> {};
        }
        Row[] built = new Row[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Row r = new Row(a, ink, habits, all.get(i), edit); built[i] = r; rows.addView(r.view);
            Reorder.attach(r.view, rows, all.size(), ink, () -> edit.accept(r.habit), to -> { habits.move(r.habit.id, to); Diagnostics.action("habit_move", ""); }); // Hold and drag to move it.
        }
        LinearLayout foot = new LinearLayout(a); foot.setOrientation(LinearLayout.VERTICAL); foot.setPadding(0, ink.dp(18), 0, 0); foot.setClipChildren(false); foot.setClipToPadding(false);
        LinearLayout pillRow = new LinearLayout(a); pillRow.setClipChildren(false); pillRow.setClipToPadding(false);
        pillRow.addView(ink.pill("Add a habit", false, add), new LinearLayout.LayoutParams(-2, ink.dp(52))); foot.addView(pillRow);
        TextView hint = ink.text("Long-press a habit to change it, or hold and drag it to move it.", 15, ink.soft, ink.sans); hint.setPadding(0, ink.dp(12), 0, 0); foot.addView(hint);
        if (blocks != null) { foot.addView(new View(a), new LinearLayout.LayoutParams(-1, ink.dp(10))); foot.addView(ink.link("Blocked apps", blocks)); } // Blocks: apps that wait for these habits.
        rows.addView(foot);
        Runnable history = HabitHistoryViews.history(a, ink, foot, habits), screenTime = HabitHistoryViews.screenTime(a, ink, foot); // The last weeks, then the week's screen time.
        foot.addView(new View(a), new LinearLayout.LayoutParams(-1, ink.dp(24)));
        Runnable render = () -> { summary.setText(summary(habits)); for (Row r : built) r.render(false); history.run(); screenTime.run(); };
        render.run(); return render::run;
    }

    /** One habit: its mark (an ink box that fills like water as the day's progress rises), name and progress. */
    private static final class Row {
        final LinearLayout view; final Mark mark; final TextView name, progress; final Habits habits; final Habit habit; final Ink ink; boolean shownDone; float shownLevel = -1;

        Row(Activity a, Ink ink, Habits habits, Habit habit, Consumer<Habit> edit) {
            this.habits = habits; this.habit = habit; this.ink = ink;
            view = new LinearLayout(a); view.setGravity(Gravity.CENTER_VERTICAL); view.setMinimumHeight(ink.dp(76)); view.setPadding(0, ink.dp(4), 0, ink.dp(4));
            view.setBackground(ink.pressable(ink.shape(ink.paper, 20, false)));
            mark = new Mark(a, ink); LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ink.dp(64), ink.dp(64)); at.leftMargin = -ink.dp(10); // The square, not its ring room, sits on the gutter.
            view.addView(mark, at);
            LinearLayout words = new LinearLayout(a); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(ink.dp(10), 0, 0, 0);
            name = ink.text(habit.name, 22, ink.ink, ink.casual); name.setPadding(0, 0, 0, 0); words.addView(name);
            progress = ink.text("", 14, ink.soft, ink.mono); progress.setPadding(0, ink.dp(2), 0, 0); words.addView(progress);
            view.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            view.setOnLongClickListener(v -> { edit.accept(habit); return true; });
            if (habit.kind == Habit.Kind.MANUAL) view.setOnClickListener(v -> {
                boolean now = !habits.isDoneToday(habit.id); habits.check(habit.id, now);
                if (now) Motion.confirm(view); render(true); // Not waiting for the listener: the ink fills under the finger.
            });
            else if (habit.kind == Habit.Kind.FOCUS_MINUTES) view.setOnClickListener(v -> FocusActivity.open(a, habit)); // Focus: the timer that counts it.
            else view.setOnClickListener(v -> { if (habits.available(habit.kind)) habits.refresh(); else habits.requestAccess(a, habit.kind, () -> render(false)); });
            view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    if (habit.kind == Habit.Kind.MANUAL) { info.setCheckable(true); info.setChecked(habits.isDoneToday(habit.id)); }
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Change habit"));
                }
            });
            render(false);
        }

        void render(boolean touched) {
            boolean done = habits.isDoneToday(habit.id); int p = habits.progressToday(habit.id);
            float level = habit.kind == Habit.Kind.MANUAL ? (done ? 1 : 0) : Math.min(1f, p / (float) habit.target);
            if (touched || done != shownDone || level != shownLevel) mark.show(level, done, touched && done != shownDone); // A repeat (the listener after a tap) leaves the pour running.
            shownDone = done; shownLevel = level;
            boolean counted = habit.kind == Habit.Kind.MANUAL || habits.available(habit.kind);
            String line = habit.kind == Habit.Kind.MANUAL ? (done ? "Done" : "Tap when done")
                : !counted ? habits.unavailableNote(habit.kind) // Its source stopped counting (access withdrawn): say so, and a tap asks again.
                : String.format(Locale.getDefault(), "%,d of %s", Math.min(p, Habit.MAX_TARGET * 10), habit.targetText()) + (done ? " · done" : "");
            if (habit.kind == Habit.Kind.FOCUS_MINUTES) line = focusLine(view.getContext(), habit, line, done);
            if (habit.kind == Habit.Kind.STEPS && counted && habit.app != null) line += " · " + StepSources.note(sourceName(view.getContext(), habit.app)); // Quietly, which app counts.
            progress.setText(line); view.setContentDescription(habit.name + ", " + line);
        }
    }

    /** A focus habit's line: "Focusing now" while its session runs, else its progress and how to start one. */
    static String focusLine(android.content.Context c, Habit habit, String line, boolean done) {
        Focus.Session s = Focus.current(c);
        if (s != null && s.habitId().equals(habit.id)) return "Focusing now";
        return done ? line : line + " · Tap to focus";
    }

    /**
     * The mark beside a habit: a wash square that ink fills from the bottom like water as progress rises. Ticking a
     * habit off pours the ink in, presses a check into it and sends one ring out, like a drop landing; then it is still.
     */
    @android.annotation.SuppressLint("ViewConstructor") // Built in code with its palette; never inflated from XML.
    static final class Mark extends View {
        private final Ink ink; private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF(); private final Path clip = new Path(); private final Drawable check;
        private float level, checkScale, ringAge = -1; private boolean done; private ValueAnimator pour, drop;

        Mark(Activity a, Ink ink) {
            super(a); this.ink = ink; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            ring.setStyle(Paint.Style.STROKE); ring.setColor(ink.accent);
            check = a.getDrawable(R.drawable.ic_check).mutate(); check.setTintList(ColorStateList.valueOf(ink.onAccent));
        }

        void show(float target, boolean isDone, boolean animate) {
            if (pour != null) pour.cancel(); if (drop != null) drop.cancel();
            done = isDone;
            if (!animate || !Motion.on()) { level = target; checkScale = isDone ? 1 : 0; ringAge = -1; invalidate(); return; }
            float from = level;
            pour = ValueAnimator.ofFloat(0, 1); pour.setDuration(isDone ? 320 : 200); pour.setInterpolator(isDone ? Motion.SETTLE : new android.view.animation.AccelerateInterpolator(1.5f));
            pour.addUpdateListener(v -> { float t = (float) v.getAnimatedValue(); level = from + (target - from) * t; if (!isDone) checkScale = 1 - t; invalidate(); });
            pour.start();
            if (isDone) { // The check presses in as the ink settles, and one ring spreads out.
                drop = ValueAnimator.ofFloat(0, 1); drop.setStartDelay(160); drop.setDuration(700);
                drop.addUpdateListener(v -> { float t = (float) v.getAnimatedValue(); checkScale = Motion.SPRING.getInterpolation(Math.min(1, t * 2.2f)); ringAge = t; invalidate(); });
                drop.addListener(new android.animation.AnimatorListenerAdapter() { @Override public void onAnimationEnd(android.animation.Animator x) { ringAge = -1; checkScale = 1; invalidate(); } });
                checkScale = 0; drop.start();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            float size = ink.dp(44), cx = getWidth() / 2f, cy = getHeight() / 2f, r = ink.dp(15);
            box.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
            fill.setColor(ink.wash); canvas.drawRoundRect(box, r, r, fill);
            if (level > 0) { // The ink, filling from the bottom: a done habit is a full, solid square.
                clip.reset(); clip.addRoundRect(box, r, r, Path.Direction.CW); canvas.save(); canvas.clipPath(clip);
                fill.setColor(done ? ink.accent : Ink.alpha(ink.accent, 0.38f)); canvas.drawRect(box.left, box.bottom - box.height() * level, box.right, box.bottom, fill); canvas.restore();
            }
            if (checkScale > 0) {
                int s = Math.round(ink.dp(26) * checkScale); check.setBounds(Math.round(cx - s / 2f), Math.round(cy - s / 2f), Math.round(cx + s / 2f), Math.round(cy + s / 2f)); check.draw(canvas);
            }
            if (ringAge >= 0) {
                float eased = 1 - (1 - ringAge) * (1 - ringAge) * (1 - ringAge), grow = ink.dp(2) + ink.dp(8) * eased;
                ring.setStrokeWidth(ink.dp(2) * (1 - 0.5f * ringAge)); ring.setAlpha(Math.round(255 * 0.5f * (1 - ringAge) * (1 - ringAge)));
                canvas.drawRoundRect(box.left - grow, box.top - grow, box.right + grow, box.bottom + grow, r + grow, r + grow, ring);
            }
        }
        @Override protected void onDetachedFromWindow() { if (pour != null) pour.cancel(); if (drop != null) drop.cancel(); super.onDetachedFromWindow(); }
    }

    // ---- Add and edit ----

    /**
     * Fills {@code root} (under its heading) with the add or edit form; {@code existing} null adds. {@code done} returns
     * to the list. Returns the listener that re-checks which kinds are available (after an access request, or coming
     * back from a settings screen); the caller registers it.
     */
    static Habits.Listener edit(Activity a, Ink ink, LinearLayout root, Habits habits, Habit existing, Runnable done) {
        ScrollView scroll = new ScrollView(a); LinearLayout form = new LinearLayout(a); form.setOrientation(LinearLayout.VERTICAL); form.setClipChildren(false); form.setClipToPadding(false);
        scroll.addView(form); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        HabitLocks.Hold hold = existing == null ? null : habits.heldByLock(existing.id); boolean locked = hold != null;

        EditText name = ink.field("Read, stretch, call Mum…", false); name.setSingleLine(true); name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); name.setTypeface(ink.sans);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Habit.MAX_NAME)}); if (existing != null) name.setText(existing.name);
        name.setContentDescription("Habit name"); form.addView(label(ink, "Name", false)); form.addView(name);

        form.addView(label(ink, "How it’s counted", true));
        LinearLayout kinds = new LinearLayout(a); kinds.setOrientation(LinearLayout.VERTICAL); kinds.setPadding(ink.dp(6), ink.dp(6), ink.dp(6), ink.dp(6));
        kinds.setBackground(ink.shape(ink.wash, 24, false)); form.addView(kinds);

        LinearLayout targetRow = new LinearLayout(a); targetRow.setGravity(Gravity.CENTER_VERTICAL);
        EditText target = ink.field("", false); target.setInputType(InputType.TYPE_CLASS_NUMBER); target.setTypeface(ink.mono); target.setSingleLine(true); target.setMinWidth(ink.dp(120));
        target.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)}); target.setContentDescription("Daily target");
        TextView unit = ink.text("", 16, ink.soft, ink.mono); unit.setPadding(ink.dp(12), 0, 0, 0);
        targetRow.addView(target, new LinearLayout.LayoutParams(-2, -2)); targetRow.addView(unit);
        TextView targetLabel = label(ink, "Each day", true); form.addView(targetLabel); form.addView(targetRow);

        String[] app = {existing == null || existing.kind != Habit.Kind.APP_MINUTES ? null : existing.app};
        TextView appLabel = label(ink, "App", true); form.addView(appLabel);
        Button appButton = ink.link("", () -> {}); form.addView(appButton);
        CompanionSource.ScriptPanel script = new CompanionSource.ScriptPanel(a, ink, name, existing != null && existing.kind == Habit.Kind.WEBHOOK ? existing.app : null, locked);
        form.addView(script.view); // A number from a script: its key and the line that sets it.

        // Steps: Health Connect's total of every app, or one app's own steps (the watch's, through Fitbit).
        String[] origin = {existing != null && existing.kind == Habit.Kind.STEPS ? existing.app : null};
        boolean[] sourceTouched = {false}, sourcesAsked = {false}; List<HealthSource.StepSource> found = new ArrayList<>();
        TextView sourceLabel = label(ink, "Steps from", true); form.addView(sourceLabel);
        LinearLayout sources = new LinearLayout(a); sources.setOrientation(LinearLayout.VERTICAL); sources.setPadding(ink.dp(6), ink.dp(6), ink.dp(6), ink.dp(6));
        sources.setBackground(ink.shape(ink.wash, 24, false)); form.addView(sources);
        TextView sourceHint = ink.text("", 15, ink.soft, ink.sans); sourceHint.setPadding(0, ink.dp(10), 0, 0); form.addView(sourceHint);

        Habit.Kind[] chosen = {existing == null ? Habit.Kind.MANUAL : existing.kind};
        Runnable[] refresh = new Runnable[1], again = new Runnable[1]; // again: showKind, from its own callbacks.
        Runnable showKind = () -> {
            boolean counted = chosen[0].automatic();
            targetLabel.setVisibility(counted ? View.VISIBLE : View.GONE); targetRow.setVisibility(counted ? View.VISIBLE : View.GONE); unit.setText(chosen[0].unit);
            if (counted && (target.getText().length() == 0 || existing == null || existing.kind != chosen[0])) target.setText(String.valueOf(existing != null && existing.kind == chosen[0] ? existing.target : chosen[0].defaultTarget));
            boolean needsApp = chosen[0] == Habit.Kind.APP_MINUTES;
            appLabel.setVisibility(needsApp ? View.VISIBLE : View.GONE); appButton.setVisibility(needsApp ? View.VISIBLE : View.GONE);
            appButton.setText(app[0] == null ? "Choose the app" : appName(a, app[0]));
            script.view.setVisibility(chosen[0] == Habit.Kind.WEBHOOK ? View.VISIBLE : View.GONE);
            boolean steps = chosen[0] == Habit.Kind.STEPS && habits.available(Habit.Kind.STEPS);
            sourceLabel.setVisibility(steps ? View.VISIBLE : View.GONE); sources.setVisibility(steps ? View.VISIBLE : View.GONE); sourceHint.setVisibility(steps ? View.VISIBLE : View.GONE);
            if (steps && !sourcesAsked[0]) {
                sourcesAsked[0] = true;
                HealthSource.INSTANCE.stepSources(a, list -> {
                    found.clear(); found.addAll(list);
                    List<String> origins = new ArrayList<>(); for (HealthSource.StepSource f : list) origins.add(f.origin());
                    boolean fresh = existing == null || existing.kind != Habit.Kind.STEPS;
                    if (fresh && !sourceTouched[0] && origin[0] == null && !locked) origin[0] = StepSources.defaultFor(origins); // A new steps habit follows the watch when Fitbit writes steps.
                    if (sources.isAttachedToWindow()) showSources(a, ink, sources, sourceHint, found, origin, locked, () -> { sourceTouched[0] = true; again[0].run(); });
                });
            }
            if (steps) showSources(a, ink, sources, sourceHint, found, origin, locked, () -> { sourceTouched[0] = true; again[0].run(); });
            refresh[0].run();
        };
        refresh[0] = () -> {
            kinds.removeAllViews();
            for (Habit.Kind k : Habit.Kind.values()) {
                boolean open = k == chosen[0] || (!locked && habits.available(k)); // A held habit keeps its kind.
                kinds.addView(kindRow(a, ink, k, k == chosen[0], open, open ? "" : locked ? "Held" : habits.unavailableNote(k), () -> { chosen[0] = k; showKind.run(); },
                    locked ? () -> Toast.makeText(a, HabitLocks.REASON, Toast.LENGTH_LONG).show() : () -> habits.requestAccess(a, k, () -> refresh[0].run())));
            }
        };
        again[0] = showKind;
        appButton.setOnClickListener(v -> pickApp(a, ink, p -> { app[0] = p; showKind.run(); }));
        if (locked) { appButton.setEnabled(false); appButton.setTextColor(ink.soft); } // Held: the app it times stays.
        target.setText(existing != null && existing.kind.automatic() ? String.valueOf(existing.target) : "");
        showKind.run();

        if (locked) { TextView why = ink.text(heldText(existing, hold), 15, ink.soft, ink.sans); why.setPadding(0, ink.dp(18), 0, 0); form.addView(why); }

        LinearLayout actions = new LinearLayout(a); actions.setGravity(Gravity.CENTER_VERTICAL); actions.setPadding(0, ink.dp(26), 0, ink.dp(10)); actions.setClipChildren(false); actions.setClipToPadding(false);
        if (existing != null) {
            Button delete = ink.link("Delete habit", () -> Ink.show(new AlertDialog.Builder(a).setTitle("Delete “" + existing.name + "”?")
                .setMessage("It leaves today’s list. Days you’ve already done stay in your history.")
                .setNegativeButton("Keep", null).setPositiveButton("Delete", (d, w) -> {
                    try { habits.delete(existing.id); done.run(); } catch (IllegalStateException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
                }), ink));
            boolean removable = hold == null || hold.removable(); delete.setEnabled(removable); if (!removable) delete.setTextColor(ink.hint);
            actions.addView(delete, new LinearLayout.LayoutParams(0, -2, 1));
        } else actions.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        actions.addView(ink.pill(existing == null ? "Add" : "Save", true, () -> {
            int t; try { t = chosen[0].automatic() ? Integer.parseInt(target.getText().toString().trim()) : 1; } catch (NumberFormatException e) { t = 0; }
            String param = chosen[0] == Habit.Kind.WEBHOOK ? script.key() : chosen[0] == Habit.Kind.STEPS ? origin[0] : app[0];
            try {
                Habit h = existing == null ? Habit.create(name.getText().toString(), chosen[0], t, param, habits.today()) : existing.edited(name.getText().toString(), chosen[0], t, param);
                if (existing == null) habits.add(h); else habits.update(h);
                Diagnostics.action(existing == null ? "habit_add" : "habit_edit", h.kind.name());
                done.run();
            } catch (IllegalArgumentException | IllegalStateException e) { Motion.reject(actions); Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
        }), new LinearLayout.LayoutParams(-2, ink.dp(52)));
        form.addView(actions);
        if (existing == null) name.requestFocus();
        return () -> refresh[0].run();
    }

    /** What a commitment lock holds: "A block locked until Tue 25 Nov uses this habit: it stays at 8,000 steps or more, counted this way, and can't be deleted." */
    static String heldText(Habit h, HabitLocks.Hold hold) {
        String who = hold.until() == null ? "A locked block uses this habit" : "A block locked until " + BlockLock.day(hold.until()) + " uses this habit";
        if (hold.removable()) return who + ", so its target stays at " + String.format(java.util.Locale.getDefault(), "%,d", hold.minTarget()) + " or more.";
        if (!h.kind.automatic()) return who + ", so it can’t be deleted until then.";
        return who + ": it stays at " + String.format(java.util.Locale.getDefault(), "%,d %s", hold.minTarget(), h.kind.unit) + " or more, counted this way, and can’t be deleted.";
    }

    private static TextView label(Ink ink, String title, boolean spaced) {
        TextView t = ink.text(title, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(spaced ? 22 : 4), 0, ink.dp(8)); t.setAccessibilityHeading(true); return t;
    }

    /**
     * One choice of how a habit is counted. The chosen one is an ink pill; kinds whose source isn't ready are faint and
     * say why, and tapping one asks its source for access ({@code ask}).
     */
    private static View kindRow(Activity a, Ink ink, Habit.Kind kind, boolean selected, boolean open, String note, Runnable choose, Runnable ask) {
        LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(52)); row.setPadding(ink.dp(16), 0, ink.dp(14), 0);
        TextView label = ink.text(kind.label, 16, selected ? ink.onAccent : open ? ink.accent : ink.soft, open ? ink.medium : ink.sans); // Not pressable yet: body weight.
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (selected) {
            row.setBackground(ink.shape(ink.accent, 20, false)); ink.lift(row, 2);
            ImageView tick = new ImageView(a); tick.setImageResource(R.drawable.ic_check); tick.setImageTintList(ColorStateList.valueOf(ink.onAccent));
            row.addView(tick, new LinearLayout.LayoutParams(ink.dp(20), ink.dp(20)));
        } else if (!open) {
            row.addView(ink.text(note, 13, ink.soft, ink.mono));
        }
        if (open && !selected) { row.setBackground(ink.pressable(ink.shape(ink.wash, 20, false))); row.setOnClickListener(v -> choose.run()); }
        if (!open) { row.setBackground(ink.pressable(ink.shape(ink.wash, 20, false))); row.setOnClickListener(v -> ask.run()); }
        row.setContentDescription(kind.label + (selected ? ", selected" : open ? "" : ", " + note));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = ink.dp(2); lp.bottomMargin = ink.dp(2); row.setLayoutParams(lp);
        return row;
    }

    /**
     * The steps habit's "Steps from" choices: every app (Health Connect's total), then each app that wrote steps in
     * the last week, with its steps today; the chosen one is an ink pill. A held habit keeps its source.
     */
    private static void showSources(Activity a, Ink ink, LinearLayout box, TextView hint, List<HealthSource.StepSource> found, String[] origin, boolean locked, Runnable chose) {
        box.removeAllViews();
        box.addView(sourceRow(a, ink, "All sources", "Health Connect’s total", origin[0] == null, !locked, () -> { origin[0] = null; chose.run(); }));
        boolean listed = origin[0] == null;
        for (HealthSource.StepSource f : found) {
            String o = f.origin(); listed |= o.equals(origin[0]);
            box.addView(sourceRow(a, ink, sourceName(a, o), StepSources.today(f.today()), o.equals(origin[0]), !locked, () -> { origin[0] = o; chose.run(); }));
        }
        if (!listed) box.addView(sourceRow(a, ink, sourceName(a, origin[0]), "No steps lately", true, !locked, () -> {}));
        hint.setText(locked ? ""
            : found.size() > 1 ? "All sources adds up every app in Health Connect’s list, so it can count more than your watch shows."
            : "Apps that wrote steps this week appear here.");
    }
    private static View sourceRow(Activity a, Ink ink, String name, String note, boolean selected, boolean open, Runnable choose) {
        LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(52)); row.setPadding(ink.dp(16), 0, ink.dp(14), 0);
        TextView label = ink.text(name, 16, selected ? ink.onAccent : open ? ink.accent : ink.soft, open || selected ? ink.medium : ink.sans);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        TextView side = ink.text(note, 13, selected ? ink.onAccent : ink.soft, ink.mono); side.setPadding(ink.dp(8), 0, selected ? ink.dp(8) : 0, 0); row.addView(side);
        if (selected) {
            row.setBackground(ink.shape(ink.accent, 20, false)); ink.lift(row, 2);
            ImageView tick = new ImageView(a); tick.setImageResource(R.drawable.ic_check); tick.setImageTintList(ColorStateList.valueOf(ink.onAccent));
            row.addView(tick, new LinearLayout.LayoutParams(ink.dp(20), ink.dp(20)));
        } else if (open) { row.setBackground(ink.pressable(ink.shape(ink.wash, 20, false))); row.setOnClickListener(v -> choose.run()); }
        row.setContentDescription(name + ", " + note + (selected ? ", selected" : open ? "" : ", held"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = ink.dp(2); lp.bottomMargin = ink.dp(2); row.setLayoutParams(lp);
        return row;
    }
    /** A step source's name: well-known step counters by name, else the app's label, else its package. */
    static String sourceName(android.content.Context c, String origin) {
        String known = StepSources.knownName(origin); if (known != null) return known;
        try { android.content.pm.PackageManager pm = c.getPackageManager(); return pm.getApplicationLabel(pm.getApplicationInfo(origin, 0)).toString(); }
        catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) { return origin; }
    }

    private static String appName(Activity a, String pkg) {
        for (Actions.App app : Actions.installed(a)) if (app.packageName().equals(pkg)) return app.label();
        return pkg;
    }
    private static void pickApp(Activity a, Ink ink, Consumer<String> picked) {
        List<Actions.App> apps = new ArrayList<>(); Set<String> seen = new HashSet<>(); // The launcher's list (never Still), one row per app even with several launcher icons.
        for (Actions.App app : Actions.installed(a)) if (seen.add(app.packageName())) apps.add(app);
        String[] labels = new String[apps.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = apps.get(i).label();
        Ink.show(new AlertDialog.Builder(a).setTitle("Which app?").setItems(labels, (d, i) -> picked.accept(apps.get(i).packageName())).setNegativeButton("Cancel", null), ink);
    }
}
