package dev.still.launcher;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * The only things the assistant can do: open an installed app or a link, hand text to an app, or open
 * the clock/calendar with fields filled in. Every call is validated here, independently of the model.
 * Nothing is sent or booked automatically; the user finishes in the opened app.
 */
final class Actions {
    record App(String label, String packageName, String component) {}

    /** Deep-link patterns for apps people commonly have, included in the prompt only when installed. */
    private static final Map<String, String> HINTS = new LinkedHashMap<>();
    static {
        HINTS.put("com.google.android.apps.maps", "Google Maps — directions: open_link https://www.google.com/maps/dir/?api=1&destination=<place>&travelmode=transit|walking|driving|bicycling; places: https://www.google.com/maps/search/?api=1&query=<q>");
        HINTS.put("com.citymapper.app.release", "Citymapper — directions: open_link https://citymapper.com/directions?endaddress=<address>");
        HINTS.put("com.spotify.music", "Spotify — open_link spotify:search:<q> (or an open.spotify.com URL)");
        HINTS.put("com.google.android.youtube", "YouTube — open_link https://www.youtube.com/results?search_query=<q>");
        HINTS.put("com.google.android.apps.youtube.music", "YouTube Music — open_link https://music.youtube.com/search?q=<q>");
        HINTS.put("com.whatsapp", "WhatsApp — open_link https://wa.me/<international number without +>?text=<message>, or share_text for no recipient");
        HINTS.put("org.telegram.messenger", "Telegram — share_text");
        HINTS.put("com.openai.chatgpt", "ChatGPT — open_link https://chatgpt.com/?q=<prompt> to continue something in ChatGPT");
        HINTS.put("com.google.android.gm", "Gmail — open_link mailto:<to>?subject=<s>&body=<b>");
        HINTS.put("com.ubercab", "Uber — open_link https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff[formatted_address]=<address>");
        HINTS.put("com.google.android.apps.messaging", "Messages — open_link sms:<number>?body=<text>");
        HINTS.put("com.google.android.dialer", "Phone — open_link tel:<number> (opens the dialer; it does not call)");
        HINTS.put("com.android.chrome", "Chrome — open_link https://www.google.com/search?q=<q> or any https URL");
        HINTS.put("com.google.android.keep", "Keep — share_text to save a note");
        HINTS.put("com.amazon.kindle", "Kindle — open_app");
        HINTS.put("com.netflix.mediaclient", "Netflix — open_link https://www.netflix.com/search?q=<q>");
    }
    private static final Set<String> BLOCKED_SCHEMES = Set.of("intent", "file", "content", "javascript", "data", "about", "chrome", "android-app", "package");

    static List<App> installed(Context c) {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<App> apps = new ArrayList<>(); Set<String> seen = new HashSet<>(); PackageManager pm = c.getPackageManager();
        for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
            String pkg = info.activityInfo.packageName; if (pkg.equals(c.getPackageName())) continue;
            String component = new ComponentName(pkg, info.activityInfo.name).flattenToString();
            if (seen.add(component)) apps.add(new App(info.loadLabel(pm).toString(), pkg, component));
        }
        apps.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER)); return apps;
    }

    /** Apps whose name starts with (then contains) the typed text: instant, offline, no model involved. */
    static List<App> match(List<App> apps, String text, int limit) {
        String q = text.trim().toLowerCase(Locale.ROOT); List<App> out = new ArrayList<>(); if (q.isEmpty()) return out;
        for (App a : apps) if (a.label.toLowerCase(Locale.ROOT).startsWith(q)) out.add(a);
        for (App a : apps) if (out.size() < limit * 2 && !out.contains(a) && a.label.toLowerCase(Locale.ROOT).contains(q)) out.add(a);
        return out.subList(0, Math.min(limit, out.size()));
    }

    static String catalog(List<App> apps) {
        StringBuilder hints = new StringBuilder(), list = new StringBuilder(); Set<String> packages = new HashSet<>();
        for (App a : apps) { list.append(a.label).append(": ").append(a.packageName).append('\n'); packages.add(a.packageName); }
        for (var e : HINTS.entrySet()) if (packages.contains(e.getKey())) hints.append("- ").append(e.getValue()).append('\n');
        return "Deep links for installed apps:\n" + hints + "- Any app: open_link with tel:, sms:, mailto:, geo:, https:, or an app's own URL scheme.\n\nInstalled apps (name: package):\n" + list;
    }

    private static JSONObject fn(String name, String description, JSONObject properties) throws Exception {
        JSONArray required = new JSONArray(); for (Iterator<String> i = properties.keys(); i.hasNext();) required.put(i.next());
        return new JSONObject().put("type", "function").put("name", name).put("description", description).put("strict", true)
            .put("parameters", new JSONObject().put("type", "object").put("properties", properties).put("required", required).put("additionalProperties", false));
    }
    private static JSONObject prop(Object type, String description) throws Exception { return new JSONObject().put("type", type).put("description", description); }
    private static JSONArray nullable(String type) { return new JSONArray().put(type).put("null"); }

    static JSONArray tools() throws Exception {
        return new JSONArray()
            .put(fn("open_app", "Open an installed app.", new JSONObject().put("package", prop("string", "Package name from the installed list."))))
            .put(fn("open_link", "Open a URL or deep link with the app that handles it, fields pre-filled.", new JSONObject()
                .put("url", prop("string", "Fully URL-encoded link.")).put("package", prop(nullable("string"), "Installed package that should open it, or null for the default."))))
            .put(fn("share_text", "Hand text to an app (new note, draft message, prompt). The user sends or saves it.", new JSONObject()
                .put("package", prop("string", "Installed package.")).put("text", prop("string", "Text to pre-fill."))))
            .put(fn("set_timer", "Start a countdown timer in the clock app.", new JSONObject()
                .put("seconds", prop("integer", "1 to 86400.")).put("label", prop(nullable("string"), "Short label or null."))))
            .put(fn("set_alarm", "Open the clock app with an alarm filled in.", new JSONObject()
                .put("hour", prop("integer", "0-23 local.")).put("minute", prop("integer", "0-59.")).put("label", prop(nullable("string"), "Short label or null."))))
            .put(fn("add_event", "Open the calendar with a new event filled in for the user to save.", new JSONObject()
                .put("title", prop("string", "Event title.")).put("start", prop("string", "Local start, yyyy-MM-ddTHH:mm."))
                .put("end", prop(nullable("string"), "Local end, yyyy-MM-ddTHH:mm, or null for one hour.")).put("location", prop(nullable("string"), "Place or null."))));
    }

    /** Validates a tool call and turns it into an intent. Throws a short user-facing reason when it can't. */
    static Intent intent(Context c, String name, JSONObject a) throws Exception {
        PackageManager pm = c.getPackageManager(); Intent intent;
        switch (name) {
            case "open_app" -> {
                String pkg = a.optString("package"); intent = pm.getLaunchIntentForPackage(pkg);
                if (intent == null || pkg.equals(c.getPackageName())) throw new Exception("That app isn’t installed.");
            }
            case "open_link" -> {
                Uri uri = Uri.parse(a.optString("url").trim()); String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
                if (scheme.isEmpty() || scheme.equals("http") || BLOCKED_SCHEMES.contains(scheme) || a.optString("url").length() > 4000) throw new Exception("That link can’t be opened.");
                intent = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
                String pkg = a.isNull("package") ? "" : a.optString("package");
                if (!pkg.isEmpty() && pm.getLaunchIntentForPackage(pkg) != null && intent.clone() instanceof Intent targeted && targeted.setPackage(pkg).resolveActivity(pm) != null) intent = targeted;
                if (intent.resolveActivity(pm) == null) throw new Exception("No installed app can open that.");
            }
            case "share_text" -> {
                String pkg = a.optString("package"), text = a.optString("text");
                if (text.isEmpty() || text.length() > 4000) throw new Exception("Nothing to share.");
                intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg);
                if (pkg.isEmpty() || intent.resolveActivity(pm) == null) throw new Exception("That app can’t receive text.");
            }
            case "set_timer" -> {
                int seconds = a.optInt("seconds"); if (seconds < 1 || seconds > 86400) throw new Exception("That timer length isn’t valid.");
                intent = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                if (!a.isNull("label")) intent.putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label"));
            }
            case "set_alarm" -> {
                int h = a.optInt("hour", -1), m = a.optInt("minute", -1); if (h < 0 || h > 23 || m < 0 || m > 59) throw new Exception("That alarm time isn’t valid.");
                intent = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                if (!a.isNull("label")) intent.putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label"));
            }
            case "add_event" -> {
                ZoneId zone = ZoneId.systemDefault(); LocalDateTime start = LocalDateTime.parse(a.getString("start"));
                LocalDateTime end = a.isNull("end") ? start.plusHours(1) : LocalDateTime.parse(a.getString("end"));
                intent = new Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, a.optString("title"))
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.atZone(zone).toInstant().toEpochMilli())
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.atZone(zone).toInstant().toEpochMilli());
                if (!a.isNull("location")) intent.putExtra(CalendarContract.Events.EVENT_LOCATION, a.optString("location"));
            }
            default -> throw new Exception("Still can’t do that yet.");
        }
        if (intent.resolveActivity(pm) == null) throw new Exception("No installed app can do that.");
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** What diagnostics may record about an action: the tool and target app, never its text. */
    static String describe(Context c, String name, Intent intent) {
        ComponentName target = intent.resolveActivity(c.getPackageManager());
        return name + (target == null ? "" : " → " + target.getPackageName());
    }

    static void start(Context c, Intent intent) throws Exception {
        try { c.startActivity(intent); } catch (ActivityNotFoundException | SecurityException e) { throw new Exception("That app couldn’t be opened."); }
    }
}
