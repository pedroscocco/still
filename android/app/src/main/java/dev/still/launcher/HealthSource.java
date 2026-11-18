package dev.still.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.health.connect.AggregateRecordsRequest;
import android.health.connect.AggregateRecordsResponse;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.AggregationType;
import android.health.connect.datatypes.ExerciseSessionRecord;
import android.health.connect.datatypes.MindfulnessSessionRecord;
import android.health.connect.datatypes.StepsRecord;
import android.os.Build;
import android.os.OutcomeReceiver;
import android.os.SystemClock;
import android.os.ext.SdkExtensions;
import android.net.Uri;
import android.provider.Settings;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Steps, workout minutes and meditation minutes (Habit.Kind STEPS, WORKOUT_MINUTES, MEDITATION_MINUTES) from Health
 * Connect, through the framework API ({@code android.health.connect}, Android 14+), so Still adds no dependency.
 * <ul>
 *   <li>Android 13 has no framework Health Connect: every kind is unavailable ("Needs Android 14").</li>
 *   <li>Mindfulness sessions arrived in Android 16, and in Health Connect's mainline update (extension 15) on 14 and 15.
 *       Without it, meditation minutes are unavailable ("Needs a Health Connect update") while steps and workouts work.</li>
 *   <li>Each kind is available once its read permission is granted. Health permissions are platform runtime
 *       permissions on 14+, so the check is {@link Context#checkSelfPermission} (served from the platform's
 *       in-process cache); the answer is cached here too and re-checked on every refresh and access result.</li>
 * </ul>
 * Values are Health Connect's aggregates (it de-duplicates overlapping data from several apps): today since local
 * midnight of {@link Habits#today()}, and yesterday's final total as a backfill. Health Connect lets an app read only
 * while it's in the foreground, which is when Habits refreshes; a background read fails and is ignored.
 */
final class HealthSource implements HabitSource {
    static final HealthSource INSTANCE = new HealthSource();
    private HealthSource() {}

    // String literals rather than HealthPermissions fields: READ_MINDFULNESS is newer than minSdk's stubs know.
    static final String READ_STEPS = "android.permission.health.READ_STEPS",
        READ_EXERCISE = "android.permission.health.READ_EXERCISE",
        READ_MINDFULNESS = "android.permission.health.READ_MINDFULNESS";
    private static final long CACHE_MS = 1500;

    private final Executor worker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "still-health"); t.setDaemon(true); return t; });
    private volatile Set<Habit.Kind> granted = EnumSet.noneOf(Habit.Kind.class);
    private volatile long checkedAt = Long.MIN_VALUE / 2;
    private Runnable pending; // The open permission request's done (main thread only).

    /** Framework Health Connect exists (Android 14+). */
    static boolean supported() { return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE; }
    /** Mindfulness sessions can be read: Android 16, or Health Connect's extension 15 on 14 and 15. */
    static boolean mindfulness() {
        return Build.VERSION.SDK_INT >= 36 || (supported() && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 15);
    }
    static boolean readable(Habit.Kind kind) { return supported() && (kind != Habit.Kind.MEDITATION_MINUTES || mindfulness()); }
    static String permission(Habit.Kind kind) {
        return switch (kind) {
            case STEPS -> READ_STEPS;
            case WORKOUT_MINUTES -> READ_EXERCISE;
            case MEDITATION_MINUTES -> READ_MINDFULNESS;
            default -> null;
        };
    }
    private static final Habit.Kind[] KINDS = {Habit.Kind.STEPS, Habit.Kind.WORKOUT_MINUTES, Habit.Kind.MEDITATION_MINUTES};

    // ---- Availability ----

    @Override public boolean available(Context context) { for (Habit.Kind k : KINDS) if (available(context, k)) return true; return false; }
    @Override public boolean available(Context context, Habit.Kind kind) {
        if (!readable(kind) || manager(context) == null) return false;
        if (SystemClock.elapsedRealtime() - checkedAt > CACHE_MS) recheck(context);
        return granted.contains(kind);
    }
    @Override public String unavailableNote(Context context) { return unavailableNote(context, Habit.Kind.STEPS); }
    @Override public String unavailableNote(Context context, Habit.Kind kind) {
        if (!supported()) return "Needs Android 14";
        if (manager(context) == null) return "Health Connect is off";
        if (!readable(kind)) return "Needs a Health Connect update";
        return "Allow Health Connect";
    }

    private static HealthConnectManager manager(Context context) {
        if (!supported()) return null;
        try { return context.getSystemService(HealthConnectManager.class); } catch (RuntimeException e) { return null; }
    }
    /** Re-reads the granted read permissions into the cache. Cheap: the platform keeps permission state in-process, and so do preferences. */
    private Set<Habit.Kind> recheck(Context context) {
        EnumSet<Habit.Kind> now = EnumSet.noneOf(Habit.Kind.class);
        for (Habit.Kind k : KINDS) if (readable(k) && context.checkSelfPermission(permission(k)) == PackageManager.PERMISSION_GRANTED) now.add(k);
        granted = now; checkedAt = SystemClock.elapsedRealtime();
        Set<Habit.Kind> declined = declined(context); // Allowed since in Health Connect's settings: if withdrawn later, its screen may ask again.
        if (declined.removeAll(now)) remember(context, declined);
        return now;
    }

    // ---- Asking ----

    /**
     * Asks for every readable kind's permission on Health Connect's own screen (it lists them with a switch each).
     * Health Connect treats "Don't allow" as final: asking again returns at once, denied, with no screen. So Still
     * remembers what was declined there, and when everything still missing was declined, a tap opens Health
     * Connect's settings instead (App permissions › Still), where the switches can still be turned on.
     */
    @Override public void requestAccess(Activity activity, Runnable done) {
        if (!supported() || manager(activity) == null) { done.run(); return; } // Nothing to ask for; the note says why.
        Set<Habit.Kind> have = recheck(activity), declined = declined(activity);
        List<String> ask = new ArrayList<>(); boolean anyNew = false;
        for (Habit.Kind k : KINDS) if (readable(k) && !have.contains(k)) { ask.add(permission(k)); anyNew |= !declined.contains(k); }
        if (ask.isEmpty()) { done.run(); return; }
        if (!anyNew) { openSettings(activity); done.run(); return; } // Back in Still, rows re-check on resume.
        finishPending();
        pending = done;
        try { activity.requestPermissions(ask.toArray(new String[0]), HabitSources.HEALTH_REQUEST); }
        catch (RuntimeException e) { Diagnostics.error("health_request", e); finishPending(); }
    }

    /**
     * The permission screen's answer. MainActivity hands health permission results here (onRequestPermissionsResult,
     * with RESULT_OK and no data), since health permissions are runtime permissions rather than an activity result.
     */
    @Override public boolean accessResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != HabitSources.HEALTH_REQUEST) return false;
        Set<Habit.Kind> now = recheck(activity); EnumSet<Habit.Kind> declined = EnumSet.noneOf(Habit.Kind.class);
        for (Habit.Kind k : KINDS) if (readable(k) && !now.contains(k)) declined.add(k);
        remember(activity, declined);
        finishPending();
        return true;
    }
    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("health", Context.MODE_PRIVATE); }
    private static void remember(Context c, Set<Habit.Kind> declined) {
        StringBuilder names = new StringBuilder(); for (Habit.Kind k : declined) names.append(k.name()).append(',');
        prefs(c).edit().putString("declined", names.toString()).apply();
    }
    private static Set<Habit.Kind> declined(Context c) {
        EnumSet<Habit.Kind> out = EnumSet.noneOf(Habit.Kind.class);
        for (String name : prefs(c).getString("declined", "").split(",")) for (Habit.Kind k : KINDS) if (k.name().equals(name)) out.add(k);
        return out;
    }
    /**
     * Health Connect's own settings, where App permissions › Still has the switches. Its page for one app
     * (ACTION_MANAGE_HEALTH_PERMISSIONS) is closed to ordinary apps, so this opens Health Connect's home, or Still's
     * app info (Permissions › Fitness and wellness) if that isn't there.
     */
    private static void openSettings(Activity activity) {
        for (Intent intent : new Intent[]{new Intent(HEALTH_HOME), new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.getPackageName(), null))}) {
            try { activity.startActivity(intent); return; } catch (RuntimeException e) { Diagnostics.error("health_settings", e); }
        }
    }
    /** Health Connect's home (what androidx's ACTION_HEALTH_CONNECT_SETTINGS opens on Android 14+). */
    static final String HEALTH_HOME = "android.health.connect.action.HEALTH_HOME_SETTINGS";
    private void finishPending() { Runnable done = pending; pending = null; if (done != null) done.run(); }

    // ---- Counting ----

    @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) {
        AtomicBoolean once = new AtomicBoolean();
        Runnable finish = () -> { if (once.compareAndSet(false, true)) done.run(); };
        try {
            HealthConnectManager manager = manager(context);
            if (manager == null) { finish.run(); return; }
            Set<Habit.Kind> allowed = recheck(context), wanted = EnumSet.noneOf(Habit.Kind.class);
            for (Habit h : habits) if (allowed.contains(h.kind)) wanted.add(h.kind);
            if (wanted.isEmpty()) { finish.run(); return; }
            LocalDate today = Habits.get(context).today(), yesterday = today.minusDays(1);
            ZoneId zone = ZoneId.systemDefault();
            Instant midnight = today.atStartOfDay(zone).toInstant(), now = Instant.now(), before = yesterday.atStartOfDay(zone).toInstant();
            AtomicInteger left = new AtomicInteger(2);
            Runnable one = () -> { if (left.decrementAndGet() == 0) finish.run(); };
            ask(manager, wanted, midnight, now.isAfter(midnight) ? now : midnight.plusMillis(1), habits, today, report, one);
            ask(manager, wanted, before, midnight, habits, yesterday, report, one);
        } catch (RuntimeException e) { Diagnostics.error("health_refresh", e); finish.run(); }
    }

    @SuppressLint("UseRequiresApi") // No androidx annotations in Still.
    @android.annotation.TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) // Reached only with a HealthConnectManager, which exists from Android 14.
    private void ask(HealthConnectManager manager, Set<Habit.Kind> kinds, Instant from, Instant to, List<Habit> habits, LocalDate day, Reporter report, Runnable done) {
        AggregateRecordsRequest.Builder<Object> request = new AggregateRecordsRequest.Builder<>(new TimeInstantRangeFilter.Builder().setStartTime(from).setEndTime(to).build());
        for (Habit.Kind k : kinds) request.addAggregationType(type(k));
        try {
            manager.aggregate(request.build(), worker, new OutcomeReceiver<AggregateRecordsResponse<Object>, HealthConnectException>() {
                @Override public void onResult(AggregateRecordsResponse<Object> result) {
                    try { for (Habit h : habits) if (kinds.contains(h.kind)) report.progress(h, day, value(h.kind, result.get(type(h.kind)))); }
                    catch (RuntimeException e) { Diagnostics.error("health_report", e); }
                    finally { done.run(); }
                }
                @Override public void onError(HealthConnectException e) {
                    // Reading from the background or a just-revoked permission lands here; the next foreground refresh tries again.
                    if (e.getErrorCode() != HealthConnectException.ERROR_SECURITY) Diagnostics.error("health_read", e);
                    done.run();
                }
            });
        } catch (RuntimeException e) { Diagnostics.error("health_read", e); done.run(); }
    }

    @SuppressWarnings("unchecked")
    @SuppressLint("NewApi") // MEDITATION_MINUTES is only asked for when mindfulness() holds (API 36 or extension 15).
    private static AggregationType<Object> type(Habit.Kind kind) {
        return (AggregationType<Object>) (AggregationType<?>) switch (kind) {
            case STEPS -> StepsRecord.STEPS_COUNT_TOTAL;
            case WORKOUT_MINUTES -> ExerciseSessionRecord.EXERCISE_DURATION_TOTAL;
            case MEDITATION_MINUTES -> MindfulnessSessionRecord.MINDFULNESS_DURATION_TOTAL;
            default -> throw new IllegalArgumentException(kind.name());
        };
    }
    /** Steps as counted; durations (milliseconds) as whole minutes. No data yet counts as 0. */
    static int value(Habit.Kind kind, Object total) {
        long n = total instanceof Number number ? number.longValue() : 0;
        if (kind != Habit.Kind.STEPS) n /= 60_000;
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, n));
    }
}
