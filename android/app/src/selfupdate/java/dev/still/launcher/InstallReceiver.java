package dev.still.launcher;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

public class InstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        boolean auto = intent.getBooleanExtra(Updater.AUTO, false);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (auto) {
                // Never pop an installer over another app. Still asks the next time it is opened.
                Updater.autoInstallNeedsApproval(context, intent.getStringExtra("versionName")); return;
            }
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); context.startActivity(confirm); }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            String message = String.valueOf(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            Diagnostics.error("update_failed", status + ": " + message);
            // Play Protect rejects silent installs of apps it flags; only the manual path offers "Install anyway".
            if (auto && (status == PackageInstaller.STATUS_FAILURE_BLOCKED || message.contains("VERIFICATION"))) Updater.needsConfirmation(context, true);
            if (!auto) Toast.makeText(context, "Update not installed. You can retry in Settings.", Toast.LENGTH_LONG).show();
        }
    }
}
