package dev.still.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;

/**
 * Settings › Apps › Still › Storage shows "Manage space" (the manifest's {@code manageSpaceActivity}) in place of
 * "Clear storage", and opens this. While a block is under a commitment lock, Still's data can't be cleared from here,
 * so the lock can't be wiped from the UI; otherwise it clears everything, as Clear storage would.
 */
public final class ManageSpaceActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ink ink = new Ink(this);
        LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setBackgroundColor(ink.paper);
        ScrollView scroll = new ScrollView(this); scroll.setClipToPadding(false); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false); list.setClipToPadding(false); scroll.addView(list);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(ink.dp(28) + bars.left, ink.dp(16) + bars.top, ink.dp(28) + bars.right, 0); scroll.setPadding(0, 0, 0, ink.dp(20) + bars.bottom); return insets;
        });
        list.addView(ink.link("Back", this::finish));
        TextView title = ink.text("Still’s data", 32, ink.ink, ink.casual); title.setPadding(0, ink.dp(18), 0, ink.dp(18)); list.addView(title);
        LocalDate until = lockedUntil();
        String body = until != null
            ? "A block is locked until " + BlockLock.day(until) + ", so Still’s data can’t be cleared until that day ends."
            : "Clearing Still’s data removes your habits and their history, blocks, sign-in and settings from this phone. It can’t be undone.";
        TextView text = ink.text(body, 18, ink.ink, ink.sans); text.setPadding(0, ink.dp(8), 0, ink.dp(8)); list.addView(text);
        if (until == null) {
            LinearLayout row = new LinearLayout(this); row.setPadding(0, ink.dp(18), 0, 0); row.setClipChildren(false); row.setClipToPadding(false);
            row.addView(ink.pill("Clear data", false, () -> Ink.show(new AlertDialog.Builder(this).setTitle("Clear Still’s data?")
                .setMessage("Habits, blocks, sign-in and settings are removed from this phone.").setNegativeButton("Keep", null)
                .setPositiveButton("Clear", (d, w) -> { if (lockedUntil() == null) getSystemService(ActivityManager.class).clearApplicationUserData(); }), ink)),
                new LinearLayout.LayoutParams(-2, ink.dp(52)));
            list.addView(row);
        }
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        getWindow().setStatusBarColor(ink.paper); getWindow().setNavigationBarColor(ink.paper);
        setContentView(page); page.requestApplyInsets();
    }

    /** The last day of the longest commitment lock now in force, or null. */
    private LocalDate lockedUntil() {
        Blocks blocks = Blocks.get(this); LocalDate out = null;
        for (Block b : blocks.all()) { BlockLock l = blocks.lockOf(b.id); if (l != null && (out == null || l.until.isAfter(out))) out = l.until; }
        return out;
    }
}
