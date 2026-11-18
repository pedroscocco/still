package dev.still.launcher;

import java.net.IDN;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Websites a block holds, by domain ("youtube.com" also holds m.youtube.com), and the browsers whose address bar the
 * accessibility watch may read to tell which site is in front. Pure, for tests. See docs/implementation.md#blocks.
 *
 * Inside Blocks a site stands where a package would: {@link #key} ("site:youtube.com") is what {@link Blocks#status},
 * {@link Blocks#isLockedNow} and the block screen are asked about, so habits, rules, conditions and unlocks work alike.
 */
final class Sites {
    private Sites() {}

    static final String PREFIX = "site:";

    /**
     * The address bar of each supported browser, by its view id. Only this one node is read, only its text, and only
     * while that browser is in front and some block lists sites. Chromium browsers (Chrome, Brave, Edge) share
     * Chromium's {@code url_bar}; Firefox's comes from Mozilla's Android Components toolbar; Samsung Internet has its own.
     */
    static final Map<String, String[]> URL_BARS = Map.of(
        "com.android.chrome", new String[]{"com.android.chrome:id/url_bar"},
        "com.brave.browser", new String[]{"com.brave.browser:id/url_bar"},
        "com.microsoft.emmx", new String[]{"com.microsoft.emmx:id/url_bar"},
        "org.mozilla.firefox", new String[]{"org.mozilla.firefox:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox:id/url_bar_title"},
        "com.sec.android.app.sbrowser", new String[]{"com.sec.android.app.sbrowser:id/location_bar_edit_text", "com.sec.android.app.sbrowser:id/url_bar_text"});

    static boolean browser(String pkg) { return pkg != null && URL_BARS.containsKey(pkg); }

    private static final Pattern LABEL = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");
    private static final Pattern TLD = Pattern.compile("[a-z]{2,63}|xn--[a-z0-9-]{1,59}");

    /**
     * The domain in what was typed or shown in an address bar: no scheme, user, port, path, query or "www.", lower
     * case ("https://www.YouTube.com/watch?v=1" → "youtube.com"). Null if it isn't a web address (a search, a word
     * with no dot, an IP address).
     */
    static String normalise(String typed) {
        if (typed == null) return null;
        String s = typed.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.contains(" ")) return null;
        int scheme = s.indexOf("://"); if (scheme >= 0) s = s.substring(scheme + 3);
        int end = s.length();
        for (char c : new char[]{'/', '?', '#'}) { int i = s.indexOf(c); if (i >= 0 && i < end) end = i; }
        s = s.substring(0, end);
        int at = s.lastIndexOf('@'); if (at >= 0) s = s.substring(at + 1);
        int colon = s.indexOf(':'); if (colon >= 0) s = s.substring(0, colon);
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (s.startsWith("www.")) s = s.substring(4);
        try { s = IDN.toASCII(s); } catch (IllegalArgumentException e) { return null; }
        if (s.length() > 253) return null;
        String[] labels = s.split("\\.", -1);
        if (labels.length < 2) return null;
        for (String l : labels) if (!LABEL.matcher(l).matches()) return null;
        return TLD.matcher(labels[labels.length - 1]).matches() ? s : null;
    }

    /** The listed domain {@code host} falls under (itself or a subdomain), most specific first; null if none. */
    static String match(String host, Collection<String> sites) {
        if (host == null) return null;
        String best = null;
        for (String d : sites) if ((host.equals(d) || host.endsWith("." + d)) && (best == null || d.length() > best.length())) best = d;
        return best;
    }

    /**
     * Why {@code site} can't join a block when {@code others} are in another block, or null if it can: the same
     * domain, a subdomain of one (decided by the most specific domain, so it would slip out of the other block), or a
     * parent of one. Pure, for tests.
     */
    static String clash(String site, Collection<String> others) {
        for (String o : others) {
            if (site.equals(o)) return site + " is already in another block.";
            if (site.endsWith("." + o)) return site + " is part of " + o + ", which is in another block.";
            if (o.endsWith("." + site)) return site + " includes " + o + ", which is in another block.";
        }
        return null;
    }

    /** What Blocks is asked about for a site: "site:youtube.com". */
    static String key(String domain) { return PREFIX + domain; }
    static boolean isKey(String key) { return key != null && key.startsWith(PREFIX); }
    /** The domain of a site key, or null for a package. */
    static String domainOf(String key) { return isKey(key) ? key.substring(PREFIX.length()) : null; }
}
