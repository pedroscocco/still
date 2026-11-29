package dev.still.launcher;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

/** What home's clock and weather taps reach for. */
public class HomeTapsTest {
    @Test public void pixelWeatherComesFirst() {
        assertEquals("com.google.android.apps.weather", HomeTaps.first(HomeTaps.WEATHERS, p -> true));
        assertEquals("com.google.android.deskclock", HomeTaps.first(HomeTaps.CLOCKS, p -> true));
    }
    @Test public void fallsBackToTheFirstInstalled() {
        assertEquals("com.android.deskclock", HomeTaps.first(HomeTaps.CLOCKS, p -> p.equals("com.android.deskclock") || p.equals("com.sec.android.app.clockpackage")));
    }
    @Test public void nothingInstalledIsNothing() { assertNull(HomeTaps.first(HomeTaps.WEATHERS, p -> false)); }
    @Test public void forecastIsForTheRoundedPlace() {
        assertEquals("https://www.yr.no/en/forecast/daily-table/51.51,-0.13", HomeTaps.forecastUrl(51.5072, -0.1276));
    }
}
