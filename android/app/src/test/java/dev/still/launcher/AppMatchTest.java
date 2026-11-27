package dev.still.launcher;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

/** App suggestions under the composer: which names match the typed text, and in what order. */
public class AppMatchTest {
    static Actions.App app(String label) { return new Actions.App(label, "pkg." + label.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""), "pkg/" + label); }
    static final List<Actions.App> APPS = List.of(app("Calendar"), app("Camera"), app("Chrome"), app("Climbing Castle"), app("Clock"),
        app("Google Maps"), app("Maps.me"), app("Newcastle Buses"), app("Café Rouge"), app("WhatsApp"), app("Spotify"));

    static List<String> names(String text) { return names(text, List.of()); }
    static List<String> names(String text, List<String> recent) {
        List<String> out = new ArrayList<>(); for (Actions.App a : AppMatch.match(APPS, text, 3, recent)) out.add(a.label()); return out;
    }

    @Test public void findsANameThatHasTheTextInTheMiddle() {
        assertEquals(List.of("Climbing Castle", "Newcastle Buses"), names("castle"));
        assertEquals(List.of("Climbing Castle", "Newcastle Buses"), names("CASTLE"));
    }

    @Test public void prefixThenWordStartThenMidWord() {
        assertEquals(List.of("Maps.me", "Google Maps"), names("maps"));
        assertEquals(List.of("Climbing Castle", "Newcastle Buses"), names("cast"));
        assertEquals(List.of("Calendar", "Camera", "Café Rouge"), names("ca")); // Prefixes fill the three before "Climbing Castle".
    }

    @Test public void ignoresCaseAndAccents() {
        assertEquals(List.of("Café Rouge"), names("cafe"));
        assertEquals(List.of("Café Rouge"), names("CAFÉ r"));
        assertEquals(List.of("Calendar"), names("cälendar"));
    }

    @Test public void atMostThreeAndOnlyWhatMatches() {
        assertEquals(3, names("c").size());
        assertEquals(List.of(), names(""));
        assertEquals(List.of(), names("   "));
        assertEquals(List.of(), names(null));
        assertEquals(List.of(), names("zzz"));
        assertEquals(List.of(), AppMatch.match(APPS, "ca", 0, List.of()));
    }

    @Test public void oneLetterMatchesOnlyNameOrWordStarts() {
        assertEquals(List.of("Spotify"), names("s")); // Not "Climbing Castle", "WhatsApp" or "Maps.me" for their inner s.
        assertEquals(List.of("Maps.me", "Google Maps"), names("m"));
    }

    @Test public void openPrefixAndMissingSpacesAreForgiven() {
        assertEquals(List.of("Spotify"), names("open spot"));
        assertEquals(List.of("WhatsApp"), names("whats app"));
        assertEquals(List.of("Google Maps"), names("googlemaps"));
    }

    @Test public void recentlyOpenedFirstAmongEquals() {
        assertEquals(List.of("Camera", "Calendar", "Café Rouge"), names("ca", List.of("pkg.camera")));
        // Recency never lifts a weaker match over a stronger one.
        assertEquals(List.of("Climbing Castle", "Newcastle Buses"), names("castle", List.of("pkg.newcastlebuses")));
        assertEquals(List.of("Maps.me", "Google Maps"), names("maps", List.of("pkg.googlemaps")));
        assertEquals(List.of("Clock", "Calendar"), names("c", List.of("pkg.clock", "pkg.calendar")).subList(0, 2));
    }

    @Test public void rememberKeepsTheMostRecentFirstWithoutRepeats() {
        assertEquals(List.of("b", "a"), AppMatch.remember(List.of("a", "b"), "b"));
        assertEquals(List.of("c", "a", "b"), AppMatch.remember(List.of("a", "b"), "c"));
        List<String> many = new ArrayList<>(); for (int i = 0; i < 30; i++) many.add("p" + i);
        List<String> kept = AppMatch.remember(many, "new");
        assertEquals(AppMatch.RECENT, kept.size()); assertEquals("new", kept.get(0)); assertEquals("p0", kept.get(1));
    }

    // ---- Close matches: a slip of the thumb ----

    static final List<Actions.App> PHONE = List.of(app("Calendar"), app("Camera"), app("Chrome"), app("Clock"), app("Contacts"), app("Drive"),
        app("Files"), app("Gmail"), app("Google"), app("Google Maps"), app("Maps"), app("Messages"), app("Phone"), app("Photos"), app("Play Store"),
        app("Settings"), app("Signal"), app("Slack"), app("Spotify"), app("Strava"), app("Uber"), app("WhatsApp"), app("YouTube"), app("Weather"));
    static List<String> phone(String text) { return phone(text, 5); }
    static List<String> phone(String text, int limit) {
        List<String> out = new ArrayList<>(); for (Actions.App a : AppMatch.match(PHONE, text, limit, List.of())) out.add(a.label()); return out;
    }
    static boolean close(String text) { return AppMatch.find(PHONE, text, 5, List.of()).close(); }

    @Test public void aNeighbouringKeyFindsTheApp() {
        assertEquals("Spotify", phone("apo").get(0)); // A for S.
        assertTrue(close("apo"));
        assertEquals("Spotify", phone("spotigy").get(0));
        assertEquals("Slack", phone("slsck").get(0));
    }

    @Test public void exactMatchesStillWin() {
        assertEquals(List.of("Spotify"), phone("spo"));
        assertFalse(close("spo"));
        assertEquals(List.of("Settings", "Signal", "Slack", "Spotify", "Strava"), phone("s")); // Unchanged: prefixes, no slips for one letter.
        assertEquals(List.of("Phone", "Photos"), phone("ph")); // Unchanged: two letters never slip.
        assertEquals(List.of("Maps", "Google Maps"), phone("maps"));
        assertEquals(List.of("Play Store"), phone("store"));
    }

    @Test public void missingExtraAndSwappedLetters() {
        assertEquals("WhatsApp", phone("whatsap").get(0)); // A prefix, so exact.
        assertEquals(List.of("WhatsApp"), phone("watsapp")); // Missing h.
        assertEquals(List.of("Chrome"), phone("chrmoe")); // Swapped.
        assertEquals(List.of("Settings"), phone("settigns"));
        assertEquals(List.of("Calendar"), phone("callendar")); // Extra l.
        assertEquals("Messages", phone("mesages").get(0));
        assertEquals(List.of("Google Maps"), phone("google mpas")); // At a word start.
        assertEquals("Play Store", phone("stroe").get(0));
    }

    @Test public void closeMatchesOnlyTopUpAFewAndNeverOutrankExact() {
        assertTrue(phone("apo").size() <= AppMatch.FEW);
        assertTrue(phone("zzzzzz").isEmpty());
        // "cam" matches Camera exactly; slips may join below it but never above.
        assertEquals("Camera", phone("cam").get(0));
        // While something matches exactly, only one cheap slip joins it: "spo" doesn't bring in "Play Store" (p for t isn't a neighbour).
        assertFalse(phone("spo").contains("Play Store"));
        // Long lists (All apps) still get at most a few close matches.
        assertTrue(AppMatch.match(PHONE, "apo", Integer.MAX_VALUE, List.of()).size() <= AppMatch.FEW);
    }

    @Test public void noAbsurdMatches() {
        for (String q : List.of("xyz", "qqq", "zzz", "kkkk", "brkfst", "jjjjjjj", "1234", "vvv")) assertEquals(q, List.of(), phone(q));
        assertFalse(phone("apo").contains("Maps")); // Two changes for three letters.
        assertFalse(phone("chrmoe").contains("Camera"));
        assertFalse(phone("settigns").contains("Signal"));
    }

    @Test public void keyboardNeighbours() {
        assertTrue(AppMatch.neighbours('a', 's')); assertTrue(AppMatch.neighbours('s', 'w')); assertTrue(AppMatch.neighbours('s', 'z'));
        assertTrue(AppMatch.neighbours('o', 'p')); assertTrue(AppMatch.neighbours('b', 'g')); assertTrue(AppMatch.neighbours('m', 'k'));
        assertFalse(AppMatch.neighbours('a', 'd')); assertFalse(AppMatch.neighbours('q', 'p')); assertFalse(AppMatch.neighbours('p', 't')); assertFalse(AppMatch.neighbours('a', 'a'));
    }

    @Test public void fastEnoughForEveryKeystroke() {
        List<Actions.App> many = new ArrayList<>(PHONE); Random r = new Random(7);
        for (int i = 0; i < 400; i++) { StringBuilder b = new StringBuilder(); for (int w = 0; w < 1 + r.nextInt(3); w++) { if (w > 0) b.append(' '); for (int k = 0; k < 3 + r.nextInt(8); k++) b.append((char) ('a' + r.nextInt(26))); } many.add(app(b.toString())); }
        for (int warm = 0; warm < 20; warm++) AppMatch.match(many, "settigns", 5, List.of());
        long t = System.nanoTime(); for (int k = 0; k < 50; k++) AppMatch.match(many, "settigns", 5, List.of());
        long perKeystroke = (System.nanoTime() - t) / 50 / 1_000_000;
        assertTrue("took " + perKeystroke + " ms", perKeystroke < 8);
    }
}
