package dev.still.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Today's habits as a home-screen (or lock-screen) widget, for when Still isn't the launcher in view: "Habits", how
 * many are done, and each habit's square (wash, ink rising, solid ink with the check) beside its name. Tapping it
 * opens Still's Habits page. It reads {@link Habits} like everything else and redraws on habitsChanged while Still runs,
 * every half hour (the system's update period), and just after local midnight (an inexact alarm), so a new day shows
 * empty squares. Colours and fonts are Still's resources; it follows Still's theme setting, and with System, the launcher's light or dark.
 */
public class HabitWidget extends AppWidgetProvider {
    /** Opens the Habits page (MainActivity handles it). */
    static final String OPEN_HABITS = "dev.still.launcher.OPEN_HABITS";
    static final int MAX_ROWS = 6;
    private static final AtomicBoolean watching = new AtomicBoolean();

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { watch(context); update(context); }
    @Override public void onDisabled(Context context) { alarm(context, false); }
    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, android.os.Bundle options) { update(context); } // Resized: names re-fit.

    /** Starts redrawing on every habitsChanged in this process, once there's a widget to draw. Called by StillApp at start. */
    static void watch(Context context) {
        Context app = context.getApplicationContext();
        if (ids(app).length == 0 || !watching.compareAndSet(false, true)) return;
        Habits.get(app).addListener(() -> update(app));
    }

    /** Redraws every Still habit widget from today's habits (main thread). Does nothing when none is placed. */
    static void update(Context context) {
        Context app = context.getApplicationContext(); int[] ids = ids(app); if (ids.length == 0) return;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(app); Habits habits = Habits.get(app);
            for (int id : ids) manager.updateAppWidget(id, views(app, habits, manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)));
            alarm(app, true);
        } catch (RuntimeException e) { Diagnostics.error("habit_widget", e); }
    }

    /** The widget for one placement {@code widthDp} wide (its portrait width, as the launcher reports it). */
    static RemoteViews views(Context app, Habits habits, int widthDp) {
        Glyphs g = new Glyphs(app); int inner = g.px(Math.max(120, widthDp) - 32); // 16dp padding each side.
        RemoteViews root = new RemoteViews(app.getPackageName(), R.layout.widget_habits);
        Intent open = new Intent(app, MainActivity.class).setAction(OPEN_HABITS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        root.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(app, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        root.removeAllViews(R.id.list); g.tint(root, R.id.widget_root, "setBackgroundTintList", R.color.paper);
        List<Habit> all = habits.all();
        int titleWidth = g.text(root, R.id.title, app.getString(R.string.habit_widget_title), g.casual, 20, R.color.ink, inner);
        int room = inner - titleWidth - g.px(12), done = habits.doneCount(); // The count says less on a narrow widget rather than cutting off.
        String summary = all.isEmpty() ? "" : g.fits(HabitsPage.summary(habits, false).replace(".", ""), g.mono, 13, room) ? HabitsPage.summary(habits, false).replace(".", "")
            : g.fits(done + " of " + all.size() + " done", g.mono, 13, room) ? done + " of " + all.size() + " done" : done + " of " + all.size();
        g.text(root, R.id.summary, summary, g.mono, 13, R.color.soft, room);
        int nameWidth = inner - g.px(28 + 12);
        if (all.isEmpty()) {
            RemoteViews none = new RemoteViews(app.getPackageName(), R.layout.widget_habit_row);
            none.setViewVisibility(R.id.mark_fill, View.GONE); g.tint(none, R.id.mark_wash, "setImageTintList", R.color.wash); g.text(none, R.id.name, "Add a habit in Still", g.casual, 17, R.color.ink, nameWidth);
            root.addView(R.id.list, none);
        }
        for (int i = 0; i < Math.min(MAX_ROWS, all.size()); i++) root.addView(R.id.list, row(app, g, habits, all.get(i), nameWidth));
        int more = all.size() - MAX_ROWS;
        root.setViewVisibility(R.id.more, more > 0 ? View.VISIBLE : View.GONE); if (more > 0) g.text(root, R.id.more, "and " + more + " more", g.mono, 13, R.color.soft, inner);
        root.setContentDescription(R.id.widget_root, (all.isEmpty() ? "No habits yet" : HabitsPage.summary(habits, false)) + ". Open habits in Still.");
        return root;
    }

    private static RemoteViews row(Context app, Glyphs g, Habits habits, Habit h, int nameWidth) {
        RemoteViews row = new RemoteViews(app.getPackageName(), R.layout.widget_habit_row);
        boolean done = habits.isDoneToday(h.id);
        float level = done ? 1 : h.kind == Habit.Kind.MANUAL ? 0 : Math.min(1f, habits.progressToday(h.id) / (float) h.target);
        row.setInt(R.id.mark_fill, "setImageLevel", Math.round(level * 10000));
        g.tint(row, R.id.mark_wash, "setImageTintList", R.color.wash); g.tint(row, R.id.mark_fill, "setImageTintList", R.color.accent);
        g.tint(row, R.id.mark_done, "setImageTintList", R.color.accent); g.tint(row, R.id.mark_check, "setImageTintList", R.color.on_accent);
        row.setViewVisibility(R.id.mark_done, done ? View.VISIBLE : View.GONE); row.setViewVisibility(R.id.mark_check, done ? View.VISIBLE : View.GONE);
        g.text(row, R.id.name, h.name, g.casual, 17, R.color.ink, nameWidth);
        row.setContentDescription(R.id.name, h.name + (done ? ", done" : ""));
        return row;
    }

    /**
     * Text in Still's Recursive voices for a RemoteViews ImageView: launchers inflate widgets without the app's fonts,
     * so each line is drawn here as a white glyph bitmap (ellipsized to fit) and tinted with the colour's day and
     * night values, which the launcher picks between as the system theme changes. The squares and the ground are tinted
     * the same way. Still's theme setting decides the pair (Appearance): System gives the day and night values, so the
     * widget follows the launcher; Light or Dark give that print twice, so it stays put whatever the launcher does.
     */
    private static final class Glyphs {
        final Typeface casual, mono; private final Context app, day, night;
        Glyphs(Context app) {
            this.app = app; casual = app.getResources().getFont(R.font.still_sans_casual); mono = app.getResources().getFont(R.font.still_mono_casual);
            Appearance.Choice choice = Appearance.choice(app);
            day = Appearance.print(app, choice == Appearance.Choice.DARK); night = Appearance.print(app, choice != Appearance.Choice.LIGHT);
        }
        int px(float dp) { return Math.round(dp * app.getResources().getDisplayMetrics().density); }
        boolean fits(String value, Typeface face, float sp, int width) { return paint(face, sp).measureText(value) <= width; }
        private TextPaint paint(Typeface face, float sp) {
            TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG); paint.setTypeface(face); paint.setColor(Color.WHITE);
            paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, app.getResources().getDisplayMetrics())); return paint;
        }
        /** Draws {@code value} into view {@code id}, unscaled; returns its width in pixels (0 for empty text). */
        int text(RemoteViews views, int id, String value, Typeface face, float sp, int color, int maxWidth) {
            TextPaint paint = paint(face, sp);
            String line = TextUtils.ellipsize(value, paint, Math.max(1, maxWidth), TextUtils.TruncateAt.END).toString();
            Paint.FontMetricsInt fm = paint.getFontMetricsInt(); int w = Math.max(1, (int) Math.ceil(paint.measureText(line))), h = fm.bottom - fm.top;
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8); new Canvas(bitmap).drawText(line, 0, -fm.top, paint);
            views.setImageViewBitmap(id, bitmap); views.setContentDescription(id, value);
            views.setColorStateList(id, "setImageTintList", ColorStateList.valueOf(day.getColor(color)), ColorStateList.valueOf(night.getColor(color)));
            return line.isEmpty() ? 0 : w;
        }
        /** Tints view {@code id} (through {@code method}, a ColorStateList setter) with the colour's day and night values. */
        void tint(RemoteViews views, int id, String method, int color) {
            views.setColorStateList(id, method, ColorStateList.valueOf(day.getColor(color)), ColorStateList.valueOf(night.getColor(color)));
        }
    }

    private static int[] ids(Context app) { return AppWidgetManager.getInstance(app).getAppWidgetIds(new ComponentName(app, HabitWidget.class)); }

    /** An inexact wake-up just after the next local midnight, so the widget turns the day even if Still isn't running. */
    private static void alarm(Context app, boolean on) {
        AlarmManager alarms = app.getSystemService(AlarmManager.class); if (alarms == null) return;
        Intent tick = new Intent(app, HabitWidget.class).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        PendingIntent pending = PendingIntent.getBroadcast(app, 1, tick, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (!on) { alarms.cancel(pending); return; }
        tick.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids(app));
        pending = PendingIntent.getBroadcast(app, 1, tick, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long next = Habits.get(app).today().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 30_000;
        alarms.set(AlarmManager.RTC, next, pending);
    }
}
