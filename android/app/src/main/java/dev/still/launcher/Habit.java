package dev.still.launcher;

import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One daily habit: a name, how it's measured ({@link Kind}), and a daily target in that kind's unit. Immutable; edit
 * with {@link #edited}. Today's progress lives in {@link Habits}, not here. See docs/implementation.md#habits.
 */
final class Habit {
    /** How a habit is measured. MANUAL is ticked off by hand; the others are counted by a {@link HabitSource} (FOCUS_MINUTES by Still's own focus timer). */
    enum Kind {
        MANUAL("", 1, "Tick off by hand"),
        STEPS("steps", 8000, "Steps"),
        WORKOUT_MINUTES("min", 30, "Workout minutes"),
        MEDITATION_MINUTES("min", 10, "Meditation minutes"),
        APP_MINUTES("min", 15, "Time in an app"),
        GITHUB_COMMITS("commits", 3, "GitHub commits"),
        WEBHOOK("", 10, "A number from a script"),
        FOCUS_MINUTES("min", 25, "Focus minutes");

        /** Unit of the daily target ("" for MANUAL, which is done or not). */
        final String unit; final int defaultTarget; final String label;
        Kind(String unit, int defaultTarget, String label) { this.unit = unit; this.defaultTarget = defaultTarget; this.label = label; }
        boolean automatic() { return this != MANUAL; }
    }

    static final int MAX_NAME = 60, MAX_TARGET = 100_000;
    /** A WEBHOOK habit's key, as the companion accepts it (backend/habits.mjs KEY). */
    static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile("[a-z0-9][a-z0-9_-]{0,39}");

    final String id, name; final Kind kind;
    /** Daily target in {@link Kind#unit}; always 1 for MANUAL. */
    final int target;
    /**
     * For APP_MINUTES: the package whose foreground time counts. For WEBHOOK: the script's key ({@link #KEY}). For
     * STEPS: the one app whose steps count (its Health Connect data origin, e.g. {@link StepSources#FITBIT}), or null
     * for Health Connect's total of every app. Null for every other kind.
     */
    final String app;
    /**
     * The local day the habit was added, so a heatmap can tell a missed day from a day before it existed. Habits
     * stored before this field existed get the first day their history mentions (or the day they were loaded).
     * Null only while {@link Habits} back-fills it on load.
     */
    final LocalDate created;

    private Habit(String id, String name, Kind kind, int target, String app, LocalDate created) {
        this.id = id; this.name = name; this.kind = kind; this.target = target; this.app = app; this.created = created;
    }

    /** A new habit with a fresh id, added on {@code created} (pass {@link Habits#today()}). Throws IllegalArgumentException with a short, showable reason when invalid. */
    static Habit create(String name, Kind kind, int target, String app, LocalDate created) {
        if (created == null) throw new IllegalArgumentException("A new habit needs its first day.");
        return valid(UUID.randomUUID().toString(), name, kind, target, app, created);
    }
    /** The same habit (same id, same history, same first day) with new settings. */
    Habit edited(String name, Kind kind, int target, String app) { return valid(id, name, kind, target, app, created); }
    /** This habit with its first day filled in (for habits stored before {@link #created} existed). */
    Habit createdOn(LocalDate day) { return new Habit(id, name, kind, target, app, day); }
    /** Whether a change from this to {@code other} measures something else, so progress recorded for one means nothing for the other. */
    boolean measuresDifferently(Habit other) { return kind != other.kind || !java.util.Objects.equals(app, other.app); }

    private static Habit valid(String id, String name, Kind kind, int target, String app, LocalDate created) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Give the habit a name.");
        if (n.length() > MAX_NAME) throw new IllegalArgumentException("Keep the name under " + MAX_NAME + " characters.");
        if (kind == null) throw new IllegalArgumentException("Choose how it’s measured.");
        if (kind == Kind.MANUAL) target = 1;
        else if (target < 1 || target > MAX_TARGET) throw new IllegalArgumentException("Set a daily target between 1 and " + MAX_TARGET + ".");
        String a = app == null ? "" : app.trim();
        if (kind == Kind.APP_MINUTES && a.isEmpty()) throw new IllegalArgumentException("Choose the app.");
        if (kind == Kind.WEBHOOK) { a = a.toLowerCase(java.util.Locale.ROOT); if (!KEY.matcher(a).matches()) throw new IllegalArgumentException("Give the script a key: lowercase letters, digits, - or _."); }
        if (kind == Kind.STEPS && !a.isEmpty() && !StepSources.validOrigin(a)) throw new IllegalArgumentException("Choose where the steps come from.");
        return new Habit(id, n, kind, target, kind == Kind.APP_MINUTES || kind == Kind.WEBHOOK || (kind == Kind.STEPS && !a.isEmpty()) ? a : null, created);
    }

    /** "8,000 steps", "20 min", or "" for MANUAL. */
    String targetText() { return kind == Kind.MANUAL ? "" : String.format(java.util.Locale.getDefault(), "%,d %s", target, kind.unit).trim(); }

    JSONObject toJson() {
        try {
            JSONObject o = new JSONObject().put("id", id).put("name", name).put("kind", kind.name()).put("target", target);
            if (app != null) o.put("app", app); if (created != null) o.put("created", created.toString()); return o;
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
    /** Reads a stored habit; null if it is unreadable (an unknown kind from a newer build, say), so one bad entry never loses the rest. */
    static Habit fromJson(JSONObject o) {
        try {
            String day = o.optString("created", "");
            return valid(o.getString("id"), o.getString("name"), Kind.valueOf(o.getString("kind")), o.getInt("target"), o.optString("app", null), day.isEmpty() ? null : LocalDate.parse(day));
        } catch (JSONException | IllegalArgumentException | java.time.format.DateTimeParseException e) { return null; }
    }

    @Override public boolean equals(Object other) {
        return other instanceof Habit h && h.id.equals(id) && h.name.equals(name) && h.kind == kind && h.target == target && java.util.Objects.equals(h.app, app) && java.util.Objects.equals(h.created, created);
    }
    @Override public int hashCode() { return id.hashCode(); }
}
