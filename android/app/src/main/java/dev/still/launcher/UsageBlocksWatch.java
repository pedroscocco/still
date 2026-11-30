package dev.still.launcher;

import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.Set;

/**
 * Experiment "Blocks without accessibility" ({@link UsageBlocksExperiment}): the same job as {@link BlockWatch}, but
 * it learns which app is in front from usage events ({@code UsageStatsManager.queryEvents}, {@code ACTIVITY_RESUMED})
 * instead of the accessibility service, and covers a locked app with {@link BlockActivity}. Starting that activity from
 * the background works because Still is the default home: Android lets the home app start activities from the
 * background. See docs/notes/2026-11-30-blocks-without-accessibility.md.
 *
 * It polls, on its own thread, only while the screen is on, and quickly only while some block holds an app. While a
 * blocked app stays in front it asks Blocks again every {@link #RECHECK_MS}, which also covers a timed unlock running
 * out, a block's hours starting, the day changing and a call ending. What it reads: package names and times of
 * activities coming to the front. Nothing else.
 */
final class UsageBlocksWatch {
    static final long POLL_MS = 500, IDLE_MS = 10_000, RECHECK_MS = 2_000, DEBOUNCE_MS = 1_500, LOOK_BACK_MS = 10 * 60_000;
    private static final String TAG = "StillUsageBlocks";
    @android.annotation.SuppressLint("StaticFieldLeak") // Holds only the application context.
    private static UsageBlocksWatch running;

    static synchronized void start(Context c) { if (running == null) running = new UsageBlocksWatch(c.getApplicationContext()); }
    static synchronized void stop() { if (running != null) { running.halt(); running = null; } }

    private final Context app; private final HandlerThread thread; private final Handler handler; private final UsageStatsManager usage; private final long pollMs;
    private final Runnable tick = this::tick;
    private boolean screenOn; private long lastTs; private String front; private long frontAt, checkedAt; private boolean changed;
    private String covered; private long coveredAt;
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            screenOn = Intent.ACTION_SCREEN_ON.equals(i.getAction());
            handler.removeCallbacks(tick); if (screenOn) handler.post(tick);
        }
    };

    private UsageBlocksWatch(Context app) {
        this.app = app; usage = app.getSystemService(UsageStatsManager.class);
        long debugPoll = BuildConfig.DEBUG ? app.getSharedPreferences("still", 0).getLong("experiment_usageblocks_poll_ms", 0) : 0; // Measuring other intervals on an emulator.
        pollMs = debugPoll > 0 ? debugPoll : POLL_MS;
        thread = new HandlerThread("still-usage-blocks"); thread.start(); handler = new Handler(thread.getLooper());
        lastTs = System.currentTimeMillis() - LOOK_BACK_MS; // The first look finds the app in front now.
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON); f.addAction(Intent.ACTION_SCREEN_OFF);
        app.registerReceiver(screen, f, null, handler);
        screenOn = app.getSystemService(PowerManager.class).isInteractive();
        if (screenOn) handler.post(tick);
        Diagnostics.action("exp_usageblocks_watch", "start " + pollMs + "ms");
    }
    private void halt() {
        try { app.unregisterReceiver(screen); } catch (IllegalArgumentException ignored) {}
        handler.removeCallbacksAndMessages(null); thread.quitSafely();
        Diagnostics.action("exp_usageblocks_watch", "stop");
    }

    private void tick() {
        if (!screenOn) return;
        Blocks blocks = Blocks.get(app); Set<String> blocked = blocks.blockedPackages();
        if (blocked.isEmpty()) { lastTs = System.currentTimeMillis(); front = null; handler.postDelayed(tick, IDLE_MS); return; } // Nothing to watch: a cheap look now and then.
        try { read(); } catch (RuntimeException e) { Diagnostics.error("exp_usageblocks_read", e); }
        long now = System.currentTimeMillis();
        if (front != null && blocked.contains(front) && (changed || now - checkedAt >= RECHECK_MS)) {
            String why = changed ? "opened" : "recheck"; changed = false; checkedAt = now;
            try { act(blocks, blocked, why, now); } catch (RuntimeException e) { Diagnostics.error("exp_usageblocks_act", e); }
        }
        changed = false;
        handler.postDelayed(tick, pollMs);
    }

    /** New usage events since the last look: the latest activity to come to the front decides what's in front. */
    private void read() {
        long now = System.currentTimeMillis();
        UsageEvents events = Build.VERSION.SDK_INT >= 35
            ? usage.queryEvents(new UsageEventsQuery.Builder(lastTs + 1, now + 1).setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED).build())
            : usage.queryEvents(lastTs + 1, now + 1);
        if (events == null) return;
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            long ts = e.getTimeStamp(); if (ts > lastTs) lastTs = ts; // Not "now": an event can land a moment after its own time.
            if (e.getEventType() != UsageEvents.Event.ACTIVITY_RESUMED) continue;
            String pkg = e.getPackageName(); if (pkg == null) continue;
            if (!pkg.equals(front)) { front = pkg; frontAt = ts; changed = true; }
            else if (ts > frontAt) { frontAt = ts; changed = true; } // The same app again (back from its own cover, say): look again.
        }
    }

    private void act(Blocks blocks, Set<String> blocked, String why, long now) {
        String pkg = front;
        BlockWatch.Act act = BlockWatch.decide(pkg, blocked, p -> BlockWatch.never(app, p), blocks::isLockedNow, BlockWatch.inCall(app));
        if (act != BlockWatch.Act.COVER) return;
        if (DictateService.enabled(app)) return; // The accessibility watch covers it already; two covers would fight.
        if (!UsageBlocksExperiment.home(app) && !BuildConfig.DEBUG) return; // Android would refuse the start from the background (debug builds try anyway, to see it refused).
        long t = SystemClock.elapsedRealtime();
        if (pkg.equals(covered) && t - coveredAt < DEBOUNCE_MS) return;
        covered = pkg; coveredAt = t;
        long late = now - frontAt;
        Diagnostics.action("exp_usageblocks_cover", pkg + " " + why + " " + late + "ms");
        if (BuildConfig.DEBUG) Log.i(TAG, "cover " + pkg + " " + why + " resumedAt=" + frontAt + " coverAt=" + now + " late=" + late);
        try { app.startActivity(BlockActivity.intent(app, pkg, null)); } catch (RuntimeException e) { Diagnostics.error("exp_usageblocks_cover", e); }
    }
}
