package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.time.ZoneId;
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
    /**
     * Where a package stands: its block, whether it's locked now, and what's left. Null from {@link #status} for apps no
     * block holds. {@code applies}: the block's hours, places and devices hold now (or can't be told: {@code unsure},
     * which counts as applying); when it doesn't apply, the app isn't locked. {@code tagged}: its tag was tapped
     * today (it counts as one habit done; {@code needed} counts the tag as one of the block's habits).
     */
    record Status(Block block, boolean locked, boolean openForDay, int unlocksLeft, long unlockEndsAt, List<Habit> counted, Set<String> done, int needed, boolean applies, boolean unsure, boolean tagged) {
        /** Habits still to do (counted and not done), in the block's order. */
        List<Habit> left() { List<Habit> out = new ArrayList<>(); for (Habit h : counted) if (!done.contains(h.id)) out.add(h); return out; }
    }

    @android.annotation.SuppressLint("StaticFieldLeak") // Holds the application context only.
    private static Blocks shared;

    /** The phone's blocks. The first call also starts reconciling on every habits change. */
    static synchronized Blocks get(Context context) {
        if (shared == null) {
            Habits habits = Habits.get(context);
            int boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); // Fixed for this process's life.
            BlockLock.Clock clock = new BlockLock.Clock() {
                public long elapsed() { return SystemClock.elapsedRealtime(); } public int boot() { return boot; } public ZoneId zone() { return ZoneId.systemDefault(); }
            };
            shared = new Blocks(prefs(context.getApplicationContext()), habits, System::currentTimeMillis, clock, Surroundings.get(context), Diagnostics::error);
            habits.addListener(shared);
        }
        return shared;
    }

    /**
     * Launches {@code pkg} through {@code launch} at once unless it's locked right now (apps that are never blocked,
     * and any app while the phone rings or is in a call, always launch). If it's locked, the block screen shows at
     * once, and habit sources refresh behind it ("Checking today’s habits…"); if the refresh finds the habits done,
     * the screen opens the app itself. Returns the screen showing, or null if the app launched. Main thread.
     */
    static BlockScreen gate(Activity activity, String pkg, Runnable launch) {
        Blocks blocks = get(activity);
        if (pkg == null || BlockWatch.never(activity, pkg) || !blocks.isLockedNow(pkg) || BlockWatch.inCall(activity)) { launch.run(); return null; } // Unblocked apps open at once, with no refresh in the way.
        Diagnostics.action("block_shown", pkg);
        BlockScreen screen = new BlockScreen(activity, pkg, launch); screen.show(); // At once: a finished walk found by the refresh opens it from there.
        screen.checking(true); Habits.get(activity).refresh(() -> screen.checking(false));
        return screen;
    }

    private final Habits.Store store; private final Habits habits; private final LongSupplier now; private final BlockLock.Clock lockClock; private final BlockWhen.Sense sense; private final BiConsumer<String, Throwable> errors;
    private final List<Block> blocks = new ArrayList<>();
    /** Every package some block holds, locked or not: a cheap first check for the accessibility watch ({@link BlockWatch}). */
    private volatile Set<String> packages = Set.of(), sites = Set.of();
    private LocalDate day; private final Map<String, DayState> today = new HashMap<>(); private final Map<String, Long> unlocks = new HashMap<>();
    private final Map<String, BlockLock> locks = new HashMap<>();

    /**
     * One block's day: habits that banked an unlock (a tag banks as {@link #TAG} + its hash), unlocks spent, whether the
     * rule was met (open until midnight), and the tags tapped for it.
     */
    private static final class DayState { final Set<String> banked = new LinkedHashSet<>(); int used; boolean open; final Set<String> tags = new LinkedHashSet<>(); }
    /** The prefix of a tag's entry among a TIMED block's banked unlocks. */
    static final String TAG = "tag:";

    /** With commitment locks that end by the date alone (no uptime or boot count). */
    Blocks(Habits.Store store, Habits habits, LongSupplier now, BiConsumer<String, Throwable> errors) { this(store, habits, now, BlockLock.Clock.DATE_ONLY, BlockWhen.Sense.NONE, errors); }
    Blocks(Habits.Store store, Habits habits, LongSupplier now, BlockLock.Clock lockClock, BiConsumer<String, Throwable> errors) { this(store, habits, now, lockClock, BlockWhen.Sense.NONE, errors); }
    /**
     * @param now wall-clock milliseconds ({@code System::currentTimeMillis})
     * @param lockClock uptime, boot count and zone (the zone also places a block's hours on the wall clock), so a
     *     commitment lock survives the date being moved forward
     * @param sense where the phone is and what's connected, for blocks that apply only at places or with devices
     */
    Blocks(Habits.Store store, Habits habits, LongSupplier now, BlockLock.Clock lockClock, BlockWhen.Sense sense, BiConsumer<String, Throwable> errors) {
        this.store = store; this.habits = habits; this.now = now; this.lockClock = lockClock; this.sense = sense; this.errors = errors;
        try {
            String saved = store.get("list");
            if (saved != null) { JSONArray a = new JSONArray(saved); for (int i = 0; i < a.length(); i++) { Block b = Block.fromJson(a.getJSONObject(i)); if (b != null) blocks.add(b); } }
            String d = store.get("day");
            if (d != null) {
                JSONObject o = new JSONObject(d); day = LocalDate.parse(o.getString("date")); JSONObject per = o.getJSONObject("blocks");
                for (Iterator<String> it = per.keys(); it.hasNext(); ) {
                    String id = it.next(); JSONObject s = per.getJSONObject(id); DayState st = new DayState();
                    JSONArray banked = s.optJSONArray("banked"); if (banked != null) for (int i = 0; i < banked.length(); i++) st.banked.add(banked.getString(i));
                    JSONArray tags = s.optJSONArray("tags"); if (tags != null) for (int i = 0; i < tags.length(); i++) st.tags.add(tags.getString(i));
                    st.used = s.optInt("used"); st.open = s.optBoolean("open"); today.put(id, st);
                }
            }
            String u = store.get("unlocks");
            if (u != null) { JSONObject o = new JSONObject(u); for (Iterator<String> it = o.keys(); it.hasNext(); ) { String id = it.next(); unlocks.put(id, o.getLong(id)); } }
        } catch (JSONException | RuntimeException e) { errors.accept("blocks_load", e); }
        String l = store.get("locks");
        if (l != null) try {
            JSONObject o = new JSONObject(l);
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                String id = it.next();
                try { locks.put(id, BlockLock.fromJson(o.getJSONObject(id))); } catch (JSONException | RuntimeException e) { errors.accept("block_lock_load", e); }
            }
        } catch (JSONException e) { errors.accept("block_lock_load", e); }
        packages = held(blocks); sites = domains(blocks);
    }

    // ---- Reads ----

    synchronized List<Block> all() { return List.copyOf(blocks); }
    synchronized Block find(String id) { for (Block b : blocks) if (b.id.equals(id)) return b; return null; }
    /** The block holding this app, or null. */
    synchronized Block blockFor(String pkg) { for (Block b : blocks) if (b.holds(pkg)) return b; return null; }

    /**
     * Every package some block holds, and each listed site's key ({@link Sites#key}): an immutable snapshot, updated on
     * save and delete. Lock-free; any thread.
     */
    Set<String> blockedPackages() { return packages; }
    /** Every domain some block lists (an immutable snapshot, like {@link #blockedPackages}); empty when no block lists sites. Lock-free. */
    Set<String> blockedSites() { return sites; }
    private static Set<String> held(List<Block> blocks) { Set<String> out = new HashSet<>(); for (Block b : blocks) out.addAll(b.keys()); return Set.copyOf(out); }
    private static Set<String> domains(List<Block> blocks) { Set<String> out = new HashSet<>(); for (Block b : blocks) out.addAll(b.sites); return Set.copyOf(out); }

    /** Whether opening {@code pkg} now should show the block screen. Cheap; any thread. False for apps no block holds. */
    boolean isLockedNow(String pkg) { Status s = status(pkg); return s != null && s.locked; }
    /** When the running timed unlock for {@code pkg} ends (wall-clock ms), or 0 if none is running. */
    synchronized long unlockEndsAt(String pkg) {
        for (Block b : blocks) if (b.holds(pkg)) { Long end = unlocks.get(b.id); return end != null && end > now.getAsLong() ? end : 0; }
        return 0;
    }

    /**
     * Where {@code pkg} stands after reconciling with today's habits, or null if no block holds it. Asks whether its
     * block applies now (hours, then devices, then places: the location is only looked at when the rest holds).
     */
    Status status(String pkg) {
        Seen seen = look(); // Outside our lock: Habits may be asked from inside its own callers.
        Block b = blockFor(pkg); BlockWhen.Answer applies = b == null ? BlockWhen.Answer.YES : appliesNow(b); // Outside our lock too: the sense may ask the system.
        synchronized (this) {
            apply(seen);
            for (Block x : blocks) if (x.holds(pkg)) return statusOf(x, seen, b != null && x.when.equals(b.when) ? applies : BlockWhen.Answer.UNSURE); // Changed between: applies until the next look.
            return null;
        }
    }

    /** Whether {@code b}'s hours, places and devices hold right now (UNSURE counts as applying). No lock needed. */
    BlockWhen.Answer appliesNow(Block b) {
        if (b.when.always()) return BlockWhen.Answer.YES;
        return b.when.evaluate(java.time.Instant.ofEpochMilli(now.getAsLong()).atZone(lockClock.zone()).toLocalDateTime(), sense);
    }

    /**
     * When {@code pkg}'s block next starts or stops applying by its hours (wall-clock ms), or 0 if it has none (or
     * no block holds it). The accessibility watch checks the app in front again then.
     */
    long nextChange(String pkg) {
        Block b = blockFor(pkg); if (b == null) return 0;
        java.time.ZoneId zone = lockClock.zone();
        java.time.LocalDateTime edge = b.when.nextEdge(java.time.Instant.ofEpochMilli(now.getAsLong()).atZone(zone).toLocalDateTime());
        return edge == null ? 0 : edge.atZone(zone).toInstant().toEpochMilli(); // A wall time in a DST gap moves forward, as the clock does.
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
            Block b = null; for (Block x : blocks) if (x.holds(pkg)) b = x;
            if (b == null) return 0;
            Status s = statusOf(b, seen, BlockWhen.Answer.YES); if (!s.locked || s.unlocksLeft < 1) return 0; // Spent only from the block screen, which shows only while it applies.
            long end = now.getAsLong() + b.minutes * 60_000L;
            state(b.id).used++; unlocks.put(b.id, end); saveDay(); saveUnlocks();
            return end;
        }
    }

    /**
     * Adds a block, or replaces the one with the same id. Refuses (IllegalArgumentException, showable) an app already
     * in another block, a site in another block or under or over one there ({@link Sites#clash}: the most specific
     * listed domain decides, so m.youtube.com in a looser block would open what a locked youtube.com block holds), and a "time in app X" habit that gates a block containing X (it could never be done). While a
     * commitment lock holds the block, an edit looser than the block was when the lock started throws
     * IllegalStateException with {@link Block#loosens}' reason.
     */
    void save(Block block) {
        for (String id : block.habits) { // Asked outside our lock.
            Habit h = habits.find(id);
            if (h != null && selfDefeating(block, h)) throw new IllegalArgumentException("“" + h.name + "” counts time in an app this block locks, so it could never be done.");
        }
        BlockLock lock = lockOf(block.id); // Compared with the block when the lock started, so a stricter edit can be undone.
        if (lock != null) { String why = Block.loosens(lock.snapshot, block); if (why != null) throw new IllegalStateException(why); }
        synchronized (this) {
            for (Block other : blocks) if (!other.id.equals(block.id)) for (String app : block.apps)
                if (other.apps.contains(app)) throw new IllegalArgumentException("An app here is already in another block.");
            for (Block other : blocks) if (!other.id.equals(block.id)) for (String site : block.sites) {
                String why = Sites.clash(site, other.sites); if (why != null) throw new IllegalArgumentException(why);
            }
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
            if (locks.remove(id) != null) saveLocks();
        }
    }

    /**
     * An NFC tag was tapped ({@link Tags#hash} of its UID): it counts as done today for every block it unlocks, once a
     * day like a habit (a TIMED block banks one unlock for it). Returns whether any block has that tag.
     */
    boolean tagTapped(String hash) {
        if (hash == null) return false;
        Seen seen = look();
        synchronized (this) {
            boolean any = false;
            for (Block b : blocks) if (hash.equals(b.tag)) { any = true; state(b.id).tags.add(hash); }
            if (any) { saveDay(); apply(seen); }
            return any;
        }
    }
    /** Whether some block has this tag. */
    synchronized boolean knowsTag(String hash) { for (Block b : blocks) if (hash != null && hash.equals(b.tag)) return true; return false; }

    // ---- Commitment locks ----

    /** Shown when a locked block's delete is refused (edits say exactly what they'd loosen; see {@link Block#loosens}). */
    static final String LOCKED = "This block is locked, so it can’t be deleted until the lock ends.";

    /** Whether a commitment lock holds this block now. Never call while holding the Blocks lock. */
    boolean heldByLock(Block block) { return lockOf(block.id) != null; }

    /**
     * The commitment lock holding this block now, or null. A lock that has ended is dropped here. Any thread; never
     * call while holding the Blocks lock (it asks Habits for the day).
     */
    BlockLock lockOf(String blockId) {
        LocalDate d = habits.today();
        synchronized (this) { prune(d); return locks.get(blockId); }
    }

    /**
     * Locks the saved block until the end of {@code until} (today at the earliest, {@link BlockLock#MAX_DAYS} at the
     * latest), taking a snapshot of it and of its habits' targets, kinds and apps. A locked block can only be locked
     * for longer: an earlier date throws IllegalArgumentException (showable).
     */
    BlockLock lockUntil(String blockId, LocalDate until) {
        LocalDate d = habits.today(); Block b = find(blockId);
        if (b == null) throw new IllegalArgumentException("That block is gone.");
        if (until.isBefore(d)) throw new IllegalArgumentException("Choose today or a later day.");
        if (until.isAfter(d.plusDays(BlockLock.MAX_DAYS))) throw new IllegalArgumentException("A lock can last a year at most.");
        Map<String, BlockLock.Held> held = new HashMap<>(); // Asked outside our lock.
        for (String id : b.habits) { Habit h = habits.find(id); if (h != null) held.put(id, new BlockLock.Held(h.target, h.kind, h.app)); }
        synchronized (this) {
            prune(d);
            Block now = find(blockId); if (now == null) throw new IllegalArgumentException("That block is gone.");
            if (!now.equals(b)) throw new IllegalArgumentException("The block just changed. Try again."); // Saved between our reads.
            BlockLock old = locks.get(blockId);
            if (old != null && !until.isAfter(old.until)) throw new IllegalArgumentException("It’s already locked until " + old.untilText() + ".");
            // Extending takes a fresh snapshot: edits under the old lock could only tighten, so it's never looser.
            BlockLock lock = BlockLock.start(b, held, until, now(), lockClock);
            locks.put(blockId, lock); saveLocks();
            return lock;
        }
    }

    /**
     * How commitment locks hold this habit ({@link HabitLocks#held}): the highest target any locked block's snapshot
     * had for it, never removable or measured differently; null if no lock holds it.
     */
    HabitLocks.Hold holdFor(String habitId) {
        LocalDate d = habits.today(); int floor = -1; LocalDate end = null;
        synchronized (this) {
            prune(d);
            for (BlockLock l : locks.values()) {
                BlockLock.Held h = l.habits.get(habitId); if (h == null) continue;
                floor = Math.max(floor, h.target()); if (end == null || l.until.isAfter(end)) end = l.until;
            }
        }
        return floor < 0 ? null : new HabitLocks.Hold(floor, false, end);
    }

    /** Drops locks that have ended (or whose block is gone). Holds the lock. */
    private void prune(LocalDate d) {
        if (locks.entrySet().removeIf(e -> indexOf(e.getKey()) < 0 || !e.getValue().activeOn(d, lockClock))) saveLocks();
    }
    private long now() { return now.getAsLong(); }
    private void saveLocks() {
        JSONObject o = new JSONObject();
        try { for (Map.Entry<String, BlockLock> e : locks.entrySet()) o.put(e.getKey(), e.getValue().toJson()); } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        store.put("locks", o.toString());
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
            int parts = counted.size() + (b.tag == null ? 0 : 1); // The tag counts as one more habit.
            if (tagged(b, st)) { done++; if (b.style == Block.Style.TIMED && st.banked.add(TAG + b.tag)) changed = true; }
            if (b.style == Block.Style.DAY && !st.open && done >= b.needed(parts)) { st.open = true; changed = true; }
            if (b.style == Block.Style.TIMED && !st.open && parts == 0) { st.open = true; changed = true; } // Nothing left that could bank time: never stay locked on deleted habits.
        }
        if (changed) saveDay();
    }
    private Status statusOf(Block b, Seen seen, BlockWhen.Answer applies) {
        DayState st = state(b.id); List<Habit> counted = counted(b, seen); Set<String> done = new HashSet<>();
        for (Habit h : counted) if (seen.done.contains(h.id)) done.add(h.id);
        Long end = unlocks.get(b.id); long ends = end != null && end > now.getAsLong() ? end : 0;
        int left = b.style == Block.Style.TIMED ? Math.max(0, st.banked.size() - st.used) : 0;
        boolean on = applies != BlockWhen.Answer.NO;
        return new Status(b, on && !st.open && ends == 0, st.open, left, ends, counted, done, b.needed(counted.size() + (b.tag == null ? 0 : 1)), on, applies == BlockWhen.Answer.UNSURE, tagged(b, st));
    }
    private static boolean tagged(Block b, DayState st) { return b.tag != null && st.tags.contains(b.tag); }
    /** The block's habits that still count: not deleted, and not a "time in app X" habit for an app the block locks. */
    private static List<Habit> counted(Block b, Seen seen) {
        List<Habit> out = new ArrayList<>();
        for (String id : b.habits) { Habit h = seen.habits.get(id); if (h != null && !selfDefeating(b, h)) out.add(h); }
        return out;
    }
    static boolean selfDefeating(Block b, Habit h) { return h.kind == Habit.Kind.APP_MINUTES && b.apps.contains(h.app); }

    private DayState state(String id) { return today.computeIfAbsent(id, x -> new DayState()); }
    private int indexOf(String id) { for (int i = 0; i < blocks.size(); i++) if (blocks.get(i).id.equals(id)) return i; return -1; }

    private void saveList() { JSONArray a = new JSONArray(); for (Block b : blocks) a.put(b.toJson()); store.put("list", a.toString()); packages = held(blocks); sites = domains(blocks); }
    private void saveDay() {
        if (day == null) return;
        try {
            JSONObject per = new JSONObject();
            for (Map.Entry<String, DayState> e : today.entrySet()) {
                if (indexOf(e.getKey()) < 0) continue; DayState st = e.getValue();
                per.put(e.getKey(), new JSONObject().put("banked", new JSONArray(st.banked)).put("used", st.used).put("open", st.open).put("tags", new JSONArray(st.tags)));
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
