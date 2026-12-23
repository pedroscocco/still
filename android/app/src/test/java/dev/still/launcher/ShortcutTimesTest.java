package dev.still.launcher;

import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;

public class ShortcutTimesTest {
    static final ShortcutTimes.Schedule WORK = new ShortcutTimes.Schedule(new BlockWhen.Window(BlockWhen.WEEKDAYS, 9 * 60 + 30, 17 * 60 + 30), true);
    static final ShortcutTimes.Schedule WORK_ON_HOLIDAYS = new ShortcutTimes.Schedule(WORK.window(), false);
    /** Fridays 22:00 to Saturday 02:00. */
    static final ShortcutTimes.Schedule FRIDAY_NIGHT = new ShortcutTimes.Schedule(new BlockWhen.Window(1 << 4, 22 * 60, 2 * 60), true);
    static LocalDateTime at(int y, int mo, int d, int h, int mi) { return LocalDateTime.of(y, mo, d, h, mi); }

    @Test public void weekdayWindowEdges() {
        // Wednesday 2027-01-13.
        assertFalse(WORK.shows(at(2027, 1, 13, 9, 29)));
        assertTrue(WORK.shows(at(2027, 1, 13, 9, 30)));
        assertTrue(WORK.shows(at(2027, 1, 13, 17, 29)));
        assertFalse(WORK.shows(at(2027, 1, 13, 17, 30)));
        // Saturday and Sunday.
        assertFalse(WORK.shows(at(2027, 1, 16, 12, 0)));
        assertFalse(WORK.shows(at(2027, 1, 17, 12, 0)));
        // Seconds don't matter: 09:29:59 is still before.
        assertFalse(WORK.shows(at(2027, 1, 13, 9, 29).withSecond(59)));
    }

    @Test public void bankHolidaysHideOnlyWhenAsked() {
        LocalDateTime goodFriday = at(2027, 3, 26, 12, 0), easterMonday = at(2027, 3, 29, 12, 0), boxingDaySubstitute = at(2026, 12, 28, 12, 0);
        assertFalse(WORK.shows(goodFriday)); assertFalse(WORK.shows(easterMonday)); assertFalse(WORK.shows(boxingDaySubstitute));
        assertTrue(WORK_ON_HOLIDAYS.shows(goodFriday)); assertTrue(WORK_ON_HOLIDAYS.shows(boxingDaySubstitute));
        assertTrue(WORK.shows(at(2027, 3, 30, 12, 0))); // The Tuesday after is an ordinary day.
    }

    @Test public void outsideTheBundledYearsEveryDayIsOrdinary() {
        assertTrue(BankHolidays.is(LocalDate.of(2026, 12, 25)));
        assertFalse(BankHolidays.is(LocalDate.of(2030, 12, 25)));
        assertTrue(WORK.shows(at(2030, 12, 25, 12, 0))); // A Wednesday: shown, since the list doesn't know 2030.
        assertTrue(WORK.shows(at(2025, 12, 25, 12, 0)));
    }

    @Test public void bundledListIsWellFormed() {
        Set<LocalDate> seen = new HashSet<>(); LocalDate last = null;
        for (String s : BankHolidays.ENGLAND_AND_WALES) {
            LocalDate d = LocalDate.parse(s);
            assertTrue(s, seen.add(d));
            assertTrue(s + " in order", last == null || d.isAfter(last)); last = d;
            assertTrue(s + " a weekday", d.getDayOfWeek().getValue() <= 5);
            assertTrue(s, d.getYear() >= BankHolidays.FIRST_YEAR && d.getYear() <= BankHolidays.LAST_YEAR);
        }
        for (int y = BankHolidays.FIRST_YEAR; y <= BankHolidays.LAST_YEAR; y++) { int year = y;
            assertEquals("eight in " + y, 8, seen.stream().filter(d -> d.getYear() == year).count()); }
    }

    @Test public void windowPastMidnightBelongsToTheDayItOpened() {
        // Friday 2027-01-15 22:00 to Saturday 02:00.
        assertFalse(FRIDAY_NIGHT.shows(at(2027, 1, 15, 21, 59)));
        assertTrue(FRIDAY_NIGHT.shows(at(2027, 1, 15, 22, 0)));
        assertTrue(FRIDAY_NIGHT.shows(at(2027, 1, 16, 1, 59)));
        assertFalse(FRIDAY_NIGHT.shows(at(2027, 1, 16, 2, 0)));
        assertFalse(FRIDAY_NIGHT.shows(at(2027, 1, 16, 22, 30))); // Saturday night isn't chosen.
        assertFalse(FRIDAY_NIGHT.shows(at(2027, 1, 15, 1, 0))); // Thursday night isn't either.
        // Good Friday 2027: hidden all night, including past midnight into an ordinary Saturday.
        assertFalse(FRIDAY_NIGHT.shows(at(2027, 3, 26, 23, 0)));
        assertFalse(FRIDAY_NIGHT.shows(at(2027, 3, 27, 1, 0)));
    }

    @Test public void nextEdge() {
        // Wednesday morning: shows at 9:30, hides at 17:30.
        assertEquals(at(2027, 1, 13, 9, 30), WORK.nextEdge(at(2027, 1, 13, 8, 0)));
        assertEquals(at(2027, 1, 13, 17, 30), WORK.nextEdge(at(2027, 1, 13, 9, 30)));
        assertEquals(at(2027, 1, 13, 17, 30), WORK.nextEdge(at(2027, 1, 13, 17, 29).withSecond(30)));
        // Friday evening: next is Monday.
        assertEquals(at(2027, 1, 18, 9, 30), WORK.nextEdge(at(2027, 1, 15, 18, 0)));
        // Christmas 2026: Friday 25th and Monday 28th are holidays, so after Thursday the 24th it's Tuesday the 29th.
        assertEquals(at(2026, 12, 29, 9, 30), WORK.nextEdge(at(2026, 12, 24, 17, 30)));
        // Past midnight.
        assertEquals(at(2027, 1, 16, 2, 0), FRIDAY_NIGHT.nextEdge(at(2027, 1, 15, 23, 0)));
        // All day every day without holidays never changes; with them, it changes at midnight.
        ShortcutTimes.Schedule always = new ShortcutTimes.Schedule(new BlockWhen.Window(BlockWhen.EVERY_DAY, 0, BlockWhen.DAY_MINUTES), false);
        assertNull(always.nextEdge(at(2027, 1, 13, 12, 0)));
        ShortcutTimes.Schedule notHolidays = new ShortcutTimes.Schedule(always.window(), true);
        assertEquals(at(2027, 3, 26, 0, 0), notHolidays.nextEdge(at(2027, 3, 25, 12, 0)));
        assertEquals(at(2027, 3, 27, 0, 0), notHolidays.nextEdge(at(2027, 3, 26, 12, 0)));
    }

    @Test public void shownKeepsOrderAndUnscheduledApps() {
        Actions.App slack = new Actions.App("Slack", "com.slack", "com.slack/.Main"), maps = new Actions.App("Maps", "com.maps", "com.maps/.Main");
        Map<String, ShortcutTimes.Schedule> times = Map.of("com.slack", WORK);
        assertEquals(List.of(slack, maps), ShortcutTimes.shown(List.of(slack, maps), times, at(2027, 1, 13, 10, 0)));
        assertEquals(List.of(maps), ShortcutTimes.shown(List.of(slack, maps), times, at(2027, 1, 13, 18, 0)));
        assertEquals(at(2027, 1, 14, 9, 30), ShortcutTimes.nextEdge(List.of(slack, maps), times, at(2027, 1, 13, 18, 0)));
        assertNull(ShortcutTimes.nextEdge(List.of(maps), times, at(2027, 1, 13, 18, 0)));
    }

    @Test public void delayFollowsThePhonesClockThroughDst() {
        ZoneId london = ZoneId.of("Europe/London");
        // Clocks go forward at 01:00 on Sunday 2027-03-28: midnight to 09:30 is 8½ hours, not 9½.
        ZonedDateTime midnight = ZonedDateTime.of(2027, 3, 28, 0, 0, 0, 0, london);
        assertEquals(Duration.ofMinutes(8 * 60 + 30).toMillis() + 500, ShortcutTimes.delay(midnight, at(2027, 3, 28, 9, 30)));
        // Clocks go back at 02:00 on Sunday 2027-10-31: midnight to 09:30 is 10½ hours.
        ZonedDateTime autumn = ZonedDateTime.of(2027, 10, 31, 0, 0, 0, 0, london);
        assertEquals(Duration.ofMinutes(10 * 60 + 30).toMillis() + 500, ShortcutTimes.delay(autumn, at(2027, 10, 31, 9, 30)));
        // A time the clock skips (01:30 that spring morning) is taken as 02:30 summer time, 1½ hours after midnight.
        assertEquals(Duration.ofMinutes(90).toMillis() + 500, ShortcutTimes.delay(midnight, at(2027, 3, 28, 1, 30)));
        // Never less than a second, even for an edge just passed.
        assertEquals(1000, ShortcutTimes.delay(midnight, at(2027, 3, 27, 23, 0)));
        // Wall-clock rules are the same in any zone: the schedule reads the phone's local time.
        assertTrue(WORK.shows(ZonedDateTime.of(2027, 7, 14, 10, 0, 0, 0, ZoneId.of("Asia/Tokyo")).toLocalDateTime()));
    }

    @Test public void jsonRoundTrip() throws Exception {
        JSONObject o = WORK.toJson();
        assertEquals(WORK, ShortcutTimes.Schedule.fromJson(new JSONObject(o.toString())));
        assertEquals(FRIDAY_NIGHT, ShortcutTimes.Schedule.fromJson(FRIDAY_NIGHT.toJson()));
        assertEquals("Weekdays 9:30–17:30, not on bank holidays", WORK.text());
        assertEquals("Weekdays 9:30–17:30", WORK_ON_HOLIDAYS.text());
    }
}
