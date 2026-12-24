package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/**
 * "When it shows" for one shortcut: a paper dialog with the seven days as round toggles, From and Until rows that
 * open the time picker, and a "Not on bank holidays" switch. Save keeps it ({@link ShortcutTimes}); "Always show"
 * takes the schedule away. Opened from Settings › Shortcuts (a tap on a row, or holding one) and from holding a
 * shortcut anywhere: on the sheet, in its find results, in All apps or the composer ({@link AppMenu#shortcut}). See docs/implementation.md#shortcuts.
 */
final class ShortcutTimesForm {
    private ShortcutTimesForm() {}

    private static final String[] LETTERS = {"M", "T", "W", "T", "F", "S", "S"};
    private static final String[] DAYS = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};

    /** {@code after} runs once it was saved or taken away. */
    static void show(Activity a, Ink ink, Actions.App app, Runnable after) {
        ShortcutTimes.Schedule was = ShortcutTimes.get(a, app.packageName());
        int[] days = {was == null ? BlockWhen.WEEKDAYS : was.window().days()};
        int[] start = {was == null ? 9 * 60 + 30 : was.window().start()}, end = {was == null ? 17 * 60 + 30 : was.window().end()};

        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(ink.dp(20), 0, ink.dp(20), ink.dp(4));
        TextView about = ink.text("At other times it stays off your shortcuts. You can still find it by name.", 15, ink.soft, ink.sans);
        about.setPadding(ink.dp(4), 0, ink.dp(4), ink.dp(12)); box.addView(about);

        LinearLayout week = new LinearLayout(a); week.setGravity(Gravity.CENTER); box.addView(week, new LinearLayout.LayoutParams(-1, -2));
        Runnable[] check = {() -> {}};
        for (int i = 0; i < 7; i++) {
            int bit = 1 << i; TextView day = ink.text(LETTERS[i], 16, ink.accent, ink.medium); day.setGravity(Gravity.CENTER); day.setPadding(0, 0, 0, 0);
            Runnable paint = () -> { boolean on = (days[0] & bit) != 0;
                day.setBackground(ink.pressable(ink.shape(on ? ink.accent : ink.wash, 20, false))); day.setTextColor(on ? ink.onAccent : ink.accent);
                day.setSelected(on); day.setStateDescription(on ? "On" : "Off"); };
            paint.run(); day.setContentDescription(DAYS[i]); Motion.pressable(day, true);
            day.setOnClickListener(v -> { days[0] ^= bit; paint.run(); check[0].run(); });
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, ink.dp(40), 1); dl.setMargins(ink.dp(2), 0, ink.dp(2), 0); week.addView(day, dl);
        }

        LinearLayout times = new LinearLayout(a); times.setPadding(0, ink.dp(12), 0, 0); box.addView(times, new LinearLayout.LayoutParams(-1, -2));
        TextView from = timeRow(a, ink, times, "From", true), until = timeRow(a, ink, times, "Until", false);
        Runnable paintTimes = () -> {
            from.setText(BlockWhen.clock(start[0])); until.setText(BlockWhen.clock(end[0] % BlockWhen.DAY_MINUTES) + (end[0] <= start[0] ? " next day" : ""));
            ((View) from.getParent()).setContentDescription("From " + BlockWhen.clock(start[0]) + ". Change.");
            ((View) until.getParent()).setContentDescription("Until " + until.getText() + ". Change.");
        };
        paintTimes.run();
        ((View) from.getParent()).setOnClickListener(v -> pick(a, "From", start[0], m -> {
            if (m == end[0] % BlockWhen.DAY_MINUTES) { Toast.makeText(a, "Choose a start that isn’t the end.", Toast.LENGTH_SHORT).show(); return; }
            start[0] = m; paintTimes.run(); }));
        ((View) until.getParent()).setOnClickListener(v -> pick(a, "Until", end[0] % BlockWhen.DAY_MINUTES, m -> {
            int e = m == 0 ? BlockWhen.DAY_MINUTES : m; // Until 0:00: the end of the day.
            if (e == start[0]) { Toast.makeText(a, "Choose an end that isn’t the start.", Toast.LENGTH_SHORT).show(); return; }
            end[0] = e; paintTimes.run(); }));

        Switch holidays = new Switch(a); holidays.setText("Not on bank holidays"); holidays.setTextSize(16); holidays.setTypeface(ink.sans); holidays.setTextColor(ink.ink);
        holidays.setMinHeight(ink.dp(52)); holidays.setChecked(was == null || was.skipHolidays()); holidays.setPadding(ink.dp(4), ink.dp(10), 0, 0);
        holidays.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ink.accent, ink.paper}));
        holidays.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ink.alpha(ink.accent, 0.4f), ink.rule}));
        box.addView(holidays, new LinearLayout.LayoutParams(-1, -2));
        TextView where = ink.text("England and Wales", 13, ink.soft, ink.sans); where.setPadding(ink.dp(4), 0, 0, 0); box.addView(where);

        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("When " + app.label() + " shows").setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, i) -> {
                try { ShortcutTimes.set(a, app.packageName(), new ShortcutTimes.Schedule(new BlockWhen.Window(days[0], start[0], end[0]), holidays.isChecked())); after.run(); }
                catch (IllegalArgumentException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
            });
        if (was != null) b.setNeutralButton("Always show", (d, i) -> { ShortcutTimes.set(a, app.packageName(), null); after.run(); });
        AlertDialog dialog = Ink.show(b, ink);
        check[0] = () -> { Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE); if (save != null) { save.setEnabled(days[0] != 0); save.setAlpha(days[0] != 0 ? 1f : 0.4f); } };
    }

    /** Half of the times row: a wash tile with its name over the time in the data voice. Returns the time's view. */
    private static TextView timeRow(Activity a, Ink ink, LinearLayout into, String title, boolean first) {
        LinearLayout tile = new LinearLayout(a); tile.setOrientation(LinearLayout.VERTICAL); tile.setPadding(ink.dp(16), ink.dp(8), ink.dp(12), ink.dp(8));
        tile.setMinimumHeight(ink.dp(60)); tile.setGravity(Gravity.CENTER_VERTICAL); tile.setBackground(ink.pressable(ink.shape(ink.wash, 20, false)));
        tile.addView(ink.text(title, 15, ink.accent, ink.medium));
        TextView value = ink.text("", 17, ink.ink, ink.mono); value.setPadding(0, 0, 0, 0); tile.addView(value);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1); if (first) l.setMarginEnd(ink.dp(8)); into.addView(tile, l);
        return value;
    }

    private static void pick(Activity a, String title, int initial, java.util.function.IntConsumer chosen) {
        TimePickerDialog t = new TimePickerDialog(a, (v, h, m) -> chosen.accept(h * 60 + m), initial / 60, initial % 60, android.text.format.DateFormat.is24HourFormat(a));
        t.setTitle(title); t.show();
    }
}
