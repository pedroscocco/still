package dev.still.launcher;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Your dictation vocabulary: terms to spell right ("Tailscale"), each with up to 8 aliases it tends to be heard as
 * ("tail scale", "tales"), set in Settings › Dictation › Vocabulary. {@link #apply(Context, String)} is a deterministic,
 * offline correction pass that runs right after speech-to-text and again after the optional clean-up ({@link Cleanup}),
 * so it works with clean-up off or failing:
 * <ol>
 * <li>exact aliases (and the terms themselves) are rewritten to the term, whole words only, ignoring case;</li>
 * <li>then any 1–4-word run that is close to a term (edit distance, with a Soundex boost; threshold 0.18) becomes the
 * term, keeping the original's capitalised first letter or all-caps, and a trailing possessive ('s).</li>
 * </ol>
 * Keys shorter than 4 characters match only exactly, so common short words aren't over-corrected. Two additions to
 * T3's rules: the Soundex boost is limited ({@link #BOOST_MIN_LETTERS}), and a one-word term in plain title case ("Still", "Porto") never changes only the case of what was heard, so
 * the term "Still" fixes "stil" but leaves "I still want" alone ({@link #caseOnly}).
 *
 * <p>Ported from T3 Code's {@code apps/server/src/speech/customWords.ts} (makeSpeechTextCorrector and
 * normalizeSpeechCustomWords), https://github.com/pingdotgg/t3code, under its MIT licence:
 *
 * <pre>
 * MIT License
 *
 * Copyright (c) 2026 T3 Tools Inc.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 * </pre>
 */
final class Vocabulary {
    static final String PREF = "dictationWords", PREF_OLD = "dictationVocabulary";
    static final int MAX_TERMS = 100, MAX_ALIASES = 8, MAX_LENGTH = 50;
    static final double MATCH_THRESHOLD = 0.18;
    /**
     * Still's guard on T3's Soundex boost (which scores a sound-alike at 30% of its edit distance): it applies only when
     * both words have at least 5 letters and at most a quarter of the letters differ. Without it, the term "Porto"
     * claims "port" and "Wispr" claims "whisper". Real near misses ("kubernetis", "parakeat", "mac donald's") still match.
     */
    static final int BOOST_MIN_LETTERS = 5; static final double BOOST_MAX_DISTANCE = 0.25;

    /** A term to spell right, and what it tends to be heard as. */
    static final class Entry {
        final String term; final List<String> aliases;
        Entry(String term, List<String> aliases) { this.term = term; this.aliases = Collections.unmodifiableList(new ArrayList<>(aliases)); }
        Entry(String term, String... aliases) { this(term, Arrays.asList(aliases)); }
        @Override public boolean equals(Object o) { return o instanceof Entry && ((Entry) o).term.equals(term) && ((Entry) o).aliases.equals(aliases); }
        @Override public int hashCode() { return term.hashCode() * 31 + aliases.hashCode(); }
        @Override public String toString() { return term + aliases; }
    }

    // ---- On the phone ----

    private static String cachedJson; private static UnaryOperator<String> cached;

    /** The vocabulary pass on {@code text} (null-safe). Cheap enough for the main thread: the corrector is cached. */
    static String apply(Context c, String text) {
        if (text == null || text.isEmpty()) return text;
        try { return corrector(c).apply(text); }
        catch (RuntimeException | LinkageError e) { Diagnostics.error("vocabulary", e.getClass().getSimpleName()); return text; } // Never lose the words over a correction.
    }
    private static synchronized UnaryOperator<String> corrector(Context c) {
        String json = json(c);
        if (cached == null || !json.equals(cachedJson)) { cached = corrector(fromJson(json)); cachedJson = json; }
        return cached;
    }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("still", 0); }
    /** The stored list as JSON, migrating the old flat list (comma- or line-separated) to terms without aliases the first time. */
    private static String json(Context c) {
        android.content.SharedPreferences p = prefs(c);
        String json = p.getString(PREF, null);
        if (json != null) return json;
        json = toJson(fromText(p.getString(PREF_OLD, "")));
        p.edit().putString(PREF, json).apply(); // The old key stays, untouched, so an older build still reads it.
        return json;
    }
    static List<Entry> entries(Context c) { return fromJson(json(c)); }
    static void save(Context c, List<Entry> entries) { prefs(c).edit().putString(PREF, toJson(normalize(entries))).apply(); }

    // ---- Pure: storage ----

    /** The old Settings text ("Still, Tailscale\nCutline") as terms without aliases. */
    static List<Entry> fromText(String text) {
        List<Entry> out = new ArrayList<>();
        if (text != null) for (String word : text.split("[,\\n]")) out.add(new Entry(word));
        return normalize(out);
    }
    static String toJson(List<Entry> entries) {
        JSONArray array = new JSONArray();
        try { for (Entry e : entries) array.put(new JSONObject().put("term", e.term).put("aliases", new JSONArray(e.aliases))); }
        catch (org.json.JSONException ignored) {}
        return array.toString();
    }
    static List<Entry> fromJson(String json) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i); if (o == null) continue;
                JSONArray a = o.optJSONArray("aliases"); List<String> aliases = new ArrayList<>();
                if (a != null) for (int j = 0; j < a.length(); j++) aliases.add(a.optString(j, ""));
                out.add(new Entry(o.optString("term", ""), aliases));
            }
        } catch (org.json.JSONException | RuntimeException ignored) {}
        return normalize(out);
    }

    private static String normalizeWord(String word) { return word == null ? "" : word.replaceAll("\\s+", " ").trim(); }

    /** Collapses spaces; drops empty, over-long and repeated spellings (a term or alias is used once, ignoring case); at most 8 aliases and 100 terms. */
    static List<Entry> normalize(List<Entry> entries) {
        Set<String> seen = new HashSet<>(); List<Entry> out = new ArrayList<>();
        for (Entry entry : entries) {
            String preferred = normalizeWord(entry.term), key = preferred.toLowerCase(Locale.ROOT);
            if (preferred.isEmpty() || preferred.length() > MAX_LENGTH || seen.contains(key)) continue;
            seen.add(key);
            List<String> aliases = new ArrayList<>();
            for (String alias : entry.aliases) {
                String value = normalizeWord(alias), aliasKey = value.toLowerCase(Locale.ROOT);
                if (value.isEmpty() || value.length() > MAX_LENGTH || seen.contains(aliasKey)) continue;
                seen.add(aliasKey); aliases.add(value);
            }
            out.add(new Entry(preferred, aliases.subList(0, Math.min(MAX_ALIASES, aliases.size()))));
            if (out.size() == MAX_TERMS) break;
        }
        return out;
    }

    // ---- Pure: correction (T3 Code's makeSpeechTextCorrector) ----

    /** These scripts are written without spaces, so a neighbour in one of them still ends a word. */
    private static final String UNSPACED = "\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}";
    private static final String LETTER = "[\\p{L}\\p{M}\\p{N}&&[^" + UNSPACED + "]]";
    private static final String WORD_CHARACTER = "[\\p{L}\\p{M}\\p{N}\\p{Pc}&&[^" + UNSPACED + "]]";
    private static final Pattern TOKEN = Pattern.compile(LETTER + "(?:[^\\s\\p{Z}" + UNSPACED + "]*" + LETTER + ")?"); // \p{Z}: Unicode spaces, as JS \s; Android's ICU regex has no UNICODE_CHARACTER_CLASS.
    private static final Pattern WORDLIKE = Pattern.compile("[\\p{L}\\p{M}\\p{N}'’-]+");
    private static final Pattern JOINER = Pattern.compile("[\\t\\p{Zs}]+");
    private static final Pattern ASCII_KEY = Pattern.compile("[a-z0-9]+", Pattern.CASE_INSENSITIVE), ALPHA = Pattern.compile("[a-z]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern POSSESSIVE = Pattern.compile("['’]s$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern INNER_POSSESSIVE = Pattern.compile("['’]s(?=[\\s\\p{Z}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** {@code text} through the vocabulary {@code entries}. */
    static String apply(List<Entry> entries, String text) { return corrector(entries).apply(text); }

    /** Exact aliases and terms first; the text between them is fuzzy-matched against the terms. */
    static UnaryOperator<String> corrector(List<Entry> dictionary) {
        dictionary = normalize(dictionary);
        List<String> terms = new ArrayList<>(); for (Entry e : dictionary) terms.add(e.term);
        List<Key> keys = keys(terms);
        UnaryOperator<String> fuzzy = text -> fuzzy(text, keys);
        List<String[]> spellings = new ArrayList<>(); // {spelling, term}
        for (Entry e : dictionary) { spellings.add(new String[]{e.term, e.term}); for (String a : e.aliases) spellings.add(new String[]{a, e.term}); }
        if (spellings.isEmpty()) return fuzzy;
        spellings.sort((l, r) -> r[0].length() - l[0].length()); // Longest first, so "tail scale" wins over "tail".
        Map<String, String> lookup = new HashMap<>(); StringBuilder alternatives = new StringBuilder();
        for (String[] s : spellings) { lookup.put(s[0].toLowerCase(Locale.ROOT), s[1]); alternatives.append(alternatives.length() == 0 ? "" : "|").append(Pattern.quote(s[0])); }
        Pattern exact = Pattern.compile("(?<!" + WORD_CHARACTER + ")(?:" + alternatives + ")(?!" + WORD_CHARACTER + ")", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return text -> {
            if (text == null) return null;
            StringBuilder out = new StringBuilder(); int cursor = 0; Matcher m = exact.matcher(text);
            while (m.find()) {
                out.append(fuzzy.apply(text.substring(cursor, m.start())));
                String term = lookup.get(m.group().toLowerCase(Locale.ROOT));
                out.append(term != null && !caseOnly(m.group(), term) ? term : m.group()); cursor = m.end();
            }
            return out.append(fuzzy.apply(text.substring(cursor))).toString();
        };
    }

    private static final class Key { final String word, key; Key(String word, String key) { this.word = word; this.key = key; } }
    private static final class Match { final String word, suffix; final double score; final int count; Match(String word, double score, String suffix, int count) { this.word = word; this.score = score; this.suffix = suffix; this.count = count; } }

    private static boolean letterOrNumber(int cp) {
        if (Character.isLetter(cp)) return true;
        int type = Character.getType(cp);
        return type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }
    /** Letters and digits only, lowercased: "Git-Hub's" → "githubs". */
    static String matchKey(String value) {
        StringBuilder out = new StringBuilder();
        value.codePoints().filter(Vocabulary::letterOrNumber).forEach(out::appendCodePoint);
        return out.toString().toLowerCase(Locale.ROOT);
    }
    private static boolean asciiKey(String value) { return ASCII_KEY.matcher(value).matches(); }

    static String soundex(String value) {
        String upper = value.toUpperCase(Locale.ROOT);
        if (upper.isEmpty()) return "000";
        char first = upper.charAt(0); char previous = code(first); StringBuilder result = new StringBuilder().append(first);
        for (int i = 1; i < upper.length(); i++) { char next = code(upper.charAt(i)); if (next != '0' && next != previous) result.append(next); previous = next; }
        return (result + "000").substring(0, 4);
    }
    private static char code(char c) {
        if ("BFPV".indexOf(c) >= 0) return '1';
        if ("CGJKQSXZ".indexOf(c) >= 0) return '2';
        if ("DT".indexOf(c) >= 0) return '3';
        if (c == 'L') return '4';
        if ("MN".indexOf(c) >= 0) return '5';
        if (c == 'R') return '6';
        return '0';
    }

    static int editDistance(String left, String right) {
        int[] previous = new int[right.length() + 1];
        for (int i = 0; i <= right.length(); i++) previous[i] = i;
        for (int l = 0; l < left.length(); l++) {
            int[] current = new int[right.length() + 1]; current[0] = l + 1;
            for (int r = 0; r < right.length(); r++)
                current[r + 1] = Math.min(Math.min(current[r] + 1, previous[r + 1] + 1), previous[r] + (left.charAt(l) == right.charAt(r) ? 0 : 1));
            previous = current;
        }
        return previous[right.length()];
    }

    /** All caps stays all caps; a capitalised first letter stays capitalised; otherwise the term as written. */
    static String preserveCase(String original, String replacement) {
        int[] letters = original.codePoints().filter(Character::isLetter).toArray();
        if (letters.length == 0) return replacement;
        boolean allUpper = true; for (int cp : letters) if (cp != Character.toUpperCase(cp)) { allUpper = false; break; }
        if (allUpper) return replacement.toUpperCase(Locale.ROOT);
        if (letters[0] == Character.toUpperCase(letters[0]) && !replacement.isEmpty()) {
            int first = replacement.codePointAt(0);
            return new StringBuilder().appendCodePoint(Character.toUpperCase(first)).append(replacement.substring(Character.charCount(first))).toString();
        }
        return replacement;
    }

    private static List<Key> keys(List<String> words) {
        List<Key> out = new ArrayList<>();
        for (String word : words) {
            List<String> sources = new ArrayList<>(); sources.add(word);
            if (word.contains("&")) sources.add(word.replace("&", " and "));
            Set<String> keys = new LinkedHashSet<>();
            for (String source : sources) {
                String key = matchKey(source);
                // A term that loses its symbols to one letter (C# -> c) would claim every standalone letter.
                boolean lostSymbols = !key.equals(source.replaceAll("\\s+", "").toLowerCase(Locale.ROOT));
                if (!(key.length() < 2 && lostSymbols)) keys.add(key);
            }
            for (String key : keys) if (asciiKey(key)) out.add(new Key(word, key));
        }
        return out;
    }

    /**
     * Whether writing {@code term} for {@code heard} would only change its case, for a one-word term in plain title
     * case ("Still", "Porto"): those are often ordinary words too ("still"), so only a spelling fix rewrites them.
     * Terms with other capitals ("GitHub", "AI") still fix the case ("github" → "GitHub").
     */
    static boolean caseOnly(String heard, String term) {
        if (!heard.equalsIgnoreCase(term) || term.isEmpty() || term.codePoints().anyMatch(Character::isWhitespace)) return false;
        String lower = term.toLowerCase(Locale.ROOT); int first = lower.codePointAt(0);
        return term.equals(new StringBuilder().appendCodePoint(Character.toUpperCase(first)).append(lower.substring(Character.charCount(first))).toString());
    }

    private static int innerPossessives(String value) { int n = 0; Matcher m = INNER_POSSESSIVE.matcher(value); while (m.find()) n++; return n; }

    private static Match bestMatch(String phrase, List<Key> keys, int count) {
        String key = matchKey(phrase);
        Matcher p = POSSESSIVE.matcher(phrase); String suffix = p.find() ? p.group() : "";
        String stem = suffix.isEmpty() ? key : key.substring(0, Math.max(0, key.length() - 1));
        if (!asciiKey(stem) || stem.length() > MAX_LENGTH) return null;
        int inner = innerPossessives(phrase);
        Match best = null;
        for (Key custom : keys) {
            if (inner > 0 && inner > innerPossessives(custom.word)) continue;
            boolean keepSuffix = !suffix.isEmpty() && !POSSESSIVE.matcher(custom.word).find();
            String candidate = keepSuffix ? stem : key;
            if (Math.min(candidate.length(), custom.key.length()) < 4 && !candidate.equals(custom.key)) continue;
            int longest = Math.max(candidate.length(), custom.key.length());
            if (Math.abs(candidate.length() - custom.key.length()) > Math.max(longest * 0.25, 2)) continue;
            double distance = (double) editDistance(candidate, custom.key) / longest;
            boolean phonetic = ALPHA.matcher(candidate).matches() && ALPHA.matcher(custom.key).matches()
                && Math.min(candidate.length(), custom.key.length()) >= BOOST_MIN_LETTERS && distance <= BOOST_MAX_DISTANCE; // Still's guard, see BOOST_MIN_LETTERS.
            double score = phonetic && soundex(candidate).equals(soundex(custom.key)) ? distance * 0.3 : distance;
            if (score < MATCH_THRESHOLD && (best == null || score < best.score)) best = new Match(custom.word, score, keepSuffix ? suffix : "", count);
        }
        return best;
    }

    private static String fuzzy(String text, List<Key> keys) {
        if (keys.isEmpty() || text.isEmpty()) return text;
        // Leave surrounding punctuation in the source; only horizontal whitespace can join words.
        List<int[]> tokens = new ArrayList<>(); Matcher t = TOKEN.matcher(text);
        while (t.find()) if (WORDLIKE.matcher(t.group()).matches()) tokens.add(new int[]{t.start(), t.end()});
        StringBuilder out = new StringBuilder(); int cursor = 0;
        for (int index = 0; index < tokens.size();) {
            Match best = null;
            windows:
            for (int count = Math.min(4, tokens.size() - index); count >= 1; count--) {
                for (int k = index; k < index + count - 1; k++)
                    if (!JOINER.matcher(text.substring(tokens.get(k)[1], tokens.get(k + 1)[0])).matches()) continue windows;
                Match match = bestMatch(text.substring(tokens.get(index)[0], tokens.get(index + count - 1)[1]), keys, count);
                if (match != null && (best == null || match.score < best.score || (match.score == best.score && count < best.count))) best = match;
            }
            if (best == null) { index++; continue; }
            int[] first = tokens.get(index);
            String heard = text.substring(first[0], tokens.get(index + best.count - 1)[1]);
            if (caseOnly(heard.substring(0, heard.length() - best.suffix.length()), best.word)) { index += best.count; continue; }
            out.append(text, cursor, first[0]).append(preserveCase(text.substring(first[0], first[1]), best.word)).append(best.suffix);
            cursor = tokens.get(index + best.count - 1)[1];
            index += best.count;
        }
        return out.append(text.substring(cursor)).toString();
    }

    // ---- For the clean-up prompt ----

    /** One line per term: "Tailscale (may be heard as: tail scale, tales)". Empty when there's no vocabulary. */
    static String promptLines(List<Entry> entries) {
        StringBuilder out = new StringBuilder();
        for (Entry e : entries) {
            out.append("- ").append(e.term);
            if (!e.aliases.isEmpty()) out.append(" (may be heard as: ").append(String.join(", ", e.aliases)).append(")");
            out.append('\n');
        }
        return out.toString().trim();
    }
}
