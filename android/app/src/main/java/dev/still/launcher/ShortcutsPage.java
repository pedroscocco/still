package dev.still.launcher;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.List;

/**
 * Settings › Shortcuts: the apps on home's swipe-up sheet ({@link ShortcutSheet}). The chosen ones sit in a wash panel,
 * each with its ink glyph and a Remove link; hold and drag one to reorder ({@link Reorder}). Under it, "Add an app":
 * a search field and the other apps, a tap adding one at the end, up to {@link Shortcuts#MAX}.
 */
final class ShortcutsPage {
    private ShortcutsPage() {}

    static void build(Activity a, Ink ink, LinearLayout content, List<Actions.App> installed) {
        TextView intro = ink.text("Swipe up on home to open these. Up to " + Shortcuts.MAX + ". Tap one to choose when it shows; hold one and drag to change the order.", 15, ink.soft, ink.sans);
        intro.setPadding(0, ink.dp(4), 0, ink.dp(4)); content.addView(intro);
        LinearLayout chosen = new LinearLayout(a); chosen.setOrientation(LinearLayout.VERTICAL); chosen.setPadding(ink.dp(18), ink.dp(10), ink.dp(12), ink.dp(10));
        chosen.setBackground(ink.shape(ink.wash, 24, false)); chosen.setClipChildren(false); chosen.setClipToPadding(false);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = ink.dp(12); content.addView(chosen, cl);

        TextView addTitle = ink.text("Add an app", 20, ink.ink, ink.casual); addTitle.setPadding(0, ink.dp(26), 0, ink.dp(8)); addTitle.setAccessibilityHeading(true); content.addView(addTitle);
        EditText search = ink.search("Find an app"); content.addView(search);
        TextView full = ink.text("That’s " + Shortcuts.MAX + ". Remove one to add another.", 15, ink.soft, ink.sans); full.setPadding(0, ink.dp(10), 0, 0); content.addView(full);
        LinearLayout others = new LinearLayout(a); others.setOrientation(LinearLayout.VERTICAL); others.setPadding(0, ink.dp(6), 0, 0); content.addView(others);

        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            List<Actions.App> mine = Shortcuts.get(a, installed); java.util.Map<String, ShortcutTimes.Schedule> times = ShortcutTimes.all(a);
            java.time.LocalDateTime now = java.time.LocalDateTime.now();
            chosen.removeAllViews();
            if (mine.isEmpty()) chosen.addView(ink.text("None yet. Pick a few from the apps below.", 15, ink.soft, ink.sans));
            for (Actions.App app : mine) {
                LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(56)); // Opaque (its wash background, below), so a lifted row hides the one it passes.
                ImageView glyph = new ImageView(a); glyph.setImageDrawable(AppIcons.icon(a, ink, app, ink.accent)); glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ink.dp(30), ink.dp(30)); gl.setMarginEnd(ink.dp(14)); row.addView(glyph, gl);
                TextView name = ink.text(app.label(), 20, ink.ink, ink.casual); name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                ShortcutTimes.Schedule when = times.get(app.packageName());
                if (when == null) row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                else { // Its times under the name, in the data voice; "hidden now" while it's off the sheet.
                    LinearLayout words = new LinearLayout(a); words.setOrientation(LinearLayout.VERTICAL); name.setPadding(0, ink.dp(6), 0, 0); words.addView(name);
                    TextView t = ink.text(when.text() + (when.shows(now) ? "" : " · hidden now"), 13, ink.soft, ink.mono); t.setPadding(0, 0, 0, ink.dp(6)); words.addView(t);
                    row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                }
                Button remove = ink.link("Remove", () -> { Shortcuts.remove(a, app, installed); render[0].run(); }); remove.setPadding(ink.dp(12), 0, ink.dp(6), 0); remove.setContentDescription("Remove " + app.label());
                row.addView(remove);
                row.setContentDescription(app.label() + (when == null ? "" : ", " + when.text()) + ". Choose when it shows."); row.setLongClickable(true);
                row.setBackground(ink.pressable(ink.shape(ink.wash, 16, false))); row.setOnClickListener(v -> ShortcutTimesForm.show(a, ink, app, render[0]));
                chosen.addView(row);
                Reorder.attach(row, chosen, mine.size(), ink, () -> AppMenu.show(a, ink, app, mine.size() > 1 ? "Hold and drag to reorder." : null, "shortcuts_page", // Held without moving: the app menu.
                    new AppMenu.Choice("When it shows…", () -> ShortcutTimesForm.show(a, ink, app, render[0])),
                    new AppMenu.Choice("Remove from shortcuts", () -> { Shortcuts.remove(a, app, installed); render[0].run(); })), to -> Shortcuts.move(a, app, to, installed));
            }
            boolean isFull = mine.size() >= Shortcuts.MAX;
            full.setVisibility(isFull ? View.VISIBLE : View.GONE); search.setVisibility(isFull ? View.GONE : View.VISIBLE);
            others.removeAllViews(); if (isFull) return;
            String filter = search.getText().toString();
            List<Actions.App> rest = new java.util.ArrayList<>(); for (Actions.App app : installed) if (!mine.contains(app)) rest.add(app);
            AppMatch.Found found = filter.isBlank() ? new AppMatch.Found(rest, false) : AppMatch.find(rest, filter, Integer.MAX_VALUE, AppMatch.recent(a));
            if (found.close()) others.addView(ShortcutSheet.closeHint(ink));
            for (Actions.App app : found.apps()) {
                TextView row = ink.text(app.label(), 22, ink.ink, ink.casual); row.setMinHeight(ink.dp(56)); row.setGravity(Gravity.CENTER_VERTICAL);
                row.setContentDescription("Add " + app.label());
                row.setOnClickListener(v -> { if (Shortcuts.add(a, app, installed)) { Motion.confirm(v); render[0].run(); } });
                row.setOnLongClickListener(v -> { AppMenu.show(a, ink, app, null, "shortcuts_page_add", AppMenu.shortcut(a, ink, app, installed, render[0])); return true; });
                others.addView(row);
            }
            if (others.getChildCount() == 0) others.addView(ink.text("No matching apps.", 17, ink.soft, ink.sans));
        };
        render[0].run();
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {} public void onTextChanged(CharSequence s, int x, int y, int z) { render[0].run(); } public void afterTextChanged(Editable e) {}
        });
    }
}
