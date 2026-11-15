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
        private final Ink ink; private LinearLayout body, sheet; private TextView meta, step; private ImageButton earlier, later; private boolean closing;

        Card(Context c, List<Entry> entries, Set<String> fresh) {
            super(c, R.style.AppTheme); ink = new Ink(c);
            this.entries = entries; this.fresh = fresh; this.index = 0;
        }
        private int dp(float n) { return ink.dp(n); }

        @Override protected void onCreate(android.os.Bundle state) {
            super.onCreate(state); Context c = getContext(); Window w = getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(-1, -1); w.setDecorFitsSystemWindows(false); w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND); w.setDimAmount(ink.night ? 0.6f : 0.42f);
            w.setNavigationBarColor(ink.sheet); w.setStatusBarColor(Color.TRANSPARENT);
            FrameLayout outer = new FrameLayout(c); outer.setOnClickListener(v -> dismiss());

            sheet = new LinearLayout(c); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setClickable(true);
            GradientDrawable bg = new GradientDrawable(); bg.setColor(ink.sheet); float r = dp(32); bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0}); sheet.setBackground(bg);
            sheet.setOnApplyWindowInsetsListener((v, insets) -> {
                var bars = insets.getInsets(WindowInsets.Type.systemBars()); v.setPadding(dp(24) + bars.left, dp(10), dp(24) + bars.right, dp(14) + bars.bottom); return insets;
            });
            setSwipe(sheet);

            View handle = new View(c); handle.setBackground(ink.shape(ink.rule, 3, false)); LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(36), dp(5)); hl.gravity = Gravity.CENTER_HORIZONTAL; hl.bottomMargin = dp(12); sheet.addView(handle, hl);
            LinearLayout head = new LinearLayout(c); head.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = ink.text("What’s new", 22, ink.ink, ink.casual); label.setAccessibilityHeading(true); head.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            step = ink.text("", 14, ink.soft, ink.mono); head.addView(step); sheet.addView(head);
            ScrollView scroll = new ScrollView(c); body = new LinearLayout(c); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(0, dp(10), 0, 0); scroll.addView(body);
            sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));

            LinearLayout foot = new LinearLayout(c); foot.setGravity(Gravity.CENTER_VERTICAL); foot.setPadding(0, dp(14), 0, 0); foot.setClipChildren(false); foot.setClipToPadding(false);
            earlier = arrow(R.drawable.ic_chevron_left, "Earlier change", () -> show(index + 1));
            later = arrow(R.drawable.ic_chevron_right, "Later change", () -> show(index - 1));
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(48), dp(48)); al.rightMargin = dp(8);
            foot.addView(earlier, al); foot.addView(later, new LinearLayout.LayoutParams(dp(48), dp(48)));
            foot.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
            Button done = ink.pill("Got it", true, this::dismiss); done.setMinWidth(dp(128)); done.setMinimumWidth(dp(128));
            foot.addView(done, new LinearLayout.LayoutParams(-2, dp(52))); sheet.addView(foot);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM); lp.topMargin = dp(48); outer.addView(sheet, lp);
            setContentView(outer); show(0);
            w.setWindowAnimations(android.R.style.Animation_Toast); // The dim fades; the sheet itself slides.
            if (Motion.on()) { // Rises from the bottom edge and settles.
                sheet.setTranslationY(c.getResources().getDisplayMetrics().heightPixels * 0.6f);
                sheet.animate().translationY(0).setStartDelay(40).setDuration(460).setInterpolator(Motion.SETTLE).start();
            }
        }
        /** Closing slides the sheet back down, a little quicker than it came. */
        @Override public void dismiss() {
            if (closing) return;
            if (!Motion.on() || sheet == null || !isShowing()) { super.dismiss(); return; }
            closing = true; sheet.animate().cancel();
            sheet.animate().translationY(sheet.getHeight()).setStartDelay(0).setDuration(220).setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f)).withEndAction(this::dismissNow).start();
        }
        /** Gone at once (the activity is going away). */
        void dismissNow() { super.dismiss(); }
        private ImageButton arrow(int icon, String description, Runnable action) {
            ImageButton b = new ImageButton(getContext()); b.setImageResource(icon); b.setContentDescription(description); b.setBackground(ink.pressable(ink.shape(ink.wash, 24, false)));
            Motion.pressable(b, false); b.setOnClickListener(v -> action.run()); return b;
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
            if (i < 0 || i >= entries.size()) return; int from = index; index = i; Entry e = entries.get(i); Context c = getContext();
            if (from != i && Motion.on()) { // Earlier changes come in from the left (where its arrow is), later ones from the right.
                body.setAlpha(0); body.setTranslationX(dp(i > from ? -28 : 28)); body.animate().alpha(1).translationX(0).setDuration(260).setInterpolator(Motion.SETTLE).start();
            }
            if (i != index || !shown.contains(e.id())) { shown.add(e.id()); Diagnostics.action("whats_new_shown", e.id()); }
            String version = e.version().isEmpty() ? "" : "Still " + e.version() + " · ";
            step.setText(entries.size() > 1 ? (i + 1) + " of " + entries.size() : "");
            for (ImageButton b : new ImageButton[]{earlier, later}) { boolean on = b == earlier ? i < entries.size() - 1 : i > 0;
                b.setEnabled(on); b.setAlpha(on ? 1f : 0.35f); b.setImageTintList(android.content.res.ColorStateList.valueOf(ink.accent)); }

            body.removeAllViews();
            ImageView picture = new ImageView(c); picture.setContentDescription(e.image() != null ? "Screenshot: " + e.title() : null);
            picture.setImportantForAccessibility(e.image() != null ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            body.addView(picture, new LinearLayout.LayoutParams(-1, (c.getResources().getDisplayMetrics().widthPixels - dp(48)) / 2));
            picture.post(() -> { if (picture.getWidth() > 0 && picture.getHeight() > 0) picture.setImageBitmap(frame(c, e, picture.getWidth(), picture.getHeight())); });

            TextView title = ink.text(e.title(), 24, ink.ink, ink.casual); title.setPadding(0, dp(18), 0, dp(2)); title.setLineSpacing(0, 1.05f);
            title.setAccessibilityHeading(true); body.addView(title);
            meta = ink.text(version + day(e.date()) + (fresh.contains(e.id()) ? " · New" : ""), 13, ink.soft, ink.mono); meta.setPadding(0, 0, 0, dp(6)); body.addView(meta);
            for (String p : e.points()) {
                LinearLayout row = new LinearLayout(c); row.setPadding(0, dp(6), 0, 0);
                ImageView dot = new ImageView(c); dot.setImageResource(R.drawable.ic_tilde); dot.setImageTintList(android.content.res.ColorStateList.valueOf(ink.accent)); // A little ink wave for a bullet.
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(14), dp(14)); dl.setMargins(0, dp(10), dp(12), 0); row.addView(dot, dl);
                TextView t = ink.text(p, 16, ink.ink, ink.sans); t.setPadding(0, dp(5), 0, dp(3)); row.addView(t, new LinearLayout.LayoutParams(0, -2, 1)); body.addView(row);
            }
            for (String id : e.reports()) {
                JSONObject r = report(c, id);
                LinearLayout row = new LinearLayout(c); row.setOrientation(LinearLayout.VERTICAL); row.setPadding(dp(14), dp(12), dp(14), dp(12));
                row.setBackground(ink.shape(ink.wash, 18, false));
                String when = r != null && r.optLong("at") > 0 ? " on " + new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(r.optLong("at"))) : "";
                TextView fixed = ink.text("Fixed · you reported this" + when, 14, ink.accent, ink.medium); fixed.setPadding(0, 0, 0, 0);
                android.graphics.drawable.Drawable check = c.getDrawable(R.drawable.ic_check).mutate(); check.setTint(ink.accent); check.setBounds(0, 0, dp(18), dp(18));
                fixed.setCompoundDrawablesRelative(check, null, null, null); fixed.setCompoundDrawablePadding(dp(8)); row.addView(fixed);
                if (r != null && !r.optString("note").isEmpty()) {
                    TextView quote = ink.text("“" + r.optString("note") + "”", 15, ink.soft, ink.casual); quote.setPadding(0, dp(6), 0, 0); quote.setMaxLines(4); quote.setEllipsize(TextUtils.TruncateAt.END); row.addView(quote);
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
        Path panel = new Path(); panel.addRoundRect(new RectF(0, 0, width, height), 22 * density, 22 * density, Path.Direction.CW); canvas.clipPath(panel);
        int wash = c.getColor(R.color.wash), accent = c.getColor(R.color.accent), rule = c.getColor(R.color.rule);
        paint.setColor(wash); canvas.drawRect(0, 0, width, height, paint);
        Bitmap shot = null;
        if (e.image() != null) try (InputStream in = c.getAssets().open("whatsnew/" + e.image())) { shot = BitmapFactory.decodeStream(in); } catch (Exception ex) { Diagnostics.error("whats_new_image", ex); }
        if (shot != null) {
            float pad = 22 * density, w = width - 2 * pad, h = shot.getHeight() * w / shot.getWidth(), top = h < height - 2 * pad ? (height - h) / 2 : pad;
            RectF dst = new RectF(pad, top, pad + w, top + h); float radius = 12 * density;
            canvas.save(); Path clip = new Path(); clip.addRoundRect(dst, radius, radius, Path.Direction.CW); canvas.clipPath(clip);
            canvas.drawBitmap(shot, null, dst, paint); canvas.restore();
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.5f * density); paint.setColor(rule); canvas.drawRoundRect(dst, radius, radius, paint);
        } else {
            int icon = switch (e.icon() == null ? "" : e.icon()) {
                case "wave" -> R.drawable.ic_wave; case "mic" -> R.drawable.ic_mic; case "report" -> R.drawable.ic_report; case "update" -> R.drawable.ic_update;
                default -> R.drawable.ic_still_mark;
            };
            var drawable = c.getDrawable(icon).mutate(); drawable.setTint(accent); int size = Math.round(height * 0.38f);
            drawable.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2); drawable.draw(canvas);
        }
        return out;
    }
}
