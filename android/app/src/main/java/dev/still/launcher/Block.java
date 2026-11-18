package dev.still.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/**
 * One block: apps that stay locked until some of today's habits are done. Immutable; edit with {@link #edited}.
 * Whether it's locked right now, and any unlocks it has banked, live in {@link Blocks}. See docs/implementation.md#blocks.
 */
final class Block {
    /** For DAY blocks: how many of the block's habits must be done before it opens for the day. */
    enum Rule { ONE, ALL, SOME }
    /**
     * DAY: the block opens for the rest of the day once the rule is met. TIMED: it never opens for the day; each
     * finished habit banks one unlock of {@link #minutes}, to spend when you choose (the rule isn't used).
     */
    enum Style { DAY, TIMED }

    static final int MAX_MINUTES = 240, DEFAULT_MINUTES = 15;

    final String id;
    /** Packages, in the order chosen. Each app belongs to at most one block. */
    final List<String> apps;
    /** Habit ids, in the order chosen. A habit deleted since counts as not required. */
    final List<String> habits;
    final Rule rule;
    /** For SOME: how many of the habits (1 to habits.size()). ONE is 1 and ALL is habits.size(), whatever is stored. */
    final int need;
    final Style style;
    /** For TIMED: how long one unlock lasts. */
    final int minutes;

    private Block(String id, List<String> apps, List<String> habits, Rule rule, int need, Style style, int minutes) {
        this.id = id; this.apps = apps; this.habits = habits; this.rule = rule; this.need = need; this.style = style; this.minutes = minutes;
    }

    /** A new block. Throws IllegalArgumentException with a short, showable reason when invalid. */
    static Block create(Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        return valid(UUID.randomUUID().toString(), apps, habits, rule, need, style, minutes);
    }
    /** The same block (same id, so today's unlocks stay with it) with new settings. */
    Block edited(Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        return valid(id, apps, habits, rule, need, style, minutes);
    }

    private static Block valid(String id, Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        List<String> a = clean(apps), h = clean(habits);
        if (a.isEmpty()) throw new IllegalArgumentException("Choose at least one app.");
        if (h.isEmpty()) throw new IllegalArgumentException("Choose at least one habit.");
        if (rule == null || style == null) throw new IllegalArgumentException("Choose when it opens.");
        if (rule == Rule.SOME && (need < 1 || need > h.size())) throw new IllegalArgumentException("Choose how many: 1 to " + h.size() + ".");
        int n = switch (rule) { case ONE -> 1; case ALL -> h.size(); case SOME -> need; };
        if (style == Style.TIMED && (minutes < 1 || minutes > MAX_MINUTES)) throw new IllegalArgumentException("Set an unlock between 1 and " + MAX_MINUTES + " minutes.");
        return new Block(id, a, h, rule, n, style, style == Style.TIMED ? minutes : DEFAULT_MINUTES);
    }
    private static List<String> clean(Collection<String> in) {
        LinkedHashSet<String> out = new LinkedHashSet<>(); if (in != null) for (String s : in) if (s != null && !s.isBlank()) out.add(s.trim());
        return List.copyOf(out);
    }

    /**
     * How many habits must be done, given how many of its habits still count (deleted ones, and ones that could
     * never be done, don't). 0 means nothing is required, so the block is open.
     */
    int needed(int counted) {
        return switch (rule) { case ONE -> Math.min(1, counted); case ALL -> counted; case SOME -> Math.min(need, counted); };
    }

    /**
     * Whether {@code after} asks less than {@code before}: an app or habit taken out, fewer habits needed, or longer
     * unlocks. While a commitment lock holds a block, {@link Blocks#save} refuses these.
     */
    static boolean easier(Block before, Block after) {
        return !after.apps.containsAll(before.apps) || !after.habits.containsAll(before.habits) || after.need < before.need
            || (before.style == Style.DAY && after.style == Style.TIMED) || (after.style == Style.TIMED && after.minutes > before.minutes);
    }

    /** "Any one habit", "All 3 habits", "Any 2 of 3 habits". */
    String ruleText() {
        int m = habits.size();
        return switch (rule) {
            case ONE -> m == 1 ? "One habit" : "Any one of " + m + " habits";
            case ALL -> m == 1 ? "One habit" : "All " + m + " habits";
            case SOME -> "Any " + need + " of " + m + " habits";
        };
    }

    JSONObject toJson() {
        try {
            return new JSONObject().put("id", id).put("apps", new JSONArray(apps)).put("habits", new JSONArray(habits)).put("rule", rule.name())
                .put("need", need).put("style", style.name()).put("minutes", minutes);
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
    /** A stored block, or null if it can't be read (so one bad entry never loses the rest). */
    static Block fromJson(JSONObject o) {
        try {
            return valid(o.getString("id"), strings(o.getJSONArray("apps")), strings(o.getJSONArray("habits")), Rule.valueOf(o.getString("rule")),
                o.optInt("need", 1), Style.valueOf(o.getString("style")), o.optInt("minutes", DEFAULT_MINUTES));
        } catch (JSONException | IllegalArgumentException e) { return null; }
    }
    private static List<String> strings(JSONArray a) throws JSONException { List<String> out = new ArrayList<>(); for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); return out; }

    @Override public boolean equals(Object other) {
        return other instanceof Block b && b.id.equals(id) && b.apps.equals(apps) && b.habits.equals(habits) && b.rule == rule && b.need == need && b.style == style && b.minutes == minutes;
    }
    @Override public int hashCode() { return id.hashCode(); }
}
