package dev.still.launcher;

import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * What Catch-up holds (experiment "catchup"). Notifications live in memory only, keyed by their key, rebuilt from
 * the shade whenever the listener connects and dropped when they leave it. On disk (the private {@code catchup}
 * preferences) only: the apps chosen, the packages seen (names only, for the app list), the ChatGPT switch and the
 * "What needs me" note, and corrections as hashes plus app and labels. Main thread only.
 */
final class CatchupStore {
    static final String PREFS = "catchup";
    private static CatchupStore shared;
    static synchronized CatchupStore get(Context c) { if (shared == null) shared = new CatchupStore(c.getApplicationContext()); return shared; }

    record Posted(CatchupRules.Note note, PendingIntent open) {}
    /** One notification as Catch-up holds it: the rule's label, why it's withheld from the model (or null), and its content hash. */
    static final class Item {
        final CatchupRules.Note note; final PendingIntent open; final CatchupRules.Label rule; final String withheld, hash, chat;
        Item(CatchupRules.Note note, PendingIntent open) {
            this.note = note; this.open = open; rule = CatchupRules.label(note); withheld = CatchupRules.withheld(note);
            hash = CatchupStore.hash(note.key() + "\n" + note.words()); chat = CatchupSort.chat(note);
        }
    }
    enum Model { OFF, READING, SORTED, FAILED, SIGNED_OUT }

    interface Watcher { void changed(); }

    private final Context app; private final SharedPreferences prefs; private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Item> items = new LinkedHashMap<>();
    private final Map<String, CatchupSort.Sorted> sorted = new HashMap<>(); // By item hash: in memory only.
    private final Map<String, String> summaries = new HashMap<>(); // By chat hash: in memory only.
    private final List<Watcher> watchers = new ArrayList<>();
    private boolean connected; private int viewers; private Model model = Model.OFF; private Runnable cancelSort;
    private final Runnable sortSoon = this::sortNow; private long failedAt; private String failedBatch;

    private CatchupStore(Context app) { this.app = app; prefs = app.getSharedPreferences(PREFS, 0); }

    // ---- Settings ----

    Set<String> chosen() { return new HashSet<>(prefs.getStringSet("apps", Set.of())); }
    void choose(String pkg, boolean on) {
        Set<String> apps = chosen(); if (on && !CatchupRules.neverRead(pkg, label(app, pkg))) apps.add(pkg); else apps.remove(pkg);
        prefs.edit().putStringSet("apps", apps).apply(); Diagnostics.action("exp_catchup_app", (on ? "chosen " : "dropped ") + pkg);
        CatchupListener.reload(); if (!on) { items.values().removeIf(i -> i.note.pkg().equals(pkg)); changed(); }
    }
    /** Packages that have posted a notification since Catch-up was switched on (names only). */
    Set<String> seen() { return new HashSet<>(prefs.getStringSet("seen", Set.of())); }
    boolean modelOn() { return prefs.getBoolean("model", false); }
    void modelOn(boolean on) { prefs.edit().putBoolean("model", on).apply(); Diagnostics.action("exp_catchup_model", on ? "on" : "off"); sorted.clear(); summaries.clear(); model = Model.OFF; changed(); }
    String note() { return prefs.getString("note", ""); }
    void note(String text) { if (!text.equals(note())) { prefs.edit().putString("note", text).apply(); sorted.clear(); summaries.clear(); } }

    /** Switched off: forget everything, in memory and on disk. */
    void clear() {
        items.clear(); sorted.clear(); summaries.clear(); connected = false; model = Model.OFF;
        if (cancelSort != null) { cancelSort.run(); cancelSort = null; } main.removeCallbacks(sortSoon);
        prefs.edit().clear().apply(); changed();
    }

    // ---- From the listener ----

    void connected(boolean on) { connected = on; if (!on) items.clear(); changed(); }
    boolean connected() { return connected; }
    void posted(CatchupRules.Note note, PendingIntent open) {
        if (!read(note)) { if (items.remove(note.key()) != null) changed(); return; }
        items.remove(note.key()); items.put(note.key(), new Item(note, open)); changed(); // A re-post (a new message in a chat) replaces it and moves it to the end.
    }
    void removed(String key) { if (items.remove(key) != null) changed(); }
    void replaceAll(List<Posted> all) {
        items.clear();
        all.sort(Comparator.comparingLong(p -> p.note().at()));
        for (Posted p : all) if (read(p.note())) items.put(p.note().key(), new Item(p.note(), p.open()));
        Diagnostics.action("exp_catchup_read", items.size() + " of " + all.size()); changed();
    }
    /** Whether Catch-up holds it: a chosen app, and not a kind it leaves alone. Notes the package as seen either way. */
    private boolean read(CatchupRules.Note n) {
        if (!app.getSharedPreferences("still", 0).getBoolean("experiment_catchup", false)) return false; // Switched off while still bound: hold nothing, note nothing.
        if (CatchupRules.ignored(n, app.getPackageName()) != null) return false;
        Set<String> seen = seen(); if (seen.add(n.pkg()) && seen.size() <= 300) prefs.edit().putStringSet("seen", seen).apply();
        return chosen().contains(n.pkg()) && !CatchupRules.neverRead(n.pkg(), n.app());
    }

    // ---- What's shown ----

    List<Item> items() { List<Item> out = new ArrayList<>(items.values()); Collections.reverse(out); return out; } // Newest first.
    /** Corrected, else the model's (while it's on), else the rule's. */
    CatchupRules.Label label(Item i) {
        CatchupRules.Label fixed = correction(i); if (fixed != null) return fixed;
        CatchupSort.Sorted s = modelOn() ? sorted.get(i.hash) : null; return s != null && s.label() != null ? s.label() : i.rule;
    }
    /** The model's reason, or null. */
    String reason(Item i) { CatchupSort.Sorted s = modelOn() ? sorted.get(i.hash) : null; return s == null ? null : s.reason(); }
    String summary(List<Item> chat) { return modelOn() ? summaries.get(chatHash(chat)) : null; }
    boolean byModel(Item i) { return modelOn() && sorted.get(i.hash) != null && sorted.get(i.hash).label() != null; }
    Model model() { return model; }
    int count(CatchupRules.Label l) { int n = 0; for (Item i : items.values()) if (label(i) == l) n++; return n; }
    int size() { return items.size(); }
    /** Access allowed and the listener bound. */
    boolean watching() { return connected && CatchupListener.accessAllowed(app); }

    void watch(Watcher w) { watchers.add(w); }
    void unwatch(Watcher w) { watchers.remove(w); }
    private void changed() { for (Watcher w : new ArrayList<>(watchers)) w.changed(); if (viewers > 0) { main.removeCallbacks(sortSoon); main.postDelayed(sortSoon, 900); } }

    // ---- Corrections: hashes, the app and the labels; never words ----

    void correct(Item i, CatchupRules.Label to) {
        CatchupRules.Label from = label(i);
        try {
            JSONArray all = corrections(); all.put(new JSONObject().put("at", System.currentTimeMillis()).put("key", hash(i.note.key())).put("content", i.hash)
                .put("sender", hash(i.note.who())).put("app", i.note.pkg()).put("from", from.id()).put("to", to.id()).put("by", byModel(i) ? "model" : "rule"));
            while (all.length() > 200) all.remove(0);
            prefs.edit().putString("corrections", all.toString()).apply();
        } catch (Exception e) { Diagnostics.error("exp_catchup_correct", e); }
        Diagnostics.action("exp_catchup_correct", i.note.pkg() + " " + from.id() + "→" + to.id() + (byModel(i) ? " model" : " rule"));
        changed();
    }
    private CatchupRules.Label correction(Item i) {
        JSONArray all = corrections();
        for (int k = all.length() - 1; k >= 0; k--) { JSONObject c = all.optJSONObject(k); if (c != null && i.hash.equals(c.optString("content"))) return CatchupRules.Label.of(c.optString("to")); }
        return null;
    }
    private JSONArray corrections() { try { return new JSONArray(prefs.getString("corrections", "[]")); } catch (Exception e) { return new JSONArray(); } }
    int corrected() { return corrections().length(); }

    // ---- Sorting by the model: only while Still is in view ----

    /** Home or the page came into view (or went): the model sorts only while someone's looking. */
    void viewing(boolean on) {
        viewers = Math.max(0, viewers + (on ? 1 : -1));
        if (viewers > 0) { main.removeCallbacks(sortSoon); main.postDelayed(sortSoon, 300); }
        else { main.removeCallbacks(sortSoon); if (cancelSort != null) { cancelSort.run(); cancelSort = null; if (model == Model.READING) model = Model.OFF; } }
    }
    private void sortNow() {
        if (viewers == 0 || cancelSort != null) return;
        if (!modelOn()) { if (model != Model.OFF) { model = Model.OFF; changed(); } return; }
        List<Item> batch = new ArrayList<>();
        for (Item i : items()) if (i.withheld == null && batch.size() < CatchupRules.ITEMS_PER_BATCH) batch.add(i);
        boolean fresh = false; for (Item i : batch) fresh |= !sorted.containsKey(i.hash);
        if (!fresh) { if (model == Model.READING) { model = Model.SORTED; changed(); } return; }
        StringBuilder sig = new StringBuilder(); for (Item i : batch) sig.append(i.hash);
        if (sig.toString().equals(failedBatch) && System.currentTimeMillis() - failedAt < 60_000) return; // Just failed on these: rules for now.
        if (!ChatGpt.signedIn(app)) { model = Model.SIGNED_OUT; changed(); return; }
        model = Model.READING; for (Watcher w : new ArrayList<>(watchers)) w.changed();
        cancelSort = CatchupSort.run(app, batch, note(), result -> {
            cancelSort = null;
            if (result == null) { failedBatch = sig.toString(); failedAt = System.currentTimeMillis(); model = Model.FAILED; }
            else {
                for (Item i : batch) sorted.put(i.hash, result.items().getOrDefault(i.note.key(), CatchupSort.UNSORTED));
                for (Map.Entry<String, String> e : result.chats().entrySet()) {
                    List<Item> chat = new ArrayList<>(); for (Item i : batch) if (i.chat.equals(e.getKey())) chat.add(i);
                    summaries.put(chatHash(chat), e.getValue());
                }
                model = Model.SORTED;
            }
            for (Watcher w : new ArrayList<>(watchers)) w.changed();
        });
    }
    private static String chatHash(List<Item> chat) { StringBuilder b = new StringBuilder(); for (Item i : chat) b.append(i.hash); return hash(b.toString()); }

    // ---- Helpers ----

    static String label(Context c, String pkg) {
        try { PackageManager pm = c.getPackageManager(); return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); } catch (Exception e) { return pkg; }
    }
    /** SHA-256, first 16 hex characters: enough to match, too little to read back. */
    static String hash(String s) {
        try { byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)); StringBuilder b = new StringBuilder(); for (int k = 0; k < 8; k++) b.append(String.format(Locale.ROOT, "%02x", d[k])); return b.toString(); }
        catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }
}
