package dev.still.launcher;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Where the phone is and which Bluetooth devices are connected, for blocks that apply only at places or with
 * devices ({@link BlockWhen.Sense}). Looked at lazily, only when a blocked app with such a block is opened: no
 * geofences, no background tracking, no scanning.
 *
 * Location: the framework {@link LocationManager} (no Play services library). A fix is kept for {@link #FRESH_MS};
 * after that the freshest last-known location is used if it's recent, else one current fix is asked for and the
 * answer is "unknown" (the block applies) until it lands, when listeners hear. A new try starts by itself at most every
 * {@link #RETRY_MS}; with location off no try starts and nobody is told. Bluetooth: connected devices from the
 * audio and hearing profiles, GATT, and the link-level connect/disconnect broadcasts since Still started
 * (BLUETOOTH_CONNECT). See docs/implementation.md#blocks.
 */
final class Surroundings implements BlockWhen.Sense {
    /** How long a fix counts as where the phone is now. */
    static final long FRESH_MS = 3 * 60_000;
    private static final long FIX_TIMEOUT_MS = 20_000, PROFILES_MS = 3_000;
    /** After a try ends (a fix, nothing, a timeout or no provider on), {@link #location} waits this long before asking again by itself. */
    static final long RETRY_MS = 30_000;
    private static final int[] PROFILES = {BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.LE_AUDIO, BluetoothProfile.HEARING_AID};

    @SuppressLint("StaticFieldLeak") // Application context only.
    private static Surroundings shared;
    static synchronized Surroundings get(Context c) { if (shared == null) shared = new Surroundings(c.getApplicationContext()); return shared; }

    private final Context app; private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile BlockWhen.Fix fix; private volatile long fixAt, locatingSince, triedAt; private CancellationSignal locating;
    private final Map<Integer, BluetoothProfile> proxies = new ConcurrentHashMap<>(); private final Set<Integer> asked = ConcurrentHashMap.newKeySet();
    private final Set<String> links = ConcurrentHashMap.newKeySet(); private volatile long bluetoothSince;

    private Surroundings(Context app) { this.app = app; }

    /** Runs on the main thread when a fix lands (or a try ends) or a device connects or disconnects. */
    void addListener(Runnable r) { listeners.add(r); }
    void removeListener(Runnable r) { listeners.remove(r); }
    private void changed() { main.post(() -> { for (Runnable r : listeners) r.run(); }); }

    // ---- Location ----

    static boolean locationAllowed(Context c) { return granted(c, Manifest.permission.ACCESS_FINE_LOCATION) || granted(c, Manifest.permission.ACCESS_COARSE_LOCATION); }
    /** Precise location: places need it to be told apart (approximate is a few kilometres). */
    static boolean precise(Context c) { return granted(c, Manifest.permission.ACCESS_FINE_LOCATION); }
    private static boolean granted(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    /** A fix from the last few minutes, or null (then one is asked for, and listeners hear when it lands). Any thread. */
    @Override public BlockWhen.Fix location() {
        long now = SystemClock.elapsedRealtime();
        BlockWhen.Fix f = fix; if (f != null && now - fixAt < FRESH_MS) return f;
        if (!locationAllowed(app)) return null;
        Location best = lastKnown();
        if (best != null && now - best.getElapsedRealtimeMillis() < FRESH_MS) { remember(best); return fix; }
        if (triedAt == 0 || now - triedAt >= RETRY_MS) locate(false); // Not in a loop: a render after a try ends asks here again.
        return null;
    }
    /** Whether a fix is being asked for now ("Checking where you are…"). */
    boolean locating() { long s = locatingSince; return s != 0 && SystemClock.elapsedRealtime() - s < FIX_TIMEOUT_MS; }

    /**
     * Asks for one current fix, unless one is already on its way ({@code again}: ask anew, as when the block screen
     * comes into view, since a request started from the background may never be answered).
     */
    @SuppressLint("MissingPermission") // Checked by locationAllowed.
    void locate(boolean again) {
        if (!locationAllowed(app)) return;
        main.post(() -> {
            if (locating() && !again) return;
            if (locating != null) locating.cancel();
            if (providers().isEmpty()) { locating = null; locatingSince = 0; triedAt = SystemClock.elapsedRealtime(); return; } // Location off: nothing changed, so nobody is told (that would render, ask again, and spin).
            CancellationSignal cancel = new CancellationSignal(); locating = cancel; locatingSince = SystemClock.elapsedRealtime();
            main.postDelayed(() -> { if (locating == cancel) { cancel.cancel(); locating = null; locatingSince = 0; triedAt = SystemClock.elapsedRealtime(); changed(); } }, FIX_TIMEOUT_MS);
            current(cancel, l -> {
                if (locating != cancel) return; locating = null; locatingSince = 0; triedAt = SystemClock.elapsedRealtime();
                if (l != null) remember(l); changed();
            });
        });
    }

    /** Where the phone is right now, for "Use where I am now": a fresh fix (or one from the last half minute), or null after a timeout. Main thread. */
    @SuppressLint("MissingPermission") // Checked by locationAllowed.
    void here(Consumer<Location> got) {
        if (!locationAllowed(app)) { got.accept(null); return; }
        Location last = lastKnown();
        if (last != null && SystemClock.elapsedRealtime() - last.getElapsedRealtimeMillis() < 30_000) { remember(last); got.accept(last); return; }
        if (providers().isEmpty()) { got.accept(null); return; }
        CancellationSignal cancel = new CancellationSignal(); boolean[] done = {false};
        main.postDelayed(() -> { if (!done[0]) { done[0] = true; cancel.cancel(); got.accept(null); } }, FIX_TIMEOUT_MS);
        current(cancel, l -> { if (done[0]) return; done[0] = true; if (l != null) remember(l); got.accept(l); });
    }

    /**
     * One current fix from every enabled provider at once (fused, GPS with precise location, network); the first
     * that answers wins and cancels the rest, and null comes only once all have answered with nothing. On the main thread.
     */
    @SuppressLint("MissingPermission") // Callers check locationAllowed.
    private void current(CancellationSignal cancel, Consumer<Location> got) {
        List<String> ps = providers(); int[] left = {ps.size()}; boolean[] done = {false};
        Consumer<Location> one = l -> {
            if (done[0]) return; left[0]--;
            if (l == null && left[0] > 0) return;
            done[0] = true; cancel.cancel(); got.accept(l);
        };
        for (String p : ps) {
            try { app.getSystemService(LocationManager.class).getCurrentLocation(p, cancel, main::post, one); }
            catch (RuntimeException e) { Diagnostics.error("surroundings_locate", e); main.post(() -> one.accept(null)); }
        }
    }

    /** Whether any location provider is on (Settings › Location). */
    boolean locationOn() { try { return app.getSystemService(LocationManager.class).isLocationEnabled(); } catch (RuntimeException e) { return false; } }

    private List<String> providers() {
        LocationManager lm = app.getSystemService(LocationManager.class); List<String> out = new ArrayList<>();
        for (String p : precise(app) ? new String[]{LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}
                : new String[]{LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try { if (lm.isProviderEnabled(p)) out.add(p); } catch (RuntimeException ignored) {}
        }
        return out;
    }
    @SuppressLint("MissingPermission") // Callers check locationAllowed.
    private Location lastKnown() {
        Location best = null;
        try {
            LocationManager lm = app.getSystemService(LocationManager.class);
            for (String p : lm.getProviders(true)) { Location l = lm.getLastKnownLocation(p); if (l != null && (best == null || l.getElapsedRealtimeMillis() > best.getElapsedRealtimeMillis())) best = l; }
        } catch (RuntimeException ignored) {} // SecurityException from the background, or a provider gone.
        return best;
    }
    private void remember(Location l) {
        fix = new BlockWhen.Fix(l.getLatitude(), l.getLongitude(), l.hasAccuracy() ? l.getAccuracy() : 5_000); fixAt = l.getElapsedRealtimeMillis();
    }

    // ---- Bluetooth ----

    static boolean bluetoothAllowed(Context c) { return granted(c, Manifest.permission.BLUETOOTH_CONNECT); }

    /** Whether the device is connected: false with Bluetooth off, null without permission or while Still is still asking. */
    @SuppressLint("MissingPermission") // Checked by bluetoothAllowed.
    @Override public Boolean connected(String address) {
        if (!bluetoothAllowed(app)) return null;
        BluetoothAdapter adapter = adapter(); if (adapter == null) return false;
        try { if (!adapter.isEnabled()) return false; } catch (RuntimeException e) { return null; }
        startBluetooth(adapter);
        if (links.contains(address)) return true;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            for (BluetoothDevice d : app.getSystemService(BluetoothManager.class).getConnectedDevices(BluetoothProfile.GATT)) if (address.equalsIgnoreCase(d.getAddress())) return true;
            boolean ready = true;
            for (int profile : PROFILES) {
                if (!asked.contains(profile)) continue; // Not on this phone.
                BluetoothProfile proxy = proxies.get(profile); if (proxy == null) { ready = false; continue; }
                if (proxy.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED) return true;
            }
            return ready || SystemClock.elapsedRealtime() - bluetoothSince > PROFILES_MS ? Boolean.FALSE : null;
        } catch (RuntimeException e) { return null; }
    }

    /** Paired devices to choose from, by name. Empty without permission or with Bluetooth off. */
    @SuppressLint("MissingPermission") // Checked by bluetoothAllowed.
    List<BlockWhen.Device> paired() {
        List<BlockWhen.Device> out = new ArrayList<>(); BluetoothAdapter adapter = adapter();
        if (adapter == null || !bluetoothAllowed(app)) return out;
        try { for (BluetoothDevice d : adapter.getBondedDevices()) out.add(new BlockWhen.Device(d.getAddress(), d.getName())); } catch (RuntimeException ignored) {}
        out.sort(Comparator.comparing(d -> d.name().toLowerCase(Locale.ROOT))); return out;
    }
    boolean bluetoothOn() { BluetoothAdapter a = adapter(); try { return a != null && a.isEnabled(); } catch (RuntimeException e) { return false; } }

    private BluetoothAdapter adapter() { BluetoothManager m = app.getSystemService(BluetoothManager.class); return m == null ? null : m.getAdapter(); }

    /** Once, after permission: the profile proxies, and link connects/disconnects from now on. */
    private synchronized void startBluetooth(BluetoothAdapter adapter) {
        if (bluetoothSince != 0) return; bluetoothSince = SystemClock.elapsedRealtime();
        BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) { proxies.put(profile, proxy); changed(); }
            @Override public void onServiceDisconnected(int profile) { proxies.remove(profile); }
        };
        for (int p : PROFILES) try { if (adapter.getProfileProxy(app, listener, p)) asked.add(p); } catch (RuntimeException ignored) {}
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED); f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED); f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())) links.clear();
                else if (d != null) { if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(i.getAction())) links.add(d.getAddress()); else links.remove(d.getAddress()); }
                changed();
            }
        }, f, Context.RECEIVER_NOT_EXPORTED); // Protected system broadcasts still arrive.
    }
}
