package dev.still.launcher;

import android.content.Context;
import java.util.List;

/**
 * Which {@link HabitSource} counts each habit kind. Each automatic source lives in its own file so the tasks that
 * build them don't touch the same code:
 * <ul>
 *   <li>STEPS, WORKOUT_MINUTES, MEDITATION_MINUTES: {@link HealthSource} (Health Connect).</li>
 *   <li>APP_MINUTES: {@link AppTimeSource} (UsageStatsManager).</li>
 * </ul>
 * Both are stubs until those tasks land: unavailable, so the add flow shows their kinds as "Coming soon".
 */
final class HabitSources {
    private HabitSources() {}

    /** Manual habits: always available; progress comes from {@link Habits#check}, so there is nothing to refresh. */
    static final HabitSource MANUAL = new HabitSource() {
        @Override public boolean available(Context context) { return true; }
        @Override public String unavailableNote(Context context) { return ""; }
        @Override public void refresh(Context context, List<Habit> habits, Reporter report) {}
    };

    static HabitSource forKind(Habit.Kind kind) {
        return switch (kind) {
            case MANUAL -> MANUAL;
            case STEPS, WORKOUT_MINUTES, MEDITATION_MINUTES -> HealthSource.INSTANCE;
            case APP_MINUTES -> AppTimeSource.INSTANCE;
        };
    }
}
