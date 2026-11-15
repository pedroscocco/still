package dev.still.launcher;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * What's new: a short card for each change you can see, shipped inside the APK (assets/whatsnew/entries.json,
 * images beside it). It opens by itself on the home screen once per new entry after an update; the arrows step
 * through earlier entries and Settings reopens it. When a change fixes one of your own reports, your words are
 * shown with "Fixed". Report text comes from this phone's record of what it sent, or from the paired Mac, never
 * from the APK.
 */
final class WhatsNew {
    private static final int BACKGROUND = Color.rgb(16,19,16), SURFACE = Color.rgb(25,29,24), FOREGROUND = Color.rgb(235,238,229), MUTED = Color.rgb(153,163,148), ACCENT = Color.rgb(212,232,178);
    private static final String SEEN = "whatsNewSeen", REPORTS = "sentReports";
    /** Debug builds only: read entries from files/<name> instead of the APK, so tests can add one. */
    static volatile String debugFile;

    record Entry(String id, String version, String date, String title, List<String> points, String image, String icon, List<String> reports) {}

    static List<Entry> load(Context c) {
        try {
            String text;
            if (BuildConfig.DEBUG && debugFile != null) text = new String(Files.readAllBytes(new File(c.getFilesDir(), debugFile).toPath()), StandardCharsets.UTF_8);
            else try (InputStream in = c.getAssets().open("whatsnew/entries.json")) { text = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
            JSONArray list = new JSONObject(text).getJSONArray("entries"); List<Entry> out = new ArrayList<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject e = list.getJSONObject(i);
                out.add(new Entry(e.getString("id"), e.optString("version"), e.getString("date"), e.getString("title"), strings(e.optJSONArray("points")),
                    e.optString("image", null), e.optString("icon", null), strings(e.optJSONArray("reports"))));
            }
            out.sort((a, b) -> b.date().compareTo(a.date())); // Stable: same-day entries keep file order (newest first).
            return out;
        } catch (Exception e) { Diagnostics.error("whats_new_load", e); return List.of(); }
    }
    private static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>(); if (a != null) for (int i = 0; i < a.length(); i++) out.add(a.optString(i)); return out;
    }

    /** Entries this phone hasn't shown yet. A fresh install has nothing new: the card is for updates. */
    static Set<String> unseen(Context c, SharedPreferences prefs, List<Entry> entries) {
        Set<String> ids = new LinkedHashSet<>(); for (Entry e : entries) ids.add(e.id());
        if (!prefs.contains(SEEN)) {
            try { PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0); if (p.firstInstallTime == p.lastUpdateTime) { markSeen(prefs, entries); return Set.of(); } }
            catch (Exception ignored) {}
            return ids;
        }
        ids.removeAll(prefs.getStringSet(SEEN, Set.of())); return ids;
    }
    static void markSeen(SharedPreferences prefs, List<Entry> entries) {
        Set<String> seen = new HashSet<>(prefs.getStringSet(SEEN, Set.of())); for (Entry e : entries) seen.add(e.id());
        prefs.edit().putStringSet(SEEN, seen).apply();
    }

    /** Remember what you reported, so a later entry can quote it. Kept on the phone, newest 50. */
    static synchronized void rememberReport(Context c, String id, long at, String note) {
        SharedPreferences prefs = c.getSharedPreferences("still", 0);
        try {
            JSONObject all = new JSONObject(prefs.getString(REPORTS, "{}"));
            all.put(id, new JSONObject().put("at", at).put("note", note.length() > 300 ? note.substring(0, 300) + "…" : note));
            List<String> keys = new ArrayList<>(); all.keys().forEachRemaining(keys::add);
            keys.sort(Comparator.comparingLong(k -> all.optJSONObject(k).optLong("at")));
            for (int i = 0; i < keys.size() - 50; i++) all.remove(keys.get(i));
            prefs.edit().putString(REPORTS, all.toString()).apply();
        } catch (JSONException e) { Diagnostics.error("whats_new_report", e); }
    }
    static synchronized JSONObject report(Context c, String id) {
        try { return new JSONObject(c.getSharedPreferences("still", 0).getString(REPORTS, "{}")).optJSONObject(id); } catch (JSONException e) { return null; }
    }
    /** Reports filed before 0.5.0, or from another phone: ask the paired Mac for the ones this phone doesn't know. */
    static void fetchReports(Context c, Api api, List<Entry> entries) {
        Set<String> missing = new LinkedHashSet<>();
        for (Entry e : entries) for (String id : e.reports()) if (report(c, id) == null) missing.add(id);
        if (missing.isEmpty()) return;
        try {
            JSONArray list = api.request("/v1/reports?ids=" + String.join(",", missing), null).getJSONArray("reports");
            for (int i = 0; i < list.length(); i++) {
                JSONObject r = list.getJSONObject(i);
                if (missing.contains(r.optString("id"))) rememberReport(c, r.getString("id"), r.optLong("at"), r.optString("note"));
            }
        } catch (Exception e) { Diagnostics.error("whats_new_reports", e); }
    }

    /** The card: a bottom sheet over the current screen. */
    static final class Card extends Dialog {
        private final List<Entry> entries; private final Set<String> fresh, shown = new HashSet<>(); private int index;
        private LinearLayout body; private TextView meta; private ImageButton earlier, later;

        Card(Context c, List<Entry> entries, Set<String> fresh) {
            super(c, android.R.style.Theme_Material_NoActionBar);
            this.entries = entries; this.fresh = fresh; this.index = 0;
        }
        private int dp(float n) { return Math.round(n * getContext().getResources().getDisplayMetrics().density); }
        private TextView text(String value, float size, int color) { TextView t = new TextView(getContext()); t.setText(value); t.setTextSize(size); t.setTextColor(color); return t; }

        @Override protected void onCreate(android.os.Bundle state) {
            super.onCreate(state); Context c = getContext(); Window w = getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(-1, -1); w.setDecorFitsSystemWindows(false); w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); w.setDimAmount(0.6f);
            w.setNavigationBarColor(SURFACE); w.setStatusBarColor(Color.TRANSPARENT);
            FrameLayout outer = new FrameLayout(c); outer.setOnClickListener(v -> dismiss());

            LinearLayout sheet = new LinearLayout(c); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setClickable(true);
            GradientDrawable bg = new GradientDrawable(); bg.setColor(SURFACE); float r = dp(28); bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0}); sheet.setBackground(bg);
            sheet.setOnApplyWindowInsetsListener((v, insets) -> {
                var bars = insets.getInsets(WindowInsets.Type.systemBars()); v.setPadding(dp(24) + bars.left, dp(20), dp(24) + bars.right, dp(12) + bars.bottom); return insets;
            });
            setSwipe(sheet);

            TextView label = text("WHAT’S NEW", 13, ACCENT); label.setLetterSpacing(0.08f); sheet.addView(label);
            meta = text("", 14, MUTED); meta.setPadding(0, dp(2), 0, dp(14)); sheet.addView(meta);
            ScrollView scroll = new ScrollView(c); body = new LinearLayout(c); body.setOrientation(LinearLayout.VERTICAL); scroll.addView(body);
            sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

            LinearLayout foot = new LinearLayout(c); foot.setGravity(Gravity.CENTER_VERTICAL); foot.setPadding(0, dp(12), 0, 0);
            earlier = arrow(R.drawable.ic_chevron_left, "Earlier change", () -> show(index + 1));
            later = arrow(R.drawable.ic_chevron_right, "Later change", () -> show(index - 1));
            foot.addView(earlier, new LinearLayout.LayoutParams(dp(48), dp(48))); foot.addView(later, new LinearLayout.LayoutParams(dp(48), dp(48)));
            foot.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            Button done = new Button(c); done.setText("Got it"); done.setAllCaps(false); done.setTextSize(16); done.setTextColor(BACKGROUND); done.setMinHeight(dp(48)); done.setMinWidth(dp(120));
            GradientDrawable pill = new GradientDrawable(); pill.setColor(ACCENT); pill.setCornerRadius(dp(24)); done.setBackground(pill); done.setOnClickListener(v -> dismiss());
            foot.addView(done, new LinearLayout.LayoutParams(-2, dp(48))); sheet.addView(foot);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM); lp.topMargin = dp(48); outer.addView(sheet, lp);
            setContentView(outer); show(0);
        }
        private ImageButton arrow(int icon, String description, Runnable action) {
            ImageButton b = new ImageButton(getContext()); b.setImageResource(icon); b.setContentDescription(description); b.setBackground(null);
            b.setOnClickListener(v -> action.run()); return b;
        }
        /** Swipe the card sideways to step through entries, like the arrows. */
        private void setSwipe(View view) {
            GestureDetector g = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                    if (a == null || Math.abs(vx) < Math.abs(vy) * 1.5f || Math.abs(b.getX() - a.getX()) < dp(60)) return false;
                    show(vx < 0 ? index + 1 : index - 1); return true;
                }
            });
            view.setOnTouchListener((v, e) -> { boolean handled = g.onTouchEvent(e); if (e.getActionMasked() == MotionEvent.ACTION_UP) v.performClick(); return handled; });
        }

        void refresh() { show(index); }
        void show(int i) {
            if (i < 0 || i >= entries.size()) return; index = i; Entry e = entries.get(i); Context c = getContext();
            if (i != index || !shown.contains(e.id())) { shown.add(e.id()); Diagnostics.action("whats_new_shown", e.id()); }
            String version = e.version().isEmpty() ? "" : "Still " + e.version() + " · ";
            meta.setText(version + day(e.date()) + (entries.size() > 1 ? " · " + (i + 1) + " of " + entries.size() : "") + (fresh.contains(e.id()) ? " · New" : ""));
            earlier.setEnabled(i < entries.size() - 1); earlier.setImageTintList(android.content.res.ColorStateList.valueOf(i < entries.size() - 1 ? FOREGROUND : 0x40FFFFFF));
            later.setEnabled(i > 0); later.setImageTintList(android.content.res.ColorStateList.valueOf(i > 0 ? FOREGROUND : 0x40FFFFFF));

            body.removeAllViews();
            ImageView picture = new ImageView(c); picture.setContentDescription(e.image() != null ? "Screenshot: " + e.title() : null);
            picture.setImportantForAccessibility(e.image() != null ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            body.addView(picture, new LinearLayout.LayoutParams(-1, (c.getResources().getDisplayMetrics().widthPixels - dp(48)) / 2));
            picture.post(() -> { if (picture.getWidth() > 0 && picture.getHeight() > 0) picture.setImageBitmap(frame(c, e, picture.getWidth(), picture.getHeight())); });

            TextView title = text(e.title(), 24, FOREGROUND); title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL)); title.setPadding(0, dp(18), 0, dp(4));
            title.setAccessibilityHeading(true); body.addView(title);
            for (String p : e.points()) {
                LinearLayout row = new LinearLayout(c); row.setPadding(0, dp(6), 0, 0);
                View dot = new View(c); GradientDrawable d = new GradientDrawable(); d.setShape(GradientDrawable.OVAL); d.setColor(MUTED); dot.setBackground(d);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(5), dp(5)); dl.setMargins(dp(2), dp(10), dp(12), 0); row.addView(dot, dl);
                TextView t = text(p, 16, FOREGROUND); t.setLineSpacing(0, 1.1f); row.addView(t, new LinearLayout.LayoutParams(0, -2, 1)); body.addView(row);
            }
            for (String id : e.reports()) {
                JSONObject r = report(c, id);
                LinearLayout row = new LinearLayout(c); row.setOrientation(LinearLayout.VERTICAL); row.setPadding(dp(14), dp(12), dp(14), dp(12));
                GradientDrawable box = new GradientDrawable(); box.setCornerRadius(dp(14)); box.setStroke(dp(1), 0x40D4E8B2); row.setBackground(box);
                String when = r != null && r.optLong("at") > 0 ? " on " + new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(r.optLong("at"))) : "";
                row.addView(text("✓  Fixed · you reported this" + when, 14, ACCENT));
                if (r != null && !r.optString("note").isEmpty()) {
                    TextView quote = text("“" + r.optString("note") + "”", 15, MUTED); quote.setPadding(0, dp(4), 0, 0); quote.setMaxLines(4); quote.setEllipsize(TextUtils.TruncateAt.END); row.addView(quote);
                }
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(16); body.addView(row, rl);
            }
        }
        private static String day(String iso) {
            try { return new SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(iso)); } catch (Exception ex) { return iso; }
        }
    }

    /**
     * The picture, framed like an announcement: a cropped screenshot inset on a soft panel, its top corners rounded and its
     * foot running off the bottom edge; or, with no screenshot, an icon centred on the panel.
     */
    static Bitmap frame(Context c, Entry e, int width, int height) {
        float density = c.getResources().getDisplayMetrics().density;
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Path panel = new Path(); panel.addRoundRect(new RectF(0, 0, width, height), 18 * density, 18 * density, Path.Direction.CW); canvas.clipPath(panel);
        paint.setShader(new LinearGradient(0, 0, width, height, Color.rgb(44,52,38), Color.rgb(28,33,27), Shader.TileMode.CLAMP)); canvas.drawRect(0, 0, width, height, paint); paint.setShader(null);
        Bitmap shot = null;
        if (e.image() != null) try (InputStream in = c.getAssets().open("whatsnew/" + e.image())) { shot = BitmapFactory.decodeStream(in); } catch (Exception ex) { Diagnostics.error("whats_new_image", ex); }
        if (shot != null) {
            float pad = 22 * density, w = width - 2 * pad, h = shot.getHeight() * w / shot.getWidth(), top = h < height - 2 * pad ? (height - h) / 2 : pad;
            RectF dst = new RectF(pad, top, pad + w, top + h); float radius = 12 * density;
            canvas.save(); Path clip = new Path(); clip.addRoundRect(dst, radius, radius, Path.Direction.CW); canvas.clipPath(clip);
            canvas.drawBitmap(shot, null, dst, paint); canvas.restore();
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(density); paint.setColor(0x33EBEEE5); canvas.drawRoundRect(dst, radius, radius, paint);
        } else {
            int icon = switch (e.icon() == null ? "" : e.icon()) {
                case "wave" -> R.drawable.ic_wave; case "mic" -> R.drawable.ic_mic; case "report" -> R.drawable.ic_report; case "update" -> R.drawable.ic_update;
                default -> R.drawable.ic_still_mark;
            };
            var drawable = c.getDrawable(icon).mutate(); drawable.setTint(ACCENT); int size = Math.round(height * 0.38f);
            drawable.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2); drawable.draw(canvas);
        }
        return out;
    }
}
