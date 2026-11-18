package dev.still.launcher;

import android.content.Context;
import java.util.List;

/**
 * STUB, for the Health Connect task: steps, workout minutes and meditation minutes (Habit.Kind STEPS,
 * WORKOUT_MINUTES, MEDITATION_MINUTES). Make {@link #available} true once Health Connect is installed and read
 * permission is granted, and report today's totals (since local midnight) per habit from {@link #refresh}, then call done.
 * Implement {@link HabitSource#requestAccess} (request code {@link HabitSources#HEALTH_REQUEST}) to ask for Health Connect
 * and its read permissions; HabitsPage already calls it when an unavailable kind or habit is tapped.
 * Until then the add flow shows these kinds as "Coming soon".
 */
final class HealthSource implements HabitSource {
    static final HealthSource INSTANCE = new HealthSource();
    private HealthSource() {}

    @Override public boolean available(Context context) { return false; }
    @Override public String unavailableNote(Context context) { return "Coming soon"; }
    @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) { done.run(); }
}
