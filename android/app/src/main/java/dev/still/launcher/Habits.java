package dev.still.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Today's habits: the one place that stores them and answers "is it done?". Everything else (home, the habits page,
 * blocks) reads through here. Reads are synchronous and come from memory; automatic progress arrives from
 * {@link HabitSource}s through {@link #report} and is cached. Thread-safe; listeners are called on the main thread.
 *
 * Storage: the list is JSON in the "habits" preferences ({@code list}); progress is kept per local date
 * ("yyyy-MM-dd") in the "habit_days" preferences, one JSON object per day, for heatmaps later. A new day starts at
 * local midnight simply because "today" is a new key; nothing is reset or deleted. See docs/implementation.md#habits.
 */
final class Habits {
    /** Notified after any change: habits added, edited or removed, progress, or a new day. Always on the main thread. */
    interface Listener { void habitsChanged(); }

    /** One habit on one day, as recorded: progress and target in the habit's unit (as they were that day), and whether it was done. */
    record Entry(int progress, int target, boolean done) {}

    /** The persistence Habits needs; SharedPreferences on the phone, a map in tests. */
    interface Store { String get(String key); void put(String key, String value); void remove(String key); Set<String> keys(); }

    /** Days of history kept (a little over two years). Older days are dropped when a new day is first written. */
    static final int KEEP_DAYS = 800;

    @android.annotation.SuppressLint("StaticFieldLeak") // Holds the application context only.
    private static Habits shared;

    /** The phone's habits. */
    static synchronized Habits get(Context context) {
        if (shared == null) {
            Context app = context.getApplicationContext(); Handler main = new Handler(Looper.getMainLooper());
            shared = new Habits(prefs(app, "habits"), prefs(app, "habit_days"), LocalDate::now, main::post, id -> HabitLocks.locked(app, id));
            shared.context = app; shared.main = main;
        }
        return shared;
    }

    private final Store list, days; private final Supplier<LocalDate> today; private final Executor notify; private final Predicate<String> locked;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final List<Habit> habits = new ArrayList<>();
    private String cachedDay; private final Map<String, Entry> cachedEntries = new HashMap<>();
    private Context context; private Handler main; private final Runnable midnight = this::newDay;

    Habits(Store list, Store days, Supplier<LocalDate> today, Executor notify, Predicate<String> locked) {
        this.list = list; this.days = days; this.today = today; this.notify = notify; this.locked = locked;
        String saved = list.get("list");
        if (saved != null) try {
            JSONArray a = new JSONArray(saved);
            for (int i = 0; i < a.length(); i++) { Habit h = Habit.fromJson(a.getJSONObject(i)); if (h != null) habits.add(h); }
        } catch (JSONException e) { Diagnostics.error("habits_load", e); }
    }

    // ---- Reads (synchronous, from memory) ----

    /** All habits, in the owner's order. */
    synchronized List<Habit> all() { return List.copyOf(habits); }
    synchronized Habit find(String id) { for (Habit h : habits) if (h.id.equals(id)) return h; return null; }
    synchronized boolean isDoneToday(String id) { Entry e = entry(id); return e != null && e.done; }
    /** Today's progress in the habit's unit (0 if nothing yet). For MANUAL, 1 once ticked. */
    synchronized int progressToday(String id) { Entry e = entry(id); return e == null ? 0 : e.progress; }
    synchronized int doneCount() { int n = 0; for (Habit h : habits) if (isDoneToday(h.id)) n++; return n; }
    synchronized int count() { return habits.size(); }
    synchronized boolean allDone() { return !habits.isEmpty() && doneCount() == habits.size(); }
    /** Whether a locked block holds this habit; if so it can't be deleted or made easier ({@link HabitLocks}). */
    boolean inUseByBlock(String id) { return locked.test(id); }

    /** One day's record, habit id to entry; empty if nothing was recorded. Habits deleted since keep their past entries. */
    synchronized Map<String, Entry> day(LocalDate date) {
        String key = date.toString(); if (key.equals(cachedDay)) return Map.copyOf(cachedEntries);
        return Map.copyOf(parse(days.get(key)));
    }
    /** Every recorded day from {@code from} to {@code to} inclusive, oldest first; days with no record are skipped. */
    synchronized SortedMap<LocalDate, Map<String, Entry>> history(LocalDate from, LocalDate to) {
        SortedMap<LocalDate, Map<String, Entry>> out = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) { Map<String, Entry> e = day(d); if (!e.isEmpty()) out.put(d, e); }
        return out;
    }

    // ---- Changes ----

    synchronized void add(Habit habit) { habits.add(habit); saveList(); changed(); }

    /** Replaces the habit with the same id. Throws IllegalStateException if a locked block holds it and the edit makes it easier. */
    synchronized void update(Habit habit) {
        int i = indexOf(habit.id); if (i < 0) throw new IllegalArgumentException("That habit is gone.");
        Habit old = habits.get(i);
        if (easier(old, habit) && locked.test(habit.id)) throw new IllegalStateException(HabitLocks.REASON);
        habits.set(i, habit); saveList();
        Entry e = entry(habit.id); // Today's record follows the new target; past days keep theirs.
        if (old.kind != habit.kind || !Objects.equals(old.app, habit.app)) writeToday(habit.id, null);
        else if (e != null) writeToday(habit.id, new Entry(e.progress, habit.target, e.progress >= habit.target));
        changed();
    }
    /** An edit that makes a habit easier: a lower target, or measured differently. */
    static boolean easier(Habit before, Habit after) { return after.target < before.target || after.kind != before.kind || !Objects.equals(after.app, before.app); }

    /** Removes the habit; its past days stay in history. Throws IllegalStateException if a locked block holds it. */
    synchronized void delete(String id) {
        int i = indexOf(id); if (i < 0) return;
        if (locked.test(id)) throw new IllegalStateException(HabitLocks.REASON);
        habits.remove(i); saveList(); writeToday(id, null); changed();
    }
    synchronized void move(String id, int to) {
        int i = indexOf(id); if (i < 0) return; Habit h = habits.remove(i); habits.add(Math.max(0, Math.min(to, habits.size())), h); saveList(); changed();
    }

    /** Ticks a MANUAL habit off for today, or un-ticks it. */
    synchronized void check(String id, boolean done) {
        Habit h = find(id); if (h == null || h.kind != Habit.Kind.MANUAL) return;
        set(h, done ? 1 : 0);
    }
    /** A source's value for today (any thread). Ignored for unknown or MANUAL habits and negative values. */
    synchronized void report(String id, int progress) {
        Habit h = find(id); if (h == null || h.kind == Habit.Kind.MANUAL || progress < 0) return;
        set(h, progress);
    }
    private void set(Habit h, int progress) {
        Entry before = entry(h.id), after = new Entry(progress, h.target, progress >= h.target);
        if (after.equals(before)) return;
        writeToday(h.id, after); changed();
    }

    /** Asks each available source for today's progress of its habits. Values arrive later through {@link #report}. */
    void refresh() {
        if (context == null) return;
        Map<HabitSource, List<Habit>> bySource = new LinkedHashMap<>();
        for (Habit h : all()) if (h.kind.automatic()) bySource.computeIfAbsent(HabitSources.forKind(h.kind), s -> new ArrayList<>()).add(h);
        for (Map.Entry<HabitSource, List<Habit>> e : bySource.entrySet()) {
            try { if (e.getKey().available(context)) e.getKey().refresh(context, e.getValue(), this::report); }
            catch (RuntimeException failure) { Diagnostics.error("habit_source", failure); }
        }
    }
    /** Whether a kind can be counted on this phone now; the add flow offers only these. */
    boolean available(Habit.Kind kind) { return context != null && HabitSources.forKind(kind).available(context); }
    String unavailableNote(Habit.Kind kind) { return context == null ? "" : HabitSources.forKind(kind).unavailableNote(context); }

    void addListener(Listener l) {
        listeners.add(l);
        if (main != null) { main.removeCallbacks(midnight); main.postDelayed(midnight, untilMidnight()); }
    }
    void removeListener(Listener l) { listeners.remove(l); if (listeners.isEmpty() && main != null) main.removeCallbacks(midnight); }

    // ---- Internals ----

    /** Local midnight: listeners hear about the new day (every habit back to not done) and automatic sources are asked again. */
    private void newDay() {
        changed(); refresh();
        if (main != null && !listeners.isEmpty()) main.postDelayed(midnight, untilMidnight());
    }
    private long untilMidnight() {
        LocalDateTime now = LocalDateTime.now(); ZoneId zone = ZoneId.systemDefault();
        return Math.max(1000, now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - now.atZone(zone).toInstant().toEpochMilli() + 1000);
    }
    private int indexOf(String id) { for (int i = 0; i < habits.size(); i++) if (habits.get(i).id.equals(id)) return i; return -1; }
    private void saveList() { JSONArray a = new JSONArray(); for (Habit h : habits) a.put(h.toJson()); list.put("list", a.toString()); }
    private void changed() { for (Listener l : listeners) notify.execute(l::habitsChanged); }

    /** Today's entry for a habit, reloading the cache when the local date has moved on. */
    private Entry entry(String id) { loadToday(); return cachedEntries.get(id); }
    private void loadToday() {
        String key = today.get().toString(); if (key.equals(cachedDay)) return;
        cachedDay = key; cachedEntries.clear(); cachedEntries.putAll(parse(days.get(key)));
    }
    private void writeToday(String id, Entry e) {
        loadToday(); boolean fresh = days.get(cachedDay) == null;
        if (e == null) { if (cachedEntries.remove(id) == null) return; } else cachedEntries.put(id, e);
        JSONObject o = new JSONObject();
        try { for (Map.Entry<String, Entry> x : cachedEntries.entrySet()) o.put(x.getKey(), new JSONObject().put("p", x.getValue().progress).put("t", x.getValue().target).put("d", x.getValue().done)); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        if (cachedEntries.isEmpty()) days.remove(cachedDay); else days.put(cachedDay, o.toString());
        if (fresh) prune();
    }
    private void prune() {
        String oldest = today.get().minusDays(KEEP_DAYS).toString();
        for (String k : days.keys()) if (k.compareTo(oldest) < 0) days.remove(k);
    }
    private static Map<String, Entry> parse(String json) {
        Map<String, Entry> out = new HashMap<>(); if (json == null) return out;
        try {
            JSONObject o = new JSONObject(json);
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { String id = it.next(); JSONObject e = o.getJSONObject(id); out.put(id, new Entry(e.getInt("p"), e.getInt("t"), e.getBoolean("d"))); }
        } catch (JSONException ignored) {} // A damaged day reads as empty rather than losing the others.
        return out;
    }

    private static Store prefs(Context c, String name) {
        SharedPreferences p = c.getSharedPreferences(name, 0);
        return new Store() {
            public String get(String key) { return p.getString(key, null); }
            public void put(String key, String value) { p.edit().putString(key, value).apply(); }
            public void remove(String key) { p.edit().remove(key).apply(); }
            public Set<String> keys() { return new HashSet<>(p.getAll().keySet()); }
        };
    }
}
