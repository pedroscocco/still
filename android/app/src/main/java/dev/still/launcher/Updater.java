package dev.still.launcher;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.security.MessageDigest;

final class Updater {
    static void install(Context context, Api api, JSONObject release) throws Exception {
        File file = new File(context.getCacheDir(), "update.apk");
        var conn = api.connection("/v1/update/apk");
        try {
            if (conn.getResponseCode() != 200) throw new Exception("Update download failed.");
            MessageDigest digest = MessageDigest.getInstance("SHA-256"); long total = 0;
            try (var in = conn.getInputStream(); var out = new FileOutputStream(file)) {
                byte[] bytes = new byte[16384]; int count;
                while ((count = in.read(bytes)) != -1) {
                    total += count; if (total > 100_000_000) throw new Exception("Update is too large.");
                    digest.update(bytes, 0, count); out.write(bytes, 0, count);
                }
            }
            StringBuilder hash = new StringBuilder(); for (byte b : digest.digest()) hash.append(String.format("%02x", b & 255));
            if (!hash.toString().equals(release.getString("sha256"))) throw new Exception("Update verification failed. Check again.");
            var info = context.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
            if (info == null || !context.getPackageName().equals(info.packageName) || info.getLongVersionCode() != release.getLong("versionCode")) throw new Exception("Update package does not match this app.");
            var installer = context.getPackageManager().getPackageInstaller();
            var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(context.getPackageName()); params.setSize(total);
            int id = installer.createSession(params);
            try (var session = installer.openSession(id)) {
                try (var in = new FileInputStream(file); var out = session.openWrite("still.apk", 0, total)) { in.transferTo(out); session.fsync(out); }
                Intent result = new Intent(context, InstallReceiver.class);
                PendingIntent pending = PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                session.commit(pending.getIntentSender());
            } catch (Exception e) { installer.abandonSession(id); throw e; }
        } finally { conn.disconnect(); file.delete(); }
    }
}
