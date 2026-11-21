package dev.still.launcher;

import static org.junit.Assert.*;

import org.junit.Test;

public class WeatherTest {
    @Test public void theDaysRangeSaysToSoItCantReadAsAMinus() {
        assertEquals("8°  Partly cloudy  ·  2° to 8°", Weather.line(7.6, 2, 2.2, 8.4));
        assertFalse(Weather.line(7.6, 2, 2.2, 8.4).contains("–"));
    }

    @Test public void negativesTakeATrueMinusSign() {
        assertEquals("−3°", Weather.temp(-3));
        assertEquals("−3°  Snow  ·  −5° to −1°", Weather.line(-3.2, 71, -5, -1));
        assertEquals("−2° to 4°", Weather.range(-2.4, 3.6));
        assertFalse(Weather.line(-3.2, 71, -5, -1).contains("-")); // Never a hyphen.
    }

    @Test public void zeroIsJustZeroEvenWhenItRoundsUpFromBelow() {
        assertEquals("0°", Weather.temp(0));
        assertEquals("0°", Weather.temp(-0.4));
        assertEquals("0° to 5°", Weather.range(-0.3, 5));
        assertEquals("−1° to 0°", Weather.range(-1, 0));
    }

    @Test public void screenReadersHearLowAndHigh() {
        assertEquals("8 degrees, partly cloudy. Low 2 degrees, high 8 degrees.", Weather.spoken("8°  Partly cloudy  ·  2° to 8°"));
        assertEquals("minus 3 degrees, snow. Low minus 5 degrees, high minus 1 degree.", Weather.spoken(Weather.line(-3, 71, -5, -1)));
        assertEquals("0 degrees, fog. Low minus 2 degrees, high 0 degrees.", Weather.spoken(Weather.line(0, 45, -2, 0)));
        assertEquals("1 degree, clear. Low 1 degree, high 12 degrees.", Weather.spoken(Weather.line(1, 0, 1, 12)));
        assertEquals("", Weather.spoken(""));
    }

    @Test public void linesCachedByOlderVersionsAreRewritten() {
        assertEquals("8°  Partly cloudy  ·  2° to 8°", Weather.upgrade("8°  Partly cloudy  ·  2°–8°"));
        assertEquals("−3°  Snow  ·  −5° to −1°", Weather.upgrade("-3°  Snow  ·  -5°–-1°"));
        assertEquals("8°  Partly cloudy  ·  2° to 8°", Weather.upgrade("8°  Partly cloudy  ·  2° to 8°"));
        assertEquals("", Weather.upgrade(""));
    }

    @Test public void aNarrowLineTightensThenBreaksBeforeTheRange() {
        String line = "8°  Partly cloudy  ·  2° to 8°"; // 30 characters, every one as wide in the mono face.
        assertEquals(line, Weather.fit(line, 30, String::length));
        assertEquals("8° Partly cloudy · 2° to 8°", Weather.fit(line, 29, String::length));
        assertEquals("8° Partly cloudy\n2° to 8°", Weather.fit(line, 20, String::length));
        assertEquals("", Weather.fit("", 10, String::length));
    }
}
