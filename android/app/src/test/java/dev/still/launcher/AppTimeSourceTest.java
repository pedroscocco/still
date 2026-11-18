package dev.still.launcher;

import static org.junit.Assert.*;

import android.app.usage.UsageEvents;
import java.util.*;
import org.junit.Test;

public class AppTimeSourceTest {
    static final int RESUMED = UsageEvents.Event.ACTIVITY_RESUMED, PAUSED = UsageEvents.Event.ACTIVITY_PAUSED,
        SCREEN_OFF = UsageEvents.Event.SCREEN_NON_INTERACTIVE, SHUTDOWN = UsageEvents.Event.DEVICE_SHUTDOWN;
    static final String BOOK = "com.example.book", DUO = "com.duolingo";
    static final long M = 60_000, FROM = 0, TO = 24 * 60 * M;

    static AppTimeSource.Event ev(long minute, int type, String pkg, String cls) { return new AppTimeSource.Event(minute * M, type, pkg, cls); }
    static AppTimeSource.Event ev(long minute, int type, String pkg) { return ev(minute, type, pkg, "Main"); }
    static AppTimeSource.Event ev(long minute, int type) { return ev(minute, type, null, null); }

    static int minutes(String pkg, long from, long to, long windowEnd, AppTimeSource.Event... events) {
        Map<String, List<long[]>> spans = AppTimeSource.foreground(List.of(events), Set.of(BOOK, DUO), FROM, windowEnd);
        return AppTimeSource.minutes(spans.getOrDefault(pkg, List.of()), from, to);
    }
    static int today(String pkg, AppTimeSource.Event... events) { return minutes(pkg, FROM, TO, TO, events); }

    @Test public void pairsResumeAndPause() {
        assertEquals(15, today(BOOK, ev(60, RESUMED, BOOK), ev(70, PAUSED, BOOK), ev(100, RESUMED, BOOK), ev(105, PAUSED, BOOK)));
    }

    @Test public void countsOnlyTheChosenApp() {
        assertEquals(0, today(DUO, ev(60, RESUMED, BOOK), ev(70, PAUSED, BOOK)));
        assertEquals(0, today("other", ev(60, RESUMED, "other"), ev(70, PAUSED, "other")));
    }

    @Test public void wholeMinutesRoundDown() {
        var spans = AppTimeSource.foreground(List.of(new AppTimeSource.Event(0, RESUMED, BOOK, "A"), new AppTimeSource.Event(119_999, PAUSED, BOOK, "A")), Set.of(BOOK), FROM, TO);
        assertEquals(1, AppTimeSource.minutes(spans.get(BOOK), FROM, TO));
    }

    @Test public void overlappingActivitiesOfOneAppCountOnce() {
        // Lesson resumes before the menu pauses; the app stays in the foreground from 10 to 30.
        assertEquals(20, today(DUO, ev(10, RESUMED, DUO, "Menu"), ev(20, RESUMED, DUO, "Lesson"), ev(21, PAUSED, DUO, "Menu"), ev(30, PAUSED, DUO, "Lesson")));
    }

    @Test public void stillOpenRunsToNow() {
        long now = 500;
        assertEquals(20, minutes(BOOK, FROM, TO, now * M, ev(480, RESUMED, BOOK)));
    }

    @Test public void openedBeforeTheWindowCountsFromItsStart() {
        assertEquals(31, today(BOOK, ev(30, PAUSED, BOOK), ev(40, RESUMED, BOOK), ev(41, PAUSED, BOOK)));
    }

    @Test public void screenOffEndsTheSpan() {
        assertEquals(5, today(BOOK, ev(10, RESUMED, BOOK), ev(15, SCREEN_OFF), ev(200, PAUSED, BOOK)));
        assertEquals(5, today(BOOK, ev(10, RESUMED, BOOK), ev(15, SHUTDOWN)));
    }

    @Test public void strayPauseAfterAKnownCloseIsIgnored() {
        assertEquals(10, today(BOOK, ev(10, RESUMED, BOOK), ev(20, PAUSED, BOOK), ev(25, PAUSED, BOOK)));
    }

    @Test public void splitsAcrossMidnight() {
        long midnight = 24 * 60;
        var spans = AppTimeSource.foreground(List.of(ev(midnight - 10, RESUMED, BOOK), ev(midnight + 25, PAUSED, BOOK)), Set.of(BOOK), FROM, 2 * TO);
        assertEquals(10, AppTimeSource.minutes(spans.get(BOOK), FROM, TO));
        assertEquals(25, AppTimeSource.minutes(spans.get(BOOK), TO, 2 * TO));
    }

    @Test public void twoAppsInterleaved() {
        AppTimeSource.Event[] e = {ev(0, RESUMED, BOOK), ev(10, PAUSED, BOOK), ev(10, RESUMED, DUO), ev(25, PAUSED, DUO), ev(25, RESUMED, BOOK), ev(27, PAUSED, BOOK)};
        assertEquals(12, today(BOOK, e)); assertEquals(15, today(DUO, e));
    }

    @Test public void nothingIsZero() { assertEquals(0, today(BOOK)); }
}
