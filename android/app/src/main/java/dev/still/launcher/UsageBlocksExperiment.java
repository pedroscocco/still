package dev.still.launcher;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.LinearLayout;

/**
 * Experiment "Blocks without accessibility" (docs/notes/2026-11-30-blocks-without-accessibility.md): blocked apps
 * opened from a notification, recents or anywhere else are covered using usage access ({@link UsageBlocksWatch})
 * instead of Still's accessibility service, which bank apps like Nubank refuse to run beside. Needs Still to be the
 * home screen (so Android lets it bring the block screen up from the background) and usage access. Websites still
 * need the accessibility service. Off: the watch stops and nothing else changes.
 */
final class UsageBlocksExperiment implements Experiment, Experiment.Background, Experiment.BlocksOutside {
    public String id() { return "usageblocks"; }
    public String title() { return "Blocks without accessibility"; }
    public String description() { return "Catches blocked apps opened from notifications or recents without Still’s accessibility switch, which some bank apps refuse to run beside. Websites still need the switch."; }

    public void on(Context c) { UsageBlocksWatch.start(c); }
    public void off(Context c) { UsageBlocksWatch.stop(); }
    public void start(Context app) { UsageBlocksWatch.start(app); }

    /** Caught outside Still this way: Still is home and has usage access. */
    public boolean catchesOutside(Context c) { return home(c) && AppTimeSource.INSTANCE.available(c); }

    public void settings(Activity a, Ink ink, LinearLayout panel) {
        boolean home = home(a), usage = AppTimeSource.INSTANCE.available(a);
        if (home && usage) panel.addView(ink.text(DictateService.enabled(a) ? "Ready. Still’s accessibility switch is on too, so that does the catching until you turn it off." : "Ready. Blocked apps are caught however they open.", 14, ink.soft, ink.sans));
        if (!home) {
            panel.addView(ink.text("Needs Still as your home screen, so it can bring the block screen up over other apps.", 14, ink.soft, ink.sans));
            panel.addView(ink.link("Make Still your home", () -> a.startActivityForResult(a.getSystemService(RoleManager.class).createRequestRoleIntent(RoleManager.ROLE_HOME), 1)));
        }
        if (!usage) {
            panel.addView(ink.text("Needs usage access, to see which app is in front.", 14, ink.soft, ink.sans));
            panel.addView(ink.link("Allow usage access", () -> {
                try { a.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + a.getPackageName()))); }
                catch (ActivityNotFoundException | SecurityException e) { try { a.startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); } catch (RuntimeException ignored) {} }
            }));
        }
    }

    static boolean home(Context c) {
        try { return c.getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_HOME); } catch (RuntimeException e) { return false; }
    }
}
