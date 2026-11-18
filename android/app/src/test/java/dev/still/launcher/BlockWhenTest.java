package dev.still.launcher;

import static dev.still.launcher.BlockWhen.Answer.*;
import static org.junit.Assert.*;

import java.time.*;
import java.util.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

public class BlockWhenTest {
    static final BlockWhen.Window WORK = new BlockWhen.Window(BlockWhen.WEEKDAYS, 9 * 60, 18 * 60);
    static final BlockWhen.Window MORNING = new BlockWhen.Window(BlockWhen.EVERY_DAY, 0, 12 * 60);
    static final BlockWhen.Window FRIDAY_NIGHT = new BlockWhen.Window(1 << 4, 22 * 60, 2 * 60);
    static final BlockWhen.Place HOME = new BlockWhen.Place("home", "Home", 51.5000, -0.1000, 150);
    static final BlockWhen.Place WORKPLACE = new BlockWhen.Place("work", "Work", 51.5200, -0.0800, 150);
    static final BlockWhen.Device CAR = new BlockWhen.Device("AA:BB:CC:DD:EE:01", "Car"), BUDS = new BlockWhen.Device("aa:bb:cc:dd:ee:02", "Buds");
    static final LocalDate MONDAY = LocalDate.of(2026, 11, 16);

    BlockWhen.Fix[] fix; Map<String, Boolean> connected;
    BlockWhen.Sense sense;

    @Before public void setUp() {
        fix = new BlockWhen.Fix[1]; connected = new HashMap<>();
        sense = new BlockWhen.Sense() { public BlockWhen.Fix location() { return fix[0]; } public Boolean connected(String a) { return connected.get(a); } };
    }
    static BlockWhen hours(BlockWhen.Window... ws) { return BlockWhen.ALWAYS.withWindows(List.of(ws)); }
    static LocalDateTime at(LocalDate d, int h, int m) { return d.atTime(h, m); }
    static BlockWhen.Fix near(BlockWhen.Place p, double metresNorth, float accuracy) { return new BlockWhen.Fix(p.lat() + metresNorth / 111_195.0, p.lon(), accuracy); }

    @Test public void noConditionsAlwaysApply() {
        assertTrue(BlockWhen.ALWAYS.always());
        assertEquals(YES, BlockWhen.ALWAYS.evaluate(at(MONDAY, 3, 0), BlockWhen.Sense.NONE));
        assertEquals("", BlockWhen.ALWAYS.text());
        assertNull(BlockWhen.ALWAYS.nextEdge(at(MONDAY, 3, 0)));
    }

    @Test public void weekdayHours() {
        BlockWhen w = hours(WORK);
        assertEquals(NO, w.evaluate(at(MONDAY, 8, 59), sense));
        assertEquals(YES, w.evaluate(at(MONDAY, 9, 0), sense));
        assertEquals(YES, w.evaluate(at(MONDAY, 17, 59), sense));
        assertEquals("the end is exclusive", NO, w.evaluate(at(MONDAY, 18, 0), sense));
        assertEquals("Saturday", NO, w.evaluate(at(MONDAY.plusDays(5), 12, 0), sense));
        assertEquals("Weekdays 9–18", w.text());
        assertEquals("Every day until 12:00", hours(MORNING).text());
        assertEquals("Fri 22–2", hours(FRIDAY_NIGHT).text());
        assertEquals("Mon–Wed, Sat from 18:30", hours(new BlockWhen.Window(0b0100111, 18 * 60 + 30, 1440)).text());
        assertEquals("Weekends", hours(new BlockWhen.Window(BlockWhen.WEEKEND, 0, 1440)).text());
    }

    @Test public void windowsCrossingMidnightBelongToTheDayTheyStart() {
        BlockWhen w = hours(FRIDAY_NIGHT); LocalDate friday = MONDAY.plusDays(4);
        assertEquals(NO, w.evaluate(at(friday, 21, 59), sense));
        assertEquals(YES, w.evaluate(at(friday, 23, 30), sense));
        assertEquals("Saturday small hours", YES, w.evaluate(at(friday.plusDays(1), 1, 59), sense));
        assertEquals(NO, w.evaluate(at(friday.plusDays(1), 2, 0), sense));
        assertEquals("Friday small hours belong to Thursday night", NO, w.evaluate(at(friday, 1, 0), sense));
        BlockWhen sunday = hours(new BlockWhen.Window(1 << 6, 23 * 60, 60));
        assertEquals("Sunday night runs into Monday (the week wraps)", YES, sunday.evaluate(at(MONDAY, 0, 30), sense));
    }

    @Test public void hoursFollowTheWallClockAcrossDst() {
        ZoneId london = ZoneId.of("Europe/London");
        BlockWhen w = hours(new BlockWhen.Window(BlockWhen.EVERY_DAY, 9 * 60, 18 * 60));
        // 29 March 2026: clocks go forward at 01:00 GMT. 08:30 UTC is 09:30 BST: inside, though it's 08:30 in winter time.
        LocalDateTime spring = Instant.parse("2026-03-29T08:30:00Z").atZone(london).toLocalDateTime();
        assertEquals(LocalTime.of(9, 30), spring.toLocalTime()); assertEquals(YES, w.evaluate(spring, sense));
        // 25 October 2026: clocks go back at 02:00 BST. 17:30 UTC is 17:30 GMT: inside.
        assertEquals(YES, w.evaluate(Instant.parse("2026-10-25T17:30:00Z").atZone(london).toLocalDateTime(), sense));
        // A window over the skipped hour: 01:00–01:30 never happens on 29 March, and 00:59 GMT is before it.
        BlockWhen gap = hours(new BlockWhen.Window(BlockWhen.EVERY_DAY, 60, 90));
        assertEquals(NO, gap.evaluate(Instant.parse("2026-03-29T00:59:00Z").atZone(london).toLocalDateTime(), sense));
        assertEquals("01:00 UTC is 02:00 BST", NO, gap.evaluate(Instant.parse("2026-03-29T01:00:00Z").atZone(london).toLocalDateTime(), sense));
        // The repeated hour on 25 October: 01:15 happens twice, both inside.
        assertEquals(YES, gap.evaluate(Instant.parse("2026-10-25T00:15:00Z").atZone(london).toLocalDateTime(), sense));
        assertEquals(YES, gap.evaluate(Instant.parse("2026-10-25T01:15:00Z").atZone(london).toLocalDateTime(), sense));
        // The next edge is a wall-clock minute; on the spring day 9:00 is only 23 real hours after the previous 9:00... but still 9:00 on the wall.
        LocalDateTime edge = w.nextEdge(LocalDateTime.of(2026, 3, 28, 18, 30));
        assertEquals(LocalDateTime.of(2026, 3, 29, 9, 0), edge);
        assertEquals(Instant.parse("2026-03-29T08:00:00Z"), edge.atZone(london).toInstant());
    }

    @Test public void nextEdgeFindsStartsAndEnds() {
        BlockWhen w = hours(WORK);
        assertEquals(at(MONDAY, 9, 0), w.nextEdge(at(MONDAY, 7, 12)));
        assertEquals(at(MONDAY, 18, 0), w.nextEdge(at(MONDAY, 9, 0)));
        assertEquals("over the weekend", at(MONDAY.plusDays(7), 9, 0), w.nextEdge(at(MONDAY.plusDays(4), 18, 0)));
        assertNull("every minute: never changes", hours(new BlockWhen.Window(BlockWhen.EVERY_DAY, 0, 1440)).nextEdge(at(MONDAY, 1, 0)));
    }

    @Test public void invalidWindowsAndPlacesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> new BlockWhen.Window(0, 60, 120));
        assertThrows(IllegalArgumentException.class, () -> new BlockWhen.Window(1, 60, 60));
        assertThrows(IllegalArgumentException.class, () -> new BlockWhen.Window(1, 1440, 60));
        assertThrows(IllegalArgumentException.class, () -> new BlockWhen.Place("x", " ", 0, 0, 150));
        assertThrows(IllegalArgumentException.class, () -> new BlockWhen.Place("x", "Far", 91, 0, 150));
        assertThrows(IllegalArgumentException.class, () -> new BlockWhen.Place("x", "Huge", 0, 0, 5000));
    }

    @Test public void placesAccountForAccuracyAndUnsureApplies() {
        BlockWhen atHome = BlockWhen.ALWAYS.withPlaces(List.of(HOME), BlockWhen.Mode.IN), away = BlockWhen.ALWAYS.withPlaces(List.of(HOME), BlockWhen.Mode.OUT);
        LocalDateTime t = at(MONDAY, 12, 0);
        assertEquals("no fix: unsure", UNSURE, atHome.evaluate(t, sense)); assertEquals(UNSURE, away.evaluate(t, sense));
        fix[0] = near(HOME, 20, 15);
        assertEquals(YES, atHome.evaluate(t, sense)); assertEquals(NO, away.evaluate(t, sense));
        fix[0] = near(HOME, 2_000, 30);
        assertEquals(NO, atHome.evaluate(t, sense)); assertEquals(YES, away.evaluate(t, sense));
        fix[0] = near(HOME, 140, 50); // Could be either side of the edge.
        assertEquals(UNSURE, atHome.evaluate(t, sense)); assertEquals(UNSURE, away.evaluate(t, sense));
        fix[0] = near(HOME, 0, 3_000); // Approximate location: never sure.
        assertEquals(UNSURE, atHome.evaluate(t, sense));
        assertEquals("At Home", atHome.text()); assertEquals("Away from Home", away.text());
        BlockWhen either = BlockWhen.ALWAYS.withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.IN);
        fix[0] = near(WORKPLACE, 10, 10); assertEquals(YES, either.evaluate(t, sense)); assertEquals("At Home or Work", either.text());
        BlockWhen awayBoth = BlockWhen.ALWAYS.withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.OUT);
        assertEquals(NO, awayBoth.evaluate(t, sense)); assertEquals("Away from Home and Work", awayBoth.text());
    }

    @Test public void devicesConnectedOrNot() {
        BlockWhen with = BlockWhen.ALWAYS.withDevices(List.of(CAR, BUDS), BlockWhen.Mode.IN), without = BlockWhen.ALWAYS.withDevices(List.of(CAR), BlockWhen.Mode.OUT);
        LocalDateTime t = at(MONDAY, 12, 0);
        assertEquals("no permission: unsure", UNSURE, with.evaluate(t, sense));
        connected.put(CAR.address(), false); connected.put(BUDS.address(), false);
        assertEquals(NO, with.evaluate(t, sense)); assertEquals(YES, without.evaluate(t, sense));
        connected.put(BUDS.address(), true);
        assertEquals("addresses are stored upper case", "AA:BB:CC:DD:EE:02", BUDS.address());
        assertEquals(YES, with.evaluate(t, sense)); assertEquals(YES, without.evaluate(t, sense));
        connected.put(CAR.address(), true); assertEquals(NO, without.evaluate(t, sense));
        assertEquals("With Car or Buds connected", with.text()); assertEquals("Unless Car is connected", without.text());
    }

    @Test public void conditionsCombineWithAndAndOnlyLookWhereNeeded() {
        int[] asked = {0};
        BlockWhen.Sense counting = new BlockWhen.Sense() {
            public BlockWhen.Fix location() { asked[0]++; return fix[0]; } public Boolean connected(String a) { return connected.get(a); }
        };
        BlockWhen w = hours(WORK).withPlaces(List.of(WORKPLACE), BlockWhen.Mode.IN).withDevices(List.of(CAR), BlockWhen.Mode.OUT);
        assertEquals("Weekdays 9–18 · At Work · Unless Car is connected", w.text());
        fix[0] = near(WORKPLACE, 0, 10); connected.put(CAR.address(), false);
        assertEquals(YES, w.evaluate(at(MONDAY, 10, 0), counting));
        assertEquals("outside hours", NO, w.evaluate(at(MONDAY, 19, 0), counting));
        assertEquals("outside hours never looks at the location", 1, asked[0]);
        connected.put(CAR.address(), true);
        assertEquals("in the car", NO, w.evaluate(at(MONDAY, 10, 0), counting)); assertEquals(1, asked[0]);
        connected.put(CAR.address(), false); fix[0] = near(HOME, 0, 10);
        assertEquals("at home", NO, w.evaluate(at(MONDAY, 10, 0), counting));
        connected.remove(CAR.address()); fix[0] = near(WORKPLACE, 0, 10);
        assertEquals("one unsure part makes the whole unsure", UNSURE, w.evaluate(at(MONDAY, 10, 0), counting));
        fix[0] = near(HOME, 0, 10);
        assertEquals("but a definite no still wins", NO, w.evaluate(at(MONDAY, 10, 0), counting));
    }

    @Test public void looseningHours() {
        BlockWhen work = hours(WORK);
        assertNull("same", BlockWhen.loosens(work, hours(WORK)));
        assertNull("wider", BlockWhen.loosens(work, hours(new BlockWhen.Window(BlockWhen.EVERY_DAY, 8 * 60, 20 * 60))));
        assertNull("another window added", BlockWhen.loosens(work, hours(WORK, MORNING)));
        assertNull("hours removed: always", BlockWhen.loosens(work, BlockWhen.ALWAYS));
        assertNotNull("narrower", BlockWhen.loosens(work, hours(new BlockWhen.Window(BlockWhen.WEEKDAYS, 10 * 60, 18 * 60))));
        assertNotNull("a day dropped", BlockWhen.loosens(work, hours(new BlockWhen.Window(0b0001111, 9 * 60, 18 * 60))));
        assertNotNull("hours added to an all-day block", BlockWhen.loosens(BlockWhen.ALWAYS, work));
        assertNull("all day, every day is no narrower", BlockWhen.loosens(BlockWhen.ALWAYS, hours(new BlockWhen.Window(BlockWhen.EVERY_DAY, 0, 1440))));
        assertNull("split across midnight, same minutes", BlockWhen.loosens(hours(FRIDAY_NIGHT),
            hours(new BlockWhen.Window(1 << 4, 22 * 60, 1440), new BlockWhen.Window(1 << 5, 0, 2 * 60))));
        assertNotNull(BlockWhen.loosens(hours(FRIDAY_NIGHT), hours(new BlockWhen.Window(1 << 4, 22 * 60, 1440))));
    }

    @Test public void looseningPlaces() {
        BlockWhen atHome = BlockWhen.ALWAYS.withPlaces(List.of(HOME), BlockWhen.Mode.IN), away = BlockWhen.ALWAYS.withPlaces(List.of(HOME), BlockWhen.Mode.OUT);
        assertNotNull("a place added", BlockWhen.loosens(BlockWhen.ALWAYS, atHome));
        assertNotNull(BlockWhen.loosens(BlockWhen.ALWAYS, away));
        assertNull("place removed: everywhere", BlockWhen.loosens(atHome, BlockWhen.ALWAYS));
        assertNotNull("at ↔ away", BlockWhen.loosens(atHome, away));
        assertNull("another place to apply at", BlockWhen.loosens(atHome, atHome.withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.IN)));
        assertNotNull("a place to apply at removed", BlockWhen.loosens(atHome.withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.IN), atHome));
        assertNotNull("another place to stay away from", BlockWhen.loosens(away, away.withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.OUT)));
        assertNull("one fewer place to stay away from", BlockWhen.loosens(away.withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.OUT), away));
        BlockWhen.Place renamed = new BlockWhen.Place("home", "Flat", HOME.lat(), HOME.lon(), 150), bigger = new BlockWhen.Place("home", "Home", HOME.lat(), HOME.lon(), 300);
        assertNull("renamed", BlockWhen.loosens(atHome, atHome.withPlaces(List.of(renamed), BlockWhen.Mode.IN)));
        assertNull("grown, at", BlockWhen.loosens(atHome, atHome.withPlaces(List.of(bigger), BlockWhen.Mode.IN)));
        assertNotNull("shrunk, at", BlockWhen.loosens(atHome.withPlaces(List.of(bigger), BlockWhen.Mode.IN), atHome));
        assertNotNull("grown, away", BlockWhen.loosens(away, away.withPlaces(List.of(bigger), BlockWhen.Mode.OUT)));
        assertNull("shrunk, away", BlockWhen.loosens(away.withPlaces(List.of(bigger), BlockWhen.Mode.OUT), away));
    }

    @Test public void looseningDevices() {
        BlockWhen with = BlockWhen.ALWAYS.withDevices(List.of(CAR), BlockWhen.Mode.IN), without = BlockWhen.ALWAYS.withDevices(List.of(CAR), BlockWhen.Mode.OUT);
        assertNotNull("a device added", BlockWhen.loosens(BlockWhen.ALWAYS, with));
        assertNull("device removed", BlockWhen.loosens(with, BlockWhen.ALWAYS));
        assertNotNull("connected ↔ not", BlockWhen.loosens(with, without));
        assertNull("another device it applies with", BlockWhen.loosens(with, with.withDevices(List.of(CAR, BUDS), BlockWhen.Mode.IN)));
        assertNotNull(BlockWhen.loosens(with.withDevices(List.of(CAR, BUDS), BlockWhen.Mode.IN), with));
        assertNotNull("another device it applies without", BlockWhen.loosens(without, without.withDevices(List.of(CAR, BUDS), BlockWhen.Mode.OUT)));
        assertNull(BlockWhen.loosens(without.withDevices(List.of(CAR, BUDS), BlockWhen.Mode.OUT), without));
    }

    @Test public void jsonRoundTrip() throws Exception {
        BlockWhen w = hours(WORK, FRIDAY_NIGHT).withPlaces(List.of(HOME, WORKPLACE), BlockWhen.Mode.OUT).withDevices(List.of(CAR), BlockWhen.Mode.IN);
        assertEquals(w, BlockWhen.fromJson(new JSONObject(w.toJson().toString())));
        assertEquals(BlockWhen.ALWAYS, BlockWhen.fromJson(null));
        assertEquals("modes without a list don't make it different", BlockWhen.ALWAYS, BlockWhen.ALWAYS.withPlaces(List.of(), BlockWhen.Mode.OUT));
    }
}
