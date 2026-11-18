package dev.still.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Debug builds only: simulates NFC, since the emulator has none. Pretend NFC is on, off or missing, and hold a tag
 * (its UID in hex) to whichever Still screen is reading tags:
 * {@code adb shell am broadcast -n dev.still.launcher.debug/dev.still.launcher.TagTestReceiver --es nfc on --es uid 04a1b2c3d4e5f6}
 * {@code nfc} is {@code on}, {@code off}, {@code none} or {@code real} (ask the phone again); either extra may be left out.
 */
public final class TagTestReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String nfc = intent.getStringExtra("nfc");
        if (nfc != null) Tags.pretend = switch (nfc) { case "on" -> Tags.State.ON; case "off" -> Tags.State.OFF; case "none" -> Tags.State.NONE; default -> null; };
        String uid = intent.getStringExtra("uid");
        if (uid != null && uid.matches("([0-9a-fA-F]{2}){1,10}")) {
            byte[] b = new byte[uid.length() / 2];
            for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(uid.substring(2 * i, 2 * i + 2), 16);
            Tags.deliver(b); // onReceive runs on the main thread.
        }
    }
}
