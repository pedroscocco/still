package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import org.junit.Test;

public class FocusSourceTest {
    static final ZoneId ZONE = ZoneId.of("Europe/Lisbon");
    static final long MIN = 60_000, LEN = 25 * MIN;
    static long at(int day, int hour, int minute, int second) { return ZonedDateTime.of(2026, 11, day, hour, minute, second, 0, ZONE).toInstant().toEpochMilli(); }

    @Test public void completedSessionCountsItsLength() {
        long start = at(18, 9, 0, 0);
        assertEquals(25, FocusSource.counted(start, start + LEN, LEN));
        assertEquals(25, FocusSource.counted(start, start + LEN + 40 * MIN, LEN)); // Settled late (alarm lost): never more than its length.
    }

    @Test public void stoppedEarlyCountsWholeMinutes() {
        long start = at(18, 9, 0, 0);
        assertEquals(0, FocusSource.counted(start, start + 59_999, LEN));
        assertEquals(1, FocusSource.counted(start, start + MIN, LEN));
        assertEquals(12, FocusSource.counted(start, start + 12 * MIN + 59_000, LEN));
        assertEquals(0, FocusSource.counted(start, start - 5 * MIN, LEN)); // The clock moved back.
    }

    @Test public void minutesLandOnTheDayTheyWereSpent() {
        assertEquals(Map.of(LocalDate.of(2026, 11, 18), 25), FocusSource.byDay(at(18, 9, 0, 0), 25, ZONE));
        Map<LocalDate, Integer> split = FocusSource.byDay(at(18, 23, 50, 0), 25, ZONE);
        assertEquals(10, (int) split.get(LocalDate.of(2026, 11, 18)));
        assertEquals(15, (int) split.get(LocalDate.of(2026, 11, 19)));
        Map<LocalDate, Integer> late = FocusSource.byDay(at(18, 23, 59, 30), 2, ZONE); // A minute begun before midnight is that day's.
        assertEquals(1, (int) late.get(LocalDate.of(2026, 11, 18))); assertEquals(1, (int) late.get(LocalDate.of(2026, 11, 19)));
        assertTrue(FocusSource.byDay(at(18, 9, 0, 0), 0, ZONE).isEmpty());
    }

    @Test public void ledgerAddsUpPerHabitAndDay() {
        HabitsTest.MapStore store = new HabitsTest.MapStore(); FocusSource.Ledger ledger = new FocusSource.Ledger(store);
        LocalDate day = LocalDate.now();
        assertEquals(0, ledger.minutes(day, "a"));
        assertEquals(Map.of(day, 25), ledger.add("a", Map.of(day, 25)));
        assertEquals(Map.of(day, 37), ledger.add("a", Map.of(day, 12)));
        ledger.add("b", Map.of(day, 5));
        assertEquals(37, ledger.minutes(day, "a")); assertEquals(5, ledger.minutes(day, "b"));
        assertTrue(ledger.add("a", Map.of(day, 0)).isEmpty()); // Nothing counted, nothing written.
        assertEquals(37, new FocusSource.Ledger(store).minutes(day, "a")); // Survives a restart.
        store.put("day:" + day.minusDays(Habits.KEEP_DAYS + 5), "{\"a\":3}"); ledger.add("a", Map.of(day, 1));
        assertNull(store.get("day:" + day.minusDays(Habits.KEEP_DAYS + 5))); // Old days are dropped, as Habits does.
        store.put("day:" + day.minusDays(1), "not json"); assertEquals(0, ledger.minutes(day.minusDays(1), "a"));
    }

    @Test public void clockReadsRoundedUp() {
        assertEquals("25:00", FocusActivity.clock(LEN));
        assertEquals("24:59", FocusActivity.clock(LEN - 1000));
        assertEquals("0:01", FocusActivity.clock(1));
        assertEquals("0:00", FocusActivity.clock(0));
    }
}
