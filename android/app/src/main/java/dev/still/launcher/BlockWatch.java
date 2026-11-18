package dev.still.launcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;
import java.util.HashSet;
import java.util.List;
import java.time.LocalDate;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Blocks outside Still: the accessibility service ({@link DictateService}) hands every event here, and when a blocked
 * app comes to the front however it was opened (a notification, recents, another launcher, a link), it is covered
 * with the block screen ({@link BlockActivity}). A running timed unlock is watched too: when it ends while the app is
 * still in front, the block screen covers it again. At the day change, an app open for yesterday is covered again even if
 * it stays in front. While the phone rings or a call is on (a WhatsApp or Signal call screen), nothing is covered; the
 * app in front is checked again when the call ends.
 *
 * Websites: when some block lists sites and a supported browser ({@link Sites#URL_BARS}) is in front, it also reads
 * the text of that browser's address bar (that one node, found by its view id) to tell whether a listed site is open;
 * a blocked site is covered the same way, under its key ({@link Sites#key}). The address is never stored or logged:
 * only the listed domain it matched is.
 *
 * What it reads: the package name of the event and of the window you're using, and a supported browser's address
 * bar as above; nothing else. What it does: starts Still's own block screen. It never taps, types, scrolls or closes anything in another app. Decisions are
 * {@link Blocks}'. See docs/implementation.md#blocks.
 */
final class BlockWatch implements Habits.Listener {
    /** What to do about the app in front. */
    enum Act { NONE, COVER, WATCH_UNLOCK }

    /** One minute left of a timed unlock: a quiet toast, once per unlock. */
    private static final long NUDGE_MS = 60_000, DEBOUNCE_MS = 600, SITE_CHECK_MS = 300, SITE_GAP_MS = 1_000;

    private final AccessibilityService service; private final Handler handler; private final Blocks blocks; private final Habits habits; private LocalDate day;
    private String covered; private long coveredAt; // The last cover started, to skip the burst of events one opening sends.
    private String timing; private long timingEnd; private boolean nudged; // The app whose running unlock is being watched.
    private String edging; private long edgeAt; // The app in front whose block's hours start or stop next, and when.
    private final Runnable expire = this::expired, nudge = this::nudge, edge = this::edge;
    /**
     * A browser's page may have changed: look at its address bar once events settle ({@link #SITE_CHECK_MS}), and no
     * sooner than {@link #SITE_GAP_MS} after the last look, so a playing video or a scroll costs about one read a second.
     */
    private final Runnable siteCheck = this::siteCheck; private boolean sitePending, contentEvents; private long siteReadAt;
    /** The browser whose address bar showed the site last found, so the cover's Back can leave that site in it. */
    private String siteBrowser;
    /** A Bluetooth device connected or disconnected, or a location fix landed: the app in front may now be blocked. */
    private final Runnable around = () -> recheck("surroundings");
    private final BroadcastReceiver screenOn = new BroadcastReceiver() { // The handler's clock stops while the phone sleeps.
        @Override public void onReceive(Context c, Intent i) {
            habits.checkDay(); if (timing != null && System.currentTimeMillis() >= timingEnd) expired(); else schedule();
            if (edging != null && System.currentTimeMillis() >= edgeAt) edge();
        }
    };
    /** A call ending (ringing or in call, back to normal): the app in front is checked again. */
    private final AudioManager.OnModeChangedListener callEnded = mode -> { if (!callMode(mode)) recheck("call_ended"); };

    BlockWatch(AccessibilityService service, Handler handler) {
        this.service = service; this.handler = handler; blocks = Blocks.get(service); habits = Habits.get(service); day = habits.today();
        service.registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
        habits.addListener(this); Surroundings.get(service).addListener(around);
        try { service.getSystemService(AudioManager.class).addOnModeChangedListener(handler::post, callEnded); } catch (RuntimeException e) { Diagnostics.error("block_watch_calls", e); }
        syncEvents();
    }
    void stop() {
        handler.removeCallbacks(expire); handler.removeCallbacks(nudge); handler.removeCallbacks(edge); handler.removeCallbacks(siteCheck); sitePending = false; timing = null; edging = null; habits.removeListener(this); Surroundings.get(service).removeListener(around);
        try { service.unregisterReceiver(screenOn); } catch (IllegalArgumentException ignored) {}
        try { service.getSystemService(AudioManager.class).removeOnModeChangedListener(callEnded); } catch (RuntimeException ignored) {}
    }

    /** A new day locks every DAY block again: the app in front, open for yesterday, is covered even if it stays there. */
    @Override public void habitsChanged() {
        LocalDate now = habits.today(); if (now.equals(day)) return; // Only the day change can lock the app in front; other changes only open things.
        day = now; recheck("new_day");
    }
    private void recheck(String why) { String key = frontKey(); if (key != null) act(key, why); }

    /** Cheap for every event: a set lookup on the event's package; only a blocked app's own event asks anything more. */
    void onEvent(AccessibilityEvent event) {
        if (timing != null && System.currentTimeMillis() >= timingEnd) expired();
        syncEvents();
        int type = event.getEventType();
        CharSequence p = event.getPackageName(); if (p == null) return;
        String pkg = p.toString();
        if (Sites.browser(pkg) && !blocks.blockedSites().isEmpty() && !sitePending) { sitePending = true; handler.postDelayed(siteCheck, siteDelay(SystemClock.elapsedRealtime(), siteReadAt)); }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_VIEW_FOCUSED) return;
        if (!blocks.blockedPackages().contains(pkg) || never(service, pkg)) return;
        if (!pkg.equals(front())) return; // A background window or a stray event: only the app you're using is covered.
        act(pkg, "opened");
    }
    /** A browser is (or was) in front: if its address bar shows a listed site, act on that site. */
    private void siteCheck() {
        sitePending = false; siteReadAt = SystemClock.elapsedRealtime();
        String key = frontSite(); if (key != null) act(key, "opened");
    }

    /** How long to wait before the next address-bar read: events settle first, and reads are at least a second apart. Pure, for tests. */
    static long siteDelay(long now, long lastRead) { return lastRead == 0 ? SITE_CHECK_MS : Math.max(SITE_CHECK_MS, lastRead + SITE_GAP_MS - now); }

    /**
     * Content changes are asked for only while some block lists sites (a browser's address bar changes without a new
     * window), so nobody without site blocks pays for them. Cheap to call on every event.
     */
    private void syncEvents() {
        boolean want = !blocks.blockedSites().isEmpty(); if (want == contentEvents) return;
        try {
            AccessibilityServiceInfo info = service.getServiceInfo(); if (info == null) return;
            if (want) info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED; else info.eventTypes &= ~AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
            service.setServiceInfo(info); contentEvents = want;
        } catch (RuntimeException e) { Diagnostics.error("block_watch_sites", e); }
    }

    private void act(String pkg, String why) {
        Act act = decide(pkg, blocks.blockedPackages(), p -> never(service, p), blocks::isLockedNow, inCall(service));
        switch (act) {
            case COVER -> cover(pkg, why);
            case WATCH_UNLOCK -> watchUnlock(pkg);
            case NONE -> {}
        }
        watchHours(act == Act.COVER ? null : pkg);
    }

    /** The app stays in front: check it again when its block's hours start (or end, which changes nothing but is cheap). */
    private void watchHours(String pkg) {
        handler.removeCallbacks(edge); edging = null;
        if (pkg == null || !blocks.blockedPackages().contains(pkg)) return;
        long at = blocks.nextChange(pkg); if (at == 0) return;
        edging = pkg; edgeAt = at; handler.postDelayed(edge, Math.max(0, at - System.currentTimeMillis()) + 1_000);
    }
    private void edge() {
        String pkg = edging; edging = null; handler.removeCallbacks(edge);
        if (pkg == null) return;
        if (System.currentTimeMillis() < edgeAt) { edging = pkg; handler.postDelayed(edge, edgeAt - System.currentTimeMillis() + 1_000); return; }
        if (pkg.equals(frontKey())) act(pkg, "hours");
    }

    /**
     * What to do about {@code front}, the app in front: cover it if a block holds it and it's locked now, unless it's
     * never blocked or a call is on (ringing or in a call, so a call screen stays usable); watch its running unlock if
     * it's open. Pure, for tests.
     */
    static Act decide(String front, Set<String> blocked, Predicate<String> never, Predicate<String> locked, boolean inCall) {
        if (front == null || !blocked.contains(front) || never.test(front)) return Act.NONE;
        if (!locked.test(front)) return Act.WATCH_UNLOCK;
        return inCall ? Act.NONE : Act.COVER;
    }
    /** Whether the phone is ringing or in a call (a phone call or a voice/video call in an app). No permission needed. */
    static boolean inCall(Context c) {
        try { return callMode(c.getSystemService(AudioManager.class).getMode()); } catch (RuntimeException e) { return false; }
    }
    static boolean callMode(int mode) { return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_CALL_SCREENING
            || mode == AudioManager.MODE_CALL_REDIRECT || mode == AudioManager.MODE_COMMUNICATION_REDIRECT; }

    /** Covers {@code pkg} with the block screen, in its own task over the app. */
    private void cover(String pkg, String why) {
        long now = SystemClock.elapsedRealtime();
        if (pkg.equals(covered) && now - coveredAt < DEBOUNCE_MS) return;
        covered = pkg; coveredAt = now;
        Diagnostics.action("block_cover", pkg + " " + why);
        try { service.startActivity(BlockActivity.intent(service, pkg, Sites.isKey(pkg) ? siteBrowser : null)); } catch (RuntimeException e) { Diagnostics.error("block_cover", e); }
    }

    /** The app is open on a timed unlock: cover it again when the unlock ends, if it's still in front then. */
    private void watchUnlock(String pkg) {
        long end = blocks.unlockEndsAt(pkg); if (end == 0) return; // Open for the day.
        if (pkg.equals(timing) && end == timingEnd) return;
        timing = pkg; timingEnd = end; nudged = false; schedule();
    }
    private void schedule() {
        handler.removeCallbacks(expire); handler.removeCallbacks(nudge);
        if (timing == null) return;
        long left = timingEnd - System.currentTimeMillis();
        handler.postDelayed(expire, Math.max(0, left) + 250); // A beat past the end, so Blocks agrees it's over.
        if (!nudged && left > NUDGE_MS + 5_000) handler.postDelayed(nudge, left - NUDGE_MS);
    }
    private void nudge() {
        if (timing == null || nudged || !timing.equals(frontKey())) return;
        nudged = true; Diagnostics.action("block_nudge", timing); Toast.makeText(service, "A minute left.", Toast.LENGTH_SHORT).show();
    }
    private void expired() {
        String pkg = timing; if (pkg == null) return;
        if (System.currentTimeMillis() < timingEnd) { schedule(); return; }
        timing = null; handler.removeCallbacks(expire); handler.removeCallbacks(nudge);
        if (!pkg.equals(frontKey())) return; // Not in use: its next opening is covered like any other.
        act(pkg, "unlock_ended"); // Covered again, or watched again if another unlock was used meanwhile or its habits were done.
    }

    /** The package of the window you're using: the app in front (its root node's package name, nothing more), or null. */
    private String front() {
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException e) { return null; }
        if (root == null || root.getPackageName() == null) return null;
        return root.getPackageName().toString();
    }
    /** What's in front, as Blocks knows it: a listed site's key if a supported browser shows one, else the app's package. */
    private String frontKey() { String site = frontSite(); return site != null ? site : front(); }

    /**
     * The key of the listed site a supported browser in front shows in its address bar, or null. Reads only that
     * node's text, and only while some block lists sites; skipped while the address is being edited (what's typed
     * there isn't a page yet). The text is matched and dropped, never kept.
     */
    private String frontSite() {
        Set<String> sites = blocks.blockedSites(); if (sites.isEmpty()) return null;
        AccessibilityNodeInfo root;
        try { root = service.getRootInActiveWindow(); } catch (RuntimeException e) { return null; }
        if (root == null || root.getPackageName() == null) return null;
        String browser = root.getPackageName().toString(); String[] ids = Sites.URL_BARS.get(browser); if (ids == null) return null;
        for (String id : ids) {
            List<AccessibilityNodeInfo> found;
            try { found = root.findAccessibilityNodeInfosByViewId(id); } catch (RuntimeException e) { continue; }
            if (found == null) continue;
            for (AccessibilityNodeInfo bar : found) {
                if (bar.isFocused()) return null; // Being typed into.
                CharSequence text = bar.getText(); if (text == null) continue;
                String domain = Sites.match(Sites.normalise(text.toString()), sites);
                if (domain == null) return null;
                siteBrowser = browser; return Sites.key(domain);
            }
        }
        return null;
    }

    // ---- Never blocked ----

    private static Set<String> neverCache; private static long neverAt;

    /**
     * Apps no block may hold, whatever is saved: Still, the phone and dialer, emergency apps, Settings, system UI and
     * keyboards. Block settings don't offer them; the gate and the watch ignore them if an older block holds one.
     */
    static boolean never(Context c, String pkg) { return pkg == null || neverSet(c).contains(pkg); }
    static synchronized Set<String> neverSet(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (neverCache != null && now - neverAt < 60_000) return neverCache;
        Context c = context.getApplicationContext(); Set<String> out = new HashSet<>(Set.of(c.getPackageName(),
            "com.android.systemui", "com.android.settings", "com.android.phone", "com.android.server.telecom", "com.android.dialer",
            "com.google.android.dialer", "com.android.emergency", "com.google.android.apps.safetyhub", "com.android.cellbroadcastreceiver",
            "com.google.android.cellbroadcastreceiver"));
        try { String dialer = c.getSystemService(TelecomManager.class).getDefaultDialerPackage(); if (dialer != null) out.add(dialer); } catch (RuntimeException ignored) {}
        for (String action : new String[]{Settings.ACTION_SETTINGS, Intent.ACTION_DIAL}) {
            try { for (ResolveInfo r : c.getPackageManager().queryIntentActivities(new Intent(action), 0)) out.add(r.activityInfo.packageName); } catch (RuntimeException ignored) {}
        }
        try { for (InputMethodInfo ime : c.getSystemService(InputMethodManager.class).getInputMethodList()) out.add(ime.getPackageName()); } catch (RuntimeException ignored) {}
        neverCache = Set.copyOf(out); neverAt = now; return neverCache;
    }
}
