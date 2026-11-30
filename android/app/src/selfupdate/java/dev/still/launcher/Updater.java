package dev.still.launcher;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Over-the-air app updates from the companion. Automatic mode checks on resume, downloads and verifies
 * in the background, then installs while Still is out of view. Android 12+ allows an app to update itself
 * without a prompt; if Android still asks (e.g. the first install came from a file manager), Still asks
 * once, the next time it is opened.
 */
final class Updater {
    private static final long CHECK_EVERY = 15 * 60_000L, RETRY_APPLY = 60 * 60_000L;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    static final String AUTO = "auto";
    /** This build updates itself from the companion (debug and sideloaded release; the Play build updates through Play). */
    static final boolean SUPPORTED = true;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("still", 0); }
    private static File staged(Context c) { File dir = new File(c.getFilesDir(), "updates"); dir.mkdirs(); return new File(dir, "still.apk"); }

    /** Call once per process start: records a completed update and removes its staged file. */
    static void afterLaunch(Context c) {
        long previous = prefs(c).getLong("installedVersion", 0);
        if (previous != BuildConfig.VERSION_CODE) {
            if (previous != 0) Diagnostics.action("updated", previous + " -> " + BuildConfig.VERSION_CODE + " (" + BuildConfig.VERSION_NAME + ")");
            prefs(c).edit().putLong("installedVersion", BuildConfig.VERSION_CODE).remove("staged").remove("needsConfirm").remove("lastApply").remove("lastUpdateCheck").remove("autoPending").apply();
            staged(c).delete();
        }
    }

    /** Throttled background check; downloads and verifies a newer release so it is ready to install. */
    static void check(Context c, Api api) {
        long now = System.currentTimeMillis(); if (now - prefs(c).getLong("lastUpdateCheck", 0) < CHECK_EVERY) return;
        prefs(c).edit().putLong("lastUpdateCheck", now).apply();
        worker.execute(() -> {
            try {
                JSONObject release = api.request("/v1/update", null);
                if (release.getLong("versionCode") <= BuildConfig.VERSION_CODE || !c.getPackageName().equals(release.getString("applicationId"))) return;
                JSONObject current = stagedRelease(c);
                if (current != null && current.optString("sha256").equals(release.getString("sha256")) && staged(c).exists()) return;
                download(c, api, release, staged(c));
                prefs(c).edit().putString("staged", release.toString()).remove("lastApply").apply();
                Diagnostics.action("update_staged", release.optString("versionName"));
            } catch (Exception e) { Diagnostics.error("update_check", e); }
        });
    }

    static JSONObject stagedRelease(Context c) {
        try { JSONObject r = new JSONObject(prefs(c).getString("staged", "")); return r.getLong("versionCode") > BuildConfig.VERSION_CODE ? r : null; } catch (Exception e) { return null; }
    }
    static boolean needsConfirmation(Context c) { return prefs(c).getBoolean("needsConfirm", false) && stagedRelease(c) != null; }

    /** Install a staged update. Automatic calls happen only while Still is not visible, since the install restarts it. */
    static void applyStaged(Context c, boolean auto) {
        JSONObject release = stagedRelease(c); if (release == null || !staged(c).exists()) return;
        long now = System.currentTimeMillis();
        if (auto && (needsConfirmation(c) || now - prefs(c).getLong("lastApply", 0) < RETRY_APPLY)) return;
        prefs(c).edit().putLong("lastApply", now).apply();
        worker.execute(() -> {
            try { verify(c, staged(c), release); commit(c, staged(c), release, auto); Diagnostics.action(auto ? "update_auto_install" : "update_install", release.optString("versionName")); }
            catch (Exception e) { staged(c).delete(); prefs(c).edit().remove("staged").apply(); Diagnostics.error("update_install", e); }
        });
    }
    static void needsConfirmation(Context c, boolean value) { prefs(c).edit().putBoolean("needsConfirm", value).apply(); }
    /**
     * Android asked for approval on an automatic install. It also does this for a silent update shortly
     * after another one, so retry once quietly a minute later before asking the user.
     */
    static void autoInstallNeedsApproval(Context c, String version) {
        int count = prefs(c).getInt("autoPending", 0) + 1;
        if (count >= 2) { needsConfirmation(c, true); Diagnostics.action("update_needs_confirmation", version); }
        else { prefs(c).edit().putLong("lastApply", System.currentTimeMillis() - RETRY_APPLY + 60_000).apply(); Diagnostics.action("update_retry_later", version); }
        prefs(c).edit().putInt("autoPending", count).apply();
    }

    /** Before a manual install: if Android doesn't yet let Still install updates, opens that setting and returns true. */
    static boolean askInstallPermission(android.app.Activity a) {
        if (a.getPackageManager().canRequestPackageInstalls()) return false;
        a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + a.getPackageName()))); return true;
    }

    /** Manual "Check for update": download now and let Android confirm if it needs to. */
    static void install(Context c, Api api, JSONObject release) throws Exception {
        File file = staged(c); download(c, api, release, file);
        prefs(c).edit().putString("staged", release.toString()).apply();
        commit(c, file, release, false);
    }

    private static void download(Context c, Api api, JSONObject release, File target) throws Exception {
        File temp = new File(target.getPath() + ".part");
        var conn = api.connection("/v1/update/apk");
        try {
            if (conn.getResponseCode() != 200) throw new Exception("Update download failed.");
            long total = 0;
            try (var in = conn.getInputStream(); var out = new FileOutputStream(temp)) {
                byte[] bytes = new byte[16384]; int count;
                while ((count = in.read(bytes)) != -1) { total += count; if (total > 100_000_000) throw new Exception("Update is too large."); out.write(bytes, 0, count); }
            }
            verify(c, temp, release);
            if (!temp.renameTo(target)) throw new Exception("Could not save update.");
        } finally { conn.disconnect(); temp.delete(); }
    }

    /** Checks the hash from the authenticated manifest and the package/version. Android checks the signature at install. */
    private static void verify(Context c, File file, JSONObject release) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = new FileInputStream(file)) { byte[] bytes = new byte[16384]; int count; while ((count = in.read(bytes)) != -1) digest.update(bytes, 0, count); }
        StringBuilder hash = new StringBuilder(); for (byte b : digest.digest()) hash.append(String.format("%02x", b & 255));
        if (!hash.toString().equals(release.getString("sha256"))) throw new Exception("Update verification failed. Check again.");
        var info = c.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
        if (info == null || !c.getPackageName().equals(info.packageName) || info.getLongVersionCode() != release.getLong("versionCode")) throw new Exception("Update package does not match this app.");
    }

    private static void commit(Context c, File file, JSONObject release, boolean auto) throws Exception {
        var installer = c.getPackageManager().getPackageInstaller();
        var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName()); params.setSize(file.length());
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(params);
        try (var session = installer.openSession(id)) {
            try (var in = new FileInputStream(file); var out = session.openWrite("still.apk", 0, file.length())) { in.transferTo(out); session.fsync(out); }
            Intent result = new Intent(c, InstallReceiver.class).putExtra(AUTO, auto).putExtra("versionName", release.optString("versionName"));
            PendingIntent pending = PendingIntent.getBroadcast(c, id, result, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pending.getIntentSender());
        } catch (Exception e) { installer.abandonSession(id); throw e; }
    }
}
