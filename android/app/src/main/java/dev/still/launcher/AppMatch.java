package dev.still.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.Normalizer;
import java.util.*;

/**
 * Every app search (the composer's suggestions, Find an app in the shortcut sheet, All apps and Settings › Shortcuts):
 * naive name matching over the cached app list, never the model or the PackageManager. A name that starts with the
 * text comes first, then one with a word that starts with it ("castle" finds "Climbing Castle"), then one that has it
 * anywhere (from two letters). Case, accents and spaces don't count. Among equals, the apps opened most recently from
 * Still come first.
 *
 * <p>Below every exact match come close ones, for a slip of the thumb: a neighbouring key ("apo" finds Spotify), a
 * missing or extra letter, or two letters swapped, compared with the start of the name or of one of its words. Three
 * letters allow one slip, six allow two, fewer than three none. They only top the list up to {@link #FEW}, and while
 * anything matches exactly only a single cheap slip (a neighbouring key or a swap) gets in.
 */
final class AppMatch {
    private AppMatch() {}

    static final int RECENT = 20;
    private static final String PREFS = "app_recent", KEY = "packages";

    /** What a search found: the apps, best first, and whether they are all close matches rather than exact ones. */
    record Found(List<Actions.App> apps, boolean close) {}

    /** At most this many results in all once close matches join in. */
    static final int FEW = 3;

    /** Up to {@code limit} apps for {@code text}, best first; empty when there's no text or nothing matches. */
    static List<Actions.App> match(List<Actions.App> apps, String text, int limit, List<String> recent) { return find(apps, text, limit, recent).apps(); }

    static Found find(List<Actions.App> apps, String text, int limit, List<String> recent) {
        String q = fold(text == null ? "" : text.replaceFirst("(?i)^\\s*open\\s+", "")).trim();
        if (q.isEmpty() || limit <= 0) return new Found(List.of(), false);
        String compactQ = compact(q);
        List<int[]> exact = new ArrayList<>(), close = new ArrayList<>(); // {index, tier or cost, recency, at}
        List<String> names = new ArrayList<>(apps.size());
        for (int i = 0; i < apps.size(); i++) {
            Actions.App app = apps.get(i); String name = fold(app.label()); names.add(name);
            int tier, at = -1;
            if (name.startsWith(q)) { tier = 0; at = 0; }
            else if ((at = wordStart(name, q)) >= 0) tier = 1;
            else if (q.length() >= 2 && (at = name.indexOf(q)) >= 0) tier = 2;
            else if (compactQ.length() >= 2 && (at = compact(name).indexOf(compactQ)) >= 0) tier = at == 0 ? 1 : 2; // "whats app" finds WhatsApp.
            else continue;
            exact.add(new int[]{i, tier, recency(recent, app), at});
        }
        Comparator<int[]> order = Comparator.<int[]>comparingInt(r -> r[1]).thenComparingInt(r -> r[2]).thenComparingInt(r -> r[3]).thenComparingInt(r -> r[0]);
        exact.sort(order);
        int budget = budget(compactQ.length());
        if (exact.size() < Math.min(limit, FEW) && budget > 0) {
            if (!exact.isEmpty()) budget = Math.min(budget, NEAR); // Something matched: only one cheap slip may join it.
            boolean[] taken = new boolean[apps.size()]; for (int[] r : exact) taken[r[0]] = true;
            for (int i = 0; i < apps.size(); i++) {
                if (taken[i]) continue;
                int best = Integer.MAX_VALUE, where = 0; String name = names.get(i);
                for (int start = 0; start >= 0; start = nextWord(name, start)) {
                    int cost = slips(compactQ, compact(name.substring(start)), budget);
                    if (cost < best) { best = cost; where = start == 0 ? 0 : 1; }
                }
                if (best <= budget) close.add(new int[]{i, best, recency(recent, apps.get(i)), where});
            }
            close.sort(order); // Cheapest slip first, then the name's start before a later word.
        }
        List<Actions.App> out = new ArrayList<>();
        for (int[] r : exact) { if (out.size() == limit) break; out.add(apps.get(r[0])); }
        for (int[] r : close) { if (out.size() >= Math.min(limit, FEW)) break; out.add(apps.get(r[0])); }
        return new Found(out, exact.isEmpty() && !out.isEmpty());
    }
    private static int recency(List<String> recent, Actions.App app) { int seen = recent == null ? -1 : recent.indexOf(app.packageName()); return seen < 0 ? Integer.MAX_VALUE : seen; }

    // ---- Close matches ----

    /** Costs of a slip: a neighbouring key or two letters swapped are cheaper than any other change. */
    static final int EDIT = 4, NEAR = 3;
    /** How much slipping a query of {@code letters} letters and digits may hold: none below three, one slip to five, two from six. */
    static int budget(int letters) { return letters < 3 ? 0 : letters < 6 ? EDIT : 2 * EDIT; }

    /**
     * The cheapest way {@code q} could have been a slip for the start of {@code target} (the target may go on after
     * it): substitutions ({@link #NEAR} for a neighbouring key, else {@link #EDIT}), a letter missing or extra
     * ({@link #EDIT}), or two neighbours swapped ({@link #NEAR}). Gives up above {@code budget} and returns more than it.
     */
    static int slips(String q, String target, int budget) {
        int m = q.length(), n = Math.min(target.length(), m + budget / EDIT);
        if (m == 0) return 0;
        int[][] d = new int[m + 1][n + 1];
        for (int j = 0; j <= n; j++) d[0][j] = j * EDIT;
        for (int i = 1; i <= m; i++) {
            d[i][0] = i * EDIT; int rowMin = d[i][0]; char a = q.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                char b = target.charAt(j - 1);
                int v = d[i - 1][j - 1] + (a == b ? 0 : neighbours(a, b) ? NEAR : EDIT);
                v = Math.min(v, Math.min(d[i - 1][j], d[i][j - 1]) + EDIT);
                if (i > 1 && j > 1 && a == target.charAt(j - 2) && q.charAt(i - 2) == b && a != b) v = Math.min(v, d[i - 2][j - 2] + NEAR);
                d[i][j] = v; rowMin = Math.min(rowMin, v);
            }
            if (rowMin > budget) return budget + 1;
        }
        int best = Integer.MAX_VALUE; for (int j = 0; j <= n; j++) best = Math.min(best, d[m][j]); // Any start of the target will do.
        return best;
    }

    private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    /** Whether two letters touch on a QWERTY keyboard (each row sits half a key further right than the one above). */
    static boolean neighbours(char a, char b) {
        int ra = row(a), rb = row(b); if (ra < 0 || rb < 0 || a == b) return false;
        double xa = ROWS[ra].indexOf(a) + ra * 0.5, xb = ROWS[rb].indexOf(b) + rb * 0.5;
        return ra == rb ? Math.abs(xa - xb) == 1 : Math.abs(ra - rb) == 1 && Math.abs(xa - xb) <= 0.5;
    }
    private static int row(char c) { for (int r = 0; r < ROWS.length; r++) if (ROWS[r].indexOf(c) >= 0) return r; return -1; }
    /** Where the next word of {@code name} after the one at {@code from} starts, or -1. */
    private static int nextWord(String name, int from) {
        for (int i = from + 1; i < name.length(); i++) if (Character.isLetterOrDigit(name.charAt(i)) && !Character.isLetterOrDigit(name.charAt(i - 1))) return i;
        return -1;
    }

    /** Lower case without accents: "Café" and "cafe" are the same. */
    static String fold(String s) {
        String d = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return d.toLowerCase(Locale.ROOT).replace("ß", "ss");
    }
    private static String compact(String s) { return s.replaceAll("[^\\p{L}\\p{N}]+", ""); }

    /** Where a word of {@code name} after the first starts with {@code q}, or -1. A word starts after anything that isn't a letter or digit. */
    static int wordStart(String name, String q) {
        for (int i = name.indexOf(q, 1); i > 0; i = name.indexOf(q, i + 1))
            if (!Character.isLetterOrDigit(name.charAt(i - 1))) return i;
        return -1;
    }

    /** Packages opened from Still, most recent first (at most {@link #RECENT}). */
    static List<String> recent(Context context) {
        String saved = prefs(context).getString(KEY, "");
        return saved.isEmpty() ? List.of() : List.of(saved.split("\n"));
    }
    /** Remembers that {@code packageName} was just opened from Still. */
    static void opened(Context context, String packageName) {
        prefs(context).edit().putString(KEY, String.join("\n", remember(recent(context), packageName))).apply();
    }
    static List<String> remember(List<String> recent, String packageName) {
        List<String> next = new ArrayList<>(); next.add(packageName);
        for (String p : recent) if (!p.equals(packageName) && next.size() < RECENT) next.add(p);
        return next;
    }
    private static SharedPreferences prefs(Context context) { return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
