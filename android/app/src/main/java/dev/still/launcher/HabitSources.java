package dev.still.launcher;

import android.content.Context;
import java.util.List;

/**
 * Which {@link HabitSource} counts each habit kind. Each automatic source lives in its own file so the tasks that
 * build them don't touch the same code:
 * <ul>
 *   <li>STEPS, WORKOUT_MINUTES, MEDITATION_MINUTES: {@link HealthSource} (Health Connect).</li>
 *   <li>APP_MINUTES: {@link AppTimeSource} (UsageStatsManager).</li>
 *   <li>GITHUB_COMMITS, WEBHOOK: {@link CompanionSource} (the paired Mac companion).</li>
 *   <li>FOCUS_MINUTES: {@link FocusSource} (Still's focus timer, {@link Focus}).</li>
 * </ul>
 * A source that is unavailable (missing permission, older Android) has its kinds shown faint on the add flow with its note.
 */
final class HabitSources {
    private HabitSources() {}

    /** Activity request codes for {@link HabitSource#requestAccess}, one per source so results reach the right one. */
    static final int HEALTH_REQUEST = 7101, APP_TIME_REQUEST = 7102;

    /** Manual habits: always available; progress comes from {@link Habits#check}, so there is nothing to refresh. */
    static final HabitSource MANUAL = new HabitSource() {
        @Override public boolean available(Context context) { return true; }
        @Override public String unavailableNote(Context context) { return ""; }
        @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) { done.run(); }
    };

    static HabitSource forKind(Habit.Kind kind) {
        return switch (kind) {
            case MANUAL -> MANUAL;
            case STEPS, WORKOUT_MINUTES, MEDITATION_MINUTES -> HealthSource.INSTANCE;
            case APP_MINUTES -> AppTimeSource.INSTANCE;
            case GITHUB_COMMITS, WEBHOOK -> CompanionSource.INSTANCE;
            case FOCUS_MINUTES -> FocusSource.INSTANCE;
        };
    }

    /** Every source, for handing out activity results ({@link HabitSource#accessResult}). */
    static List<HabitSource> all() { return List.of(MANUAL, HealthSource.INSTANCE, AppTimeSource.INSTANCE, CompanionSource.INSTANCE, FocusSource.INSTANCE); }
}
