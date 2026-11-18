package dev.still.launcher;

import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * A commitment lock on one block: until the end of {@link #until} (a local day, as {@link Habits#today()} counts
 * days) the block can only get stricter than it was when the lock started. Immutable. {@link Blocks} stores it and
 * asks {@link #activeOn}; nothing can end it early. See docs/implementation.md#blocks.
 *
 * Clock: the lock also remembers when it started as wall time, {@code elapsedRealtime} and the boot count, and how
 * much real time was left until the end of {@code until} then. Within the same boot it stays on until that real time
 * has passed, so moving the phone's date forward doesn't end it; after a reboot only the date counts (so a wrong
 * clock can never trap anyone past a restart).
 */
final class BlockLock {
    /** What a held habit was when the lock started: its target is the floor, and its kind and app can't change. */
    record Held(int target, Habit.Kind kind, String app) {}

    /** The device clocks the lock needs; {@link Blocks} supplies the phone's, tests their own. */
    interface Clock {
        /** {@code SystemClock.elapsedRealtime()}: milliseconds since boot, including sleep. */
        long elapsed();
        /** {@code Settings.Global.BOOT_COUNT}, or -1 if unknown (then only the date counts). */
        int boot();
        ZoneId zone();
        /** No uptime or boot count: only the date counts. */
        Clock DATE_ONLY = new Clock() { public long elapsed() { return 0; } public int boot() { return -1; } public ZoneId zone() { return ZoneId.systemDefault(); } };
    }

    /** The longest lock: a year from today, so a slip in the date picker can't hold anything for longer. */
    static final int MAX_DAYS = 366;

    final LocalDate until;
    /** The block as it was when the lock started: edits are compared with this, not with later, stricter versions. */
    final Block snapshot;
    /** The block's habits that existed when it started, by id. */
    final Map<String, Held> habits;
    final long startWall, startElapsed; final int boot;
    /** Real milliseconds from the start to the end of {@link #until} in the time zone of the time. */
    final long realLength;

    BlockLock(LocalDate until, Block snapshot, Map<String, Held> habits, long startWall, long startElapsed, int boot, long realLength) {
        this.until = until; this.snapshot = snapshot; this.habits = Map.copyOf(habits);
        this.startWall = startWall; this.startElapsed = startElapsed; this.boot = boot; this.realLength = realLength;
    }

    /** A lock on {@code block} until the end of {@code until}, starting now. */
    static BlockLock start(Block block, Map<String, Held> habits, LocalDate until, long wall, Clock clock) {
        long end = until.plusDays(1).atStartOfDay(clock.zone()).toInstant().toEpochMilli();
        return new BlockLock(until, block, habits, wall, clock.elapsed(), clock.boot(), Math.max(0, end - wall));
    }

    /**
     * Whether the lock still holds on local day {@code today}: until the day after {@link #until} begins, or, in the
     * same boot, until the real time it had left has passed (a date moved forward doesn't end it).
     */
    boolean activeOn(LocalDate today, Clock clock) {
        if (!today.isAfter(until)) return true;
        if (boot < 0 || clock.boot() != boot) return false; // Rebooted (or unknown): the date is all we have.
        long ran = clock.elapsed() - startElapsed;
        return ran >= 0 && ran < realLength;
    }

    /**
     * "Locked until Tue 25 Nov", or, when only real time still holds it (the phone's date was moved past that day in
     * this boot), says so, so the date shown never looks wrong.
     */
    String statusText(LocalDate today) {
        return today.isAfter(until) ? "Locked until " + untilText() + " ends in real time (the phone’s date moved)" : "Locked until " + untilText();
    }

    /** "Tue 25 Nov". */
    String untilText() { return day(until); }
    static String day(LocalDate d) { return d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)); }

    JSONObject toJson() {
        try {
            JSONObject hs = new JSONObject();
            for (Map.Entry<String, Held> e : habits.entrySet())
                hs.put(e.getKey(), new JSONObject().put("target", e.getValue().target).put("kind", e.getValue().kind.name()).put("app", e.getValue().app == null ? JSONObject.NULL : e.getValue().app));
            return new JSONObject().put("until", until.toString()).put("snapshot", snapshot.toJson()).put("habits", hs)
                .put("wall", startWall).put("elapsed", startElapsed).put("boot", boot).put("length", realLength);
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    /** A stored lock. Throws on anything unreadable; Blocks then drops it (a lock it can't read never traps anyone). */
    static BlockLock fromJson(JSONObject o) throws JSONException {
        Block snap = Block.fromJson(o.getJSONObject("snapshot")); if (snap == null) throw new JSONException("snapshot");
        Map<String, Held> hs = new HashMap<>(); JSONObject h = o.optJSONObject("habits");
        if (h != null) for (Iterator<String> it = h.keys(); it.hasNext(); ) {
            String id = it.next(); JSONObject x = h.getJSONObject(id);
            hs.put(id, new Held(x.getInt("target"), Habit.Kind.valueOf(x.getString("kind")), x.isNull("app") ? null : x.optString("app", null)));
        }
        return new BlockLock(LocalDate.parse(o.getString("until")), snap, hs, o.optLong("wall"), o.optLong("elapsed"), o.optInt("boot", -1), o.optLong("length"));
    }
}
