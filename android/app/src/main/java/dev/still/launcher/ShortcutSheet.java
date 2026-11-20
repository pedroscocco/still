package dev.still.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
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
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Shortcuts on home: swipe up anywhere on home and a sheet of the owner's few chosen apps rises with the finger, each a
 * tonal pebble carrying the app's glyph in the ink ({@link AppIcons}). Letting go past a third (or flicking) opens it;
 * otherwise it sinks back. Back, a swipe down or a tap on the dim puts it away. A tap opens the app the same way the
 * app list does (through the block gate); holding one opens Settings › Shortcuts. With no shortcuts yet it explains how
 * to add some.
 *
 * <p>Above the shortcuts sits a small find field (report b311c0c6: typing a few letters to open an app took listening
 * and then T). It isn't focused when the sheet opens, so the shortcuts stay one tap away; tapping it brings up the
 * keyboard, and as you type the shortcuts give way to the matching apps from everything installed ({@link AppMatch},
 * recently opened first), each opened through the same block gate. Go opens the first.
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
    private EditText find; private LinearLayout grid, matches; private int barsBottom;
    private boolean closing;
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
        if (find != null && find.hasFocus()) activity.getWindow().getInsetsController().hide(WindowInsets.Type.ime()); find = null; grid = null; matches = null;
        if (back != null) { activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back); back = null; }
        if (o.getParent() instanceof ViewGroup p) p.removeView(o);
    }

    // ---- The sheet ----

    @SuppressLint("ClickableViewAccessibility")
    private void show() {
        closeNow(); closing = false; Context c = activity;
        ViewGroup content = activity.findViewById(android.R.id.content);
        overlay = new Overlay(c);
        dim = new View(c); dim.setBackgroundColor(Color.BLACK); dim.setAlpha(0); dim.setOnClickListener(v -> close()); dim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        overlay.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        sheet = new LinearLayout(c); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setClickable(true); sheet.setAccessibilityPaneTitle("Shortcuts");
        GradientDrawable bg = new GradientDrawable(); bg.setColor(ink.sheet); float r = ink.dp(32); bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0}); sheet.setBackground(bg);
        WindowInsets wi = content.getRootWindowInsets(); Insets bars = wi == null ? Insets.NONE : wi.getInsets(WindowInsets.Type.systemBars());
        barsBottom = bars.bottom; sheet.setPadding(ink.dp(24) + bars.left, ink.dp(10), ink.dp(24) + bars.right, ink.dp(18) + bars.bottom);
        View handle = new View(c); handle.setBackground(ink.shape(ink.rule, 3, false)); handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ink.dp(36), ink.dp(5)); hl.gravity = Gravity.CENTER_HORIZONTAL; hl.bottomMargin = ink.dp(18); sheet.addView(handle, hl);
        findField(sheet);
        grid = new LinearLayout(c); grid.setOrientation(LinearLayout.VERTICAL); grid.setClipChildren(false); grid.setClipToPadding(false); fill(grid); sheet.addView(grid);
        matches = new LinearLayout(c); matches.setOrientation(LinearLayout.VERTICAL); matches.setVisibility(View.GONE); sheet.addView(matches);
        overlay.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        overlay.setOnApplyWindowInsetsListener((v, insets) -> { // The keyboard, once you tap the find field: the sheet sits on it.
            LinearLayout s = sheet; if (s != null) { int ime = insets.getInsets(WindowInsets.Type.ime()).bottom; s.setPadding(s.getPaddingLeft(), s.getPaddingTop(), s.getPaddingRight(), ink.dp(18) + Math.max(barsBottom, ime)); }
            return insets;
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
        back = this::close; activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, back);
        Diagnostics.action("shortcuts_shown", "");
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
        sheet.post(() -> { if (grid != null && grid.getChildCount() > 0) grid.getChildAt(0).sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED); });
    }

    /** Slides away, a little quicker than it came. */
    void close() {
        if (sheet == null || closing) return;
        if (!Motion.on()) { closeNow(); return; }
        closing = true; LinearLayout s = sheet; View d = dim;
        d.animate().alpha(0).setDuration(220).start();
        s.animate().translationY(height()).setDuration(220).setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f)).withEndAction(() -> { closing = false; if (sheet == s) closeNow(); }).start();
    }

    /** "Find an app": not focused on open; typing swaps the shortcuts for the matching apps. */
    private void findField(LinearLayout into) {
        Context c = activity; List<String> recent = AppMatch.recent(c); // Read once per sheet, not per keystroke.
        find = ink.search("Find an app"); find.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        find.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) {} public void onTextChanged(CharSequence s, int a, int b, int n) {}
            public void afterTextChanged(android.text.Editable e) { showMatches(AppMatch.match(host.apps(), e.toString(), MATCHES, recent), e.toString()); }
        });
        find.setOnEditorActionListener((v, action, event) -> {
            List<Actions.App> found = AppMatch.match(host.apps(), v.getText().toString(), 1, recent);
            if (!found.isEmpty()) open(found.get(0), "go"); return true;
        });
        find.setOnFocusChangeListener((v, focused) -> { if (focused) Diagnostics.action("shortcuts_find", ""); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = ink.dp(14); into.addView(find, lp);
    }

    /** While there's text: up to {@link #MATCHES} apps by name in place of the shortcuts (blocked ones quieter), or a quiet line. */
    private void showMatches(List<Actions.App> found, String text) {
        if (grid == null || matches == null) return; boolean typing = !text.isBlank();
        grid.setVisibility(typing ? View.GONE : View.VISIBLE); matches.setVisibility(typing ? View.VISIBLE : View.GONE); matches.removeAllViews();
        if (!typing) return;
        if (found.isEmpty()) { TextView none = ink.text("No app by that name.", 17, ink.soft, ink.sans); none.setMinHeight(ink.dp(56)); none.setGravity(Gravity.CENTER_VERTICAL); matches.addView(none); return; }
        Blocks blocks = Blocks.get(activity);
        for (Actions.App app : found) {
            boolean quiet = blocks.isLockedNow(app.packageName()) && !BlockWatch.never(activity, app.packageName());
            TextView row = ink.text(app.label(), 22, quiet ? ink.soft : ink.ink, ink.casual); row.setMinHeight(ink.dp(52)); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setSingleLine(true); row.setEllipsize(TextUtils.TruncateAt.END); row.setContentDescription(quiet ? app.label() + ", blocked" : app.label());
            row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Ink.alpha(ink.night ? ink.paper : ink.ink, 0.14f)), null, ink.shape(Color.WHITE, 12, false))); row.setOnClickListener(v -> open(app, "tap"));
            matches.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }
    private void open(Actions.App app, String how) { Diagnostics.action("shortcuts_find_open", how); closeNow(); host.launch(app); }

    /** The shortcuts, four to a row, or the hint when there are none. */
    private void fill(LinearLayout into) {
        Context c = activity; List<Actions.App> apps = Shortcuts.get(c, host.apps());
        if (apps.isEmpty()) {
            TextView title = ink.text("No shortcuts yet", 22, ink.ink, ink.casual); title.setAccessibilityHeading(true); into.addView(title);
            TextView hint = ink.text("Pick up to " + Shortcuts.MAX + " apps you open many times a day. They’ll wait here, a swipe up from home, so you needn’t say or type their names.", 16, ink.soft, ink.sans);
            hint.setPadding(0, ink.dp(4), 0, ink.dp(14)); into.addView(hint);
            LinearLayout row = new LinearLayout(c); row.setClipChildren(false); row.setClipToPadding(false); row.setPadding(0, 0, 0, ink.dp(6));
            row.addView(ink.pill("Choose shortcuts", true, () -> { closeNow(); host.edit(); }), new LinearLayout.LayoutParams(-2, ink.dp(52)));
            into.addView(row); return;
        }
        Blocks blocks = Blocks.get(c);
        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % 4 == 0) { row = new LinearLayout(c); row.setClipChildren(false); row.setClipToPadding(false); into.addView(row, new LinearLayout.LayoutParams(-1, -2)); }
            Actions.App app = apps.get(i); boolean quiet = blocks.isLockedNow(app.packageName()) && !BlockWatch.never(c, app.packageName());
            row.addView(cell(app, quiet), new LinearLayout.LayoutParams(0, -2, 1));
        }
        for (int i = apps.size() % 4; i != 0 && i < 4; i++) row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1)); // Keeps the columns where they are.
    }

    /** One shortcut: a tonal pebble with the glyph, the name under it. A blocked app is drawn quieter. */
    private View cell(Actions.App app, boolean quiet) {
        Context c = activity;
        LinearLayout cell = new LinearLayout(c); cell.setOrientation(LinearLayout.VERTICAL); cell.setGravity(Gravity.CENTER_HORIZONTAL); cell.setClipChildren(false); cell.setClipToPadding(false);
        cell.setPadding(0, ink.dp(4), 0, ink.dp(8));
        ImageButton pebble = new ImageButton(c); pebble.setScaleType(ImageView.ScaleType.FIT_CENTER); pebble.setPadding(ink.dp(13), ink.dp(13), ink.dp(13), ink.dp(13));
        Drawable glyph = AppIcons.icon(c, ink, app, quiet ? Ink.alpha(ink.soft, 0.6f) : ink.accent); pebble.setImageDrawable(glyph);
        int well = ink.night ? ink.paper : ink.wash; // At night wash sits too close to the sheet; paper reads as a well pressed into it.
        pebble.setBackground(ink.pressable(ink.shape(quiet ? Ink.alpha(well, 0.55f) : well, 26, false))); Motion.pressable(pebble, true);
        pebble.setContentDescription(quiet ? app.label() + ", blocked" : app.label());
        pebble.setOnClickListener(v -> { closeNow(); host.launch(app); });
        pebble.setOnLongClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); closeNow(); host.edit(); return true; });
        pebble.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info); info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, "Change shortcuts")); } });
        cell.addView(pebble, new LinearLayout.LayoutParams(ink.dp(64), ink.dp(64)));
        TextView name = ink.text(app.label(), 14, quiet ? ink.soft : ink.ink, ink.sans); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); name.setGravity(Gravity.CENTER_HORIZONTAL);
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
