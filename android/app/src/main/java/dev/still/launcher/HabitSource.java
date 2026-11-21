package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import java.time.LocalDate;
import java.util.List;

/**
 * Where an automatic habit's progress comes from (Health Connect, app usage). One source serves one or more
 * {@link Habit.Kind}s; {@link HabitSources} maps kinds to sources. Sources never store progress themselves: they hand
 * each value to the {@link Reporter}, which passes it to {@link Habits#report} (kept for synchronous reads and in the
 * day's history). See docs/implementation.md#habits.
 */
interface HabitSource {
    /**
     * Whether this source can count on this phone right now (installed, permitted, implemented). Must be cheap and
     * synchronous, from any thread: it is asked while drawing. If the real check is asynchronous (Health Connect's
     * granted permissions), cache the last answer and update the cache from {@link #refresh} and {@link #requestAccess}.
     * The add page offers a kind only when true; a habit of an unavailable kind shows {@link #unavailableNote} instead of progress.
     */
    boolean available(Context context);

    /** Why it isn't available, short: "Coming soon", "Needs Health Connect", "Allow usage access". Shown under a disabled kind and on its habits' rows. */
    String unavailableNote(Context context);

    /**
     * Per-kind answers, for a source that serves several kinds with separate permissions (Health Connect: steps may be
     * allowed while mindfulness isn't, or can't be read on this phone). Habits asks these; the defaults use the
     * source-wide answers above.
     */
    default boolean available(Context context, Habit.Kind kind) { return available(context); }
    default String unavailableNote(Context context, Habit.Kind kind) { return unavailableNote(context); }

    /**
     * Fetch progress for these habits (all of kinds this source serves) and pass each value to {@code report}: today's
     * total since local midnight in the habit's unit, and optionally earlier days to backfill (yesterday after the phone
     * was off at midnight). Report the {@link Habit} object you were given, so Habits can drop a value that arrives
     * after the habit was changed to measure something else. Values may be reported from any thread, later.
     *
     * Call {@code done} exactly once when finished, from any thread, including on failure or when there was nothing
     * to fetch; Habits stops waiting after about 3 s regardless. Called by {@link Habits#refresh} when home or the
     * habits page comes into view and on a new day; cache or debounce inside the source if fetching is expensive.
     */
    void refresh(Context context, List<Habit> habits, Reporter report, Runnable done);

    /**
     * Ask for what this source needs (a permission, usage access, installing Health Connect), from a tap on an
     * unavailable kind or on a habit row that shows {@link #unavailableNote}. Call {@code done} exactly once when the
     * request is over, granted or not; if it sends the person to a settings screen with no result, call it right
     * after starting that screen (Still re-checks {@link #available} when it comes back into view). For a request
     * that returns an activity result, start it with {@link Activity#startActivityForResult} using this source's code
     * from {@link HabitSources} and handle it in {@link #accessResult}; runtime permissions
     * ({@link Activity#requestPermissions}) with that code reach {@link #accessResult} too, with {@code RESULT_OK} and no data. The default asks for nothing.
     */
    default void requestAccess(Activity activity, Runnable done) { done.run(); }

    /**
     * An activity result Still received, offered to every source. Return true if it was the answer to this source's
     * {@link #requestAccess} (its request code), after updating {@link #available}'s cache and calling that request's {@code done}.
     */
    default boolean accessResult(Activity activity, int requestCode, int resultCode, Intent data) { return false; }

    interface Reporter {
        /** {@code value} for habit {@code asked} on local day {@code day}, in the habit's unit. Any thread. */
        void progress(Habit asked, LocalDate day, int value);
        /**
         * {@code value} is the day's whole, current total (a Health Connect aggregate), so it replaces what's recorded
         * even when lower: the total can fall when Health Connect de-duplicates data that arrived later. The default
         * treats it as {@link #progress}.
         */
        default void total(Habit asked, LocalDate day, int value) { progress(asked, day, value); }
    }
}
