package dev.still.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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
 * empty squares. Colours and fonts are Still's resources, so it follows light and dark with the system.
 */
public class HabitWidget extends AppWidgetProvider {
    /** Opens the Habits page (MainActivity handles it). */
    static final String OPEN_HABITS = "dev.still.launcher.OPEN_HABITS";
    static final int MAX_ROWS = 6;
    private static final AtomicBoolean watching = new AtomicBoolean();

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { watch(context); update(context); }
    @Override public void onDisabled(Context context) { alarm(context, false); }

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
            AppWidgetManager.getInstance(app).updateAppWidget(ids, views(app, Habits.get(app)));
            alarm(app, true);
        } catch (RuntimeException e) { Diagnostics.error("habit_widget", e); }
    }

    static RemoteViews views(Context app, Habits habits) {
        RemoteViews root = new RemoteViews(app.getPackageName(), R.layout.widget_habits);
        Intent open = new Intent(app, MainActivity.class).setAction(OPEN_HABITS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        root.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(app, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        root.removeAllViews(R.id.list);
        List<Habit> all = habits.all();
        root.setTextViewText(R.id.summary, all.isEmpty() ? "" : HabitsPage.summary(habits, false).replace(".", ""));
        if (all.isEmpty()) {
            RemoteViews none = new RemoteViews(app.getPackageName(), R.layout.widget_habit_row);
            none.setViewVisibility(R.id.mark_fill, View.GONE); none.setTextViewText(R.id.name, "Add a habit in Still");
            root.addView(R.id.list, none);
        }
        for (int i = 0; i < Math.min(MAX_ROWS, all.size()); i++) root.addView(R.id.list, row(app, habits, all.get(i)));
        int more = all.size() - MAX_ROWS;
        root.setViewVisibility(R.id.more, more > 0 ? View.VISIBLE : View.GONE); if (more > 0) root.setTextViewText(R.id.more, "and " + more + " more");
        root.setContentDescription(R.id.widget_root, (all.isEmpty() ? "No habits yet" : HabitsPage.summary(habits, false)) + ". Open habits in Still.");
        return root;
    }

    private static RemoteViews row(Context app, Habits habits, Habit h) {
        RemoteViews row = new RemoteViews(app.getPackageName(), R.layout.widget_habit_row);
        boolean done = habits.isDoneToday(h.id);
        float level = done ? 1 : h.kind == Habit.Kind.MANUAL ? 0 : Math.min(1f, habits.progressToday(h.id) / (float) h.target);
        row.setInt(R.id.mark_fill, "setImageLevel", Math.round(level * 10000));
        row.setViewVisibility(R.id.mark_done, done ? View.VISIBLE : View.GONE); row.setViewVisibility(R.id.mark_check, done ? View.VISIBLE : View.GONE);
        row.setTextViewText(R.id.name, h.name);
        return row;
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
