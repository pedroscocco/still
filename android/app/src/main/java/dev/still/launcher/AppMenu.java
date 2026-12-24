package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * What holding an app offers, wherever an app is held (All apps, the shortcut sheet's pebbles and find results, Settings ›
 * Shortcuts, the composer's suggestions): a paper dialog titled with the app's name, an optional soft note, then the
 * place's own choices and, always last, App info (Android's settings page for that app). Tapping outside or Back closes
 * it. Built on {@link Ink#show}, so it opens and closes like every other dialog in Still.
 */
final class AppMenu {
    private AppMenu() {}

    record Choice(String label, Runnable action) {}

    /** What holding an app offers about the shortcuts, in order: a shortcut's times and taking it off, adding one, or (when full) nothing. */
    enum Offer { WHEN, REMOVE, ADD }
    static List<Offer> offers(boolean shortcut, boolean full) {
        if (shortcut) return List.of(Offer.WHEN, Offer.REMOVE);
        return full ? List.of() : List.of(Offer.ADD);
    }
    /** The choices for {@link #offers}, ready for {@link #show}. {@code after} runs once the shortcuts or a shortcut's times changed. */
    static Choice[] shortcut(Activity a, Ink ink, Actions.App app, List<Actions.App> apps, Runnable after) {
        List<Choice> out = new ArrayList<>();
        for (Offer o : offers(Shortcuts.contains(a, app, apps), Shortcuts.full(a, apps))) out.add(switch (o) {
            case WHEN -> new Choice("When it shows…", () -> ShortcutTimesForm.show(a, ink, app, after));
            case REMOVE -> new Choice("Remove from shortcuts", () -> { Shortcuts.remove(a, app, apps); after.run(); });
            case ADD -> new Choice("Add to shortcuts", () -> { Shortcuts.add(a, app, apps); after.run(); });
        });
        return out.toArray(new Choice[0]);
    }
    /** The note that goes with {@link #shortcut}: a shortcut with times says them, and "hidden now" while it's off the sheet. */
    static String shortcutNote(Activity a, Actions.App app, List<Actions.App> apps) {
        if (Shortcuts.contains(a, app, apps)) return note(ShortcutTimes.get(a, app.packageName()), java.time.LocalDateTime.now());
        if (Shortcuts.full(a, apps)) return "Your shortcuts are full (" + Shortcuts.MAX + "). Remove one to make room.";
        return null;
    }
    static String note(ShortcutTimes.Schedule when, java.time.LocalDateTime now) {
        return when == null ? "On your shortcuts." : (when.shows(now) ? "On your shortcuts.\n" : "On your shortcuts, hidden now.\n") + when.text();
    }

    /** @param where for diagnostics: which place the app was held in */
    static AlertDialog show(Activity a, Ink ink, Actions.App app, String note, String where, Choice... choices) {
        List<Choice> all = new ArrayList<>(); for (Choice c : choices) if (c != null) all.add(c);
        all.add(new Choice("App info", () -> info(a, app, where)));
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(0, ink.dp(note == null ? 4 : 0), 0, ink.dp(12));
        if (note != null) {
            TextView n = ink.text(note, 15, ink.soft, ink.sans); n.setPadding(ink.dp(24), 0, ink.dp(24), ink.dp(8)); box.addView(n);
        }
        AlertDialog[] dialog = new AlertDialog[1];
        for (Choice c : all) {
            TextView row = ink.text(c.label(), 17, ink.ink, ink.sans); row.setMinHeight(ink.dp(52)); row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            row.setPadding(ink.dp(24), 0, ink.dp(24), 0);
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(Ink.alpha(ink.night ? ink.paper : ink.ink, 0.14f)), null, ink.shape(Color.WHITE, 0, false)));
            row.setOnClickListener(v -> { if (dialog[0] != null) dialog[0].dismiss(); c.action().run(); });
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        Diagnostics.action("app_menu", where);
        dialog[0] = Ink.show(new AlertDialog.Builder(a).setTitle(app.label()).setView(box), ink);
        return dialog[0];
    }

    /** Android's own page for the app: permissions, notifications, storage, force stop, uninstall. */
    static void info(Activity a, Actions.App app, String where) {
        Diagnostics.action("app_info", where);
        try { a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName()))); }
        catch (ActivityNotFoundException e) { a.startActivity(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)); }
    }
}
