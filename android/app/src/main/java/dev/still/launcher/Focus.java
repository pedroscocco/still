package dev.still.launcher;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;

/**
 * Still's focus timer: one session at a time, for one FOCUS_MINUTES habit. No service runs while it counts. The
 * session is a start time and a length in the "focus" preferences; the notification's countdown is drawn by the
 * system (a count-down chronometer), and one exact alarm ({@code USE_EXACT_ALARM}) wakes {@link Receiver} at the end
 * to count the minutes ({@link FocusSource#record}) and post the chime. Leaving Still, the screen going off, or Still's
 * process being killed don't matter: anything that reads the session ({@link #settle}, called by the focus view and
 * by {@link FocusSource#refresh}) finishes one whose end has passed, so even a session whose alarm was lost to a
 * restart is counted the next time Still looks. Stopping early counts the whole minutes it ran.
 */
final class Focus {
    private Focus() {}

    static final int DEFAULT_MINUTES = 25, MAX_MINUTES = 180;
    static final String CHANNEL_RUNNING = "focus", CHANNEL_DONE = "focus_done";
    private static final int NOTE_RUNNING = 4101, NOTE_DONE = 4102;
    static final String ACTION_END = "dev.still.launcher.FOCUS_END", ACTION_STOP = "dev.still.launcher.FOCUS_STOP";

    /** A running session: which habit, when it started (wall ms) and for how long. */
    record Session(String habitId, String habitName, long start, long length) {
        long end() { return start + length; }
        int minutes() { return (int) (length / 60_000); }
        JSONObject json() {
            try { return new JSONObject().put("habit", habitId).put("name", habitName).put("start", start).put("length", length); }
            catch (JSONException e) { throw new IllegalStateException(e); }
        }
        static Session from(String s) {
            if (s == null) return null;
            try { JSONObject o = new JSONObject(s); return new Session(o.getString("habit"), o.optString("name", ""), o.getLong("start"), o.getLong("length")); }
            catch (JSONException e) { return null; }
        }
    }
    /** How a session ended: minutes counted, and whether it ran its full length. */
    record Result(String habitId, String habitName, int minutes, boolean completed, long at) {
        static Result from(String s) {
            if (s == null) return null;
            try { JSONObject o = new JSONObject(s); return new Result(o.getString("habit"), o.optString("name", ""), o.getInt("minutes"), o.getBoolean("completed"), o.getLong("at")); }
            catch (JSONException e) { return null; }
        }
    }

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences("focus", 0); }

    /** The running session, or null. Doesn't finish one that's over; see {@link #settle}. */
    static synchronized Session current(Context c) { return Session.from(prefs(c).getString("session", null)); }
    /** The last session that ended, or null. */
    static synchronized Result last(Context c) { return Result.from(prefs(c).getString("last", null)); }
    /** The length last chosen that isn't the default, for the focus view's second choice (0 if none yet). */
    static int customMinutes(Context c) { return prefs(c).getInt("custom", 0); }
    static void customMinutes(Context c, int minutes) { prefs(c).edit().putInt("custom", minutes).apply(); }

    /** Starts a session for {@code habit}, unless one is already running (that one is returned). */
    static synchronized Session start(Context c, Habit habit, int minutes) {
        Session running = current(c); if (running != null) return running;
        int m = Math.max(1, Math.min(MAX_MINUTES, minutes));
        Session s = new Session(habit.id, habit.name, System.currentTimeMillis(), m * 60_000L);
        prefs(c).edit().putString("session", s.json().toString()).apply();
        schedule(c, s); notifyRunning(c, s); Diagnostics.action("focus_start", String.valueOf(m));
        return s;
    }

    /** Stops the running session early; its whole minutes count. Returns the result, or null if nothing was running. */
    static synchronized Result stop(Context c) {
        Session s = current(c); if (s == null) return null;
        return finish(c, s, System.currentTimeMillis() >= s.end());
    }

    /** Finishes the running session if its time is up (counting its full length, with the chime); returns the result, or null. */
    static synchronized Result settle(Context c) {
        Session s = current(c); if (s == null || System.currentTimeMillis() < s.end()) return null;
        return finish(c, s, true);
    }

    private static Result finish(Context c, Session s, boolean completed) {
        int minutes = completed ? s.minutes() : FocusSource.counted(s.start(), System.currentTimeMillis(), s.length());
        Result r = new Result(s.habitId(), s.habitName(), minutes, completed, System.currentTimeMillis());
        try {
            prefs(c).edit().remove("session").putString("last", new JSONObject().put("habit", r.habitId()).put("name", r.habitName())
                .put("minutes", minutes).put("completed", completed).put("at", r.at()).toString()).apply();
        } catch (JSONException e) { throw new IllegalStateException(e); }
        cancelAlarm(c); NotificationManager nm = c.getSystemService(NotificationManager.class); if (nm != null) nm.cancel(NOTE_RUNNING);
        FocusSource.record(c, s.habitId(), s.start(), minutes);
        if (completed) notifyDone(c, r); else notifyStopped(c, r);
        Diagnostics.action(completed ? "focus_done" : "focus_stop", String.valueOf(minutes));
        return r;
    }

    /** Posts the running session's notification again (after notifications were just allowed). */
    static synchronized void renotify(Context c) { Session s = current(c); if (s != null) notifyRunning(c, s); }

    // ---- The end alarm ----

    private static PendingIntent alarm(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Receiver.class).setAction(ACTION_END), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    @android.annotation.SuppressLint("MissingPermission") // USE_EXACT_ALARM is granted at install, and canScheduleExactAlarms is checked first.
    private static void schedule(Context c, Session s) {
        AlarmManager am = c.getSystemService(AlarmManager.class); if (am == null) return;
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.end(), alarm(c));
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.end(), alarm(c)); // Late by a little at worst; the count is right either way.
        } catch (SecurityException e) { Diagnostics.error("focus_alarm", e); }
    }
    private static void cancelAlarm(Context c) { AlarmManager am = c.getSystemService(AlarmManager.class); if (am != null) am.cancel(alarm(c)); }

    /** The end alarm and the notification's Stop. */
    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (ACTION_STOP.equals(intent.getAction())) stop(context);
            else if (ACTION_END.equals(intent.getAction())) settle(context);
        }
    }

    // ---- Notifications ----

    static boolean notificationsOn(Context c) { NotificationManager nm = c.getSystemService(NotificationManager.class); return nm != null && nm.areNotificationsEnabled(); }

    private static NotificationManager channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class); if (nm == null) return null;
        if (nm.getNotificationChannel(CHANNEL_RUNNING) == null) {
            NotificationChannel running = new NotificationChannel(CHANNEL_RUNNING, "Focus timer", NotificationManager.IMPORTANCE_LOW);
            running.setDescription("Time left while a focus session runs."); running.setShowBadge(false); nm.createNotificationChannel(running);
        }
        if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
            NotificationChannel done = new NotificationChannel(CHANNEL_DONE, "Focus done", NotificationManager.IMPORTANCE_DEFAULT);
            done.setDescription("A soft chime when a focus session ends."); done.setShowBadge(false);
            done.setSound(Uri.parse("android.resource://" + c.getPackageName() + "/" + R.raw.focus_chime),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            done.enableVibration(true); done.setVibrationPattern(new long[]{0, 40, 140, 60}); nm.createNotificationChannel(done);
        }
        return nm;
    }

    private static PendingIntent open(Context c, boolean done) {
        Intent i = FocusActivity.intent(c, null, done).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, done ? 2 : 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Builder base(Context c, String channel) {
        return new Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_still_mark).setColor(c.getColor(R.color.accent)).setLocalOnly(true);
    }

    private static void notifyRunning(Context c, Session s) {
        NotificationManager nm = channels(c); if (nm == null || !nm.areNotificationsEnabled()) return;
        PendingIntent stop = PendingIntent.getBroadcast(c, 1, new Intent(c, Receiver.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = base(c, CHANNEL_RUNNING).setContentTitle("Focusing on " + s.habitName())
            .setContentText("Ends at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(s.end())))
            .setWhen(s.end()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_STOPWATCH).setContentIntent(open(c, false))
            .setTimeoutAfter(s.length() + 120_000) // If the alarm is ever lost, the countdown doesn't sit at zero forever.
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
        try { nm.notify(NOTE_RUNNING, n); } catch (SecurityException e) { Diagnostics.error("focus_note", e); }
    }

    private static void notifyDone(Context c, Result r) {
        NotificationManager nm = channels(c);
        if (nm == null || !nm.areNotificationsEnabled()) { buzz(c); return; } // No chime without notifications; a soft buzz still says it's over.
        Notification n = base(c, CHANNEL_DONE).setContentTitle("Focus done").setContentText(r.minutes() + " min toward " + r.habitName() + ".")
            .setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open(c, true)).build();
        try { nm.notify(NOTE_DONE, n); } catch (SecurityException e) { Diagnostics.error("focus_note", e); }
    }

    /** Stopped early (from the notification or the view): a quiet note of what counted, gone in a few seconds. */
    private static void notifyStopped(Context c, Result r) {
        NotificationManager nm = channels(c); if (nm == null || !nm.areNotificationsEnabled()) return;
        String text = r.minutes() == 0 ? "Stopped before a whole minute." : r.minutes() + " min toward " + r.habitName() + ".";
        Notification n = base(c, CHANNEL_RUNNING).setContentTitle("Focus stopped").setContentText(text).setAutoCancel(true).setTimeoutAfter(8_000).setContentIntent(open(c, true)).build();
        try { nm.notify(NOTE_DONE, n); } catch (SecurityException e) { Diagnostics.error("focus_note", e); }
    }

    private static void buzz(Context c) {
        Vibrator v = c.getSystemService(Vibrator.class); if (v == null || !v.hasVibrator()) return;
        v.vibrate(VibrationEffect.createWaveform(new long[]{0, 40, 140, 60}, -1), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION));
    }
}
