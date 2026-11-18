package dev.still.launcher;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public class ScreenTimeTest {
    static final long MIN = 60_000;

    @Test public void topAppsByMinutesWithinTheWeek() {
        Map<String, List<long[]>> spans = new HashMap<>();
        spans.put("a.video", List.of(new long[]{0, 70 * MIN}, new long[]{100 * MIN, 170 * MIN})); // 140 min
        spans.put("b.read", List.of(new long[]{0, 35 * MIN})); // 35 min
        spans.put("c.blip", List.of(new long[]{0, 30_000})); // Under a minute: left out.
        spans.put("d.early", List.of(new long[]{-50 * MIN, 14 * MIN})); // Only 14 min fall in the week.
        Map<String, String> labels = Map.of("a.video", "Video", "b.read", "Reader", "d.early", "Early");
        List<ScreenTime.Usage> top = ScreenTime.top(spans, labels, 0, 1000 * MIN, 5);
        assertEquals(3, top.size());
        assertEquals("Video", top.get(0).label()); assertEquals(140, top.get(0).minutes()); assertEquals(20, top.get(0).perDay());
        assertEquals("Reader", top.get(1).label()); assertEquals(5, top.get(1).perDay());
        assertEquals("Early", top.get(2).label()); assertEquals(14, top.get(2).minutes()); assertEquals(2, top.get(2).perDay());
        assertEquals(2, ScreenTime.top(spans, labels, 0, 1000 * MIN, 2).size());
    }

    @Test public void perDayReadsPlainly() {
        assertEquals("under a minute a day", ScreenTime.perDay(0));
        assertEquals("40 min a day", ScreenTime.perDay(40));
        assertEquals("1 h a day", ScreenTime.perDay(60));
        assertEquals("2 h 5 min a day", ScreenTime.perDay(125));
    }
}
