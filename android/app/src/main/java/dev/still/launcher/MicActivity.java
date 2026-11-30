package dev.still.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/**
 * Asks for the microphone on the voice keyboard's behalf: an input method can't show Android's permission dialog
 * itself. Invisible, in its own task, so the dialog appears over the app you were typing in and Back (or an answer)
 * returns to it. If Android won't ask any more (refused twice), it opens Still's App info instead.
 */
public final class MicActivity extends Activity {
    private static final int ASK = 1;
    static void open(Context from) { from.startActivity(new Intent(from, MicActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); Diagnostics.init(this);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { finish(); return; }
        if (state == null) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK);
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        Diagnostics.action("voice_keyboard_mic", granted ? "allowed" : "refused");
        if (granted) Toast.makeText(this, "Microphone allowed. Tap the wave to talk.", Toast.LENGTH_SHORT).show();
        else if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) { // Android won't ask again: the switch is in App info.
            Toast.makeText(this, "Allow the microphone under Permissions.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        finish();
    }
}
