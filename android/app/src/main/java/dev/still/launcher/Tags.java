package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Consumer;

/**
 * NFC tags that unlock a block ({@link Block#tag}). Only the tag's UID is read, and only stored as a hash. Tags are read
 * with reader mode while one of Still's own screens asks ({@link #listen}), so no manifest filter takes tags from other
 * apps, and nothing is written to a tag. See docs/implementation.md#blocks.
 */
final class Tags {
    private Tags() {}

    enum State { NONE, OFF, ON }

    /** The hash stored for a tag: hex SHA-256 of a fixed prefix and the UID in hex. Pure Java. */
    static String hash(byte[] uid) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(("still-tag:" + hex(uid)).getBytes(StandardCharsets.UTF_8));
            return hex(d);
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    /**
     * Whether the UID is one a card makes up on each tap (ISO 14443-3A random IDs: 4 bytes starting 0x08, as bank
     * cards, transit cards and phones give), so it could never be recognised again. Pure Java.
     */
    static boolean random(byte[] uid) { return uid == null || uid.length == 0 || uid.length == 4 && (uid[0] & 0xFF) == 0x08; }
    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x & 0xFF)); return s.toString(); }

    /** Debug builds only ({@code TagTestReceiver}): pretend the phone's NFC is in this state (null: ask the phone). */
    static volatile State pretend;

    /** Whether the phone has NFC, and whether it's on. */
    static State state(Context c) {
        State p = pretend; if (p != null) return p;
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(c);
        if (nfc == null) return State.NONE;
        try { return nfc.isEnabled() ? State.ON : State.OFF; } catch (RuntimeException e) { return State.OFF; }
    }
    /** Android's NFC settings (or Settings, if there's no NFC page). */
    static void openSettings(Activity a) {
        try { a.startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); }
        catch (RuntimeException e) { try { a.startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (RuntimeException ignored) {} }
    }

    /** Who hears the next tag (the screen that asked last), or null. Main thread. */
    private static Consumer<byte[]> listener; private static java.lang.ref.WeakReference<Activity> listening;

    /**
     * Reads tags while {@code a} is in front, handing each UID to {@code heard} on the main thread, until {@link #stop}.
     * Reader mode keeps other apps (and Android's own tag dispatch) from getting the tag meanwhile. Main thread.
     */
    static void listen(Activity a, Consumer<byte[]> heard) {
        listener = heard; listening = new java.lang.ref.WeakReference<>(a);
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(a); if (nfc == null) return;
        int flags = NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK;
        try { nfc.enableReaderMode(a, (Tag tag) -> { byte[] uid = tag.getId(); new Handler(Looper.getMainLooper()).post(() -> deliver(uid)); }, flags, null); }
        catch (RuntimeException e) { Diagnostics.error("tag_listen", e); } // NFC unsupported or the service gone: the screen says how NFC stands.
    }
    /** Stops reading, if {@code heard} is still the one listening (another screen may have asked since). Main thread. */
    static void stop(Activity a, Consumer<byte[]> heard) {
        if (listener != heard) return;
        listener = null; listening = null;
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(a); if (nfc == null) return;
        try { nfc.disableReaderMode(a); } catch (RuntimeException e) { Diagnostics.error("tag_stop", e); }
    }
    /** A tag was read (or, in debug builds, simulated). Main thread. */
    static void deliver(byte[] uid) { Consumer<byte[]> l = listener; if (l != null && uid != null) l.accept(uid); }
}
