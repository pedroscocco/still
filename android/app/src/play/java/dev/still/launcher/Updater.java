package dev.still.launcher;

import android.content.Context;
import org.json.JSONObject;

/**
 * The Play build never updates itself: Google Play's policy allows updates only through Play, so this build
 * has no installer code, no REQUEST_INSTALL_PACKAGES and no InstallReceiver (see src/play/AndroidManifest.xml).
 * Same calls as the sideloaded build's Updater (src/selfupdate), all doing nothing.
 */
final class Updater {
    static final boolean SUPPORTED = false;
    static void afterLaunch(Context c) {}
    static void check(Context c, Api api) {}
    static JSONObject stagedRelease(Context c) { return null; }
    static boolean needsConfirmation(Context c) { return false; }
    static void needsConfirmation(Context c, boolean value) {}
    static void applyStaged(Context c, boolean auto) {}
    static boolean askInstallPermission(android.app.Activity a) { return false; }
    static void install(Context c, Api api, JSONObject release) throws Exception { throw new Exception("Still updates through Google Play."); }
}
