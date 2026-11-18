package dev.still.launcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.*;

/**
 * When a block applies: optional hours (time windows on chosen weekdays), places (near or away from them) and
 * Bluetooth devices (connected or not). Empty parts don't narrow anything; parts that are set combine with AND.
 * Immutable and pure (no Android), so the rules are unit-tested; {@link Surroundings} answers where the phone is and
 * what's connected. When a part can't be told (no fix, no permission), the block applies: unsure never opens an app.
 * See docs/implementation.md#blocks.
 */
final class BlockWhen {
    /** For places: IN applies near any of them, OUT only away from all of them. For devices: IN while any is connected, OUT while none is. */
    enum Mode { IN, OUT }
    /** A condition's answer right now. UNSURE counts as applying. */
    enum Answer { YES, NO, UNSURE }

    static final int DAY_MINUTES = 1440, WEEK_MINUTES = 7 * DAY_MINUTES, WEEKDAYS = 0b0011111, WEEKEND = 0b1100000, EVERY_DAY = 0b1111111;
    static final int DEFAULT_RADIUS = 150, MAX_RADIUS = 1000;

    /**
     * Hours on chosen weekdays. {@code days}: bit 0 is Monday … bit 6 Sunday. {@code start} 0–1439 and {@code end}
     * 1–1440 are minutes of the day on the wall clock; an end at or before the start runs past midnight into the next
     * day (Fri 22–2 holds until Saturday 02:00). 0–1440 is all day.
     */
    record Window(int days, int start, int end) {
        Window {
            if ((days & EVERY_DAY) == 0 || (days & ~EVERY_DAY) != 0) throw new IllegalArgumentException("Choose at least one day.");
            if (start < 0 || start >= DAY_MINUTES || end < 1 || end > DAY_MINUTES) throw new IllegalArgumentException("Choose a time of day.");
            if (start == end) throw new IllegalArgumentException("Choose an end that isn’t the start.");
        }
        boolean on(DayOfWeek d) { return (days >> (d.getValue() - 1) & 1) == 1; }
        boolean crossesMidnight() { return end <= start; }
        /** Whether the window holds at {@code minute} of a day that is {@code d}. */
        boolean covers(DayOfWeek d, int minute) {
            if (!crossesMidnight()) return on(d) && minute >= start && minute < end;
            return (on(d) && minute >= start) || (on(d.minus(1)) && minute < end);
        }
        /** "Weekdays 9–18", "Every day until 12:00", "Fri 22–2", "Weekends". */
        String text() {
            String d = daysText(days);
            if (start == 0 && end == DAY_MINUTES) return d;
            if (start == 0) return d + " until " + clock(end);
            if (end == DAY_MINUTES) return d + " from " + clock(start);
            return d + " " + hour(start) + "–" + hour(end % DAY_MINUTES);
        }
    }

    /** A place by its centre and radius in metres; {@code id} keeps it the same place through a rename. */
    record Place(String id, String name, double lat, double lon, int radius) {
        Place {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("A place needs an id.");
            name = name == null ? "" : name.trim();
            if (name.isEmpty() || name.length() > 30) throw new IllegalArgumentException("Name the place (up to 30 letters).");
            if (!(lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180)) throw new IllegalArgumentException("That place isn’t on the map.");
            if (radius < 25 || radius > MAX_RADIUS) throw new IllegalArgumentException("A place is 25 to " + MAX_RADIUS + " metres across.");
        }
        /** Whether {@code inner} lies entirely within this place. */
        boolean contains(Place inner) { return metres(lat, lon, inner.lat, inner.lon) + inner.radius <= radius + 0.5; }
    }

    /** A paired Bluetooth device by its address, with the name it had when chosen. */
    record Device(String address, String name) {
        Device {
            if (address == null || address.isBlank()) throw new IllegalArgumentException("Choose a device.");
            address = address.trim().toUpperCase(Locale.ROOT); name = name == null || name.isBlank() ? address : name.trim();
        }
    }

    /** Where the phone is: degrees, and accuracy in metres (the radius it's probably within). */
    record Fix(double lat, double lon, float accuracy) {}

    /** What the phone can tell about its surroundings. Either answer may be null: unknown (no permission, no recent fix). */
    interface Sense {
        Fix location();
        Boolean connected(String address);
        Sense NONE = new Sense() { public Fix location() { return null; } public Boolean connected(String address) { return null; } };
    }

    static final BlockWhen ALWAYS = new BlockWhen(List.of(), List.of(), Mode.IN, List.of(), Mode.IN);

    /** Empty: any time. */
    final List<Window> windows;
    /** Empty: anywhere. */
    final List<Place> places; final Mode placeMode;
    /** Empty: whatever is connected. */
    final List<Device> devices; final Mode deviceMode;

    private BlockWhen(List<Window> windows, List<Place> places, Mode placeMode, List<Device> devices, Mode deviceMode) {
        this.windows = List.copyOf(windows); this.places = List.copyOf(places); this.devices = List.copyOf(devices);
        // A mode means nothing without places or devices: kept as IN then, so equal conditions compare equal.
        this.placeMode = placeMode == null || places.isEmpty() ? Mode.IN : placeMode; this.deviceMode = deviceMode == null || devices.isEmpty() ? Mode.IN : deviceMode;
    }
    static BlockWhen of(List<Window> windows, List<Place> places, Mode placeMode, List<Device> devices, Mode deviceMode) {
        Set<String> ids = new HashSet<>(), addresses = new HashSet<>();
        List<Place> ps = new ArrayList<>(); for (Place p : places) if (ids.add(p.id())) ps.add(p);
        List<Device> ds = new ArrayList<>(); for (Device d : devices) if (addresses.add(d.address())) ds.add(d);
        List<Window> ws = new ArrayList<>(); for (Window w : windows) if (!ws.contains(w)) ws.add(w);
        if (ws.size() > 8 || ps.size() > 8 || ds.size() > 8) throw new IllegalArgumentException("That’s more than a block needs: 8 of each at most.");
        return new BlockWhen(ws, ps, placeMode, ds, deviceMode);
    }
    BlockWhen withWindows(List<Window> w) { return of(w, places, placeMode, devices, deviceMode); }
    BlockWhen withPlaces(List<Place> p, Mode m) { return of(windows, p, m, devices, deviceMode); }
    BlockWhen withDevices(List<Device> d, Mode m) { return of(windows, places, placeMode, d, m); }

    /** No conditions: the block applies all day, everywhere. */
    boolean always() { return windows.isEmpty() && places.isEmpty() && devices.isEmpty(); }

    // ---- Evaluation ----

    /** Whether the hours hold at this wall-clock time (always, with no hours set). */
    boolean inHours(LocalDateTime t) {
        if (windows.isEmpty()) return true;
        int m = t.getHour() * 60 + t.getMinute();
        for (Window w : windows) if (w.covers(t.getDayOfWeek(), m)) return true;
        return false;
    }

    /**
     * Whether the block applies at local time {@code t}: the hours first, then devices, then places, stopping at the
     * first NO, so the phone's location is only looked at when the rest already holds.
     */
    Answer evaluate(LocalDateTime t, Sense sense) {
        if (!inHours(t)) return Answer.NO;
        Answer d = devices.isEmpty() ? Answer.YES : devicesAnswer(sense); if (d == Answer.NO) return d;
        Answer p = places.isEmpty() ? Answer.YES : placesAnswer(sense.location());
        if (p == Answer.NO) return p;
        return d == Answer.UNSURE || p == Answer.UNSURE ? Answer.UNSURE : Answer.YES;
    }

    /** Whether the phone is at {@code p}: YES only if it's surely inside, NO only if surely outside, given the fix's accuracy. */
    static Answer at(Place p, Fix fix) {
        if (fix == null) return Answer.UNSURE;
        double d = metres(p.lat(), p.lon(), fix.lat(), fix.lon()), acc = Math.max(0, fix.accuracy());
        if (d + acc <= p.radius()) return Answer.YES;
        if (d - acc > p.radius()) return Answer.NO;
        return Answer.UNSURE;
    }
    Answer placesAnswer(Fix fix) {
        boolean anyIn = false, allOut = true;
        for (Place p : places) { Answer a = at(p, fix); if (a == Answer.YES) anyIn = true; if (a != Answer.NO) allOut = false; }
        if (placeMode == Mode.IN) return anyIn ? Answer.YES : allOut ? Answer.NO : Answer.UNSURE;
        return anyIn ? Answer.NO : allOut ? Answer.YES : Answer.UNSURE;
    }
    Answer devicesAnswer(Sense sense) {
        boolean any = false, allOff = true;
        for (Device d : devices) { Boolean c = sense.connected(d.address()); if (Boolean.TRUE.equals(c)) any = true; if (!Boolean.FALSE.equals(c)) allOff = false; }
        if (deviceMode == Mode.IN) return any ? Answer.YES : allOff ? Answer.NO : Answer.UNSURE;
        return any ? Answer.NO : allOff ? Answer.YES : Answer.UNSURE;
    }

    /**
     * The next wall-clock minute after {@code from} at which the hours start or stop holding, or null if they never
     * change (no hours, or every minute). Looks a week and a day ahead.
     */
    LocalDateTime nextEdge(LocalDateTime from) {
        if (windows.isEmpty()) return null;
        LocalDateTime t = from.withSecond(0).withNano(0); boolean now = inHours(t);
        for (int i = 1; i <= WEEK_MINUTES + DAY_MINUTES; i++) { LocalDateTime n = t.plusMinutes(i); if (inHours(n) != now) return n; }
        return null;
    }

    // ---- Commitment locks ----

    /**
     * Why {@code after} applies less often than {@code before}, as a short showable sentence, or null if it applies at
     * least as often: fewer hours (any minute of the week {@code before} held that {@code after} doesn't), a place or
     * device condition added, at/away switched, a place it applied at taken out or shrunk, a place it stays away from
     * added or grown, a device it needed connected taken out, or a device it needs disconnected added. Taking a whole
     * condition away only widens it.
     */
    static String loosens(BlockWhen before, BlockWhen after) {
        if (!after.windows.isEmpty()) {
            boolean[] b = week(before), a = week(after);
            for (int i = 0; i < WEEK_MINUTES; i++) if (b[i] && !a[i]) return "Its hours can only widen until the lock ends.";
        }
        if (!after.places.isEmpty()) {
            if (before.places.isEmpty()) return "A place can’t be added until the lock ends: it would apply less.";
            if (after.placeMode != before.placeMode) return "Whether it applies at or away from its places can’t change until the lock ends.";
            if (after.placeMode == Mode.IN) { // Every place it applied at stays covered.
                for (Place p : before.places) if (after.places.stream().noneMatch(q -> q.contains(p))) return "Places it applies at can’t be taken out or shrunk until the lock ends.";
            } else { // Every place it stays away from was one already.
                for (Place q : after.places) if (before.places.stream().noneMatch(p -> p.contains(q))) return "Places it stays away from can’t be added or grown until the lock ends.";
            }
        }
        if (!after.devices.isEmpty()) {
            if (before.devices.isEmpty()) return "A device can’t be added until the lock ends: it would apply less.";
            if (after.deviceMode != before.deviceMode) return "Whether it needs its devices connected can’t change until the lock ends.";
            Set<String> b = addresses(before), a = addresses(after);
            if (after.deviceMode == Mode.IN && !a.containsAll(b)) return "Devices it applies with can’t be taken out until the lock ends.";
            if (after.deviceMode == Mode.OUT && !b.containsAll(a)) return "Devices it applies without can’t be added until the lock ends.";
        }
        return null;
    }
    /** Every minute of the week, Monday 00:00 first: whether the hours hold. */
    static boolean[] week(BlockWhen w) {
        boolean[] out = new boolean[WEEK_MINUTES];
        for (int i = 0; i < WEEK_MINUTES; i++) {
            if (w.windows.isEmpty()) { out[i] = true; continue; }
            DayOfWeek d = DayOfWeek.of(i / DAY_MINUTES + 1); int m = i % DAY_MINUTES;
            for (Window x : w.windows) if (x.covers(d, m)) { out[i] = true; break; }
        }
        return out;
    }
    private static Set<String> addresses(BlockWhen w) { Set<String> out = new HashSet<>(); for (Device d : w.devices) out.add(d.address()); return out; }

    // ---- Words ----

    /** "Weekdays 9–18 · At Home · With Car connected", or "" with no conditions. */
    String text() {
        List<String> parts = new ArrayList<>();
        if (!windows.isEmpty()) parts.add(hoursText());
        if (!places.isEmpty()) parts.add(placesText());
        if (!devices.isEmpty()) parts.add(devicesText());
        return String.join(" · ", parts);
    }
    String hoursText() { List<String> out = new ArrayList<>(); for (Window w : windows) out.add(w.text()); return windows.isEmpty() ? "Any time" : String.join(", ", out); }
    String placesText() {
        if (places.isEmpty()) return "Anywhere";
        List<String> names = new ArrayList<>(); for (Place p : places) names.add(p.name());
        return placeMode == Mode.IN ? "At " + join(names, "or") : "Away from " + join(names, "and");
    }
    String devicesText() {
        if (devices.isEmpty()) return "Any device";
        List<String> names = new ArrayList<>(); for (Device d : devices) names.add(d.name());
        return deviceMode == Mode.IN ? "With " + join(names, "or") + " connected" : "Unless " + join(names, "or") + (names.size() == 1 ? " is" : " are") + " connected";
    }
    static String join(List<String> xs, String last) {
        if (xs.size() <= 1) return xs.isEmpty() ? "" : xs.get(0);
        return String.join(", ", xs.subList(0, xs.size() - 1)) + " " + last + " " + xs.get(xs.size() - 1);
    }
    /** "Every day", "Weekdays", "Weekends", "Mon–Thu", "Mon, Wed, Fri". */
    static String daysText(int days) {
        if (days == EVERY_DAY) return "Every day"; if (days == WEEKDAYS) return "Weekdays"; if (days == WEEKEND) return "Weekends";
        String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 7; ) {
            if ((days >> i & 1) == 0) { i++; continue; }
            int j = i; while (j + 1 < 7 && (days >> (j + 1) & 1) == 1) j++;
            if (j - i >= 2) out.add(names[i] + "–" + names[j]); else for (int k = i; k <= j; k++) out.add(names[k]);
            i = j + 1;
        }
        return String.join(", ", out);
    }
    /** "9", "9:30" (an hour in a range). */
    static String hour(int minute) { return minute % 60 == 0 ? String.valueOf(minute / 60) : clock(minute); }
    /** "12:00", "9:30", "24:00" for the end of the day. */
    static String clock(int minute) { return String.format(Locale.ROOT, "%d:%02d", minute / 60, minute % 60); }

    /** Great-circle distance in metres. */
    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double r = 6_371_000, p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    // ---- Storage ----

    JSONObject toJson() {
        try {
            JSONArray ws = new JSONArray(), ps = new JSONArray(), ds = new JSONArray();
            for (Window w : windows) ws.put(new JSONObject().put("days", w.days()).put("start", w.start()).put("end", w.end()));
            for (Place p : places) ps.put(new JSONObject().put("id", p.id()).put("name", p.name()).put("lat", p.lat()).put("lon", p.lon()).put("radius", p.radius()));
            for (Device d : devices) ds.put(new JSONObject().put("address", d.address()).put("name", d.name()));
            return new JSONObject().put("windows", ws).put("places", ps).put("placeMode", placeMode.name()).put("devices", ds).put("deviceMode", deviceMode.name());
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
    /** Throws on anything unreadable (the block is then skipped, as any unreadable block is). */
    static BlockWhen fromJson(JSONObject o) throws JSONException {
        if (o == null) return ALWAYS;
        List<Window> ws = new ArrayList<>(); List<Place> ps = new ArrayList<>(); List<Device> ds = new ArrayList<>();
        JSONArray a = o.optJSONArray("windows"); if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject w = a.getJSONObject(i); ws.add(new Window(w.getInt("days"), w.getInt("start"), w.getInt("end"))); }
        a = o.optJSONArray("places"); if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject p = a.getJSONObject(i); ps.add(new Place(p.getString("id"), p.getString("name"), p.getDouble("lat"), p.getDouble("lon"), p.getInt("radius"))); }
        a = o.optJSONArray("devices"); if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject d = a.getJSONObject(i); ds.add(new Device(d.getString("address"), d.optString("name"))); }
        return of(ws, ps, Mode.valueOf(o.optString("placeMode", "IN")), ds, Mode.valueOf(o.optString("deviceMode", "IN")));
    }

    @Override public boolean equals(Object other) {
        return other instanceof BlockWhen w && w.windows.equals(windows) && w.places.equals(places) && w.placeMode == placeMode && w.devices.equals(devices) && w.deviceMode == deviceMode;
    }
    @Override public int hashCode() { return Objects.hash(windows, places, devices); }
}
