package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Habit kinds counted by the paired Mac companion: GITHUB_COMMITS (commits Pedro pushed on a local day, counted on the
 * Mac with his GitHub sign-in) and WEBHOOK (a number his own script sets with {@code POST /v1/habits/value}). One
 * {@code GET /v1/habits} over the paired client returns today's and yesterday's values. A script authenticates with
 * a per-key secret both sides derive from the pairing token ({@link #scriptSecret}), so it can only set its own key.
 * See docs/implementation.md#companion-habits.
 */
final class CompanionSource implements HabitSource {
    static final CompanionSource INSTANCE = new CompanionSource();
    private CompanionSource() {}

    /** Habits waits 3 s for every source; this one says done a little sooner, and late values still count. */
    static final long TIMEOUT_MS = 2500;
    /** A problem the companion reported (signed out of GitHub, an old companion) hides the kind for this long, then it's asked again. */
    static final long PROBLEM_MS = 5 * 60_000;
    static final String NOT_PAIRED = "Pair the Mac companion";

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "still-companion-habits"); t.setDaemon(true); return t; });
    private final AtomicBoolean busy = new AtomicBoolean();
    private record Problem(String note, long at) {}
    private final Map<Habit.Kind, Problem> problems = new EnumMap<>(Habit.Kind.class);

    /** Paired with the companion: an address and a stored token (Settings › Mac companion). Cheap; no network. */
    static boolean paired(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("still", 0);
        return !prefs.getString("url", "").isEmpty() && !prefs.getString("token", "").isEmpty();
    }

    @Override public boolean available(Context context) { return paired(context); }
    @Override public String unavailableNote(Context context) { return NOT_PAIRED; }
    @Override public boolean available(Context context, Habit.Kind kind) { return paired(context) && problem(kind) == null; }
    @Override public String unavailableNote(Context context, Habit.Kind kind) {
        if (!paired(context)) return NOT_PAIRED; String p = problem(kind); return p == null ? "" : p;
    }
    private synchronized String problem(Habit.Kind kind) {
        Problem p = problems.get(kind); if (p == null) return null;
        if (System.currentTimeMillis() - p.at() > PROBLEM_MS) { problems.remove(kind); return null; }
        return p.note();
    }
    /** Records or clears a kind's problem; returns whether that changes what {@link #available} says. */
    private synchronized boolean problem(Habit.Kind kind, String note) {
        boolean had = problem(kind) != null, has = note != null && !note.isEmpty();
        if (has) problems.put(kind, new Problem(note, System.currentTimeMillis())); else problems.remove(kind);
        return had != has;
    }

    /** Unpaired: says where pairing is. Paired with a problem (GitHub signed out on the Mac): forgets it, so the refresh that follows asks again. */
    @Override public void requestAccess(Activity activity, Runnable done) {
        if (paired(activity)) { synchronized (this) { problems.clear(); } done.run(); return; }
        AtomicBoolean once = new AtomicBoolean(); Runnable finish = () -> { if (once.compareAndSet(false, true)) done.run(); };
        AlertDialog dialog = Ink.show(new AlertDialog.Builder(activity).setTitle(NOT_PAIRED)
            .setMessage("GitHub commits and numbers from your scripts are counted on your Mac. Long-press the home screen, open Settings › Mac companion, and enter its address and pairing token.")
            .setPositiveButton("OK", null), new Ink(activity));
        dialog.setOnDismissListener(d -> finish.run());
    }

    @Override public void refresh(Context context, List<Habit> habits, Reporter report, Runnable done) {
        AtomicBoolean once = new AtomicBoolean(); Runnable finish = () -> { if (once.compareAndSet(false, true)) done.run(); };
        if (habits.isEmpty() || !busy.compareAndSet(false, true)) { finish.run(); return; } // One ask at a time; the one running reports for all.
        Context app = context.getApplicationContext(); LocalDate today = Habits.get(app).today();
        new Handler(Looper.getMainLooper()).postDelayed(finish, TIMEOUT_MS);
        WORKER.execute(() -> {
            try {
                Api api = new Api(app.getSharedPreferences("still", 0).getString("url", ""), Secrets.read(app));
                JSONObject answer = api.request(query(habits, today, ZoneId.systemDefault().getId()), null);
                String github = apply(answer, habits, report);
                if (problem(Habit.Kind.GITHUB_COMMITS, github) | problem(Habit.Kind.WEBHOOK, null)) Habits.get(app).availabilityChanged();
            } catch (Api.HttpError e) {
                String note = e.status == 404 ? "Update the Mac companion" : e.status == 401 ? "Pair the Mac companion again" : null;
                if (note != null && (problem(Habit.Kind.GITHUB_COMMITS, note) | problem(Habit.Kind.WEBHOOK, note))) Habits.get(app).availabilityChanged();
            } catch (Exception ignored) { // Offline or the Mac asleep: keep what's recorded, try next time.
            } finally { busy.set(false); finish.run(); }
        });
    }

    // ---- Pure parts (unit-tested) ----

    /** {@code GET /v1/habits?days=yesterday,today&tz=…&keys=…&github=1} for these habits (today per {@link Habits#today}). */
    static String query(List<Habit> habits, LocalDate today, String zone) {
        Set<String> keys = new LinkedHashSet<>(); boolean github = false;
        for (Habit h : habits) { if (h.kind == Habit.Kind.WEBHOOK && h.app != null) keys.add(h.app); if (h.kind == Habit.Kind.GITHUB_COMMITS) github = true; }
        return "/v1/habits?days=" + today.minusDays(1) + "," + today + "&tz=" + URLEncoder.encode(zone, StandardCharsets.UTF_8)
            + (keys.isEmpty() ? "" : "&keys=" + String.join(",", keys)) + (github ? "&github=1" : "");
    }

    /**
     * Reports what the companion answered: each WEBHOOK habit's {@code values[key][day]} and each GITHUB_COMMITS
     * habit's {@code github.counts[day]}, for the days asked. Returns GitHub's showable problem, or null.
     */
    static String apply(JSONObject answer, List<Habit> habits, Reporter report) {
        List<LocalDate> days = new ArrayList<>(); var asked = answer.optJSONArray("days");
        if (asked != null) for (int i = 0; i < asked.length(); i++) try { days.add(LocalDate.parse(asked.optString(i))); } catch (RuntimeException ignored) {}
        JSONObject values = answer.optJSONObject("values"), github = answer.optJSONObject("github");
        JSONObject counts = github == null ? null : github.optJSONObject("counts");
        for (Habit h : habits) {
            JSONObject byDay = h.kind == Habit.Kind.WEBHOOK && values != null && h.app != null ? values.optJSONObject(h.app) : h.kind == Habit.Kind.GITHUB_COMMITS ? counts : null;
            if (byDay == null) continue;
            for (LocalDate d : days) {
                Object v = byDay.opt(d.toString());
                if (v instanceof Number n && n.doubleValue() >= 0) report.progress(h, d, (int) Math.min(Integer.MAX_VALUE, n.longValue()));
            }
        }
        if (github == null || counts != null) return null;
        String error = github.optString("error", ""); return error.isEmpty() ? "GitHub isn’t counting" : error;
    }

    /** The secret a script uses for one key: HMAC-SHA256(pairing token, "still-habit:" + key) as hex; backend/habits.mjs scriptSecret. */
    static String scriptSecret(String token, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] sum = mac.doFinal(("still-habit:" + key).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(); for (byte b : sum) hex.append(String.format(Locale.ROOT, "%02x", b)); return hex.toString();
        } catch (java.security.GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    /** The ready-to-copy line that sets {@code key} to a number from a script. */
    static String curlLine(String base, String secret, String key) {
        return "curl -sS " + base + "/v1/habits/value -H 'Authorization: Bearer " + secret + "' -H 'Content-Type: application/json' -d '{\"key\":\"" + key + "\",\"value\":12}'";
    }

    /** A key from a habit's name: "Pages read" → "pages-read". */
    static String slug(String name) {
        String s = name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (s.length() > 40) s = s.substring(0, 40).replaceAll("-+$", "");
        return s.isEmpty() ? "count" : s;
    }

    /**
     * The WEBHOOK part of the habit edit page: the key, and the curl line a script runs to set today's value (tap to
     * copy; the clipboard marks it sensitive). The line holds that key's secret, so it's shown here and never logged.
     */
    static final class ScriptPanel {
        final LinearLayout view; final EditText key; private final TextView line; private final Activity a; private String auto;

        ScriptPanel(Activity a, Ink ink, EditText name, String existingKey, boolean locked) {
            this.a = a; view = new LinearLayout(a); view.setOrientation(LinearLayout.VERTICAL);
            view.addView(heading(ink, "Key"));
            key = ink.field("pages", false); key.setSingleLine(true); key.setTypeface(ink.mono); key.setContentDescription("Script key");
            key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); key.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
            auto = existingKey == null ? slug(name.getText().toString()) : null; key.setText(existingKey == null ? auto : existingKey);
            if (locked) key.setEnabled(false);
            view.addView(key);
            view.addView(heading(ink, "From your script"));
            line = ink.text("", 13, ink.soft, ink.mono); line.setTextIsSelectable(false); line.setBackground(ink.pressable(ink.shape(ink.wash, 16, false)));
            line.setPadding(ink.dp(14), ink.dp(12), ink.dp(14), ink.dp(12)); line.setOnClickListener(v -> copy());
            view.addView(line);
            TextView hint = ink.text("Tap to copy. It sets today’s value on your Mac; add \"day\":\"yyyy-MM-dd\" for another day. The key in it only sets this number.", 13, ink.soft, ink.sans);
            view.addView(hint);
            name.addTextChangedListener(watch(() -> { // A new habit's key follows its name until the key is edited.
                if (auto != null && key.getText().toString().equals(auto)) { auto = slug(name.getText().toString()); key.setText(auto); }
            }));
            key.addTextChangedListener(watch(this::show));
            show();
        }

        String key() { return key.getText().toString().trim().toLowerCase(Locale.ROOT); }

        private String current() {
            String k = key(); if (!Habit.KEY.matcher(k).matches() || !paired(a)) return null;
            try { String base = a.getSharedPreferences("still", 0).getString("url", ""); return curlLine(base, scriptSecret(Secrets.read(a), k), k); }
            catch (Exception e) { return null; }
        }
        private void show() {
            String c = current();
            line.setText(c != null ? c : !paired(a) ? "Pair the Mac companion (Settings › Mac companion) to get the line." : "Use lowercase letters, digits, - or _ for the key.");
            line.setContentDescription(c != null ? "Script line for " + key() + ". Double-tap to copy." : line.getText());
        }
        private void copy() {
            String c = current(); if (c == null) return;
            ClipboardManager clip = a.getSystemService(ClipboardManager.class); if (clip == null) return;
            ClipData data = ClipData.newPlainText("Still script line", c);
            PersistableBundle extras = new PersistableBundle(); extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true); data.getDescription().setExtras(extras);
            clip.setPrimaryClip(data); Toast.makeText(a, "Copied", Toast.LENGTH_SHORT).show();
        }
        private static TextView heading(Ink ink, String title) {
            TextView t = ink.text(title, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(22), 0, ink.dp(8)); t.setAccessibilityHeading(true); return t;
        }
        private static TextWatcher watch(Runnable changed) {
            return new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                @Override public void afterTextChanged(Editable s) { changed.run(); }
            };
        }
    }
}
