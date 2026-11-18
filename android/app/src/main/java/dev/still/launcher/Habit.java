package dev.still.launcher;

import org.json.JSONException;
import org.json.JSONObject;
import java.util.UUID;

/**
 * One daily habit: a name, how it's measured ({@link Kind}), and a daily target in that kind's unit. Immutable; edit
 * with {@link #edited}. Today's progress lives in {@link Habits}, not here. See docs/implementation.md#habits.
 */
final class Habit {
    /** How a habit is measured. MANUAL is ticked off by hand; the others are counted by a {@link HabitSource}. */
    enum Kind {
        MANUAL("", 1, "Tick off by hand"),
        STEPS("steps", 8000, "Steps"),
        WORKOUT_MINUTES("min", 30, "Workout minutes"),
        MEDITATION_MINUTES("min", 10, "Meditation minutes"),
        APP_MINUTES("min", 15, "Time in an app");

        /** Unit of the daily target ("" for MANUAL, which is done or not). */
        final String unit; final int defaultTarget; final String label;
        Kind(String unit, int defaultTarget, String label) { this.unit = unit; this.defaultTarget = defaultTarget; this.label = label; }
        boolean automatic() { return this != MANUAL; }
    }

    static final int MAX_NAME = 60, MAX_TARGET = 100_000;

    final String id, name; final Kind kind;
    /** Daily target in {@link Kind#unit}; always 1 for MANUAL. */
    final int target;
    /** For APP_MINUTES: the package whose foreground time counts. Null for every other kind. */
    final String app;

    private Habit(String id, String name, Kind kind, int target, String app) {
        this.id = id; this.name = name; this.kind = kind; this.target = target; this.app = app;
    }

    /** A new habit with a fresh id. Throws IllegalArgumentException with a short, showable reason when invalid. */
    static Habit create(String name, Kind kind, int target, String app) { return valid(UUID.randomUUID().toString(), name, kind, target, app); }
    /** The same habit (same id, same history) with new settings. */
    Habit edited(String name, Kind kind, int target, String app) { return valid(id, name, kind, target, app); }

    private static Habit valid(String id, String name, Kind kind, int target, String app) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Give the habit a name.");
        if (n.length() > MAX_NAME) throw new IllegalArgumentException("Keep the name under " + MAX_NAME + " characters.");
        if (kind == null) throw new IllegalArgumentException("Choose how it’s measured.");
        if (kind == Kind.MANUAL) target = 1;
        else if (target < 1 || target > MAX_TARGET) throw new IllegalArgumentException("Set a daily target between 1 and " + MAX_TARGET + ".");
        String a = app == null ? "" : app.trim();
        if (kind == Kind.APP_MINUTES && a.isEmpty()) throw new IllegalArgumentException("Choose the app.");
        return new Habit(id, n, kind, target, kind == Kind.APP_MINUTES ? a : null);
    }

    /** "8,000 steps", "20 min", or "" for MANUAL. */
    String targetText() { return kind == Kind.MANUAL ? "" : String.format(java.util.Locale.getDefault(), "%,d %s", target, kind.unit); }

    JSONObject toJson() {
        try {
            JSONObject o = new JSONObject().put("id", id).put("name", name).put("kind", kind.name()).put("target", target);
            if (app != null) o.put("app", app); return o;
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
    /** Reads a stored habit; null if it is unreadable (an unknown kind from a newer build, say), so one bad entry never loses the rest. */
    static Habit fromJson(JSONObject o) {
        try { return valid(o.getString("id"), o.getString("name"), Kind.valueOf(o.getString("kind")), o.getInt("target"), o.optString("app", null)); }
        catch (JSONException | IllegalArgumentException e) { return null; }
    }

    @Override public boolean equals(Object other) {
        return other instanceof Habit h && h.id.equals(id) && h.name.equals(name) && h.kind == kind && h.target == target && java.util.Objects.equals(h.app, app);
    }
    @Override public int hashCode() { return id.hashCode(); }
}
