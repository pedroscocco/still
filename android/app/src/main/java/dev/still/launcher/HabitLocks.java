package dev.still.launcher;

import android.content.Context;

/**
 * STUB, for the Blocks task: whether a habit is held by a block under a commitment lock. While it is, {@link Habits}
 * refuses to delete it, change its kind or app, or lower its target, and the edit page says why. Return true here
 * once blocks and commitment locks exist. Always false for now.
 */
final class HabitLocks {
    private HabitLocks() {}

    static boolean locked(Context context, String habitId) { return false; }

    /** Shown when an edit is refused. */
    static final String REASON = "A locked block uses this habit, so it can’t be removed or made easier until the lock ends.";
}
