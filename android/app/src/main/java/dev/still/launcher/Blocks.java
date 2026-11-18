package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/**
 * Apps that stay locked until today's habits are done (DAY blocks) or open a few minutes per finished habit (TIMED): the blocks, and the one place that decides whether an app is
 * locked right now. The launcher asks through {@link #gate}; the accessibility watch ({@link BlockWatch}), covering an
 * app opened from a notification, recents or anywhere else, asks {@link #blockedPackages}, {@link #isLockedNow} and {@link #unlockEndsAt}.
 *
 * State: today's lifts and banked unlocks are keyed by {@link Habits#today()}, block id and habit id, and only ever
 * grow during a day: a habit banks its unlock once, whatever its done flag does afterwards (un-ticked and re-ticked,
 * or a source's value dipping and rising). A running unlock's end is wall-clock time, so it survives a restart.
 * Blocks reconcile on {@link Habits.Listener#habitsChanged} and before every decision.
 *
 * Locking: Blocks never calls {@link Habits} (or {@link HabitLocks}) while holding its own monitor. It reads what it
 * needs from Habits first, then takes its lock to apply it. See docs/implementation.md#blocks.
 */
final class Blocks implements Habits.Listener {
    /** Where a package stands: its block, whether it's locked now, and what's left. Null from {@link #status} for apps no block holds. */
    record Status(Block block, boolean locked, boolean openForDay, int unlocksLeft, long unlockEndsAt, List<Habit> counted, Set<String> done, int needed) {
        /** Habits still to do (counted and not done), in the block's order. */
        List<Habit> left() { List<Habit> out = new ArrayList<>(); for (Habit h : counted) if (!done.contains(h.id)) out.add(h); return out; }
    }

    @android.annotation.SuppressLint("StaticFieldLeak") // Holds the application context only.
    private static Blocks shared;

    /** The phone's blocks. The first call also starts reconciling on every habits change. */
    static synchronized Blocks get(Context context) {
        if (shared == null) {
            Habits habits = Habits.get(context);
            shared = new Blocks(prefs(context.getApplicationContext()), habits, System::currentTimeMillis, Diagnostics::error);
            habits.addListener(shared);
        }
        return shared;
    }

    /**
     * Launches {@code pkg} through {@code launch} unless a block holds it. If one does and it's locked, Habits are
     * refreshed first (a walk may have just finished), then the block screen shows instead if it's still locked.
     * Main thread.
     */
    static void gate(Activity activity, String pkg, Runnable launch) {
        Blocks blocks = get(activity);
        if (pkg == null || BlockWatch.never(activity, pkg) || !blocks.isLockedNow(pkg)) { launch.run(); return; } // Unblocked apps open at once, with no refresh in the way.
        Diagnostics.action("block_shown", pkg);
        BlockScreen screen = new BlockScreen(activity, pkg, launch); screen.show(); // At once: a finished walk found by the refresh opens it from there.
        screen.checking(true); Habits.get(activity).refresh(() -> screen.checking(false));
    }

    private final Habits.Store store; private final Habits habits; private final LongSupplier now; private final BiConsumer<String, Throwable> errors;
    private final List<Block> blocks = new ArrayList<>();
    /** Every package some block holds, locked or not: a cheap first check for the accessibility watch ({@link BlockWatch}). */
    private volatile Set<String> packages = Set.of();
    private LocalDate day; private final Map<String, DayState> today = new HashMap<>(); private final Map<String, Long> unlocks = new HashMap<>();

    /** One block's day: habits that banked an unlock, unlocks spent, and whether the rule was met (open until midnight). */
    private static final class DayState { final Set<String> banked = new LinkedHashSet<>(); int used; boolean open; }

    /** @param now wall-clock milliseconds ({@code System::currentTimeMillis}) */
    Blocks(Habits.Store store, Habits habits, LongSupplier now, BiConsumer<String, Throwable> errors) {
        this.store = store; this.habits = habits; this.now = now; this.errors = errors;
        try {
            String saved = store.get("list");
            if (saved != null) { JSONArray a = new JSONArray(saved); for (int i = 0; i < a.length(); i++) { Block b = Block.fromJson(a.getJSONObject(i)); if (b != null) blocks.add(b); } }
            String d = store.get("day");
            if (d != null) {
                JSONObject o = new JSONObject(d); day = LocalDate.parse(o.getString("date")); JSONObject per = o.getJSONObject("blocks");
                for (Iterator<String> it = per.keys(); it.hasNext(); ) {
                    String id = it.next(); JSONObject s = per.getJSONObject(id); DayState st = new DayState();
                    JSONArray banked = s.optJSONArray("banked"); if (banked != null) for (int i = 0; i < banked.length(); i++) st.banked.add(banked.getString(i));
                    st.used = s.optInt("used"); st.open = s.optBoolean("open"); today.put(id, st);
                }
            }
            String u = store.get("unlocks");
            if (u != null) { JSONObject o = new JSONObject(u); for (Iterator<String> it = o.keys(); it.hasNext(); ) { String id = it.next(); unlocks.put(id, o.getLong(id)); } }
        } catch (JSONException | RuntimeException e) { errors.accept("blocks_load", e); }
        packages = held(blocks);
    }

    // ---- Reads ----

    synchronized List<Block> all() { return List.copyOf(blocks); }
    synchronized Block find(String id) { for (Block b : blocks) if (b.id.equals(id)) return b; return null; }
    /** The block holding this app, or null. */
    synchronized Block blockFor(String pkg) { for (Block b : blocks) if (b.apps.contains(pkg)) return b; return null; }

    /** Every package some block holds (an immutable snapshot, updated on save and delete). Lock-free; any thread. */
    Set<String> blockedPackages() { return packages; }
    private static Set<String> held(List<Block> blocks) { Set<String> out = new HashSet<>(); for (Block b : blocks) out.addAll(b.apps); return Set.copyOf(out); }

    /** Whether opening {@code pkg} now should show the block screen. Cheap; any thread. False for apps no block holds. */
    boolean isLockedNow(String pkg) { Status s = status(pkg); return s != null && s.locked; }
    /** When the running timed unlock for {@code pkg} ends (wall-clock ms), or 0 if none is running. */
    synchronized long unlockEndsAt(String pkg) {
        for (Block b : blocks) if (b.apps.contains(pkg)) { Long end = unlocks.get(b.id); return end != null && end > now.getAsLong() ? end : 0; }
        return 0;
    }

    /** Where {@code pkg} stands after reconciling with today's habits, or null if no block holds it. */
    Status status(String pkg) {
        Seen seen = look(); // Outside our lock: Habits may be asked from inside its own callers.
        synchronized (this) {
            apply(seen);
            for (Block b : blocks) if (b.apps.contains(pkg)) return statusOf(b, seen);
            return null;
        }
    }

    // ---- Changes ----

    /** Brings today's lifts and banked unlocks up to date with Habits. Called on every habits change. */
    void reconcile() { Seen seen = look(); synchronized (this) { apply(seen); } }
    @Override public void habitsChanged() { reconcile(); }

    /**
     * Spends one banked unlock on {@code pkg}'s block: it's open for the block's minutes from now. Returns when it
     * ends (wall-clock ms), or 0 if there was nothing to spend (no block, not timed, nothing banked, or not locked).
     */
    long useUnlock(String pkg) {
        Seen seen = look();
        synchronized (this) {
            apply(seen);
            Block b = null; for (Block x : blocks) if (x.apps.contains(pkg)) b = x;
            if (b == null) return 0;
            Status s = statusOf(b, seen); if (!s.locked || s.unlocksLeft < 1) return 0;
            long end = now.getAsLong() + b.minutes * 60_000L;
            state(b.id).used++; unlocks.put(b.id, end); saveDay(); saveUnlocks();
            return end;
        }
    }

    /**
     * Adds a block, or replaces the one with the same id. Refuses (IllegalArgumentException, showable) an app already
     * in another block, and a "time in app X" habit that gates a block containing X (it could never be done). While a
     * commitment lock holds the block, an easier edit throws IllegalStateException({@link #LOCKED}).
     */
    void save(Block block) {
        for (String id : block.habits) { // Asked outside our lock.
            Habit h = habits.find(id);
            if (h != null && selfDefeating(block, h)) throw new IllegalArgumentException("“" + h.name + "” counts time in an app this block locks, so it could never be done.");
        }
        Block old = find(block.id);
        if (old != null && heldByLock(old) && Block.easier(old, block)) throw new IllegalStateException(LOCKED);
        synchronized (this) {
            for (Block other : blocks) if (!other.id.equals(block.id)) for (String app : block.apps)
                if (other.apps.contains(app)) throw new IllegalArgumentException("An app here is already in another block.");
            int i = indexOf(block.id);
            if (i < 0) blocks.add(block); else { blocks.set(i, block); DayState st = today.get(block.id); if (st != null) st.open = false; } // A harder rule may lock it again today.
            saveList(); saveDay();
        }
        reconcile();
    }

    /** Removes a block (its apps open freely). Throws IllegalStateException({@link #LOCKED}) while a commitment lock holds it. */
    void delete(String id) {
        Block old = find(id); if (old == null) return;
        if (heldByLock(old)) throw new IllegalStateException(LOCKED);
        synchronized (this) {
            int i = indexOf(id); if (i < 0) return;
            blocks.remove(i); today.remove(id); unlocks.remove(id); saveList(); saveDay(); saveUnlocks();
        }
    }

    // ---- Commitment locks (still-qzid) ----

    /** Shown when an edit or delete is refused while a commitment lock holds a block. */
    static final String LOCKED = "A commitment lock holds this block, so it can’t be removed or made easier until the lock ends.";

    /**
     * Whether a commitment lock holds this block: for now, whether {@link HabitLocks#held} holds any of its habits.
     * The commitment-lock task decides the real rule here. Never call while holding the Blocks lock.
     */
    boolean heldByLock(Block block) {
        for (String id : block.habits) if (habits.heldByLock(id) != null) return true;
        return false;
    }

    // ---- Internals ----

    /** What Blocks needs from Habits, read outside the Blocks lock: the day, the habits that exist, and which are done. */
    private record Seen(LocalDate day, Set<String> asked, Map<String, Habit> habits, Set<String> done) {}
    private Seen look() {
        LocalDate d = habits.today(); Set<String> ids = new HashSet<>();
        synchronized (this) { for (Block b : blocks) ids.addAll(b.habits); }
        Map<String, Habit> found = new HashMap<>(); Set<String> done = new HashSet<>();
        for (String id : ids) { Habit h = habits.find(id); if (h == null) continue; found.put(id, h); if (habits.isDoneToday(id)) done.add(id); }
        return new Seen(d, ids, found, done);
    }

    /** Folds what Habits says into today's state: banks unlocks for newly finished habits, and opens blocks whose rule is met. Holds the lock. */
    private void apply(Seen seen) {
        boolean changed = false;
        if (!seen.day.equals(day)) { day = seen.day; today.clear(); changed = true; } // A new day: every block locks again.
        for (Block b : blocks) {
            if (!seen.asked.containsAll(b.habits)) continue; // Saved after we looked: the next look covers it (never open a block on habits not asked about).
            List<Habit> counted = counted(b, seen); int done = 0;
            DayState st = state(b.id);
            for (Habit h : counted) if (seen.done.contains(h.id)) {
                done++;
                if (b.style == Block.Style.TIMED && st.banked.add(h.id)) changed = true; // Once per habit per day, never on flips.
            }
            if (b.style == Block.Style.DAY && !st.open && done >= b.needed(counted.size())) { st.open = true; changed = true; }
            if (b.style == Block.Style.TIMED && !st.open && counted.isEmpty()) { st.open = true; changed = true; } // Nothing left that could bank time: never stay locked on deleted habits.
        }
        if (changed) saveDay();
    }
    private Status statusOf(Block b, Seen seen) {
        DayState st = state(b.id); List<Habit> counted = counted(b, seen); Set<String> done = new HashSet<>();
        for (Habit h : counted) if (seen.done.contains(h.id)) done.add(h.id);
        Long end = unlocks.get(b.id); long ends = end != null && end > now.getAsLong() ? end : 0;
        int left = b.style == Block.Style.TIMED ? Math.max(0, st.banked.size() - st.used) : 0;
        return new Status(b, !st.open && ends == 0, st.open, left, ends, counted, done, b.needed(counted.size()));
    }
    /** The block's habits that still count: not deleted, and not a "time in app X" habit for an app the block locks. */
    private static List<Habit> counted(Block b, Seen seen) {
        List<Habit> out = new ArrayList<>();
        for (String id : b.habits) { Habit h = seen.habits.get(id); if (h != null && !selfDefeating(b, h)) out.add(h); }
        return out;
    }
    static boolean selfDefeating(Block b, Habit h) { return h.kind == Habit.Kind.APP_MINUTES && b.apps.contains(h.app); }

    private DayState state(String id) { return today.computeIfAbsent(id, x -> new DayState()); }
    private int indexOf(String id) { for (int i = 0; i < blocks.size(); i++) if (blocks.get(i).id.equals(id)) return i; return -1; }

    private void saveList() { JSONArray a = new JSONArray(); for (Block b : blocks) a.put(b.toJson()); store.put("list", a.toString()); packages = held(blocks); }
    private void saveDay() {
        if (day == null) return;
        try {
            JSONObject per = new JSONObject();
            for (Map.Entry<String, DayState> e : today.entrySet()) {
                if (indexOf(e.getKey()) < 0) continue; DayState st = e.getValue();
                per.put(e.getKey(), new JSONObject().put("banked", new JSONArray(st.banked)).put("used", st.used).put("open", st.open));
            }
            store.put("day", new JSONObject().put("date", day.toString()).put("blocks", per).toString());
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }
    private void saveUnlocks() {
        long t = now.getAsLong(); unlocks.values().removeIf(end -> end <= t); // Spent ones are gone; the next launch finds it locked.
        store.put("unlocks", new JSONObject(unlocks).toString());
    }

    private static Habits.Store prefs(Context c) {
        SharedPreferences p = c.getSharedPreferences("blocks", 0);
        return new Habits.Store() {
            public String get(String key) { return p.getString(key, null); }
            public void put(String key, String value) { p.edit().putString(key, value).apply(); }
            public void remove(String key) { p.edit().remove(key).apply(); }
            public Set<String> keys() { return new HashSet<>(p.getAll().keySet()); }
        };
    }
}
