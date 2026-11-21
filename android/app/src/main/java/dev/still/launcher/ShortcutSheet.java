package dev.still.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Shortcuts on home: swipe up anywhere on home and a sheet of the owner's few chosen apps rises with the finger, each a
 * tonal pebble carrying the app's glyph in the ink ({@link AppIcons}). Letting go past a third (or flicking) opens it;
 * otherwise it sinks back. Back, a swipe down or a tap on the dim puts it away. A tap opens the app the same way the
 * app list does (through the block gate); holding one offers Remove, or Reorder in Settings › Shortcuts. With no
 * shortcuts yet it explains how to add some.
 *
 * <p>Above the shortcuts sits a small find field (report b311c0c6: typing a few letters to open an app took listening
 * and then T). As the sheet settles it takes the focus and the keyboard rises with it (report a3e3eddb), the sheet
 * riding on the keyboard frame by frame, so the shortcuts stay visible and one tap away above it. As you type the
 * shortcuts give way to the matching apps from everything installed ({@link AppMatch}, recently opened first), each
 * opened through the same block gate. Go opens the first; holding one offers to add it to (or take it off) the shortcuts.
 *
 * <p>While there's room (fewer than {@link Shortcuts#MAX}) a quiet + tile follows the last shortcut. It, or holding
 * the sheet's empty space, turns the find field into "Find an app to add": recently opened apps wait under it, typing
 * narrows them, and a tap adds that app and returns the sheet to normal. Back (or Cancel) leaves adding first.
 *
 * <p>The swipe is watched from {@link Activity#dispatchTouchEvent} before home's own views see it: until the finger has
 * clearly travelled upward nothing is taken, so taps, the pebble, the long-press for Settings and touches on the water
 * behave as before; once it has, they get a cancel and the sheet follows the finger. Touches that start in the system's
 * gesture areas (the bottom bar, the back edges) are left alone.
 */
final class ShortcutSheet {
    interface Host {
        /** Home is showing and idle (not listening or sending). */
        boolean ready();
        List<Actions.App> apps();
        void launch(Actions.App app);
        /** Settings › Shortcuts. */
        void edit();
    }

    private static final int SHORTCUTS_ACTION = View.generateViewId();
    private final Activity activity; private final Ink ink; private final Host host; private final Executor worker;
    private final int slop;
    private static final int MATCHES = 5;
    private Overlay overlay; private View dim; private LinearLayout sheet; private OnBackInvokedCallback back;
    private EditText find; private LinearLayout grid, matches; private int barsBottom; private List<String> recent = List.of();
    private boolean closing, keyboardAsked, imeMoving, typed, adding;
    // The swipe up from home.
    private boolean tracking, dragging; private float downX, downY; private VelocityTracker velocity;

    ShortcutSheet(Activity activity, Ink ink, Host host, Executor worker) {
        this.activity = activity; this.ink = ink; this.host = host; this.worker = worker;
        slop = ViewConfiguration.get(activity).getScaledTouchSlop();
    }

    /** Home was (re)built: screen readers get a "Shortcuts" action on it, and the icons load in the background. */
    void attach(View home) {
        home.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) { super.onInitializeAccessibilityNodeInfo(v, info); info.addAction(new AccessibilityNodeInfo.AccessibilityAction(SHORTCUTS_ACTION, "Shortcuts")); }
            @Override public boolean performAccessibilityAction(View v, int action, Bundle args) { if (action == SHORTCUTS_ACTION) { open(); return true; } return super.performAccessibilityAction(v, action, args); }
        });
        List<Actions.App> apps = host.apps(); Context c = activity.getApplicationContext();
        worker.execute(() -> AppIcons.warm(c, Shortcuts.get(c, apps)));
    }

    boolean isOpen() { return overlay != null && overlay.isAttachedToWindow(); }

    /** Called first from the activity's dispatchTouchEvent; true when the swipe up has taken the touch. */
    boolean dispatch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragging = false; tracking = !isOpen() && host.ready() && !inSystemGesture(e);
            downX = e.getX(); downY = e.getY();
            if (velocity != null) velocity.recycle(); velocity = tracking ? VelocityTracker.obtain() : null;
        }
        if (!tracking) return false;
        if (velocity != null) velocity.addMovement(e);
        switch (action) {
            case MotionEvent.ACTION_POINTER_DOWN -> { if (!dragging) { tracking = false; return false; } }
            case MotionEvent.ACTION_MOVE -> {
                float up = downY - e.getY(), side = Math.abs(e.getX() - downX);
                if (!dragging) {
                    if (up > slop * 2 && up > side * 1.5f) { // Clearly upward: take it from home's views.
                        dragging = true;
                        MotionEvent cancel = MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL); activity.getWindow().superDispatchTouchEvent(cancel); cancel.recycle();
                        show(); downY = e.getY(); // The sheet starts rising from here, so it doesn't jump by the slop.
                    } else if (side > slop * 2 || -up > slop * 2) { tracking = false; return false; }
                    else return false;
                }
                follow(Math.max(0, downY - e.getY())); return true;
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false; if (!dragging) return false; dragging = false;
                float vy = 0; if (velocity != null) { velocity.computeCurrentVelocity(1000); vy = velocity.getYVelocity(); velocity.recycle(); velocity = null; }
                if (action == MotionEvent.ACTION_UP && (progress() > 0.35f || vy < -ink.dp(600))) settle(); else close();
                return true;
            }
        }
        return dragging;
    }

    /** The bottom gesture bar and the side back edges belong to the system. */
    private boolean inSystemGesture(MotionEvent e) {
        WindowInsets insets = activity.getWindow().getDecorView().getRootWindowInsets(); if (insets == null) return false;
        Insets g = insets.getInsets(WindowInsets.Type.systemGestures() | WindowInsets.Type.mandatorySystemGestures());
        View d = activity.getWindow().getDecorView();
        return e.getY() > d.getHeight() - g.bottom - ink.dp(12) || e.getX() < g.left || e.getX() > d.getWidth() - g.right;
    }

    /** Opens the sheet all the way (the accessibility action, or a test). */
    void open() { if (!host.ready() || isOpen()) return; show(); settle(); }

    /** Puts it away at once, with no motion (a shortcut opening, or the page changing). */
    void closeNow() {
        if (overlay == null) return; Overlay o = overlay; overlay = null; sheet = null; dim = null;
        hideKeyboard(); find = null; grid = null; matches = null; adding = false;
        if (back != null) { activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back); back = null; }
        if (o.getParent() instanceof ViewGroup p) p.removeView(o);
    }

    // ---- The sheet ----

    @SuppressLint("ClickableViewAccessibility")
    private void show() {
        closeNow(); closing = false; keyboardAsked = false; imeMoving = false; typed = false; adding = false; Context c = activity;
        ViewGroup content = activity.findViewById(android.R.id.content);
        overlay = new Overlay(c);
        dim = new View(c); dim.setBackgroundColor(Color.BLACK); dim.setAlpha(0); dim.setOnClickListener(v -> close()); dim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        overlay.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        sheet = new LinearLayout(c); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setClickable(true); sheet.setAccessibilityPaneTitle("Shortcuts");
        sheet.setOnLongClickListener(v -> { if (adding || Shortcuts.full(activity, host.apps())) return false; v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); startAdding("hold"); return true; });
        GradientDrawable bg = new GradientDrawable(); bg.setColor(ink.sheet); float r = ink.dp(32); bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0}); sheet.setBackground(bg);
        WindowInsets wi = content.getRootWindowInsets(); Insets bars = wi == null ? Insets.NONE : wi.getInsets(WindowInsets.Type.systemBars());
        barsBottom = bars.bottom; sheet.setPadding(ink.dp(24) + bars.left, ink.dp(10), ink.dp(24) + bars.right, ink.dp(18) + bars.bottom);
        View handle = new View(c); handle.setBackground(ink.shape(ink.rule, 3, false)); handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ink.dp(36), ink.dp(5)); hl.gravity = Gravity.CENTER_HORIZONTAL; hl.bottomMargin = ink.dp(18); sheet.addView(handle, hl);
        findField(sheet);
        grid = new LinearLayout(c); grid.setOrientation(LinearLayout.VERTICAL); grid.setClipChildren(false); grid.setClipToPadding(false); fill(grid); sheet.addView(grid);
        matches = new LinearLayout(c); matches.setOrientation(LinearLayout.VERTICAL); matches.setVisibility(View.GONE); sheet.addView(matches);
        overlay.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        // The sheet sits on the keyboard. While the keyboard moves it follows frame by frame (the insets would otherwise
        // jump straight to where the keyboard ends up); while the sheet slides away it keeps its place so they leave together.
        overlay.setOnApplyWindowInsetsListener((v, insets) -> { if (!imeMoving) rideOn(insets); return insets; });
        overlay.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP) {
            @Override public void onPrepare(WindowInsetsAnimation a) { if ((a.getTypeMask() & WindowInsets.Type.ime()) != 0) imeMoving = true; }
            @Override public WindowInsets onProgress(WindowInsets insets, List<WindowInsetsAnimation> running) { if (imeMoving) rideOn(insets); return insets; }
            @Override public void onEnd(WindowInsetsAnimation a) {
                if ((a.getTypeMask() & WindowInsets.Type.ime()) == 0) return; imeMoving = false;
                Overlay o = overlay; WindowInsets now = o == null ? null : o.getRootWindowInsets(); if (now != null) rideOn(now);
            }
        });
        overlay.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() { // A new page replaced home under it.
            public void onViewAttachedToWindow(View v) {}
            public void onViewDetachedFromWindow(View v) { if (overlay == v) closeNow(); }
        });
        content.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        // Measured now, so the first move of the finger already knows how far the sheet has to rise.
        int w = content.getWidth(), h = content.getHeight();
        sheet.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST));
        sheet.setTranslationY(sheet.getMeasuredHeight());
        back = () -> { if (adding) stopAdding(); else close(); }; activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back);
        Diagnostics.action("shortcuts_shown", "");
    }

    /** The sheet's foot clears the keyboard (or the gesture bar). Not while it slides away, so it leaves with the keyboard. */
    private void rideOn(WindowInsets insets) {
        LinearLayout s = sheet; if (s == null || closing) return;
        int foot = ink.dp(18) + Math.max(barsBottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
        if (s.getPaddingBottom() != foot) s.setPadding(s.getPaddingLeft(), s.getPaddingTop(), s.getPaddingRight(), foot);
    }

    private int height() { return sheet == null ? 1 : Math.max(1, sheet.getHeight() > 0 ? sheet.getHeight() : sheet.getMeasuredHeight()); }
    private float progress() { return sheet == null ? 0 : 1f - sheet.getTranslationY() / height(); }
    private float dimMax() { return ink.night ? 0.6f : 0.42f; }

    /** The sheet {@code risen} pixels up from hidden; pulling past the top gives a little, then stops. */
    private void follow(float risen) {
        if (sheet == null) return; int h = height();
        float over = Math.max(0, risen - h); float y = risen <= h ? h - risen : -Math.min(ink.dp(16), over * 0.25f);
        sheet.animate().cancel(); sheet.setTranslationY(y); dim.setAlpha(dimMax() * Math.min(1f, risen / h));
    }

    private void settle() {
        if (sheet == null) return; sheet.animate().cancel(); dim.animate().cancel();
        if (!Motion.on()) { sheet.setTranslationY(0); dim.setAlpha(dimMax()); }
        else { sheet.animate().translationY(0).setDuration(320).setInterpolator(Motion.SETTLE).start(); dim.animate().alpha(dimMax()).setDuration(320).start(); }
        // Ready to type: the keyboard starts up as the sheet settles (once per opening; if it's put away it stays away).
        if (!keyboardAsked) { keyboardAsked = true; showKeyboard(); }
        sheet.post(() -> { if (grid != null && grid.getChildCount() > 0) grid.getChildAt(0).sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED); });
    }

    /** Slides away, a little quicker than it came, the keyboard going down with it. */
    void close() {
        if (sheet == null || closing) return;
        if (!Motion.on()) { closeNow(); return; }
        closing = true; LinearLayout s = sheet; View d = dim; hideKeyboard();
        d.animate().alpha(0).setDuration(220).start();
        s.animate().translationY(height()).setDuration(220).setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f)).withEndAction(() -> { closing = false; if (sheet == s) closeNow(); }).start();
    }

    private void showKeyboard() {
        EditText f = find; if (f == null) return; f.requestFocus();
        WindowInsetsController wic = f.getWindowInsetsController(); if (wic != null) wic.show(WindowInsets.Type.ime());
    }
    private void hideKeyboard() { if (find != null && find.hasFocus()) activity.getWindow().getInsetsController().hide(WindowInsets.Type.ime()); }

    /** "Find an app": focused as the sheet settles; typing swaps the shortcuts for the matching apps (or, while adding, apps to add). */
    private void findField(LinearLayout into) {
        recent = AppMatch.recent(activity); // Read once per sheet, not per keystroke.
        find = ink.search("Find an app"); find.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        find.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) {} public void onTextChanged(CharSequence s, int a, int b, int n) {}
            public void afterTextChanged(android.text.Editable e) {
                if (!typed && e.length() > 0) { typed = true; Diagnostics.action("shortcuts_find", adding ? "add" : ""); }
                showMatches();
            }
        });
        find.setOnEditorActionListener((v, action, event) -> {
            List<Actions.App> found = found(1);
            if (!found.isEmpty()) { if (adding) add(found.get(0)); else open(found.get(0), "go"); } return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = ink.dp(14); into.addView(find, lp);
    }

    /**
     * What the field finds: apps matching the text; while adding, only apps that aren't shortcuts yet, and with no
     * text the ones opened most recently.
     */
    private List<Actions.App> found(int limit) {
        String text = find == null ? "" : find.getText().toString(); List<Actions.App> apps = host.apps();
        if (!adding) return AppMatch.match(apps, text, limit, recent);
        List<Actions.App> have = Shortcuts.get(activity, apps), out = new ArrayList<>();
        if (text.isBlank()) {
            for (String pkg : recent) { if (out.size() == limit) break;
                for (Actions.App a : apps) if (a.packageName().equals(pkg) && !have.contains(a) && !out.contains(a)) { out.add(a); break; } }
            return out;
        }
        for (Actions.App a : AppMatch.match(apps, text, limit + have.size(), recent)) if (!have.contains(a) && out.size() < limit) out.add(a);
        return out;
    }

    /** While there's text, or while adding: up to {@link #MATCHES} apps by name in place of the shortcuts (blocked ones quieter), or a quiet line. */
    private void showMatches() {
        if (grid == null || matches == null || find == null) return; boolean typing = !find.getText().toString().isBlank(), listing = typing || adding;
        grid.setVisibility(listing ? View.GONE : View.VISIBLE); matches.setVisibility(listing ? View.VISIBLE : View.GONE); matches.removeAllViews();
        if (!listing) return;
        if (adding) { // Says what a tap will do, with a way back.
            LinearLayout head = new LinearLayout(activity); head.setGravity(Gravity.CENTER_VERTICAL);
            TextView what = ink.text("Tap an app to add it", 15, ink.soft, ink.sans); head.addView(what, new LinearLayout.LayoutParams(0, -2, 1));
            Button cancel = ink.link("Cancel", this::stopAdding); cancel.setPadding(ink.dp(12), 0, 0, 0); head.addView(cancel, new LinearLayout.LayoutParams(-2, ink.dp(44)));
            matches.addView(head, new LinearLayout.LayoutParams(-1, -2));
        }
        List<Actions.App> found = found(MATCHES);
        if (found.isEmpty()) {
            TextView none = ink.text(typing ? "No app by that name." : "Type the name of an app.", 17, ink.soft, ink.sans);
            none.setMinHeight(ink.dp(56)); none.setGravity(Gravity.CENTER_VERTICAL); matches.addView(none); return;
        }
        Blocks blocks = Blocks.get(activity);
        for (Actions.App app : found) {
            boolean quiet = blocks.isLockedNow(app.packageName()) && !BlockWatch.never(activity, app.packageName());
            TextView row = ink.text(app.label(), 22, quiet ? ink.soft : ink.ink, ink.casual); row.setMinHeight(ink.dp(52)); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setSingleLine(true); row.setEllipsize(TextUtils.TruncateAt.END);
            row.setContentDescription(adding ? "Add " + app.label() : quiet ? app.label() + ", blocked" : app.label());
            row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Ink.alpha(ink.night ? ink.paper : ink.ink, 0.14f)), null, ink.shape(Color.WHITE, 12, false)));
            if (adding) row.setOnClickListener(v -> add(app));
            else { row.setOnClickListener(v -> open(app, "tap")); row.setOnLongClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); offer(app); return true; }); }
            matches.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }
    private void open(Actions.App app, String how) { Diagnostics.action("shortcuts_find_open", how); closeNow(); host.launch(app); }

    // ---- Changing the shortcuts from the sheet ----

    /** The + tile, holding empty space, or "Add a shortcut": the field now finds an app to add. */
    private void startAdding(String how) {
        if (find == null || adding || Shortcuts.full(activity, host.apps())) return;
        adding = true; Diagnostics.action("shortcuts_add_mode", how);
        find.setHint("Find an app to add"); find.setContentDescription("Find an app to add"); find.setText(""); showMatches(); showKeyboard();
    }
    private void stopAdding() {
        if (find == null) return; adding = false;
        find.setHint("Find an app"); find.setContentDescription("Find an app"); find.setText(""); refill(); showMatches();
    }
    private void add(Actions.App app) {
        if (find == null) return;
        if (Shortcuts.add(activity, app, host.apps())) { sheet.performHapticFeedback(HapticFeedbackConstants.CONFIRM); worker.execute(() -> AppIcons.warm(activity.getApplicationContext(), List.of(app))); }
        stopAdding();
    }
    private void refill() { if (grid != null) { grid.removeAllViews(); fill(grid); } }

    /** Holding an app found by name: add it to the shortcuts, or take it off. */
    private void offer(Actions.App app) {
        List<Actions.App> apps = host.apps(); boolean has = Shortcuts.contains(activity, app, apps), full = !has && Shortcuts.full(activity, apps);
        AlertDialog.Builder b = new AlertDialog.Builder(activity).setTitle(app.label())
            .setMessage(has ? "On your shortcuts." : full ? "Your shortcuts are full (" + Shortcuts.MAX + "). Hold one to remove it first." : "Add it to your shortcuts?")
            .setNegativeButton("Cancel", null);
        if (has) b.setPositiveButton("Remove from shortcuts", (d, w) -> { Shortcuts.remove(activity, app, apps); changed(); });
        else if (!full) b.setPositiveButton("Add to shortcuts", (d, w) -> { if (Shortcuts.add(activity, app, apps)) worker.execute(() -> AppIcons.warm(activity.getApplicationContext(), List.of(app))); changed(); });
        Ink.show(b, ink);
    }
    /** Holding a shortcut: remove it here, or reorder them in Settings › Shortcuts. */
    private void manage(Actions.App app) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity).setTitle(app.label()).setMessage("One of your shortcuts.")
            .setPositiveButton("Remove", (d, w) -> { Shortcuts.remove(activity, app, host.apps()); changed(); })
            .setNeutralButton("Reorder", (d, w) -> { closeNow(); host.edit(); })
            .setNegativeButton("Cancel", null);
        Ink.show(b, ink);
    }
    /** After a change from a dialog: the shortcuts again, as they now are. */
    private void changed() { if (find == null) return; find.setText(""); refill(); showMatches(); }

    /** The shortcuts, four to a row, then the + tile while there's room; or the hint when there are none. */
    private void fill(LinearLayout into) {
        Context c = activity; List<Actions.App> apps = Shortcuts.get(c, host.apps());
        if (apps.isEmpty()) {
            TextView title = ink.text("No shortcuts yet", 22, ink.ink, ink.casual); title.setAccessibilityHeading(true); into.addView(title);
            TextView hint = ink.text("Pick up to " + Shortcuts.MAX + " apps you open many times a day. They’ll wait here, a swipe up from home, so you needn’t say or type their names.", 16, ink.soft, ink.sans);
            hint.setPadding(0, ink.dp(4), 0, ink.dp(14)); into.addView(hint);
            LinearLayout row = new LinearLayout(c); row.setClipChildren(false); row.setClipToPadding(false); row.setPadding(0, 0, 0, ink.dp(6));
            row.addView(ink.pill("Add a shortcut", true, () -> startAdding("empty")), new LinearLayout.LayoutParams(-2, ink.dp(52)));
            into.addView(row); return;
        }
        Blocks blocks = Blocks.get(c); boolean room = apps.size() < Shortcuts.MAX; int cells = apps.size() + (room ? 1 : 0);
        LinearLayout row = null;
        for (int i = 0; i < cells; i++) {
            if (i % 4 == 0) { row = new LinearLayout(c); row.setClipChildren(false); row.setClipToPadding(false); into.addView(row, new LinearLayout.LayoutParams(-1, -2)); }
            if (i == apps.size()) { row.addView(plus(), new LinearLayout.LayoutParams(0, -2, 1)); continue; }
            Actions.App app = apps.get(i); boolean quiet = blocks.isLockedNow(app.packageName()) && !BlockWatch.never(c, app.packageName());
            row.addView(cell(app, quiet), new LinearLayout.LayoutParams(0, -2, 1));
        }
        for (int i = cells % 4; i != 0 && i < 4; i++) row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1)); // Keeps the columns where they are.
    }

    /** One shortcut: a tonal pebble with the glyph, the name under it. A blocked app is drawn quieter. */
    private View cell(Actions.App app, boolean quiet) {
        Context c = activity;
        ImageButton pebble = new ImageButton(c); pebble.setScaleType(ImageView.ScaleType.FIT_CENTER); pebble.setPadding(ink.dp(13), ink.dp(13), ink.dp(13), ink.dp(13));
        Drawable glyph = AppIcons.icon(c, ink, app, quiet ? Ink.alpha(ink.soft, 0.6f) : ink.accent); pebble.setImageDrawable(glyph);
        int well = ink.night ? ink.paper : ink.wash; // At night wash sits too close to the sheet; paper reads as a well pressed into it.
        pebble.setBackground(ink.pressable(ink.shape(quiet ? Ink.alpha(well, 0.55f) : well, 26, false))); Motion.pressable(pebble, true);
        pebble.setContentDescription(quiet ? app.label() + ", blocked" : app.label());
        pebble.setOnClickListener(v -> { closeNow(); host.launch(app); });
        pebble.setOnLongClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); manage(app); return true; });
        pebble.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info); info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Remove or reorder")); } });
        return labelled(pebble, app.label(), quiet ? ink.soft : ink.ink);
    }

    /** The + after the last shortcut: the same pebble, quieter (a rule outline on the sheet, a soft glyph). */
    private View plus() {
        ImageButton pebble = new ImageButton(activity); pebble.setScaleType(ImageView.ScaleType.FIT_CENTER); pebble.setPadding(ink.dp(20), ink.dp(20), ink.dp(20), ink.dp(20));
        pebble.setImageResource(R.drawable.ic_plus); pebble.setImageTintList(android.content.res.ColorStateList.valueOf(ink.soft));
        GradientDrawable face = ink.shape(ink.sheet, 26, false); face.setStroke(ink.dp(1.5f), ink.rule); // Filled with the sheet so the press ripple fills it.
        pebble.setBackground(ink.pressable(face)); Motion.pressable(pebble, true);
        pebble.setContentDescription("Add a shortcut"); pebble.setOnClickListener(v -> startAdding("plus"));
        return labelled(pebble, "Add", ink.soft);
    }

    private View labelled(View pebble, String label, int color) {
        LinearLayout cell = new LinearLayout(activity); cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER_HORIZONTAL); cell.setClipChildren(false); cell.setClipToPadding(false);
        cell.setPadding(0, ink.dp(4), 0, ink.dp(8));
        cell.addView(pebble, new LinearLayout.LayoutParams(ink.dp(64), ink.dp(64)));
        TextView name = ink.text(label, 14, color, ink.sans); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); name.setGravity(Gravity.CENTER_HORIZONTAL);
        name.setPadding(ink.dp(2), ink.dp(6), ink.dp(2), 0); name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        cell.addView(name, new LinearLayout.LayoutParams(-1, -2));
        return cell;
    }

    /** Holds the dim and the sheet; a downward drag on the sheet (even starting on a shortcut) pulls it away. */
    private final class Overlay extends FrameLayout {
        private float y0, x0, start; private boolean pulling; private VelocityTracker v;
        Overlay(Context c) { super(c); setClipChildren(false); }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> { y0 = e.getY(); x0 = e.getX(); pulling = false; if (v != null) v.recycle(); v = VelocityTracker.obtain(); v.addMovement(e); }
                case MotionEvent.ACTION_MOVE -> { if (v != null) v.addMovement(e); float dy = e.getY() - y0;
                    if (sheet != null && dy > slop * 2 && dy > Math.abs(e.getX() - x0) * 1.5f && y0 >= sheet.getTop() + sheet.getTranslationY()) { pulling = true; start = e.getY(); return true; } }
            }
            return false;
        }
        @SuppressLint("ClickableViewAccessibility") // The drag only moves the sheet; taps go to the dim and the shortcuts.
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!pulling) return super.onTouchEvent(e);
            if (v != null) v.addMovement(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_MOVE -> { if (sheet != null) { float down = Math.max(0, e.getY() - start); sheet.animate().cancel(); sheet.setTranslationY(down); dim.setAlpha(dimMax() * (1f - Math.min(1f, down / height()))); } }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pulling = false; float vy = 0; if (v != null) { v.computeCurrentVelocity(1000); vy = v.getYVelocity(); v.recycle(); v = null; }
                    if (progress() < 0.7f || vy > ink.dp(600)) close(); else settle();
                }
            }
            return true;
        }
    }
}
