package dev.still.launcher;

import android.content.Context;
import java.time.LocalDate;

/**
 * Whether a habit is held by a block under a commitment lock, and how far. While it is, {@link Habits} refuses edits
 * below the {@link Hold} and the edit page says why. The floor comes from the snapshot {@link Blocks#lockUntil} took
 * when the lock started (the target then, not now), so a target raised by mistake can be lowered back to it.
 *
 * Called by Habits <em>outside</em> its own monitor, so this may take the Blocks lock. The reverse is forbidden:
 * Blocks must never call into {@link Habits} while holding its own lock (see docs/implementation.md#habits).
 */
final class HabitLocks {
    private HabitLocks() {}

    /**
     * How a lock holds a habit: the lowest daily target it may be set to, whether it may be deleted or measured
     * differently (another kind or app), and the last day a lock holds it (null if unknown).
     */
    record Hold(int minTarget, boolean removable, LocalDate until) {
        Hold(int minTarget, boolean removable) { this(minTarget, removable, null); }
        /** Whether changing {@code before} into {@code after} stays within this hold. */
        boolean allows(Habit before, Habit after) { return after.target >= minTarget && (removable || !before.measuresDifferently(after)); }
    }

    /** The hold on this habit, or null if no lock holds it. Cheap and synchronous; may be called from any thread. */
    static Hold held(Context context, String habitId) { return Blocks.get(context).holdFor(habitId); }

    /** Shown when an edit is refused. */
    static final String REASON = "A locked block uses this habit, so it can’t be removed or made easier until the lock ends.";
}
