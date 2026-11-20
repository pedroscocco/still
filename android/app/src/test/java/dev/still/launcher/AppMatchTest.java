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
}
