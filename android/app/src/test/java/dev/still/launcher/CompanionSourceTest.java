package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;

public class CompanionSourceTest {
    static final LocalDate TODAY = LocalDate.of(2026, 11, 18), YESTERDAY = TODAY.minusDays(1);
    static final Habit PAGES = Habit.create("Pages", Habit.Kind.WEBHOOK, 20, "pages", YESTERDAY);
    static final Habit PUSHUPS = Habit.create("Push-ups", Habit.Kind.WEBHOOK, 50, "Push-Ups", YESTERDAY);
    static final Habit COMMITS = Habit.create("Ship", Habit.Kind.GITHUB_COMMITS, 3, null, YESTERDAY);

    static List<String> reported(String json, Habit... habits) throws Exception {
        List<String> out = new ArrayList<>();
        String problem = CompanionSource.apply(new JSONObject(json), List.of(habits), (h, day, value) -> out.add(h.name + " " + day + " " + value));
        if (problem != null) out.add("problem: " + problem);
        return out;
    }

    @Test public void asksForTodayAndYesterdayInThePhonesZone() {
        assertEquals("/v1/habits?days=2026-11-17,2026-11-18&tz=Europe%2FLisbon&keys=pages,push-ups&github=1",
            CompanionSource.query(List.of(PAGES, PUSHUPS, COMMITS), TODAY, "Europe/Lisbon"));
        assertEquals("/v1/habits?days=2026-11-17,2026-11-18&tz=UTC&github=1", CompanionSource.query(List.of(COMMITS), TODAY, "UTC"));
    }

    @Test public void reportsEachHabitsValuesForTheDaysAsked() throws Exception {
        assertEquals(List.of("Pages 2026-11-17 31", "Pages 2026-11-18 12", "Ship 2026-11-17 0", "Ship 2026-11-18 4"),
            reported("{\"days\":[\"2026-11-17\",\"2026-11-18\"],\"values\":{\"pages\":{\"2026-11-18\":12,\"2026-11-17\":31,\"2026-11-10\":5}},"
                + "\"github\":{\"counts\":{\"2026-11-17\":0,\"2026-11-18\":4}}}", PAGES, PUSHUPS, COMMITS));
    }

    @Test public void skipsMissingOddOrNegativeValues() throws Exception {
        assertEquals(List.of(), reported("{\"days\":[\"2026-11-18\",\"nope\"],\"values\":{\"pages\":{\"2026-11-18\":\"12\"},\"push-ups\":{\"2026-11-18\":-3}}}", PAGES, PUSHUPS));
        assertEquals(List.of(), reported("{}", PAGES, COMMITS));
    }

    @Test public void passesOnGitHubsProblem() throws Exception {
        assertEquals(List.of("problem: Run “gh auth login” on the Mac."),
            reported("{\"days\":[\"2026-11-18\"],\"values\":{},\"github\":{\"error\":\"Run “gh auth login” on the Mac.\"}}", COMMITS));
        assertEquals(List.of("problem: GitHub isn’t counting"), reported("{\"days\":[\"2026-11-18\"],\"github\":{}}", COMMITS));
    }

    @Test public void scriptSecretMatchesTheCompanion() {
        // Same vector as backend/test/habits.test.mjs.
        assertEquals("701c4d71f9282968447c50a43ef8310a77f68ff604ea66608e61143b1c79badd", CompanionSource.scriptSecret("test-only-token-01234567890123456789", "pages"));
    }

    @Test public void curlLineSetsTheKey() {
        assertEquals("curl -sS https://mac.tail.ts.net:8444/v1/habits/value -H 'Authorization: Bearer abc' -H 'Content-Type: application/json' -d '{\"key\":\"pages\",\"value\":12}'",
            CompanionSource.curlLine("https://mac.tail.ts.net:8444", "abc", "pages"));
    }

    @Test public void keysComeFromNamesAndAreValidated() {
        assertEquals("pages-read", CompanionSource.slug("  Pages read! "));
        assertEquals("count", CompanionSource.slug("📚"));
        assertEquals(40, CompanionSource.slug("x".repeat(80)).length());
        assertEquals("push-ups", PUSHUPS.app);
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Pages", Habit.Kind.WEBHOOK, 5, "../etc", TODAY));
        assertThrows(IllegalArgumentException.class, () -> Habit.create("Pages", Habit.Kind.WEBHOOK, 5, "", TODAY));
        assertNull(COMMITS.app); assertEquals("3 commits", COMMITS.targetText()); assertEquals("20", PAGES.targetText());
        assertTrue(PAGES.measuresDifferently(PAGES.edited("Pages", Habit.Kind.WEBHOOK, 20, "books")));
        Habit back = Habit.fromJson(PAGES.toJson()); assertEquals(PAGES, back);
    }
}
