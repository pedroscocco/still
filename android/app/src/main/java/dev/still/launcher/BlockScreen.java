package dev.still.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Shown instead of a blocked app: its name, what's left of today's habits (a manual one can be ticked right here),
 * "Use 1 unlock" when the block banks timed unlocks and one is waiting, and Back. Calm, not scolding: it says what
 * opens the app, never why you shouldn't. Once the habits are done the app opens by itself. Decisions are
 * {@link Blocks}'; this only draws them. See DESIGN.md, Blocks.
 */
final class BlockScreen extends Dialog {
    private final Activity activity; private final String pkg; private final Runnable launch; private final Ink ink;
    private final Habits habits; private final Blocks blocks; private final Habits.Listener watch = this::render;
    private final Surroundings surroundings; private final Runnable around = this::render; private final java.util.function.Consumer<byte[]> heard = this::tapped;
    private TextView why, whenLine, whereLine, checkingLine; private LinearLayout rows, foot; private TagRow tagRow; private boolean opened, checking, asking, focusing, listening; private android.animation.ValueAnimator breath;

    BlockScreen(Activity activity, String pkg, Runnable launch) {
        super(activity, R.style.AppTheme); this.activity = activity; this.pkg = pkg; this.launch = launch;
        ink = new Ink(activity); habits = Habits.get(activity); blocks = Blocks.get(activity); surroundings = Surroundings.get(activity);
    }
    private int dp(int n) { return ink.dp(n); }

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        Window window = getWindow(); window.setStatusBarColor(ink.paper); window.setNavigationBarColor(ink.paper);
        LinearLayout root = new LinearLayout(activity); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(dp(28) + bars.left, dp(16) + bars.top, dp(28) + bars.right, dp(20) + bars.bottom); return insets;
        });
        LinearLayout head = new LinearLayout(activity); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(0, dp(8), 0, dp(8));
        TextView title = ink.text(label(activity, pkg), 32, ink.ink, ink.casual); title.setAccessibilityHeading(true); title.setMaxLines(2);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); head.addView(ink.link("Back", this::cancel)); root.addView(head);
        why = ink.text("", 17, ink.soft, ink.sans); why.setPadding(0, 0, 0, dp(18)); root.addView(why);
        // When the block applies ("Weekdays 9–18 · At Home"), and, if where the phone is can't be told yet, that it's checking.
        whenLine = ink.text("", 14, ink.soft, ink.mono); whenLine.setPadding(0, 0, 0, dp(6)); whenLine.setVisibility(View.GONE); root.addView(whenLine, 2);
        whereLine = ink.text("", 14, ink.soft, ink.mono); whereLine.setPadding(0, 0, 0, dp(12)); whereLine.setVisibility(View.GONE); root.addView(whereLine);
        checkingLine = ink.text("Checking today’s habits…", 14, ink.soft, ink.mono); checkingLine.setPadding(0, 0, 0, dp(12)); checkingLine.setVisibility(View.GONE); root.addView(checkingLine);

        ScrollView scroll = new ScrollView(activity); rows = new LinearLayout(activity); rows.setOrientation(LinearLayout.VERTICAL); rows.setClipChildren(false); rows.setClipToPadding(false);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, 0, 1); wide.leftMargin = wide.rightMargin = -dp(12); // Room for each mark's ring, as on the Habits page.
        rows.setPadding(dp(12), 0, dp(12), 0); scroll.addView(rows); root.addView(scroll, wide);
        foot = new LinearLayout(activity); foot.setOrientation(LinearLayout.VERTICAL); foot.setClipChildren(false); foot.setClipToPadding(false); root.addView(foot);
        setContentView(root); root.requestApplyInsets();
        if (checking) root.post(() -> checking(checking));
        Blocks.Status s = blocks.status(pkg);
        if (s != null) for (Habit h : s.counted()) rows.addView(new Row(h).view);
        if (s != null && s.block().tag != null) { tagRow = new TagRow(); rows.addView(tagRow.view); }
        render();
    }
    @Override protected void onStart() { super.onStart(); Diagnostics.screen("block"); listen(); }
    @Override protected void onStop() { quiet(); Motion.stop(breath); breath = null; super.onStop(); }
    /**
     * Habits, surroundings and the tag reader are listened to only while the screen is up and its host is in view:
     * dismissing it, or its host stopping (another app, the screen going off), stops all three ({@link #hostStopped}).
     */
    private void listen() {
        if (listening) return; listening = true;
        habits.addListener(watch); surroundings.addListener(around);
        Blocks.Status s = blocks.status(pkg); if (s != null && s.unsure() && !s.block().when.places.isEmpty()) surroundings.locate(true); // In view now, so a fix can be had.
        if (s != null && s.block().tag != null) Tags.listen(activity, heard); // Reader mode: only while this screen is up.
    }
    private void quiet() { if (!listening) return; listening = false; habits.removeListener(watch); surroundings.removeListener(around); Tags.stop(activity, heard); }
    /** The host activity stopped while this stays up (an access screen, another app over it): stop listening until it's back. */
    void hostStopped() { quiet(); }
    /** Back from NFC settings (or anywhere): NFC may be on now. */
    @Override public void onWindowFocusChanged(boolean focused) { super.onWindowFocusChanged(focused); if (focused) render(); }

    /** A tag was held to the phone: if it's this block's (or another's), it counts as done today. */
    private void tapped(byte[] uid) {
        if (opened || tagRow == null) return;
        String hash = Tags.hash(uid); Blocks.Status s = blocks.status(pkg);
        if (s == null) return;
        if (!hash.equals(s.block().tag)) { blocks.tagTapped(hash); Motion.reject(tagRow.view); Toast.makeText(activity, "That’s a different tag.", Toast.LENGTH_SHORT).show(); return; }
        Diagnostics.action("block_tag", pkg);
        blocks.tagTapped(hash); Motion.confirm(tagRow.view); tagRow.render(true); render();
    }

    /**
     * While habit sources refresh (up to a few seconds), a quiet breathing "Checking today’s habits…" under the
     * sentence, only when a habit here is counted automatically (manual ones need no asking). The screen itself shows
     * at once; if the refresh finds the habits done, it opens the app from here as usual.
     */
    void checking(boolean on) {
        checking = on; if (checkingLine == null) return;
        Blocks.Status s = blocks.status(pkg); boolean asks = false;
        if (s != null) for (Habit h : s.counted()) if (h.kind != Habit.Kind.MANUAL && !s.done().contains(h.id) && habits.available(h.kind)) asks = true;
        boolean show = on && asks && !opened;
        checkingLine.setVisibility(show ? View.VISIBLE : View.GONE);
        Motion.stop(breath); breath = null; checkingLine.setAlpha(1);
        if (show && Motion.on()) breath = Motion.breathe(checkingLine, 0.5f, 1f);
    }

    /** Brings the words, rows and unlock up to date; opens the app once nothing blocks it any more. */
    private void render() {
        if (rows == null || opened) return;
        Blocks.Status s = blocks.status(pkg);
        if (s == null || !s.locked()) { if (!focusing) open(true); return; } // Focusing: the app opens once you're back here, not over the focus view.
        Block b = s.block(); int n = s.needed(), m = s.counted().size() + (b.tag == null ? 0 : 1); // The tag is one of these.
        String needs = n >= m ? (m == 1 ? "this is done" : "these are done") : n == 1 ? "one of these is done" : n + " of these are done";
        why.setText(b.style == Block.Style.TIMED ? (b.tag == null ? "Each habit done gives you " : s.counted().isEmpty() ? "Your tag gives you " : "Each habit done, and your tag, gives you ") + b.minutes + " min, once a day."
            : "Opens for the day once " + needs + ".");
        String when = b.when.text(); whenLine.setText(when); whenLine.setVisibility(when.isEmpty() ? View.GONE : View.VISIBLE);
        boolean places = !b.when.places.isEmpty();
        whereLine.setVisibility(s.unsure() ? View.VISIBLE : View.GONE);
        whereLine.setText(places && surroundings.locating() ? "Checking where you are…" : places && !surroundings.locationOn() ? "Location is off, so it applies." : "Can’t tell right now, so it applies.");
        for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i).getTag() instanceof Row r) r.render(false);
        if (tagRow != null) tagRow.render(false);
        foot.removeAllViews();
        if (s.unlocksLeft() > 0) {
            LinearLayout row = new LinearLayout(activity); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, dp(14), 0, 0); row.setClipChildren(false); row.setClipToPadding(false);
            TextView banked = ink.text(s.unlocksLeft() == 1 ? "1 unlock banked" : s.unlocksLeft() + " unlocks banked", 14, ink.soft, ink.mono);
            row.addView(banked, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(ink.pill("Use 1 unlock (" + b.minutes + " min)", true, this::useUnlock), new LinearLayout.LayoutParams(-2, dp(52)));
            foot.addView(row);
        }
    }

    private void useUnlock() {
        long end = blocks.useUnlock(pkg); if (end == 0) { render(); return; }
        Diagnostics.action("block_unlock", pkg);
        Toast.makeText(activity, "Open until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(end)) + ".", Toast.LENGTH_SHORT).show();
        open(false);
    }
    /** Whether a habit's access screen (Health Connect, usage access) was opened from here and the host hasn't come back yet. */
    boolean askingAccess() { return asking; }
    /** The host is in view again. */
    void returned() { asking = false; if (isShowing()) { listen(); render(); } if (focusing) { focusing = false; render(); } }

    /** Opens the app: after a beat when the last habit was just ticked (so the ink can land), at once otherwise. */
    private void open(boolean settle) {
        if (opened) return; opened = true; Motion.confirm(rows);
        Runnable go = () -> { if (activity.isFinishing() || activity.isDestroyed()) return; dismiss(); launch.run(); };
        if (settle && Motion.on()) rows.postDelayed(go, 650); else go.run();
    }

    /** One habit still standing between you and the app: its ink mark, its name, and what's left. */
    private final class Row {
        final LinearLayout view; final HabitsPage.Mark mark; final TextView name, left; final Habit habit; boolean shownDone; float shownLevel = -1;
        Row(Habit habit) {
            this.habit = habit;
            view = new LinearLayout(activity); view.setTag(this); view.setGravity(Gravity.CENTER_VERTICAL); view.setMinimumHeight(dp(76)); view.setPadding(0, dp(4), 0, dp(4));
            view.setBackground(ink.pressable(ink.shape(ink.paper, 20, false)));
            mark = new HabitsPage.Mark(activity, ink); LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(64), dp(64)); at.leftMargin = -dp(10); view.addView(mark, at);
            LinearLayout words = new LinearLayout(activity); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(10), 0, 0, 0);
            name = ink.text(habit.name, 22, ink.ink, ink.casual); name.setPadding(0, 0, 0, 0); words.addView(name);
            left = ink.text("", 14, ink.soft, ink.mono); left.setPadding(0, dp(2), 0, 0); words.addView(left);
            view.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            if (habit.kind == Habit.Kind.MANUAL) view.setOnClickListener(v -> {
                boolean now = !habits.isDoneToday(habit.id); habits.check(habit.id, now);
                if (now) Motion.confirm(view); render(true);
            });
            else if (habit.kind == Habit.Kind.FOCUS_MINUTES) view.setOnClickListener(v -> { asking = true; focusing = true; FocusActivity.open(activity, habit); }); // Comes back here, like an access screen.
            else view.setOnClickListener(v -> { if (habits.available(habit.kind)) habits.refresh(); else { asking = true; habits.requestAccess(activity, habit.kind, null); } });
            if (habit.kind == Habit.Kind.MANUAL) view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info); info.setCheckable(true); info.setChecked(habits.isDoneToday(habit.id));
                }
            });
        }
        void render(boolean touched) {
            boolean done = habits.isDoneToday(habit.id); int p = habits.progressToday(habit.id);
            float level = habit.kind == Habit.Kind.MANUAL ? (done ? 1 : 0) : Math.min(1f, p / (float) habit.target);
            if (touched || done != shownDone || level != shownLevel) mark.show(level, done, touched && done != shownDone);
            shownDone = done; shownLevel = level;
            String line = done ? "Done" : habit.kind == Habit.Kind.MANUAL ? "Tap when done"
                : !habits.available(habit.kind) ? habits.unavailableNote(habit.kind)
                : String.format(Locale.getDefault(), "%,d %s to go", Math.max(0, habit.target - p), habit.kind.unit);
            if (habit.kind == Habit.Kind.FOCUS_MINUTES) line = HabitsPage.focusLine(activity, habit, line, done);
            left.setText(line); view.setContentDescription(habit.name + ", " + line);
        }
    }

    /** The block's tag, as one more habit: done once tapped today. Tapping the row while NFC is off opens NFC settings. */
    private final class TagRow {
        final LinearLayout view; final HabitsPage.Mark mark; final TextView left; boolean shownDone, shown;
        TagRow() {
            view = new LinearLayout(activity); view.setGravity(Gravity.CENTER_VERTICAL); view.setMinimumHeight(dp(76)); view.setPadding(0, dp(4), 0, dp(4));
            view.setBackground(ink.pressable(ink.shape(ink.paper, 20, false)));
            mark = new HabitsPage.Mark(activity, ink); LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(64), dp(64)); at.leftMargin = -dp(10); view.addView(mark, at);
            LinearLayout words = new LinearLayout(activity); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(dp(10), 0, 0, 0);
            TextView name = ink.text("Tap your tag", 22, ink.ink, ink.casual); name.setPadding(0, 0, 0, 0); words.addView(name);
            left = ink.text("", 14, ink.soft, ink.mono); left.setPadding(0, dp(2), 0, 0); words.addView(left);
            view.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            view.setOnClickListener(v -> { if (Tags.state(activity) == Tags.State.OFF) Tags.openSettings(activity); });
        }
        void render(boolean touched) {
            Blocks.Status s = blocks.status(pkg); boolean done = s != null && s.tagged();
            if (!shown || touched || done != shownDone) mark.show(done ? 1 : 0, done, touched && done != shownDone);
            shown = true; shownDone = done;
            Tags.State nfc = Tags.state(activity);
            String line = done ? "Done" : nfc == Tags.State.ON ? "Hold the phone to it" : nfc == Tags.State.OFF ? "NFC is off · Tap to turn it on" : "This phone has no NFC";
            left.setText(line); view.setContentDescription("Tap your tag, " + line);
        }
    }

    /** An app's name, or a blocked site's domain ("youtube.com"). */
    static String label(Activity a, String pkg) {
        String site = Sites.domainOf(pkg); if (site != null) return site;
        try { PackageManager pm = a.getPackageManager(); ApplicationInfo info = pm.getApplicationInfo(pkg, 0); return pm.getApplicationLabel(info).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }
}
