package dev.still.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Today's habits: the one place that stores them and answers "is it done?". Everything else (home, the habits page,
 * blocks) reads through here. Reads are synchronous and come from memory; automatic progress arrives from
 * {@link HabitSource}s through {@link #report} and is cached. Thread-safe; listeners are called on the main thread.
 *
 * Storage: the list is JSON in the "habits" preferences ({@code list}); progress is kept per local date
 * ("yyyy-MM-dd") in the "habit_days" preferences, one JSON object per day, for heatmaps later. A new day starts at
 * local midnight simply because {@link #today()} is a new key; nothing is reset or deleted.
 *
 * Locking: Habits never calls out (to {@link HabitLocks}, sources or listeners) while holding its own monitor, so
 * other features may call Habits from inside their own locks only if Habits never calls back into them; Blocks must
 * never call Habits while holding its own lock. See docs/implementation.md#habits.
 */
final class Habits {
    /** Notified after any change: habits added, edited or removed, progress, access granted, or a new day. Always on the main thread. */
    interface Listener { void habitsChanged(); }

    /** One habit on one day, as recorded: progress and target in the habit's unit (as they were that day), and whether it was done. */
    record Entry(int progress, int target, boolean done) {}

    /** The persistence Habits needs; SharedPreferences on the phone, a map in tests. */
    interface Store { String get(String key); void put(String key, String value); void remove(String key); Set<String> keys(); }

    /** Runs a task on the main thread after a delay: Handler.postDelayed on the phone, a list in tests. */
    interface Later { void after(long delayMs, Runnable task); }

    /** Days of history kept (a little over two years). Older days are dropped when a new day is first written. */
    static final int KEEP_DAYS = 800;
    /** How long {@link #refresh(Runnable)} waits for slow sources before saying it's done anyway. */
    static final long REFRESH_TIMEOUT_MS = 3000;

    @android.annotation.SuppressLint("StaticFieldLeak") // Holds the application context only.
    private static Habits shared;

    /** The phone's habits. The first call also starts listening for the clock, so a new day is noticed while Still runs. */
    static synchronized Habits get(Context context) {
        if (shared == null) {
            Context app = context.getApplicationContext(); Handler main = new Handler(Looper.getMainLooper());
            Habits habits = new Habits(prefs(app, "habits"), prefs(app, "habit_days"), LocalDate::now, main::post, (ms, task) -> main.postDelayed(task, ms),
                id -> HabitLocks.held(app, id), HabitSources::forKind, Diagnostics::error);
            habits.context = app;
            IntentFilter clock = new IntentFilter(Intent.ACTION_TIME_TICK); // Each minute while Still runs; catches midnight within a minute.
            clock.addAction(Intent.ACTION_TIME_CHANGED); clock.addAction(Intent.ACTION_TIMEZONE_CHANGED); clock.addAction(Intent.ACTION_DATE_CHANGED);
            app.registerReceiver(new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { habits.checkDay(); } }, clock, Context.RECEIVER_NOT_EXPORTED);
            shared = habits;
        }
        return shared;
    }

    private final Store list, days; private final Supplier<LocalDate> clock; private final Executor main; private final Later later;
    private final Function<String, HabitLocks.Hold> holds; private final Function<Habit.Kind, HabitSource> sources; private final BiConsumer<String, Throwable> errors;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final List<Habit> habits = new ArrayList<>();
    private String cachedDay; private final Map<String, Entry> cachedEntries = new HashMap<>();
    private LocalDate lastNotifiedDay; private Context context;

    /**
     * @param clock the local date ({@code LocalDate::now} on the phone)
     * @param main runs listeners and completion callbacks on the main thread
     * @param holds {@link HabitLocks#held}, asked outside the Habits monitor
     * @param sources {@link HabitSources#forKind}
     */
    Habits(Store list, Store days, Supplier<LocalDate> clock, Executor main, Later later, Function<String, HabitLocks.Hold> holds,
           Function<Habit.Kind, HabitSource> sources, BiConsumer<String, Throwable> errors) {
        this.list = list; this.days = days; this.clock = clock; this.main = main; this.later = later; this.holds = holds; this.sources = sources; this.errors = errors;
        lastNotifiedDay = clock.get();
        String saved = list.get("list");
        if (saved != null) try {
            JSONArray a = new JSONArray(saved);
            for (int i = 0; i < a.length(); i++) { Habit h = Habit.fromJson(a.getJSONObject(i)); if (h != null) habits.add(h); }
        } catch (JSONException e) { errors.accept("habits_load", e); }
        backfillCreated();
    }

    // ---- Reads (synchronous, from memory) ----

    /** The local day, for everyone: Habits' records, sources and Blocks all ask here so they agree on when a day turns. */
    LocalDate today() { return clock.get(); }
    /** All habits, in the owner's order. */
    synchronized List<Habit> all() { return List.copyOf(habits); }
    synchronized Habit find(String id) { for (Habit h : habits) if (h.id.equals(id)) return h; return null; }
    synchronized boolean isDoneToday(String id) { Entry e = entry(id); return e != null && e.done; }
    /** Today's progress in the habit's unit (0 if nothing yet). For MANUAL, 1 once ticked. */
    synchronized int progressToday(String id) { Entry e = entry(id); return e == null ? 0 : e.progress; }
    synchronized int doneCount() { int n = 0; for (Habit h : habits) if (isDoneToday(h.id)) n++; return n; }
    synchronized int count() { return habits.size(); }
    synchronized boolean allDone() { return !habits.isEmpty() && doneCount() == habits.size(); }
    /**
     * How a commitment lock holds this habit (the lowest target it may have, and whether it may be deleted or measured
     * differently), or null if nothing holds it. Not synchronized: it asks {@link HabitLocks}.
     */
    HabitLocks.Hold heldByLock(String id) { return holds.apply(id); }

    /** One day's record, habit id to entry; empty if nothing was recorded. Habits deleted since keep their past entries. */
    synchronized Map<String, Entry> day(LocalDate date) { return Map.copyOf(entries(date)); }
    /** Every recorded day from {@code from} to {@code to} inclusive, oldest first; days with no record are skipped. */
    synchronized SortedMap<LocalDate, Map<String, Entry>> history(LocalDate from, LocalDate to) {
        SortedMap<LocalDate, Map<String, Entry>> out = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) { Map<String, Entry> e = day(d); if (!e.isEmpty()) out.put(d, e); }
        return out;
    }

    // ---- Changes ----

    /** Adds a habit; one without a first day gets today. */
    synchronized void add(Habit habit) { habits.add(habit.created == null ? habit.createdOn(today()) : habit); saveList(); changed(); }

    /**
     * Replaces the habit with the same id (keeping its first day). Throws IllegalStateException(HabitLocks.REASON) if a
     * lock holds it and the edit makes it easier than the hold allows.
     */
    void update(Habit habit) {
        HabitLocks.Hold hold = holds.apply(habit.id); // Outside the monitor: answering may take the Blocks lock.
        synchronized (this) {
            int i = indexOf(habit.id); if (i < 0) throw new IllegalArgumentException("That habit is gone.");
            Habit old = habits.get(i); if (!Objects.equals(habit.created, old.created)) habit = habit.createdOn(old.created);
            if (hold != null && easier(old, habit) && !hold.allows(old, habit)) throw new IllegalStateException(HabitLocks.REASON);
            habits.set(i, habit); saveList();
            Entry e = entry(habit.id); // Today's record follows the new target; past days keep theirs.
            if (old.measuresDifferently(habit)) write(today(), habit.id, null); // Progress of the old measure means nothing now.
            else if (e != null) write(today(), habit.id, new Entry(e.progress, habit.target, e.progress >= habit.target));
            changed();
        }
    }
    /** An edit that makes a habit easier: a lower target, or measured differently. */
    static boolean easier(Habit before, Habit after) { return after.target < before.target || before.measuresDifferently(after); }

    /** Removes the habit; its past days stay in history. Throws IllegalStateException(HabitLocks.REASON) if a lock holds it and doesn't allow removal. */
    void delete(String id) {
        HabitLocks.Hold hold = holds.apply(id); // Outside the monitor, as in update.
        synchronized (this) {
            int i = indexOf(id); if (i < 0) return;
            if (hold != null && !hold.removable()) throw new IllegalStateException(HabitLocks.REASON);
            habits.remove(i); saveList(); write(today(), id, null); changed();
        }
    }
    synchronized void move(String id, int to) {
        int i = indexOf(id); if (i < 0) return; Habit h = habits.remove(i); habits.add(Math.max(0, Math.min(to, habits.size())), h); saveList(); changed();
    }

    /** Ticks a MANUAL habit off for today, or un-ticks it. */
    synchronized void check(String id, boolean done) {
        Habit h = find(id); if (h == null || h.kind != Habit.Kind.MANUAL) return;
        put(today(), h, done ? 1 : 0, h.target);
    }

    /**
     * A source's value for habit {@code asked} on local day {@code day} (any thread). Ignored when the habit is gone,
     * MANUAL, now measured differently from {@code asked} (a late answer to an earlier question), the value is
     * negative, or the day is in the future, before the habit's first day or past the kept history. Progress for a
     * day only rises: a lower value (an out-of-order or partial answer) never lowers what's recorded.
     */
    synchronized void report(Habit asked, LocalDate day, int value) { report(asked, day, value, false); }
    /**
     * As {@link #report(Habit, LocalDate, int)}; with {@code exact} the value is the day's whole current total from
     * its source ({@link HabitSource.Reporter#total}) and replaces what's recorded, even when lower.
     */
    synchronized void report(Habit asked, LocalDate day, int value, boolean exact) {
        if (asked == null || day == null || value < 0) return;
        Habit h = find(asked.id); if (h == null || h.kind == Habit.Kind.MANUAL || h.measuresDifferently(asked)) return;
        LocalDate now = today();
        if (day.isAfter(now) || day.isBefore(now.minusDays(KEEP_DAYS)) || (h.created != null && day.isBefore(h.created))) return;
        Entry before = entries(day).get(h.id);
        int progress = before == null || exact ? value : Math.max(before.progress, value);
        put(day, h, progress, day.equals(now) || before == null ? h.target : before.target);
    }
    private void put(LocalDate day, Habit h, int progress, int target) {
        Entry before = entries(day).get(h.id), after = new Entry(progress, target, progress >= target);
        if (after.equals(before)) return;
        write(day, h.id, after); changed();
    }

    /** {@link #refresh(Runnable)} without waiting. */
    void refresh() { refresh(null); }
    /**
     * Asks each available source for its habits' progress; values arrive through {@link #report}. {@code whenDone}
     * (may be null) runs once on the main thread when every source has called its done, or after
     * {@link #REFRESH_TIMEOUT_MS}, whichever is first; at once if there's nothing to ask.
     */
    void refresh(Runnable whenDone) {
        Map<HabitSource, List<Habit>> bySource = new LinkedHashMap<>();
        for (Habit h : all()) if (h.kind.automatic() && available(h.kind)) bySource.computeIfAbsent(sources.apply(h.kind), s -> new ArrayList<>()).add(h);
        AtomicBoolean finished = new AtomicBoolean();
        Runnable finish = () -> { if (finished.compareAndSet(false, true) && whenDone != null) main.execute(whenDone); };
        if (bySource.isEmpty()) { finish.run(); return; }
        AtomicInteger pending = new AtomicInteger(bySource.size());
        HabitSource.Reporter reporter = new HabitSource.Reporter() {
            @Override public void progress(Habit asked, LocalDate day, int value) { report(asked, day, value, false); }
            @Override public void total(Habit asked, LocalDate day, int value) { report(asked, day, value, true); }
        };
        later.after(REFRESH_TIMEOUT_MS, finish);
        for (Map.Entry<HabitSource, List<Habit>> e : bySource.entrySet()) {
            AtomicBoolean once = new AtomicBoolean();
            Runnable done = () -> { if (once.compareAndSet(false, true) && pending.decrementAndGet() == 0) finish.run(); };
            try { e.getKey().refresh(context, List.copyOf(e.getValue()), reporter, done); }
            catch (RuntimeException failure) { errors.accept("habit_source", failure); done.run(); }
        }
    }

    /** Whether a kind can be counted on this phone now (cheap; the source caches). The add flow offers only these; rows of other kinds show {@link #unavailableNote}. */
    boolean available(Habit.Kind kind) {
        try { return sources.apply(kind).available(context, kind); } catch (RuntimeException e) { errors.accept("habit_source", e); return false; }
    }
    String unavailableNote(Habit.Kind kind) {
        try { return sources.apply(kind).unavailableNote(context, kind); } catch (RuntimeException e) { errors.accept("habit_source", e); return ""; }
    }
    /**
     * Asks the kind's source for what it needs ({@link HabitSource#requestAccess}). When the request is over,
     * listeners hear about it (so rows and the add page re-check availability), sources are refreshed, and
     * {@code done} (may be null) runs on the main thread.
     */
    void requestAccess(Activity activity, Habit.Kind kind, Runnable done) {
        AtomicBoolean once = new AtomicBoolean();
        Runnable after = () -> { if (once.compareAndSet(false, true)) main.execute(() -> { changed(); refresh(); if (done != null) done.run(); }); };
        try { sources.apply(kind).requestAccess(activity, after); } catch (RuntimeException e) { errors.accept("habit_access", e); after.run(); }
    }

    /**
     * Notices a new local day: if {@link #today()} differs from the last day listeners heard about, they hear now and
     * sources are refreshed. Called on every clock broadcast (each minute, time or time zone changes) and when
     * Still comes into view. Returns whether the day was new.
     */
    boolean checkDay() {
        LocalDate now = today();
        synchronized (this) { if (now.equals(lastNotifiedDay)) return false; lastNotifiedDay = now; }
        changed(); refresh(); return true;
    }

    /** A source's {@link HabitSource#available} answer changed outside an access request (the companion found a problem, or it cleared): listeners re-render. Any thread. */
    void availabilityChanged() { changed(); }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    // ---- Internals ----

    private int indexOf(String id) { for (int i = 0; i < habits.size(); i++) if (habits.get(i).id.equals(id)) return i; return -1; }
    private void saveList() { JSONArray a = new JSONArray(); for (Habit h : habits) a.put(h.toJson()); list.put("list", a.toString()); }
    private void changed() { for (Listener l : listeners) main.execute(l::habitsChanged); }

    /** Habits stored before {@link Habit#created} existed get the first day their history mentions, or today. */
    private void backfillCreated() {
        boolean any = false; List<String> keys = null; Map<String, Map<String, Entry>> parsed = new HashMap<>();
        for (int i = 0; i < habits.size(); i++) {
            Habit h = habits.get(i); if (h.created != null) continue;
            if (keys == null) { keys = new ArrayList<>(days.keys()); Collections.sort(keys); }
            LocalDate first = null;
            for (String k : keys) if (parsed.computeIfAbsent(k, x -> parse(days.get(x))).containsKey(h.id)) {
                try { first = LocalDate.parse(k); break; } catch (java.time.format.DateTimeParseException ignored) {}
            }
            habits.set(i, h.createdOn(first == null ? today() : first)); any = true;
        }
        if (any) saveList();
    }

    /** Today's entry for a habit, reloading the cache when the local date has moved on. */
    private Entry entry(String id) { loadToday(); return cachedEntries.get(id); }
    private void loadToday() {
        String key = today().toString(); if (key.equals(cachedDay)) return;
        cachedDay = key; cachedEntries.clear(); cachedEntries.putAll(parse(days.get(key)));
    }
    /** A day's entries: today's from the cache (live), others parsed from storage. */
    private Map<String, Entry> entries(LocalDate day) {
        loadToday(); String key = day.toString(); return key.equals(cachedDay) ? cachedEntries : parse(days.get(key));
    }
    private void write(LocalDate day, String id, Entry e) {
        String key = day.toString(); Map<String, Entry> m = entries(day); boolean fresh = days.get(key) == null;
        if (e == null) { if (m.remove(id) == null) return; } else m.put(id, e);
        JSONObject o = new JSONObject();
        try { for (Map.Entry<String, Entry> x : m.entrySet()) o.put(x.getKey(), new JSONObject().put("p", x.getValue().progress).put("t", x.getValue().target).put("d", x.getValue().done)); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        if (m.isEmpty()) days.remove(key); else days.put(key, o.toString());
        if (fresh) prune();
    }
    private void prune() {
        String oldest = today().minusDays(KEEP_DAYS).toString();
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
