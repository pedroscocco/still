package dev.still.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What home's habit lines say: each habit's name beside today's number against its goal ("Steps   6,240 / 8,000",
 * "Meditate   5 / 10 min", "Read   not yet"), done habits as their number and a check, and a "+2 more" when the list
 * is long. Pure, so the wording is unit-tested; {@link HabitsPage#homeLines} draws it. See DESIGN.md, Habits.
 */
final class HomeHabits {
    private HomeHabits() {}

    /** Lines shown before the rest fold into "+2 more"; a list one longer than this shows whole, as a fold would save nothing. */
    static final int LINES = 3;
    /** Widest name column, in characters; longer names end in "…". */
    static final int NAME = 12;

    /** One habit today: its progress, whether it's done, and whether its source is counting (false while access is missing). */
    record Item(Habit habit, int progress, boolean done, boolean counted) {}
    /** One line: the name padded to the column, the value, and whether it's done (drawn quieter, with a check after the value). */
    record Line(String name, String value, boolean done) {}
    /**
     * What home shows: the lines, then {@code more} ("+2 more", "+2 done", or null), or for a long list that's all
     * done a single {@code summary} ("All 5 habits done") with no lines. {@code spoken} is the whole of it for a
     * screen reader.
     */
    record Shown(List<Line> lines, String more, String summary, String spoken) {}

    static Shown of(List<Item> items, Locale locale) {
        int n = items.size(), done = 0;
        for (Item i : items) if (i.done) done++;
        if (n > LINES + 1 && done == n) { String all = "All " + n + " habits done"; return new Shown(List.of(), null, all, "Habits: all " + n + " done for today."); }
        // A short list keeps the owner's order; a long one puts what's still open first, so the fold hides finished ones.
        List<Item> order = new ArrayList<>(items);
        if (n > LINES + 1) { order.clear(); for (Item i : items) if (!i.done) order.add(i); for (Item i : items) if (i.done) order.add(i); }
        List<Item> shown = n > LINES + 1 ? order.subList(0, LINES) : order, hidden = n > LINES + 1 ? order.subList(LINES, n) : List.of();
        int width = 0;
        for (Item i : shown) width = Math.max(width, Math.min(NAME, chars(i.habit.name)));
        List<Line> lines = new ArrayList<>(); StringBuilder spoken = new StringBuilder("Habits: ");
        for (Item i : shown) {
            lines.add(new Line(pad(clip(i.habit.name), width), value(i, locale), i.done));
            spoken.append(i.habit.name).append(", ").append(spoken(i, locale)).append(". ");
        }
        String more = null;
        if (!hidden.isEmpty()) {
            boolean allDone = true; for (Item i : hidden) allDone &= i.done;
            more = "+" + hidden.size() + (allDone ? " done" : " more");
            spoken.append(hidden.size()).append(allDone ? " more done." : " more.");
        }
        return new Shown(lines, more, null, spoken.toString().trim());
    }

    /** "6,240 / 8,000", "5 / 10 min", "12 commits" once done, "not yet" for an open manual habit, "" for a done one (the check says it), "—" while not counted. */
    static String value(Item i, Locale locale) {
        Habit h = i.habit;
        if (h.kind == Habit.Kind.MANUAL) return i.done ? "" : "not yet";
        if (!i.counted && !i.done) return "—";
        String unit = unit(h), number = number(i.progress, locale);
        if (i.done) return (number + " " + unit).trim();
        return (number + " / " + number(h.target, locale) + " " + unit).trim();
    }

    /** The words a screen reader says for one habit: "6,240 of 8,000 steps", "done, 12 minutes", "not counted yet". */
    static String spoken(Item i, Locale locale) {
        Habit h = i.habit;
        if (h.kind == Habit.Kind.MANUAL) return i.done ? "done" : "not done yet";
        if (!i.counted && !i.done) return "not counted yet";
        String unit = h.kind.unit.equals("min") ? "minutes" : h.kind.unit, number = number(i.progress, locale);
        return i.done ? ("done, " + number + " " + unit).trim() : (number + " of " + number(h.target, locale) + " " + unit).trim();
    }

    /**
     * The unit after the number: minutes always ("min"), steps and commits unless the name already says so ("Steps
     * 6,240 / 8,000", not "Steps 6,240 / 8,000 steps"), nothing for a script's number.
     */
    static String unit(Habit h) {
        String u = h.kind.unit;
        if (u.isEmpty() || u.equals("min")) return u;
        String stem = u.endsWith("s") ? u.substring(0, u.length() - 1) : u;
        return h.name.toLowerCase(Locale.ROOT).contains(stem) ? "" : u;
    }

    /** A whole number in the owner's locale, with its thousands separators ("6,240", "6.240", "6 240"). Capped like the Habits page. */
    static String number(int n, Locale locale) { return String.format(locale, "%,d", Math.min(n, Habit.MAX_TARGET * 10)); }

    /** The name cut to the column, never splitting a character (an emoji is one). */
    static String clip(String name) { return chars(name) <= NAME ? name : name.substring(0, name.offsetByCodePoints(0, NAME - 1)).trim() + "…"; }
    static String pad(String s, int width) { StringBuilder b = new StringBuilder(s); for (int n = chars(s); n < width; n++) b.append(' '); return b.toString(); }
    private static int chars(String s) { return s.codePointCount(0, s.length()); }
}
