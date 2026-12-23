package dev.still.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/**
 * The few apps the owner opens from home with a swipe up (see {@link ShortcutSheet}): an ordered list of launcher
 * components, at most {@link #MAX}, kept in Still's preferences. It starts empty. Apps that are no longer installed
 * are skipped when the list is resolved (and stay stored, in case they come back). Main thread.
 */
final class Shortcuts {
    private Shortcuts() {}

    static final int MAX = 8;
    private static final String KEY = "shortcuts";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("still", 0); }

    /** The stored components, in order. */
    static List<String> stored(Context c) {
        List<String> out = new ArrayList<>();
        for (String line : prefs(c).getString(KEY, "").split("\n")) if (!line.isBlank() && !out.contains(line.trim())) out.add(line.trim());
        return out;
    }
    private static void store(Context c, List<String> components) { prefs(c).edit().putString(KEY, String.join("\n", components)).apply(); }

    /** The shortcuts that are installed, in order. An app whose launcher activity was renamed by an update still matches by package. */
    static List<Actions.App> resolve(List<String> stored, List<Actions.App> installed) {
        List<Actions.App> out = new ArrayList<>();
        for (String component : stored) {
            Actions.App found = null;
            for (Actions.App app : installed) if (app.component().equals(component)) { found = app; break; }
            if (found == null) { ComponentName cn = ComponentName.unflattenFromString(component); String pkg = cn == null ? component : cn.getPackageName();
                for (Actions.App app : installed) if (app.packageName().equals(pkg)) { found = app; break; } }
            if (found != null && !out.contains(found)) out.add(found);
        }
        return out;
    }
    static List<Actions.App> get(Context c, List<Actions.App> installed) { return resolve(stored(c), installed); }

    static boolean contains(Context c, Actions.App app, List<Actions.App> installed) { return get(c, installed).contains(app); }
    static boolean full(Context c, List<Actions.App> installed) { return get(c, installed).size() >= MAX; }

    /** Adds {@code app} at the end. False if it's already there or the list is full. */
    static boolean add(Context c, Actions.App app, List<Actions.App> installed) {
        if (contains(c, app, installed) || full(c, installed)) return false; List<String> list = stored(c);
        list.add(app.component()); store(c, list); Diagnostics.action("shortcut_added", app.packageName()); return true;
    }
    static void remove(Context c, Actions.App app, List<Actions.App> installed) {
        List<String> list = stored(c); if (list.removeIf(s -> s.equals(app.component()) || resolve(List.of(s), installed).contains(app))) { store(c, list); Diagnostics.action("shortcut_removed", app.packageName());
            if (ShortcutTimes.get(c, app.packageName()) != null) ShortcutTimes.set(c, app.packageName(), null); }
    }
    /** Moves {@code app} to {@code index} among the installed shortcuts. */
    static void move(Context c, Actions.App app, int index, List<Actions.App> installed) {
        List<Actions.App> shown = get(c, installed); if (!shown.remove(app)) return;
        shown.add(Math.max(0, Math.min(index, shown.size())), app);
        List<String> list = new ArrayList<>(); for (Actions.App a : shown) list.add(a.component());
        for (String s : stored(c)) if (!list.contains(s) && resolve(List.of(s), installed).isEmpty()) list.add(s); // Keep uninstalled ones at the end.
        store(c, list);
    }
}
