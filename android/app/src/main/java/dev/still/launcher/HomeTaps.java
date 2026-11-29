package dev.still.launcher;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.AlarmClock;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * What tapping home's clock and weather line opens: the clock app, and the weather app (or, with none installed,
 * a web forecast for the place the weather line is for). MainActivity opens the result through the block gate.
 */
final class HomeTaps {
    private HomeTaps() {}

    /** Known clock apps, for when nothing answers {@link AlarmClock#ACTION_SHOW_ALARMS} on its own: Google, AOSP, Samsung. */
    static final List<String> CLOCKS = List.of("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage");
    /** Weather apps people commonly have, Pixel Weather first. */
    static final List<String> WEATHERS = List.of("com.google.android.apps.weather", "com.sec.android.daemonapp", "com.weather.Weather",
        "com.accuweather.android", "no.nrk.yr", "com.yahoo.mobile.client.android.weather", "com.oneplus.weather", "com.miui.weather2",
        "com.huawei.android.totemweather", "org.breezyweather");

    /** The clock app's alarms, else a known clock app, else null. */
    static Intent clock(PackageManager pm) {
        Intent alarms = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
        ResolveInfo only = pm.resolveActivity(alarms, PackageManager.MATCH_DEFAULT_ONLY);
        // "android" is the chooser: more than one clock and no default. Then a known clock is the calmer answer.
        if (only != null && only.activityInfo != null && !"android".equals(only.activityInfo.packageName))
            return alarms.setClassName(only.activityInfo.packageName, only.activityInfo.name);
        return launchable(pm, CLOCKS);
    }

    /** A weather app, else a web forecast for the weather line's place (if Still knows it), else null. */
    static Intent weather(PackageManager pm, SharedPreferences prefs) {
        Intent app = launchable(pm, WEATHERS); if (app != null) return app;
        if (!prefs.contains("weatherLat") || !prefs.contains("weatherLon")) return null;
        Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(forecastUrl(prefs.getFloat("weatherLat", 0), prefs.getFloat("weatherLon", 0)))).addCategory(Intent.CATEGORY_BROWSABLE);
        return web.resolveActivity(pm) != null ? web : null;
    }

    private static Intent launchable(PackageManager pm, List<String> packages) {
        String pkg = first(packages, p -> pm.getLaunchIntentForPackage(p) != null);
        return pkg == null ? null : pm.getLaunchIntentForPackage(pkg);
    }

    /** The first of {@code packages} that is installed, or null. */
    static String first(List<String> packages, Predicate<String> installed) {
        for (String p : packages) if (installed.test(p)) return p;
        return null;
    }

    /** Yr's forecast for a place, at the two decimals (~1 km) the weather line already uses. */
    static String forecastUrl(double lat, double lon) {
        return String.format(Locale.ROOT, "https://www.yr.no/en/forecast/daily-table/%.2f,%.2f", lat, lon);
    }
}
