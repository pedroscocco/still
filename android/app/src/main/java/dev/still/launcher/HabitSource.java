package dev.still.launcher;

import android.content.Context;
import java.util.List;

/**
 * Where an automatic habit's progress comes from (Health Connect, app usage). One source serves one or more
 * {@link Habit.Kind}s; {@link HabitSources} maps kinds to sources. Sources never store anything themselves: they
 * hand today's value to {@link Habits#report}, which keeps it (cached for synchronous reads) and in the day's history.
 */
interface HabitSource {
    /** Whether this source can count on this phone right now (installed, permitted, implemented). The add flow disables its kinds when false. */
    boolean available(Context context);

    /** Shown under a disabled kind in the add flow: "Coming soon", "Needs Health Connect", "Allow usage access". */
    String unavailableNote(Context context);

    /**
     * Fetch today's progress (since local midnight, in each habit's unit) for these habits, which are all of kinds this
     * source serves, and pass each value to {@code report}. May run on a background thread and call back later, from
     * any thread. Called by {@link Habits#refresh}, e.g. when home or the habits page comes into view; cache or
     * debounce inside the source if fetching is expensive.
     */
    void refresh(Context context, List<Habit> habits, Reporter report);

    interface Reporter { void progress(String habitId, int value); }
}
