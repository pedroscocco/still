package dev.still.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * "When it applies" on the block edit page: hours, places and devices, each a row on a wash panel that opens a short
 * dialog. Changes go into {@code when[0]}; while a commitment lock holds the block, a change that would make it apply
 * less often than the lock's snapshot is refused here with {@link BlockWhen#loosens}' reason (Blocks.save refuses it
 * too). Location and Bluetooth permissions are asked here, with a calm line first. See docs/implementation.md#blocks.
 */
final class BlockWhenForm {
    private BlockWhenForm() {}

    static final int ASK_PLACE = 7201, ASK_DEVICE = 7202;
    /** What to do once a permission asked here is answered (MainActivity hands results to {@link #permissionResult}). */
    private static Runnable afterGrant;

    /** MainActivity's onRequestPermissionsResult: carries on with the place or device step that asked. */
    static void permissionResult(Activity a, int code) {
        if (code != ASK_PLACE && code != ASK_DEVICE) return;
        Runnable next = afterGrant; afterGrant = null;
        boolean ok = code == ASK_PLACE ? Surroundings.locationAllowed(a) : Surroundings.bluetoothAllowed(a);
        if (ok && next != null) next.run();
        else if (!ok) Toast.makeText(a, code == ASK_PLACE ? "Without location, Still can’t tell where you are. You can allow it in Settings › Apps › Still." : "Without nearby devices access, Still can’t tell what’s connected. You can allow it in Settings › Apps › Still.", Toast.LENGTH_LONG).show();
    }

    /**
     * Builds the panel into {@code form}. {@code snap} is the lock's snapshot of when it applied (null when not
     * locked), {@code until} the lock's last day for the words. Returns a render to call after changes.
     */
    static Runnable section(Activity a, Ink ink, LinearLayout form, BlockWhen[] when, BlockWhen snap, String until) {
        LinearLayout panel = new LinearLayout(a); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(ink.dp(6), ink.dp(6), ink.dp(6), ink.dp(6));
        panel.setBackground(ink.shape(ink.wash, 24, false)); panel.setClipChildren(false); panel.setClipToPadding(false); form.addView(panel);
        TextView note = ink.text("", 15, ink.soft, ink.sans); note.setPadding(0, ink.dp(6), 0, 0); form.addView(note);
        Runnable[] render = new Runnable[1];
        Consumer<BlockWhen> set = candidate -> {
            String why = snap == null ? null : BlockWhen.loosens(snap, candidate);
            if (why != null) { Motion.reject(panel); Toast.makeText(a, "Locked until " + until + ". " + why, Toast.LENGTH_LONG).show(); return; }
            when[0] = candidate; render[0].run();
        };
        render[0] = () -> {
            panel.removeAllViews(); BlockWhen w = when[0];
            panel.addView(row(a, ink, "Hours", w.hoursText(), () -> hours(a, ink, when[0], set)));
            panel.addView(row(a, ink, "Places", w.placesText(), () -> places(a, ink, when[0], set)));
            panel.addView(row(a, ink, "Device", w.devicesText(), () -> devices(a, ink, when[0], set)));
            note.setText(snap != null ? "Locked until " + until + ": it can apply more often, not less."
                : w.always() ? "All day, everywhere, until its habits are done." : "Outside these, its apps open freely.");
        };
        render[0].run();
        return render[0];
    }

    /** One condition: its name, and what it is now in the data voice; tap to change. */
    private static View row(Activity a, Ink ink, String title, String value, Runnable tap) {
        LinearLayout row = new LinearLayout(a); row.setOrientation(LinearLayout.VERTICAL); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(60));
        row.setPadding(ink.dp(16), ink.dp(8), ink.dp(14), ink.dp(8)); row.setBackground(ink.pressable(ink.shape(ink.wash, 20, false)));
        row.addView(ink.text(title, 16, ink.accent, ink.medium));
        TextView v = ink.text(value, 14, ink.soft, ink.mono); v.setPadding(0, ink.dp(2), 0, 0); row.addView(v);
        row.setOnClickListener(x -> tap.run()); row.setContentDescription(title + ", " + value + ". Change.");
        return row;
    }

    // ---- Hours ----

    private static void hours(Activity a, Ink ink, BlockWhen w, Consumer<BlockWhen> set) {
        if (w.windows.isEmpty()) { addWindow(a, ink, w, set); return; }
        List<String> items = new ArrayList<>(); for (BlockWhen.Window x : w.windows) items.add("Remove “" + x.text() + "”");
        items.add("Add hours…"); items.add("Any time");
        Ink.show(new AlertDialog.Builder(a).setTitle("Hours").setItems(items.toArray(new String[0]), (d, i) -> {
            if (i < w.windows.size()) { List<BlockWhen.Window> ws = new ArrayList<>(w.windows); ws.remove(i); set.accept(w.withWindows(ws)); }
            else if (i == w.windows.size()) addWindow(a, ink, w, set);
            else set.accept(w.withWindows(List.of()));
        }).setNegativeButton("Cancel", null), ink);
    }
    /** Days, then all day or from–until (an end at or before the start runs past midnight). */
    private static void addWindow(Activity a, Ink ink, BlockWhen w, Consumer<BlockWhen> set) {
        String[] names = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
        boolean[] on = {true, true, true, true, true, false, false};
        Ink.show(new AlertDialog.Builder(a).setTitle("Which days?").setMultiChoiceItems(names, on, (d, i, c) -> on[i] = c)
            .setNegativeButton("Cancel", null).setPositiveButton("Next", (d, x) -> {
                int days = 0; for (int i = 0; i < 7; i++) if (on[i]) days |= 1 << i;
                if (days == 0) { Toast.makeText(a, "Choose at least one day.", Toast.LENGTH_SHORT).show(); return; }
                int chosen = days;
                Ink.show(new AlertDialog.Builder(a).setTitle(BlockWhen.daysText(days)).setItems(new String[]{"All day", "Choose hours…"}, (d2, i) -> {
                    if (i == 0) { add(a, w, set, new BlockWhen.Window(chosen, 0, BlockWhen.DAY_MINUTES)); return; }
                    time(a, "Starts at", 9 * 60, start -> time(a, "Ends at", 18 * 60, end -> {
                        int e = end == 0 ? BlockWhen.DAY_MINUTES : end; // Ends at 0:00: midnight, the end of the day.
                        if (e == start) { Toast.makeText(a, "Choose an end that isn’t the start.", Toast.LENGTH_SHORT).show(); return; }
                        add(a, w, set, new BlockWhen.Window(chosen, start, e));
                    }));
                }).setNegativeButton("Cancel", null), ink);
            }), ink);
    }
    private static void add(Activity a, BlockWhen w, Consumer<BlockWhen> set, BlockWhen.Window x) {
        List<BlockWhen.Window> ws = new ArrayList<>(w.windows); ws.add(x);
        try { set.accept(w.withWindows(ws)); } catch (IllegalArgumentException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
    }
    /** A place or device change: past the limit ({@link BlockWhen}), a toast says so instead, as {@link #add} does for hours. */
    private static void put(Activity a, Consumer<BlockWhen> set, java.util.function.Supplier<BlockWhen> next) {
        try { set.accept(next.get()); } catch (IllegalArgumentException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
    }
    private static void time(Activity a, String title, int initial, Consumer<Integer> chosen) {
        TimePickerDialog t = new TimePickerDialog(a, (v, h, m) -> chosen.accept(h * 60 + m), initial / 60, initial % 60, android.text.format.DateFormat.is24HourFormat(a));
        t.setTitle(title); t.show();
    }

    // ---- Places ----

    private static void places(Activity a, Ink ink, BlockWhen w, Consumer<BlockWhen> set) {
        if (!Surroundings.locationAllowed(a)) {
            ask(a, ink, "Places", "To know when you’re at a place, Still looks at the phone’s location when you open a blocked app, and only then. It never tracks you, and it stays on the phone.\n\nPrecise location works best: approximate is a few kilometres wide.",
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_PLACE, () -> places(a, ink, w, set));
            return;
        }
        if (w.places.isEmpty()) { addPlace(a, ink, w, set); return; }
        List<String> items = new ArrayList<>(); for (BlockWhen.Place p : w.places) items.add("Remove “" + p.name() + "”");
        items.add("Add where I am now…");
        items.add(w.placeMode == BlockWhen.Mode.IN ? "Apply only away from them instead" : "Apply only at them instead");
        items.add("Anywhere");
        int n = w.places.size();
        Ink.show(new AlertDialog.Builder(a).setTitle(w.placesText()).setItems(items.toArray(new String[0]), (d, i) -> {
            if (i < n) { List<BlockWhen.Place> ps = new ArrayList<>(w.places); ps.remove(i); put(a, set, () -> w.withPlaces(ps, w.placeMode)); }
            else if (i == n) addPlace(a, ink, w, set);
            else if (i == n + 1) put(a, set, () -> w.withPlaces(w.places, w.placeMode == BlockWhen.Mode.IN ? BlockWhen.Mode.OUT : BlockWhen.Mode.IN));
            else put(a, set, () -> w.withPlaces(List.of(), BlockWhen.Mode.IN));
        }).setNegativeButton("Cancel", null), ink);
    }
    /** "Use where I am now", then a name; the first place also asks whether the block applies there or away from it. */
    private static void addPlace(Activity a, Ink ink, BlockWhen w, Consumer<BlockWhen> set) {
        Surroundings s = Surroundings.get(a);
        if (!s.locationOn()) { Toast.makeText(a, "Location is off. Turn it on to add a place.", Toast.LENGTH_LONG).show(); return; }
        Toast.makeText(a, "Finding where you are…", Toast.LENGTH_SHORT).show();
        s.here(l -> {
            if (a.isFinishing() || a.isDestroyed()) return;
            if (l == null) { Toast.makeText(a, "Couldn’t find where you are. Try again in a moment.", Toast.LENGTH_LONG).show(); return; }
            float acc = l.hasAccuracy() ? l.getAccuracy() : 500;
            int radius = (int) Math.min(BlockWhen.MAX_RADIUS, Math.max(BlockWhen.DEFAULT_RADIUS, Math.round(acc * 1.5)));
            EditText name = ink.field(w.places.isEmpty() ? "Home" : "Work", false); name.setSingleLine(true); name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(30)});
            name.setText(w.places.isEmpty() ? "Home" : ""); name.selectAll();
            LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(ink.dp(24), ink.dp(8), ink.dp(24), 0); box.addView(name);
            TextView about = ink.text("Within " + radius + " m of here." + (Surroundings.precise(a) ? "" : " Location is approximate, so Still will often be unsure; then the block applies."), 14, ink.soft, ink.sans);
            about.setPadding(0, ink.dp(8), 0, 0); box.addView(about);
            Ink.show(new AlertDialog.Builder(a).setTitle("Name this place").setView(box).setNegativeButton("Cancel", null).setPositiveButton("Next", (d, i) -> {
                BlockWhen.Place p;
                try { p = new BlockWhen.Place(UUID.randomUUID().toString(), name.getText().toString(), l.getLatitude(), l.getLongitude(), radius); }
                catch (IllegalArgumentException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); return; }
                List<BlockWhen.Place> ps = new ArrayList<>(w.places); ps.add(p);
                if (!w.places.isEmpty()) { put(a, set, () -> w.withPlaces(ps, w.placeMode)); return; }
                Ink.show(new AlertDialog.Builder(a).setTitle(p.name()).setItems(new String[]{"Apply only at " + p.name(), "Apply only away from " + p.name()},
                    (d2, j) -> put(a, set, () -> w.withPlaces(ps, j == 0 ? BlockWhen.Mode.IN : BlockWhen.Mode.OUT))).setNegativeButton("Cancel", null), ink);
            }), ink);
        });
    }

    // ---- Devices ----

    private static void devices(Activity a, Ink ink, BlockWhen w, Consumer<BlockWhen> set) {
        if (!Surroundings.bluetoothAllowed(a)) {
            ask(a, ink, "Devices", "To know whether a device is connected, Still looks at Bluetooth when you open a blocked app. It doesn’t scan for devices around you.",
                new String[]{Manifest.permission.BLUETOOTH_CONNECT}, ASK_DEVICE, () -> devices(a, ink, w, set));
            return;
        }
        if (w.devices.isEmpty()) { pickDevices(a, ink, w, set); return; }
        String[] items = {"Choose devices…", w.deviceMode == BlockWhen.Mode.IN ? "Apply only while none is connected instead" : "Apply only while one is connected instead", "Any device"};
        Ink.show(new AlertDialog.Builder(a).setTitle(w.devicesText()).setItems(items, (d, i) -> {
            if (i == 0) pickDevices(a, ink, w, set);
            else if (i == 1) put(a, set, () -> w.withDevices(w.devices, w.deviceMode == BlockWhen.Mode.IN ? BlockWhen.Mode.OUT : BlockWhen.Mode.IN));
            else put(a, set, () -> w.withDevices(List.of(), BlockWhen.Mode.IN));
        }).setNegativeButton("Cancel", null), ink);
    }
    /** Paired devices (and any chosen before that aren't paired now), several at a time. */
    private static void pickDevices(Activity a, Ink ink, BlockWhen w, Consumer<BlockWhen> set) {
        Surroundings s = Surroundings.get(a);
        List<BlockWhen.Device> offered = new ArrayList<>(w.devices); Set<String> seen = new HashSet<>(); for (BlockWhen.Device d : offered) seen.add(d.address());
        for (BlockWhen.Device d : s.paired()) if (seen.add(d.address())) offered.add(d);
        if (offered.isEmpty()) { Toast.makeText(a, s.bluetoothOn() ? "No paired devices. Pair one in Bluetooth settings first." : "Bluetooth is off. Turn it on to choose a device.", Toast.LENGTH_LONG).show(); return; }
        String[] labels = new String[offered.size()]; boolean[] on = new boolean[offered.size()];
        for (int i = 0; i < labels.length; i++) { labels[i] = offered.get(i).name(); on[i] = w.devices.contains(offered.get(i)); }
        Ink.show(new AlertDialog.Builder(a).setTitle("Which devices?").setMultiChoiceItems(labels, on, (d, i, c) -> on[i] = c)
            .setNegativeButton("Cancel", null).setPositiveButton("Next", (d, x) -> {
                List<BlockWhen.Device> ds = new ArrayList<>(); for (int i = 0; i < on.length; i++) if (on[i]) ds.add(offered.get(i));
                if (ds.isEmpty() || !w.devices.isEmpty()) { put(a, set, () -> w.withDevices(ds, w.deviceMode)); return; }
                String names = BlockWhen.join(ds.stream().map(BlockWhen.Device::name).collect(java.util.stream.Collectors.toList()), "or");
                Ink.show(new AlertDialog.Builder(a).setTitle(names).setItems(new String[]{"Apply only while connected", "Apply only while not connected"},
                    (d2, j) -> put(a, set, () -> w.withDevices(ds, j == 0 ? BlockWhen.Mode.IN : BlockWhen.Mode.OUT))).setNegativeButton("Cancel", null), ink);
            }), ink);
    }

    /** A calm line about why, then Android's permission request; {@code then} runs once it's granted. */
    private static void ask(Activity a, Ink ink, String title, String why, String[] permissions, int code, Runnable then) {
        Ink.show(new AlertDialog.Builder(a).setTitle(title).setMessage(why).setNegativeButton("Not now", null)
            .setPositiveButton("Continue", (d, i) -> { afterGrant = then; a.requestPermissions(permissions, code); }), ink);
    }
}
