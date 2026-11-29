package dev.still.launcher;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.Executors;

/** Current conditions from Open-Meteo (no account or key) at the phone's coarse location, cached for 30 minutes. */
final class Weather {
    interface Done { void shown(String line); }
    private static volatile boolean busy;

    static String cached(Context c) {
        SharedPreferences p = c.getSharedPreferences("still", 0);
        return System.currentTimeMillis() - p.getLong("weatherAt", 0) < 3 * 3600_000L ? upgrade(p.getString("weather", "")) : "";
    }

    static boolean permitted(Context c) { return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED; }

    static void refresh(Context c, Done done) {
        SharedPreferences p = c.getSharedPreferences("still", 0);
        if (busy || !permitted(c) || System.currentTimeMillis() - p.getLong("weatherAt", 0) < 30 * 60_000L) return;
        busy = true;
        LocationManager lm = c.getSystemService(LocationManager.class); Location best = null;
        try {
            for (String provider : lm.getProviders(true)) { Location l = lm.getLastKnownLocation(provider); if (l != null && (best == null || l.getTime() > best.getTime())) best = l; }
            if (best != null && System.currentTimeMillis() - best.getTime() < 6 * 3600_000L) { fetch(c, best, done); return; }
            String provider = lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) ? LocationManager.FUSED_PROVIDER : LocationManager.NETWORK_PROVIDER;
            Location fallback = best;
            lm.getCurrentLocation(provider, null, Executors.newSingleThreadExecutor(), l -> { if (l != null || fallback != null) fetch(c, l != null ? l : fallback, done); else busy = false; });
        } catch (SecurityException | IllegalArgumentException e) { busy = false; }
    }

    private static void fetch(Context c, Location at, Done done) {
        new Thread(() -> {
            try {
                // Two decimals (~1 km) is plenty for weather and avoids sending a precise position.
                String url = String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto", at.getLatitude(), at.getLongitude());
                HttpURLConnection conn = (HttpURLConnection) new URI(url).toURL().openConnection(); conn.setConnectTimeout(10000); conn.setReadTimeout(10000);
                JSONObject json; try (var in = conn.getInputStream()) { json = new JSONObject(new String(in.readNBytes(100_000), StandardCharsets.UTF_8)); } finally { conn.disconnect(); }
                JSONObject now = json.getJSONObject("current"), day = json.getJSONObject("daily");
                String line = line(now.getDouble("temperature_2m"), now.getInt("weather_code"),
                    day.getJSONArray("temperature_2m_min").getDouble(0), day.getJSONArray("temperature_2m_max").getDouble(0));
                c.getSharedPreferences("still", 0).edit().putString("weather", line).putLong("weatherAt", System.currentTimeMillis())
                    .putFloat("weatherLat", Math.round(at.getLatitude() * 100) / 100f).putFloat("weatherLon", Math.round(at.getLongitude() * 100) / 100f).apply(); // Rounded, for the forecast a tap opens (HomeTaps).
                done.shown(line);
            } catch (Exception e) { Diagnostics.error("weather", e.getClass().getSimpleName() + ": " + e.getMessage()); }
            finally { busy = false; }
        }, "still-weather").start();
    }

    private static final String SEP = "  ·  ";
    private static final Pattern NOW = Pattern.compile("(−?\\d+)°\\s+(.+)");
    private static final Pattern RANGE = Pattern.compile("(−?\\d+)° to (−?\\d+)°");

    /**
     * The home line: "8°  Partly cloudy  ·  2° to 8°". The day's range says "to" rather than a dash, which beside a
     * degree sign read as a minus ("2°–8°" looked like 2 to −8); a real negative takes a true minus sign.
     */
    static String line(double now, int code, double low, double high) { return temp(now) + "  " + describe(code) + SEP + range(low, high); }

    static String range(double low, double high) { return temp(low) + " to " + temp(high); }

    /** Whole degrees, negatives with U+2212 MINUS SIGN (as wide as a digit in the mono face, unlike a hyphen's look). */
    static String temp(double degrees) { long d = Math.round(degrees); return (d < 0 ? "\u2212" + -d : String.valueOf(d)) + "°"; }

    /** Rewrites a line cached by 0.9.7 or earlier ("-3°  Snow  ·  -5°–-1°") into today's form. */
    static String upgrade(String line) {
        if (line == null) return "";
        return line.replaceAll("(-?\\d+)°–(-?\\d+)°", "$1° to $2°").replaceAll("-(\\d)", "\u2212$1");
    }

    /**
     * The line as it best fits {@code width}: as is, then with single spaces, then with the range on a line of its own.
     * The range and the condition are never split.
     */
    static String fit(String line, float width, java.util.function.ToDoubleFunction<String> measure) {
        if (line.isEmpty() || measure.applyAsDouble(line) <= width) return line;
        String tight = line.replace("  ", " ");
        if (measure.applyAsDouble(tight) <= width) return tight;
        int at = line.indexOf(SEP);
        return at < 0 ? tight : line.substring(0, at).replace("  ", " ") + "\n" + line.substring(at + SEP.length());
    }

    /** What a screen reader says: "8 degrees, partly cloudy. Low 2 degrees, high 8 degrees." */
    static String spoken(String line) {
        if (line == null || line.isEmpty()) return "";
        String[] parts = line.split("\\s*·\\s*", 2);
        Matcher now = NOW.matcher(parts[0].trim());
        String out = now.matches() ? degrees(now.group(1)) + ", " + now.group(2).toLowerCase(Locale.ROOT) + "." : parts[0].trim() + ".";
        if (parts.length > 1) {
            Matcher m = RANGE.matcher(parts[1].trim());
            out += m.matches() ? " Low " + degrees(m.group(1)) + ", high " + degrees(m.group(2)) + "." : " " + parts[1].trim() + ".";
        }
        return out.replace("−", "minus ");
    }

    private static String degrees(String n) { return n + (n.equals("1") || n.equals("−1") ? " degree" : " degrees"); }

    /** WMO weather interpretation codes, as used by Open-Meteo. */
    static String describe(int code) {
        if (code == 0) return "Clear"; if (code <= 2) return "Partly cloudy"; if (code == 3) return "Cloudy";
        if (code <= 48) return "Fog"; if (code <= 57) return "Drizzle"; if (code <= 67) return "Rain"; if (code <= 77) return "Snow";
        if (code <= 82) return "Showers"; if (code <= 86) return "Snow showers"; return "Thunderstorms";
    }
}
