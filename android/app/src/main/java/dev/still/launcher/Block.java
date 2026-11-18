package dev.still.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/**
 * One block: apps and websites that stay locked until some of today's habits are done. Immutable; edit with {@link #edited}.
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
    /** Websites, as domains ({@link Sites#normalise}), in the order added; each holds its subdomains too. Each site belongs to at most one block. */
    final List<String> sites;
    /** Habit ids, in the order chosen. A habit deleted since counts as not required. */
    final List<String> habits;
    final Rule rule;
    /** For SOME: how many of the habits (1 to habits.size()). ONE is 1 and ALL is habits.size(), whatever is stored. */
    final int need;
    final Style style;
    /** For TIMED: how long one unlock lasts. */
    final int minutes;
    /** When it applies (hours, places, devices); {@link BlockWhen#ALWAYS} all day, everywhere. Outside them its apps open freely. */
    final BlockWhen when;
    /**
     * An NFC tag that unlocks it ({@link Tags#hash} of the tag's UID), or null. The tag counts as one more habit in the
     * rule, done once it's tapped that day: under "All of them" it's needed too, under "Any one" it opens the block on its own.
     */
    final String tag;

    private Block(String id, List<String> apps, List<String> sites, List<String> habits, Rule rule, int need, Style style, int minutes, BlockWhen when, String tag) {
        this.id = id; this.apps = apps; this.sites = sites; this.habits = habits; this.rule = rule; this.need = need; this.style = style; this.minutes = minutes; this.when = when; this.tag = tag;
    }

    /** A new block. Throws IllegalArgumentException with a short, showable reason when invalid. */
    static Block create(Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        return create(apps, List.of(), habits, rule, need, style, minutes, null);
    }
    /** A new block that a tag can unlock too ({@code tag} null: none). */
    static Block create(Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes, String tag) {
        return create(apps, List.of(), habits, rule, need, style, minutes, tag);
    }
    /** A new block of apps and websites (domains or addresses; see {@link Sites#normalise}). */
    static Block create(Collection<String> apps, Collection<String> sites, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        return create(apps, sites, habits, rule, need, style, minutes, null);
    }
    /** A new block of apps and websites that a tag can unlock too ({@code tag} null: none). */
    static Block create(Collection<String> apps, Collection<String> sites, Collection<String> habits, Rule rule, int need, Style style, int minutes, String tag) {
        return valid(UUID.randomUUID().toString(), apps, sites, habits, rule, need, style, minutes, tag);
    }
    /** The same block (same id, so today's unlocks stay with it) with new settings, keeping its websites and when it applies. */
    Block edited(Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        return edited(apps, sites, habits, rule, need, style, minutes, tag);
    }
    /** As {@link #edited}, with the tag that unlocks it ({@code tag} null: none), keeping its websites. */
    Block edited(Collection<String> apps, Collection<String> habits, Rule rule, int need, Style style, int minutes, String tag) {
        return edited(apps, sites, habits, rule, need, style, minutes, tag);
    }
    /** The same block with new settings and websites, keeping its tag and when it applies. */
    Block edited(Collection<String> apps, Collection<String> sites, Collection<String> habits, Rule rule, int need, Style style, int minutes) {
        return edited(apps, sites, habits, rule, need, style, minutes, tag);
    }
    /** The same block with new settings, websites and tag ({@code tag} null: none), keeping when it applies. */
    Block edited(Collection<String> apps, Collection<String> sites, Collection<String> habits, Rule rule, int need, Style style, int minutes, String tag) {
        return valid(id, apps, sites, habits, rule, need, style, minutes, tag).withWhen(when);
    }
    /** The same block applying at other times, places or devices (null: always). */
    Block withWhen(BlockWhen w) { return new Block(id, apps, sites, habits, rule, need, style, minutes, w == null ? BlockWhen.ALWAYS : w, tag); }

    /** How many things its rule counts: its habits, and the tag if it has one. */
    int parts() { return habits.size() + (tag == null ? 0 : 1); }

    /** Whether this block holds {@code key}: an app's package, or a site key ({@link Sites#key}) for one of its domains. */
    boolean holds(String key) {
        String d = Sites.domainOf(key);
        return d == null ? apps.contains(key) : sites.contains(d);
    }
    /** Every key it holds: its packages, then its sites' keys. */
    List<String> keys() { List<String> out = new ArrayList<>(apps); for (String d : sites) out.add(Sites.key(d)); return out; }

    private static Block valid(String id, Collection<String> apps, Collection<String> sites, Collection<String> habits, Rule rule, int need, Style style, int minutes, String tag) {
        List<String> a = clean(apps), h = clean(habits), w = domains(sites);
        String t = tag == null || tag.isBlank() ? null : tag.trim(); int m = h.size() + (t == null ? 0 : 1);
        if (a.isEmpty() && w.isEmpty()) throw new IllegalArgumentException("Choose at least one app or website.");
        if (m == 0) throw new IllegalArgumentException("Choose at least one habit, or add a tag.");
        if (rule == null || style == null) throw new IllegalArgumentException("Choose when it opens.");
        if (rule == Rule.SOME && (need < 1 || need > m)) throw new IllegalArgumentException("Choose how many: 1 to " + m + ".");
        int n = switch (rule) { case ONE -> 1; case ALL -> m; case SOME -> need; };
        if (style == Style.TIMED && (minutes < 1 || minutes > MAX_MINUTES)) throw new IllegalArgumentException("Set an unlock between 1 and " + MAX_MINUTES + " minutes.");
        return new Block(id, a, w, h, rule, n, style, style == Style.TIMED ? minutes : DEFAULT_MINUTES, BlockWhen.ALWAYS, t);
    }
    /** Normalised, without repeats; a typed address that isn't a website is refused with a showable reason. */
    private static List<String> domains(Collection<String> in) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (in != null) for (String s : in) {
            if (s == null || s.isBlank()) continue;
            String d = Sites.normalise(s); if (d == null) throw new IllegalArgumentException("“" + s.trim() + "” isn’t a website address, like youtube.com.");
            out.add(d);
        }
        return List.copyOf(out);
    }
    private static List<String> clean(Collection<String> in) {
        LinkedHashSet<String> out = new LinkedHashSet<>(); if (in != null) for (String s : in) if (s != null && !s.isBlank()) out.add(s.trim());
        return List.copyOf(out);
    }

    /**
     * How many habits must be done, given how many of its habits still count (deleted ones, and ones that could
     * never be done, don't; a tag counts as one). 0 means nothing is required, so the block is open.
     */
    int needed(int counted) {
        return switch (rule) { case ONE -> Math.min(1, counted); case ALL -> counted; case SOME -> Math.min(need, counted); };
    }

    /**
     * Whether {@code after} asks less than {@code before} (see {@link #loosens}). While a commitment lock holds a block,
     * {@link Blocks#save} refuses these, comparing with the block as it was when the lock started.
     */
    static boolean easier(Block before, Block after) { return loosens(before, after) != null; }

    /**
     * Why {@code after} asks less than {@code before}, as a short showable sentence, or null if it asks as much or more:
     * an app, website or habit taken out; another way of opening (each is looser in its own way: a whole day for a few habits,
     * or minutes before the rule is met); for DAY, fewer habits needed among the ones it had (a habit added under
     * "any one" or "some" could stand in for one it needed); for TIMED, a habit added (it banks another unlock) or
     * longer unlocks; and applying less often ({@link BlockWhen#loosens}: fewer hours, a place or device condition
     * added or narrowed). A tag is one more habit here: taking it out or swapping it for another is looser, and adding
     * one is looser unless the number needed rises with it ("All of them": the tag is needed too).
     */
    static String loosens(Block before, Block after) {
        String w = BlockWhen.loosens(before.when, after.when); if (w != null) return w;
        if (!after.apps.containsAll(before.apps)) return "Apps it locks can’t be taken out until the lock ends.";
        if (!after.sites.containsAll(before.sites)) return "Websites it locks can’t be taken out until the lock ends.";
        if (before.tag != null && !before.tag.equals(after.tag)) return "Its tag can’t be taken out or changed until the lock ends.";
        if (!after.habits.containsAll(before.habits)) return "Habits it needs can’t be taken out until the lock ends.";
        if (after.style != before.style) return "How it opens can’t change until the lock ends.";
        int added = 0; for (String h : after.habits) if (!before.habits.contains(h)) added++;
        boolean tagAdded = before.tag == null && after.tag != null; if (tagAdded) added++;
        if (after.style == Style.TIMED) {
            if (tagAdded) return "A tag would bank an extra unlock, so it can’t be added until the lock ends.";
            if (added > 0) return "A new habit would bank extra unlocks, so it can’t be added until the lock ends.";
            if (after.minutes > before.minutes) return "Unlocks can’t be longer than " + before.minutes + " min until the lock ends.";
            return null;
        }
        if (after.need - added < before.need) // Worst case: every added habit (or tag) is done in place of one it already needed.
            return added > 0 && after.need >= before.need ? (tagAdded && added == 1 ? "The tag could stand in for a habit it needs. Add it with “All of them”, or need more."
                    : "A new habit could stand in for one it needs. Add it with “All of them”, or need more.")
                : "It can’t need fewer habits until the lock ends.";
        return null;
    }

    /** "Any one habit", "All 3 habits", "Any 2 of 3 habits". */
    String ruleText() {
        int m = habits.size();
        if (tag != null) {
            String hs = m == 1 ? "1 habit" : m + " habits";
            if (m == 0) return "Its tag";
            return switch (rule) {
                case ONE -> (m == 1 ? "One habit" : "Any one of " + hs) + " or its tag";
                case ALL -> (m == 1 ? "One habit" : "All " + hs) + " and its tag";
                case SOME -> "Any " + need + " of " + hs + " and its tag";
            };
        }
        return switch (rule) {
            case ONE -> m == 1 ? "One habit" : "Any one of " + m + " habits";
            case ALL -> m == 1 ? "One habit" : "All " + m + " habits";
            case SOME -> "Any " + need + " of " + m + " habits";
        };
    }

    JSONObject toJson() {
        try {
            return new JSONObject().put("id", id).put("apps", new JSONArray(apps)).put("sites", sites.isEmpty() ? null : new JSONArray(sites)).put("habits", new JSONArray(habits)).put("rule", rule.name())
                .put("need", need).put("style", style.name()).put("minutes", minutes).put("when", when.always() ? null : when.toJson()).put("tag", tag);
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
    /** A stored block, or null if it can't be read (so one bad entry never loses the rest). */
    static Block fromJson(JSONObject o) {
        try {
            JSONArray sites = o.optJSONArray("sites");
            return valid(o.getString("id"), strings(o.getJSONArray("apps")), sites == null ? List.of() : strings(sites), strings(o.getJSONArray("habits")), Rule.valueOf(o.getString("rule")),
                o.optInt("need", 1), Style.valueOf(o.getString("style")), o.optInt("minutes", DEFAULT_MINUTES), o.optString("tag", null)).withWhen(BlockWhen.fromJson(o.optJSONObject("when")));
        } catch (JSONException | IllegalArgumentException e) { return null; }
    }
    private static List<String> strings(JSONArray a) throws JSONException { List<String> out = new ArrayList<>(); for (int i = 0; i < a.length(); i++) out.add(a.getString(i)); return out; }

    @Override public boolean equals(Object other) {
        return other instanceof Block b && b.id.equals(id) && b.apps.equals(apps) && b.sites.equals(sites) && b.habits.equals(habits) && b.rule == rule && b.need == need && b.style == style && b.minutes == minutes && b.when.equals(when) && Objects.equals(b.tag, tag);
    }
    @Override public int hashCode() { return id.hashCode(); }
}
