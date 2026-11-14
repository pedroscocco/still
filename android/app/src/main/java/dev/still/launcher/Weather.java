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
import java.util.concurrent.Executors;

/** Current conditions from Open-Meteo (no account or key) at the phone's coarse location, cached for 30 minutes. */
final class Weather {
    interface Done { void shown(String line); }
    private static volatile boolean busy;

    static String cached(Context c) {
        SharedPreferences p = c.getSharedPreferences("still", 0);
        return System.currentTimeMillis() - p.getLong("weatherAt", 0) < 3 * 3600_000L ? p.getString("weather", "") : "";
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
                String line = Math.round(now.getDouble("temperature_2m")) + "°  " + describe(now.getInt("weather_code"))
                    + "  ·  " + Math.round(day.getJSONArray("temperature_2m_min").getDouble(0)) + "°–" + Math.round(day.getJSONArray("temperature_2m_max").getDouble(0)) + "°";
                c.getSharedPreferences("still", 0).edit().putString("weather", line).putLong("weatherAt", System.currentTimeMillis()).apply();
                done.shown(line);
            } catch (Exception e) { Diagnostics.error("weather", e.getClass().getSimpleName() + ": " + e.getMessage()); }
            finally { busy = false; }
        }, "still-weather").start();
    }

    /** WMO weather interpretation codes, as used by Open-Meteo. */
    static String describe(int code) {
        if (code == 0) return "Clear"; if (code <= 2) return "Partly cloudy"; if (code == 3) return "Cloudy";
        if (code <= 48) return "Fog"; if (code <= 57) return "Drizzle"; if (code <= 67) return "Rain"; if (code <= 77) return "Snow";
        if (code <= 82) return "Showers"; if (code <= 86) return "Snow showers"; return "Thunderstorms";
    }
}
