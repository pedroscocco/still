package dev.still.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.Normalizer;
import java.util.*;

/**
 * The apps suggested under the composer as you type: naive name matching over the cached app list, never the model
 * or the PackageManager. A name that starts with the text comes first, then one with a word that starts with it
 * ("castle" finds "Climbing Castle"), then one that has it anywhere (from two letters). Case and accents don't count.
 * Among equals, the apps opened most recently from Still come first.
 */
final class AppMatch {
    private AppMatch() {}

    static final int RECENT = 20;
    private static final String PREFS = "app_recent", KEY = "packages";

    /** Up to {@code limit} apps for {@code text}, best first; empty when there's no text or nothing matches. */
    static List<Actions.App> match(List<Actions.App> apps, String text, int limit, List<String> recent) {
        String q = fold(text == null ? "" : text.replaceFirst("(?i)^\\s*open\\s+", "")).trim();
        if (q.isEmpty() || limit <= 0) return List.of();
        String compactQ = compact(q);
        List<Object[]> found = new ArrayList<>(); // {app, tier, recency, at, order}
        for (int i = 0; i < apps.size(); i++) {
            Actions.App app = apps.get(i); String name = fold(app.label());
            int tier, at = -1;
            if (name.startsWith(q)) { tier = 0; at = 0; }
            else if ((at = wordStart(name, q)) >= 0) tier = 1;
            else if (q.length() >= 2 && (at = name.indexOf(q)) >= 0) tier = 2;
            else if (compactQ.length() >= 2 && (at = compact(name).indexOf(compactQ)) >= 0) tier = at == 0 ? 1 : 2; // "whats app" finds WhatsApp.
            else continue;
            int seen = recent == null ? -1 : recent.indexOf(app.packageName());
            found.add(new Object[]{app, tier, seen < 0 ? Integer.MAX_VALUE : seen, at, i});
        }
        found.sort(Comparator.<Object[]>comparingInt(r -> (int) r[1]).thenComparingInt(r -> (int) r[2]).thenComparingInt(r -> (int) r[3]).thenComparingInt(r -> (int) r[4]));
        List<Actions.App> out = new ArrayList<>();
        for (Object[] r : found) { if (out.size() == limit) break; out.add((Actions.App) r[0]); }
        return out;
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
