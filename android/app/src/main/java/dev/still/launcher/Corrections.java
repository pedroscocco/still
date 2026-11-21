package dev.still.launcher;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Learned corrections (VocaPhone's idea, written fresh): in the fields Still owns (the assistant composer and the
 * report note) the words dictated in are remembered exactly as they landed (after the vocabulary pass and clean-up),
 * and compared with the text that's actually sent. A spelling-level fix of one to three words ("tail scale" →
 * "Tailscale", "Porto" → "Portugal") becomes a "heard → corrected" pair; rewordings, additions and deletions are
 * ignored. Once the same pair has been seen twice, the composer or report note offers to add it to the vocabulary
 * ({@link Vocabulary}) as an alias. "Not now" means that pair is never offered again.
 *
 * <p>Pairs stay on the phone, in the {@code learnedCorrections} pref, at most {@link #MAX_PAIRS} (the least recently
 * seen are dropped). Words are never logged: diagnostics count offers, adds and dismissals only.
 */
final class Corrections {
    static final String PREF = "learnedCorrections";
    static final int MAX_PAIRS = 50, MAX_WORDS = 3, OFFER_AFTER = 2, SHOWN_MAX = 3;
    /** A correction is at most this far from what was heard: edit distance over the longer key's length (letters and digits only). */
    static final double MAX_DISTANCE = 0.4;
    /** Diffs bigger than this (after trimming what's the same at both ends) are skipped: a long rewrite isn't a spelling fix. */
    private static final int MAX_CELLS = 400_000;

    /** What was heard, as the vocabulary would match it (lowercase words), and how it should be written. */
    static final class Pair {
        final String heard, term;
        Pair(String heard, String term) { this.heard = heard; this.term = term; }
        @Override public boolean equals(Object o) { return o instanceof Pair p && p.heard.equals(heard) && p.term.equals(term); }
        @Override public int hashCode() { return Objects.hash(heard, term); }
        @Override public String toString() { return heard + " → " + term; }
    }

    // ---- Pure: from what was dictated and what was sent, the corrections ----

    /** The words of {@code text} for comparing: surrounding punctuation stripped (inner apostrophes and hyphens kept). */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>(); if (text == null) return out;
        for (String raw : text.trim().split("[\\s\\p{Z}]+")) { String bare = bare(raw); if (!bare.isEmpty()) out.add(bare); }
        return out;
    }
    /** "“Tailscale,”" → "Tailscale"; "(it's)" → "it's"; "—" → "". */
    static String bare(String raw) {
        int start = 0, end = raw.length();
        while (start < end && !letterOrDigit(raw.codePointAt(start))) start += Character.charCount(raw.codePointAt(start));
        while (end > start && !letterOrDigit(raw.codePointBefore(end))) end -= Character.charCount(raw.codePointBefore(end));
        return raw.substring(start, end);
    }
    private static boolean letterOrDigit(int cp) { return Character.isLetterOrDigit(cp); }

    /**
     * The spelling-level corrections from a dictated span (as it landed in the field) to the sent text, each at most
     * once. Words typed around the span (before, after, or other dictations) are ignored; so are rewordings,
     * additions and deletions, and changes of only case or punctuation (except a case fix like "github" → "GitHub").
     */
    static List<Pair> pairs(String dictated, String sent) {
        List<String> a = words(dictated), b = words(sent); List<Pair> out = new ArrayList<>();
        if (a.isEmpty() || b.isEmpty()) return out;
        for (Hunk h : hunks(a, b)) {
            Pair p = h.a0 + 1 == h.a1 && h.b0 + 1 == h.b1 && h.recased ? pair(a.subList(h.a0, h.a1), b.subList(h.b0, h.b1)) : best(h, a, b);
            if (p != null && !out.contains(p)) out.add(p);
        }
        return out;
    }

    /** A run of dictated words [a0, a1) replaced by sent words [b0, b1); open on a side when no kept word bounds it there. */
    private record Hunk(int a0, int a1, int b0, int b1, boolean openStart, boolean openEnd, boolean recased) {}

    /**
     * Word-level diff (longest common subsequence, after trimming what's equal at both ends). Words equal but for case
     * are kept words; each is also returned as a one-word hunk ({@code recased}), so "github" → "GitHub" is still seen.
     */
    private static List<Hunk> hunks(List<String> a, List<String> b) {
        List<Hunk> out = new ArrayList<>();
        int pre = 0; while (pre < a.size() && pre < b.size() && same(a.get(pre), b.get(pre))) { recased(a, b, pre, pre, out); pre++; }
        int suf = 0; while (suf < a.size() - pre && suf < b.size() - pre && same(a.get(a.size() - 1 - suf), b.get(b.size() - 1 - suf))) { recased(a, b, a.size() - 1 - suf, b.size() - 1 - suf, out); suf++; }
        int n = a.size() - pre - suf, m = b.size() - pre - suf;
        if (n == 0) return out; // Every dictated word is still there: only additions.
        if ((long) (n + 1) * (m + 1) > MAX_CELLS) return out;
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) for (int j = m - 1; j >= 0; j--)
            lcs[i][j] = same(a.get(pre + i), b.get(pre + j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
        int i = 0, j = 0, startI = -1, startJ = -1;
        while (i < n || j < m) {
            if (i < n && j < m && same(a.get(pre + i), b.get(pre + j)) && lcs[i][j] == lcs[i + 1][j + 1] + 1) {
                if (startI >= 0) { out.add(hunk(startI, i, startJ, j, pre, a.size())); startI = -1; }
                recased(a, b, pre + i, pre + j, out); i++; j++;
            } else {
                if (startI < 0) { startI = i; startJ = j; }
                if (j < m && (i == n || lcs[i][j + 1] >= lcs[i + 1][j])) j++; else i++;
            }
        }
        if (startI >= 0) out.add(hunk(startI, n, startJ, m, pre, a.size()));
        return out;
    }
    private static Hunk hunk(int i0, int i1, int j0, int j1, int pre, int aSize) {
        return new Hunk(pre + i0, pre + i1, pre + j0, pre + j1, pre + i0 == 0, pre + i1 == aSize, false);
    }
    private static boolean same(String x, String y) { return x.equalsIgnoreCase(y); }
    private static void recased(List<String> a, List<String> b, int i, int j, List<Hunk> out) {
        if (!a.get(i).equals(b.get(j))) out.add(new Hunk(i, i + 1, j, j + 1, false, false, true));
    }

    /**
     * The correction a hunk holds, if any. Bounded by kept words on both sides, the whole replacement is the correction.
     * At an open end, typed words may run on into it, so the closest run of sent words next to the bounded side (or
     * anywhere, when open on both) is tried.
     */
    private static Pair best(Hunk h, List<String> a, List<String> b) {
        int heardCount = h.a1 - h.a0, sentCount = h.b1 - h.b0;
        if (heardCount < 1 || heardCount > MAX_WORDS || sentCount < 1) return null; // A deletion, addition or long rewording.
        List<String> heard = a.subList(h.a0, h.a1);
        if (!h.openStart && !h.openEnd) return sentCount <= MAX_WORDS ? pair(heard, b.subList(h.b0, h.b1)) : null;
        Pair best = null; double bestScore = Double.MAX_VALUE; int bestLength = 0;
        for (int from = h.b0; from < h.b1; from++) for (int to = from + 1; to <= Math.min(h.b1, from + MAX_WORDS); to++) {
            if (!h.openStart && from != h.b0) continue; // Bounded before: the correction starts right after the kept word.
            if (!h.openEnd && to != h.b1) continue;     // Bounded after: it ends right before it.
            List<String> run = b.subList(from, to); Pair p = pair(heard, run); if (p == null) continue;
            double score = distance(key(heard), key(run));
            if (score < bestScore || (score == bestScore && run.size() < bestLength)) { best = p; bestScore = score; bestLength = run.size(); }
        }
        return best;
    }

    /** Whether {@code fixed} is a spelling-level correction of {@code heard}, and the pair if so. */
    static Pair pair(List<String> heard, List<String> fixed) {
        if (heard.isEmpty() || fixed.isEmpty() || heard.size() > MAX_WORDS || fixed.size() > MAX_WORDS) return null;
        List<String> h = new ArrayList<>(heard), f = new ArrayList<>(fixed);
        possessives(h, f);
        String hk = key(h), fk = key(f);
        if (hk.isEmpty() || fk.length() < 2) return null;
        if (hk.equals(fk)) {
            // The same letters: a fix of spacing ("tail scale" → "Tailscale") counts; of case only, just an inner capital ("github" → "GitHub").
            if (h.size() == f.size() && (String.join(" ", h).equals(String.join(" ", f)) || !innerCapital(f))) return null;
        } else if (distance(hk, fk) >= MAX_DISTANCE && !extends1(h, f, hk, fk)) return null;
        if (common(h) && common(f)) return null; // Ordinary words both sides ("then" → "than", "Tuesday" → "Thursday"): an edit, not a name.
        if (h.size() == 1 && hk.length() <= 3) return null; // A short alias ("the", "car") would rewrite that word everywhere.
        return new Pair(String.join(" ", h).toLowerCase(Locale.ROOT), String.join(" ", f));
    }

    /** Both end in 's: compare without it. Only the fix does: "tail scales" → "Tailscale's" is "tail scale" → "Tailscale". */
    private static void possessives(List<String> h, List<String> f) {
        int hl = h.size() - 1, fl = f.size() - 1; String hw = h.get(hl), fw = f.get(fl);
        boolean hp = possessive(hw), fp = possessive(fw);
        if (hp && fp) { h.set(hl, hw.substring(0, hw.length() - 2)); f.set(fl, fw.substring(0, fw.length() - 2)); }
        else if (fp && !hw.contains("'") && !hw.contains("’") && hw.toLowerCase(Locale.ROOT).endsWith("s") && hw.length() > 1) { h.set(hl, hw.substring(0, hw.length() - 1)); f.set(fl, fw.substring(0, fw.length() - 2)); }
        else if (hp && !fw.contains("'") && !fw.contains("’") && fw.toLowerCase(Locale.ROOT).endsWith("s") && fw.length() > 1) { h.set(hl, hw.substring(0, hw.length() - 2)); f.set(fl, fw.substring(0, fw.length() - 1)); }
        if (h.get(hl).isEmpty()) h.remove(hl);
        if (f.get(fl).isEmpty()) f.remove(fl);
    }
    private static boolean possessive(String w) { return w.length() > 2 && (w.endsWith("'s") || w.endsWith("’s") || w.endsWith("'S") || w.endsWith("’S")); }

    /**
     * One word that the fix completes or shortens, sharing at least its first 4 letters and half of the longer word
     * ("Porto" → "Portugal", "Josh" → "Joshua").
     */
    private static boolean extends1(List<String> h, List<String> f, String hk, String fk) {
        if (h.size() != 1 || f.size() != 1) return false;
        int k = 0; while (k < hk.length() && k < fk.length() && hk.charAt(k) == fk.charAt(k)) k++;
        return k >= 4 && k * 2 >= Math.max(hk.length(), fk.length());
    }
    /** A capital after a lowercase letter inside a word: "GitHub", "iPhone", "McDonald". */
    private static boolean innerCapital(List<String> words) {
        for (String w : words) for (int k = 1; k < w.length(); k++) if (Character.isUpperCase(w.charAt(k)) && Character.isLowerCase(w.charAt(k - 1))) return true;
        return false;
    }
    private static String key(List<String> words) { return Vocabulary.matchKey(String.join("", words)); }
    static double distance(String left, String right) {
        int longest = Math.max(left.length(), right.length());
        return longest == 0 ? 0 : (double) Vocabulary.editDistance(left, right) / longest;
    }
    private static boolean common(List<String> words) {
        if (words.isEmpty()) return false;
        for (String w : words) if (!COMMON.contains(w.toLowerCase(Locale.ROOT).replace('’', '\''))) return false;
        return true;
    }
    /** Everyday English words, days and months: a vocabulary term made only of these would rewrite ordinary speech. */
    static final Set<String> COMMON = new HashSet<>(Arrays.asList((
        "a an the and or but if so as at by for from in into of off on onto out over to up with without about above after again against all "
        + "also am any are aren't around away back be because been before being below between both can can't cannot could couldn't did didn't "
        + "do does doesn't doing don't down during each even ever every few first get gets getting go goes going gone good got had hadn't has hasn't "
        + "have haven't having he he'd he'll he's her here here's hers herself him himself his how how's i i'd i'll i'm i've is isn't it it's its itself "
        + "just know last let let's like little long look made make many may me might more most much must mustn't my myself new next no nor not now "
        + "old once one only other ought our ours ourselves own part people put right said same say see she she'd she'll she's should shouldn't "
        + "since some still such take tell than that that's their theirs them themselves then there there's these they they'd they'll they're they've "
        + "thing things think this those though through time too two three four five six seven eight nine ten under until upon us use very want was "
        + "wasn't way we we'd we'll we're we've well were weren't what what's when when's where where's which while who who's whom why why's will "
        + "won't work would wouldn't yes yet you you'd you'll you're you've your yours yourself yourselves day days week weeks year years today "
        + "tomorrow yesterday tonight morning evening night hour hours minute minutes ok okay yeah please thanks thank hi hello hey "
        + "monday tuesday wednesday thursday friday saturday sunday january february march april june july august september october "
        + "november december there're where'd anyone anything everyone everything someone something nothing nobody every any one "
        + "maybe really already always never sometimes often here's lot lots big small great bad better best worse worst "
        + "write wrote right rite read red reed sea see meet meat know no new knew two too to for four fore by buy bye "
        + "accept except affect effect lose loose quiet quite whether weather then than were where we're wear peace piece").split("\\s+")));

    // ---- On the phone: storing pairs and offering them ----

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("still", 0); }

    /** A stored pair: how often it was seen, when last, how often the offer showed, and whether it was answered. */
    static final class Seen {
        final Pair pair; int count, shown; long at; boolean done;
        Seen(Pair pair, int count, long at, int shown, boolean done) { this.pair = pair; this.count = count; this.at = at; this.shown = shown; this.done = done; }
    }
    static List<Seen> load(String json) {
        List<Seen> out = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json == null ? "[]" : json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i); if (o == null) continue;
                String heard = o.optString("heard", ""), term = o.optString("term", "");
                if (!heard.isEmpty() && !term.isEmpty()) out.add(new Seen(new Pair(heard, term), o.optInt("count", 1), o.optLong("at", 0), o.optInt("shown", 0), o.optBoolean("done", false)));
            }
        } catch (org.json.JSONException | RuntimeException ignored) {}
        return out;
    }
    static String save(List<Seen> seen) {
        JSONArray array = new JSONArray();
        try { for (Seen s : seen) array.put(new JSONObject().put("heard", s.pair.heard).put("term", s.pair.term).put("count", s.count).put("at", s.at).put("shown", s.shown).put("done", s.done)); }
        catch (org.json.JSONException ignored) {}
        return array.toString();
    }
    /** Counts each pair once more (once per send), newest last; keeps the {@link #MAX_PAIRS} most recently seen. */
    static List<Seen> record(List<Seen> seen, List<Pair> pairs, long now) {
        Map<Pair, Seen> byPair = new LinkedHashMap<>(); for (Seen s : seen) byPair.put(s.pair, s);
        for (Pair p : pairs) {
            Seen s = byPair.remove(p);
            if (s == null) s = new Seen(p, 0, now, 0, false);
            s.count++; s.at = now; byPair.put(p, s); // Moves it to the end: the most recently seen.
        }
        List<Seen> out = new ArrayList<>(byPair.values());
        out.sort((l, r) -> Long.compare(l.at, r.at));
        return out.size() > MAX_PAIRS ? new ArrayList<>(out.subList(out.size() - MAX_PAIRS, out.size())) : out;
    }
    /** The pair to offer: seen at least twice, never answered, and not already written so by the vocabulary. Most recent first. */
    static Seen offer(List<Seen> seen, List<Vocabulary.Entry> vocabulary) {
        for (int i = seen.size() - 1; i >= 0; i--) {
            Seen s = seen.get(i);
            if (s.done || s.count < OFFER_AFTER) continue;
            if (Vocabulary.apply(vocabulary, s.pair.heard).equals(s.pair.term)) continue; // The vocabulary already writes it so.
            return s;
        }
        return null;
    }
    /** The vocabulary with {@code pair} added: the heard words as an alias of the term (made a new term when it isn't one yet). */
    static List<Vocabulary.Entry> added(List<Vocabulary.Entry> vocabulary, Pair pair) {
        List<Vocabulary.Entry> out = new ArrayList<>(); boolean found = false;
        for (Vocabulary.Entry e : vocabulary) {
            if (!found && e.term.equalsIgnoreCase(pair.term)) {
                found = true; List<String> aliases = new ArrayList<>(e.aliases);
                boolean has = false; for (String a : aliases) if (a.equalsIgnoreCase(pair.heard)) has = true;
                if (!has && !pair.heard.equalsIgnoreCase(e.term)) {
                    if (aliases.size() >= Vocabulary.MAX_ALIASES) aliases.remove(0); // Full: the oldest alias makes room.
                    aliases.add(pair.heard);
                }
                out.add(new Vocabulary.Entry(e.term, aliases));
            } else out.add(e);
        }
        if (!found) out.add(new Vocabulary.Entry(pair.term, pair.heard));
        return out;
    }

    /**
     * After a send from the composer or a report: compares each dictated span with the sent text and remembers the
     * pairs. Never throws, never logs words.
     */
    static void learn(Context c, List<String> dictated, String sent) {
        if (dictated == null || dictated.isEmpty() || sent == null) return;
        try {
            Set<Pair> found = new java.util.LinkedHashSet<>();
            for (String span : dictated) found.addAll(pairs(span, sent));
            if (found.isEmpty()) return;
            synchronized (Corrections.class) {
                List<Seen> seen = record(load(prefs(c).getString(PREF, "[]")), new ArrayList<>(found), System.currentTimeMillis());
                prefs(c).edit().putString(PREF, save(seen)).apply();
            }
            Diagnostics.action("correction_seen", found.size() + " pairs");
        } catch (RuntimeException e) { Diagnostics.error("corrections", e.getClass().getSimpleName()); }
    }
    /** The pair to offer now, or null; counts the showing (an offer shown {@link #SHOWN_MAX} times unanswered is let go). */
    static Pair offer(Context c) {
        try {
            synchronized (Corrections.class) {
                List<Seen> seen = load(prefs(c).getString(PREF, "[]"));
                Seen s = offer(seen, Vocabulary.entries(c)); if (s == null) return null;
                s.shown++; if (s.shown >= SHOWN_MAX) s.done = true; // The last showing: unanswered, it isn't offered again.
                prefs(c).edit().putString(PREF, save(seen)).apply();
                Diagnostics.action("correction_offer", "shown " + s.shown);
                return s.pair;
            }
        } catch (RuntimeException e) { Diagnostics.error("corrections", e.getClass().getSimpleName()); return null; }
    }
    /** Add: the vocabulary gets the alias. Not now: never offered again. Either way the pair is answered. */
    static void answer(Context c, Pair pair, boolean add) {
        synchronized (Corrections.class) {
            List<Seen> seen = load(prefs(c).getString(PREF, "[]"));
            for (Seen s : seen) if (s.pair.equals(pair)) s.done = true;
            prefs(c).edit().putString(PREF, save(seen)).apply();
        }
        if (add) Vocabulary.save(c, added(Vocabulary.entries(c), pair));
        Diagnostics.action(add ? "correction_added" : "correction_dismissed", "");
    }
}
