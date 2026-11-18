package dev.still.launcher;

import android.content.Context;
import java.util.List;

/**
 * STUB, for the time-in-app task: Habit.Kind APP_MINUTES, minutes {@link Habit#app} spent in the foreground today
 * (UsageStatsManager, since local midnight). Make {@link #available} true once usage access is granted, and report
 * each habit's minutes from {@link #refresh}, then call done. Implement {@link HabitSource#requestAccess} to open the
 * usage access settings; HabitsPage already calls it when the kind or a habit is tapped while unavailable. The add flow already asks for the app when this kind is chosen.
 * Until then it shows the kind as "Coming soon".
 */
final class AppTimeSource implements HabitSource {
    static final AppTimeSource INSTANCE = new AppTimeSource();
    private AppTimeSource() {}

    @Override public boolean available(Context context) { return false; }
    @Override public String unavailableNote(Context context) { return "Coming soon"; }
    @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) { done.run(); }
}
