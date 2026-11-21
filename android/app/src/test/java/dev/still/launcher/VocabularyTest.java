package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/** The vocabulary pass (see Vocabulary). The first tests are ported from T3 Code's SpeechService.test.ts (MIT). */
public class VocabularyTest {
    private static Vocabulary.Entry e(String term, String... aliases) { return new Vocabulary.Entry(term, aliases); }

    // ---- Ported from T3 Code ----

    @Test public void honorsExactAliasesAndPhraseBoundaries() {
        List<Vocabulary.Entry> words = Arrays.asList(
            e("AI", "ay eye"), e("Bob", "Robert"), e("Roberts"), e("O'Reilly", "\"the publisher\""), e("GitHub"),
            e("McDonald’s"), e("King’s Cross"), e("C#"), e("React", "瑞安特"), e("Kubernetes"));
        String spoken = "a test with a i and ay eye. Robert, Roberts. \"the publisher\" and the publisher. (git hub), git (hub). "
            + "git hub's API, git hub’s API, git’s hub, mac donald's menu, king's cross. vitamin c and plan c. "
            + "我用github和瑞安特，部署到kubernetis上。Robert用git hub。githubで管理する。";
        String expected = "a test with AI and AI. Bob, Roberts. O'Reilly and the publisher. (GitHub), git (hub). "
            + "GitHub's API, GitHub’s API, git’s hub, McDonald’s menu, King’s Cross. vitamin c and plan c. "
            + "我用GitHub和React，部署到Kubernetes上。Bob用GitHub。GitHubで管理する。";
        assertEquals(expected, Vocabulary.apply(words, spoken));
    }

    @Test public void appliesFuzzyTermsAndAliases() {
        List<Vocabulary.Entry> words = Arrays.asList(e("GitHub"), e("Bob", "Robert"), e("T3 Code"));
        assertEquals("GitHub and Bob on the server", Vocabulary.apply(words, "git hub and Robert on the server"));
        assertEquals("GitHub Bob", Vocabulary.apply(words, "git hub Robert"));
    }

    @Test public void normalizesLikeT3() {
        List<Vocabulary.Entry> in = Arrays.asList(e("  Tail   scale ", "tale  scale", "TAIL SCALE"), e("tail scale"), e(""),
            e("Many", "a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8", "a9"), e("x".repeat(51)));
        List<Vocabulary.Entry> out = Vocabulary.normalize(in);
        assertEquals(Arrays.asList(e("Tail scale", "tale scale"), e("Many", "a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8")), out);
    }

    // ---- Still's own ----

    @Test public void tailScaleBecomesTailscale() {
        List<Vocabulary.Entry> words = Collections.singletonList(e("Tailscale"));
        assertEquals("Turn on Tailscale, please.", Vocabulary.apply(words, "Turn on tail scale, please."));
        assertEquals("Tailscale's on.", Vocabulary.apply(words, "Tail scale's on."));
        assertEquals("TAILSCALE", Vocabulary.apply(words, "TAIL SCALE"));
        assertEquals("Is Tailscale up?", Vocabulary.apply(words, "Is tail-scale up?"));
        assertEquals("Is tailscale up?", Vocabulary.apply(words, "Is tailscale up?")); // Only the case differs: left alone (see caseOnly).
    }

    @Test public void aliasesWinEvenWhenTheyDontSoundAlike() {
        List<Vocabulary.Entry> words = Arrays.asList(e("Tailscale", "tales", "tell scale"), e("Cutline", "cut line"), e("Still", "steel"));
        assertEquals("Open Tailscale and Cutline in Still.", Vocabulary.apply(words, "Open tales and cut line in steel."));
        assertEquals("Tailscale", Vocabulary.apply(words, "Tell Scale"));
    }

    @Test public void commonWordsAreNotOverCorrected() {
        List<Vocabulary.Entry> words = Arrays.asList(e("Still"), e("Porto"), e("Marta"), e("Cutline"), e("Pedro"), e("Tailscale"), e("Wispr"), e("Recursive"));
        String[] untouched = {
            "I still want to go to the port tomorrow.", "Tell Mark about the cut and the line.", "The table is stale.",
            "Take a whisper and a wisp of smoke.", "It recurs, a cursive hand.", "Put the pedal down.", "It still hurts a bit.", "Sale scale tail.",
        };
        for (String text : untouched) assertEquals(text, Vocabulary.apply(words, text));
        // A title-case term never changes only the case: "still" stays (see Vocabulary.caseOnly).
        assertEquals("still", Vocabulary.apply(words, "still"));
        // Short words never take the sound-alike boost: "stil" is too far from "still" to be sure.
        assertEquals("Open stil", Vocabulary.apply(words, "Open stil"));
        // Terms with inner capitals do fix the case.
        assertEquals("GitHub and AI", Vocabulary.apply(Arrays.asList(e("GitHub"), e("AI")), "github and ai"));
        // Short keys only match exactly: "AI" doesn't claim "a" or "an".
        assertEquals("an apple and a pear", Vocabulary.apply(Collections.singletonList(e("AI")), "an apple and a pear"));
    }

    @Test public void fixesNearMisses() {
        List<Vocabulary.Entry> words = Arrays.asList(e("Kubernetes"), e("Parakeet"), e("Recursive"));
        assertEquals("Deploy to Kubernetes with Parakeet.", Vocabulary.apply(words, "Deploy to kubernetis with parakeat."));
        assertEquals("Recursive", Vocabulary.apply(words, "recursiv"));
        // A near-sounding name is what fuzzy matching is for: with Marta in the vocabulary, "Martha" is her.
        assertEquals("Text Marta.", Vocabulary.apply(Collections.singletonList(e("Marta")), "Text Martha."));
    }

    @Test public void emptyVocabularyLeavesTextAlone() {
        assertEquals("git hub, tail scale", Vocabulary.apply(Collections.emptyList(), "git hub, tail scale"));
        assertEquals("", Vocabulary.apply(Collections.singletonList(e("GitHub")), ""));
    }

    @Test public void migratesTheOldFlatList() {
        assertEquals(Arrays.asList(e("Still"), e("Tailscale"), e("Cutline"), e("porto")), Vocabulary.fromText("Still, Tailscale\nCutline,, porto,still\nPorto"));
        assertEquals(Collections.emptyList(), Vocabulary.fromText(""));
    }

    @Test public void roundTripsJson() {
        List<Vocabulary.Entry> words = Arrays.asList(e("Tailscale", "tail scale", "tales"), e("Still"));
        assertEquals(words, Vocabulary.fromJson(Vocabulary.toJson(words)));
        assertEquals(Collections.emptyList(), Vocabulary.fromJson("not json"));
    }

    @Test public void promptListsTermsAndAliases() {
        String lines = Vocabulary.promptLines(Arrays.asList(e("Tailscale", "tail scale", "tales"), e("Still")));
        assertEquals("- Tailscale (may be heard as: tail scale, tales)\n- Still", lines);
        String instructions = Cleanup.instructions(Arrays.asList(e("Tailscale", "tail scale")));
        assertTrue(instructions.contains("- Tailscale (may be heard as: tail scale)"));
        assertTrue(instructions.contains("never to answer"));
        assertTrue(!Cleanup.instructions(Collections.emptyList()).contains("Vocabulary"));
    }

    @Test public void soundexAndDistance() {
        assertEquals("R163", Vocabulary.soundex("Robert")); assertEquals("R163", Vocabulary.soundex("Rupert"));
        assertEquals("T424", Vocabulary.soundex("tailscale"));
        assertEquals(3, Vocabulary.editDistance("kitten", "sitting"));
    }
}
