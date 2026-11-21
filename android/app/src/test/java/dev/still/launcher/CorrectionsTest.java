package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/** Learned corrections (see Corrections): the diff, the pairs it finds and doesn't, and how pairs are kept and offered. */
public class CorrectionsTest {
    private static String pairs(String dictated, String sent) { return Corrections.pairs(dictated, sent).toString(); }
    private static Corrections.Pair p(String heard, String term) { return new Corrections.Pair(heard, term); }

    // ---- What counts ----

    @Test public void spacingFix() { assertEquals("[tail scale → Tailscale]", pairs("Is tail scale down?", "Is Tailscale down?")); }
    @Test public void oneWordSpellingFix() { assertEquals("[porto → Portugal]", pairs("Flights to Porto next week", "Flights to Portugal next week")); }
    @Test public void threeWordsToOne() { assertEquals("[pair a keet → Parakeet]", pairs("the pair a keet model", "the Parakeet model")); }
    @Test public void nearMiss() { assertEquals("[kubernetis → Kubernetes]", pairs("deploy to kubernetis today", "deploy to Kubernetes today")); }
    @Test public void wholeSpanIsTheFix() { assertEquals("[tail scale → Tailscale]", pairs("tail scale", "Tailscale")); }
    @Test public void atTheStart() { assertEquals("[tail scale → Tailscale]", pairs("tail scale is down", "Tailscale is down")); }
    @Test public void atTheEnd() { assertEquals("[tail scale → Tailscale]", pairs("open tail scale", "Open Tailscale")); }
    @Test public void twoFixesInOneSpan() {
        assertEquals("[tail scale → Tailscale, kubernetis → Kubernetes]", pairs("tail scale and kubernetis are fine", "Tailscale and Kubernetes are fine"));
    }
    @Test public void sameFixTwiceInOneSendCountsOnce() { assertEquals("[tail scale → Tailscale]", pairs("tail scale or tail scale", "Tailscale or Tailscale")); }

    // ---- Casing ----

    @Test public void innerCapitalIsAFix() { assertEquals("[github → GitHub]", pairs("open github please", "open GitHub please")); }
    @Test public void caseOnlyIsNot() {
        assertEquals("[]", pairs("hello there", "Hello there"));
        assertEquals("[]", pairs("send it to porto", "send it to Porto"));
        assertEquals("[]", pairs("THIS IS LOUD", "this is loud"));
    }
    @Test public void innerCapitalWithPossessive() { assertEquals("[github → GitHub]", pairs("github's issues", "GitHub's issues")); }
    @Test public void prefixMustBeLongEnough() { assertEquals("[]", pairs("call Pat now", "call Patricia now")); assertEquals("[josh → Joshua]", pairs("ask Josh today", "ask Joshua today")); }
    @Test public void heardIsLowercasedTermKeepsItsCase() { assertEquals("[mac book → MacBook]", pairs("My Mac Book is slow", "My MacBook is slow")); }

    // ---- Punctuation ----

    @Test public void punctuationOnlyIsNot() {
        assertEquals("[]", pairs("Is it down", "Is it down?"));
        assertEquals("[]", pairs("well, I think so", "Well I think so."));
        assertEquals("[]", pairs("it's “fine”", "its fine"));
    }
    @Test public void punctuationAroundAFixIsIgnored() {
        assertEquals("[tail scale → Tailscale]", pairs("Is tail scale, down?", "Is “Tailscale” down?"));
        assertEquals("[tail scale → Tailscale]", pairs("check tail scale.", "check Tailscale!"));
    }
    @Test public void dashesAreNotWords() { assertEquals("[tail scale → Tailscale]", pairs("check — tail scale — now", "check — Tailscale — now")); }

    // ---- Possessives ----

    @Test public void possessiveOnBothSides() { assertEquals("[tail scale → Tailscale]", pairs("tail scale's settings", "Tailscale's settings")); }
    @Test public void possessiveAddedToAPluralHeard() { assertEquals("[tail scale → Tailscale]", pairs("tail scales settings", "Tailscale's settings")); }
    @Test public void curlyPossessive() { assertEquals("[kubernetis → Kubernetes]", pairs("kubernetis’s nodes", "Kubernetes’s nodes")); }
    @Test public void apostropheOnlyIsNot() {
        assertEquals("[]", pairs("Pedros phone", "Pedro's phone"));
        assertEquals("[]", pairs("Pedro's phone", "Pedros phone"));
    }

    // ---- Words typed around the dictation ----

    @Test public void typedBefore() { assertEquals("[tail scale → Tailscale]", pairs("tail scale is down", "Hey, Tailscale is down")); }
    @Test public void typedAfter() { assertEquals("[tail scale → Tailscale]", pairs("restart tail scale", "restart Tailscale and then the router")); }
    @Test public void typedAroundUntouched() { assertEquals("[]", pairs("is it down", "Hey is it down or not")); }
    @Test public void anotherSpanAlongside() { assertEquals("[tail scale → Tailscale]", pairs("restart tail scale", "Check the logs. Restart Tailscale")); }

    // ---- Not corrections ----

    @Test public void untouched() { assertEquals("[]", pairs("What's the weather in Porto?", "What's the weather in Porto?")); }
    @Test public void emptyEitherSide() { assertEquals("[]", pairs("", "something")); assertEquals("[]", pairs("something", "")); assertEquals("[]", pairs(null, "x")); }
    @Test public void deletion() {
        assertEquals("[]", pairs("call mum and tell her I'm late", "call mum"));
        assertEquals("[]", pairs("set a timer, no wait, an alarm", "set an alarm"));
    }
    @Test public void addition() { assertEquals("[]", pairs("call mum", "call mum and tell her I'm running ten minutes late")); }
    @Test public void rewording() {
        assertEquals("[]", pairs("set a timer for ten minutes", "remind me in a quarter of an hour"));
        assertEquals("[]", pairs("what's the weather like", "will it rain"));
    }
    @Test public void differentWord() {
        assertEquals("[]", pairs("book a table for two", "book a table for four"));
        assertEquals("[]", pairs("open the calendar", "open the calculator"));
        assertEquals("[]", pairs("message Anna", "message Pedro"));
    }
    @Test public void commonWordsBothSides() {
        assertEquals("[]", pairs("better then before", "better than before"));
        assertEquals("[]", pairs("meet on Tuesday", "meet on Thursday"));
        assertEquals("[]", pairs("put it over their", "put it over there"));
        assertEquals("[]", pairs("any one there", "anyone there"));
    }
    @Test public void shortHeardWord() {
        assertEquals("[]", pairs("drive the car home", "drive the cat home"));
        assertEquals("[]", pairs("ask Al", "ask Hal"));
    }
    @Test public void tooManyWords() { assertEquals("[]", pairs("the tail scale vee pee en thing is down", "the Tailscale VPN is down")); }
    @Test public void runOnTypedWordIsNotTheFix() { assertEquals("[]", pairs("tail scale is down", "really is down")); }
    @Test public void longRewriteSkippedCheaply() {
        StringBuilder a = new StringBuilder(), b = new StringBuilder();
        for (int i = 0; i < 1500; i++) { a.append("alpha").append(i).append(' '); b.append("beta").append(i).append(' '); }
        assertEquals("[]", pairs(a.toString(), b.toString()));
    }

    @Test public void pairChecksDirectly() {
        assertEquals(p("tail scale", "Tailscale"), Corrections.pair(Arrays.asList("tail", "scale"), Collections.singletonList("Tailscale")));
        assertNull(Corrections.pair(Collections.singletonList("cat"), Collections.singletonList("dog")));
        assertNull(Corrections.pair(Arrays.asList("a", "b", "c", "d"), Collections.singletonList("abcd")));
    }

    // ---- Keeping pairs ----

    @Test public void recordCountsAndRoundTrips() {
        List<Corrections.Seen> seen = Corrections.record(new ArrayList<>(), Collections.singletonList(p("tail scale", "Tailscale")), 1);
        seen = Corrections.record(Corrections.load(Corrections.save(seen)), Collections.singletonList(p("tail scale", "Tailscale")), 2);
        assertEquals(1, seen.size()); assertEquals(2, seen.get(0).count); assertEquals(2, seen.get(0).at);
    }
    @Test public void capDropsLeastRecentlySeen() {
        List<Corrections.Seen> seen = new ArrayList<>();
        for (int i = 0; i < Corrections.MAX_PAIRS + 5; i++) seen = Corrections.record(seen, Collections.singletonList(p("heard" + i, "Term" + i)), i);
        assertEquals(Corrections.MAX_PAIRS, seen.size()); assertEquals("heard5", seen.get(0).pair.heard);
        seen = Corrections.record(seen, Collections.singletonList(p("heard5", "Term5")), 1000); // Seen again: now the newest.
        assertEquals("heard6", seen.get(0).pair.heard); assertEquals("heard5", seen.get(seen.size() - 1).pair.heard);
    }
    @Test public void loadSurvivesJunk() { assertTrue(Corrections.load("not json").isEmpty()); assertTrue(Corrections.load(null).isEmpty()); }

    // ---- Offering ----

    @Test public void offeredOnlyAfterTwo() {
        List<Corrections.Seen> seen = Corrections.record(new ArrayList<>(), Collections.singletonList(p("tail scale", "Tailscale")), 1);
        assertNull(Corrections.offer(seen, Collections.emptyList()));
        seen = Corrections.record(seen, Collections.singletonList(p("tail scale", "Tailscale")), 2);
        assertEquals(p("tail scale", "Tailscale"), Corrections.offer(seen, Collections.emptyList()).pair);
    }
    @Test public void answeredNeverOfferedAgain() {
        List<Corrections.Seen> seen = Corrections.record(new ArrayList<>(), Arrays.asList(p("tail scale", "Tailscale")), 1);
        seen = Corrections.record(seen, Arrays.asList(p("tail scale", "Tailscale")), 2);
        seen.get(0).done = true;
        seen = Corrections.record(Corrections.load(Corrections.save(seen)), Arrays.asList(p("tail scale", "Tailscale")), 3);
        assertNull(Corrections.offer(seen, Collections.emptyList()));
    }
    @Test public void notOfferedWhenVocabularyAlreadyWritesIt() {
        List<Corrections.Seen> seen = Corrections.record(new ArrayList<>(), Arrays.asList(p("tail scale", "Tailscale")), 1);
        seen = Corrections.record(seen, Arrays.asList(p("tail scale", "Tailscale")), 2);
        assertNull(Corrections.offer(seen, Collections.singletonList(new Vocabulary.Entry("Tailscale", "tail scale"))));
    }
    @Test public void addMakesATermOrAnAlias() {
        assertEquals(Collections.singletonList(new Vocabulary.Entry("Tailscale", "tail scale")), Corrections.added(new ArrayList<>(), p("tail scale", "Tailscale")));
        assertEquals(Collections.singletonList(new Vocabulary.Entry("Tailscale", "tales", "tail scale")),
            Corrections.added(Collections.singletonList(new Vocabulary.Entry("Tailscale", "tales")), p("tail scale", "Tailscale")));
        assertEquals(Collections.singletonList(new Vocabulary.Entry("Tailscale", "tail scale")), // Already there: unchanged.
            Corrections.added(Collections.singletonList(new Vocabulary.Entry("Tailscale", "tail scale")), p("tail scale", "Tailscale")));
        List<Vocabulary.Entry> full = Collections.singletonList(new Vocabulary.Entry("Still", "a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8"));
        assertEquals(Arrays.asList("a2", "a3", "a4", "a5", "a6", "a7", "a8", "stil"), Corrections.added(full, p("stil", "Still")).get(0).aliases);
    }
    @Test public void addedAliasFixesItNextTime() {
        List<Vocabulary.Entry> v = Corrections.added(new ArrayList<>(), p("pair a keet", "Parakeet"));
        assertEquals("Is the Parakeet model loaded?", Vocabulary.apply(v, "Is the pair a keet model loaded?"));
    }
}
