package dev.still.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import java.util.Locale;
import java.util.Map;

/**
 * App icons in Still's ink, for shortcuts. In order of preference:
 * <ol>
 * <li>the app's own monochrome layer ({@link AdaptiveIconDrawable#getMonochrome()}, the themed-icon glyph most apps ship
 *     since Android 13), tinted with the accent;</li>
 * <li>one of Still's hand-drawn app glyphs ({@code ic_app_*}, from scripts/ink-icons.py), picked by package or by the
 *     app's declared category (maps, social, audio…);</li>
 * <li>a letter mark: the app's first letter in the casual voice.</li>
 * </ol>
 * Never the app's coloured icon. Drawables are cached per component and scheme; {@link #warm} loads them off the main thread.
 */
final class AppIcons {
    private AppIcons() {}

    /** What the glyph is drawn from, for tests and diagnostics. */
    enum Source { MONOCHROME, GLYPH, LETTER }

    private record Loaded(Drawable layer, int glyph, Source source) {}
    private static final LruCache<String, Loaded> cache = new LruCache<>(32);

    private static final Map<String, Integer> PACKAGES = Map.ofEntries(
        Map.entry("com.google.android.apps.maps", R.drawable.ic_app_map), Map.entry("com.waze", R.drawable.ic_app_map), Map.entry("net.osmand", R.drawable.ic_app_map), Map.entry("app.organicmaps", R.drawable.ic_app_map),
        Map.entry("com.whatsapp", R.drawable.ic_app_chat), Map.entry("org.telegram.messenger", R.drawable.ic_app_chat), Map.entry("org.thoughtcrime.securesms", R.drawable.ic_app_chat),
        Map.entry("com.google.android.apps.messaging", R.drawable.ic_app_chat), Map.entry("com.facebook.orca", R.drawable.ic_app_chat), Map.entry("com.Slack", R.drawable.ic_app_chat),
        Map.entry("com.google.android.gm", R.drawable.ic_app_mail), Map.entry("com.microsoft.office.outlook", R.drawable.ic_app_mail), Map.entry("ch.protonmail.android", R.drawable.ic_app_mail),
        Map.entry("com.android.chrome", R.drawable.ic_app_globe), Map.entry("org.mozilla.firefox", R.drawable.ic_app_globe), Map.entry("com.brave.browser", R.drawable.ic_app_globe),
        Map.entry("com.google.android.calendar", R.drawable.ic_app_calendar), Map.entry("com.google.android.dialer", R.drawable.ic_app_phone),
        Map.entry("com.google.android.apps.photos", R.drawable.ic_app_photo), Map.entry("com.google.android.GoogleCamera", R.drawable.ic_app_camera),
        Map.entry("com.google.android.youtube", R.drawable.ic_app_play), Map.entry("com.netflix.mediaclient", R.drawable.ic_app_play),
        Map.entry("com.spotify.music", R.drawable.ic_app_music), Map.entry("com.google.android.apps.youtube.music", R.drawable.ic_app_music),
        Map.entry("com.google.android.apps.books", R.drawable.ic_app_book), Map.entry("com.amazon.kindle", R.drawable.ic_app_book));

    /** A hand-drawn glyph for {@code pkg} by name, then by its words (camera, mail…), then by its declared category; 0 if none fits. */
    static int glyph(String pkg, int category) {
        Integer known = PACKAGES.get(pkg); if (known != null) return known;
        String p = pkg.toLowerCase(Locale.ROOT);
        if (p.contains("camera")) return R.drawable.ic_app_camera; if (p.contains("mail")) return R.drawable.ic_app_mail;
        if (p.contains("calendar")) return R.drawable.ic_app_calendar; if (p.contains("dialer")) return R.drawable.ic_app_phone;
        if (p.contains("browser")) return R.drawable.ic_app_globe; if (p.contains("gallery") || p.contains("photos")) return R.drawable.ic_app_photo;
        return switch (category) {
            case ApplicationInfo.CATEGORY_MAPS -> R.drawable.ic_app_map; case ApplicationInfo.CATEGORY_SOCIAL -> R.drawable.ic_app_chat;
            case ApplicationInfo.CATEGORY_AUDIO -> R.drawable.ic_app_music; case ApplicationInfo.CATEGORY_IMAGE -> R.drawable.ic_app_photo;
            case ApplicationInfo.CATEGORY_VIDEO -> R.drawable.ic_app_play; case ApplicationInfo.CATEGORY_NEWS -> R.drawable.ic_app_book;
            default -> 0;
        };
    }

    private static Loaded load(Context c, Actions.App app) {
        String key = app.component(); Loaded hit = cache.get(key); if (hit != null) return hit;
        PackageManager pm = c.getPackageManager(); Drawable icon = null; int category = ApplicationInfo.CATEGORY_UNDEFINED;
        try { ComponentName cn = ComponentName.unflattenFromString(app.component()); icon = cn == null ? pm.getApplicationIcon(app.packageName()) : pm.getActivityIcon(cn); } catch (Exception ignored) {}
        try { category = pm.getApplicationInfo(app.packageName(), 0).category; } catch (Exception ignored) {}
        Drawable mono = icon instanceof AdaptiveIconDrawable a ? a.getMonochrome() : null;
        int glyph = mono != null ? 0 : glyph(app.packageName(), category);
        Loaded out = new Loaded(mono, glyph, mono != null ? Source.MONOCHROME : glyph != 0 ? Source.GLYPH : Source.LETTER);
        cache.put(key, out); return out;
    }

    static Source source(Context c, Actions.App app) { return load(c, app).source(); }

    /** Loads the icons for {@code apps} into the cache. Any thread. */
    static void warm(Context c, Iterable<Actions.App> apps) { for (Actions.App app : apps) load(c, app); }

    /** Forget cached icons (an app updated may have gained a monochrome layer). */
    static void clear() { cache.evictAll(); }

    /** The app's glyph in {@code color}, drawn to fill a square of the given bounds. */
    static Drawable icon(Context c, Ink ink, Actions.App app, int color) {
        Loaded l = load(c, app);
        if (l.layer() != null) return new Monochrome(l.layer().getConstantState() != null ? l.layer().getConstantState().newDrawable(c.getResources()).mutate() : l.layer(), color);
        if (l.glyph() != 0) { Drawable d = c.getDrawable(l.glyph()).mutate(); d.setTint(color); return d; }
        return new Letter(app.label(), ink.casual, color);
    }

    /**
     * An adaptive icon's monochrome layer, scaled so its 72dp visible area (of the 108dp layer) fills the bounds, and
     * tinted in one colour. The glyph itself then fills about two thirds of the square, like Still's own icons.
     */
    private static final class Monochrome extends Drawable {
        private final Drawable layer; private int alpha = 255;
        Monochrome(Drawable layer, int color) { this.layer = layer; layer.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)); }
        @Override public void draw(Canvas canvas) {
            Rect b = getBounds(); if (b.isEmpty()) return;
            int extra = Math.round(b.width() * (108f / 72f - 1) / 2f), extraY = Math.round(b.height() * (108f / 72f - 1) / 2f);
            layer.setBounds(b.left - extra, b.top - extraY, b.right + extra, b.bottom + extraY); layer.setAlpha(alpha);
            int save = canvas.save(); canvas.clipRect(b); layer.draw(canvas); canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter f) { layer.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A clean letter mark: the app's first letter in the casual voice, centred. */
    private static final class Letter extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); private final String letter;
        Letter(String label, Typeface face, int color) {
            String t = label.trim(); letter = t.isEmpty() ? "·" : t.substring(0, t.offsetByCodePoints(0, 1)).toUpperCase(Locale.getDefault());
            paint.setTypeface(face); paint.setColor(color); paint.setTextAlign(Paint.Align.CENTER);
        }
        @Override public void draw(Canvas canvas) {
            Rect b = getBounds(); paint.setTextSize(b.height() * 0.78f);
            Paint.FontMetrics m = paint.getFontMetrics(); canvas.drawText(letter, b.exactCenterX(), b.exactCenterY() - (m.ascent + m.descent) / 2f, paint);
        }
        @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
