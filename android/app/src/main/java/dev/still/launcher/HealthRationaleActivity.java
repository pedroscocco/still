package dev.still.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * What Still does with Health Connect data. Health Connect opens this (VIEW_PERMISSION_USAGE with the
 * HEALTH_PERMISSIONS category, via the alias in the manifest) from its permission screen and its app page; without
 * it, Health Connect won't show Still's permission request at all.
 */
public final class HealthRationaleActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ink ink = new Ink(this);
        LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setBackgroundColor(ink.paper);
        ScrollView scroll = new ScrollView(this); scroll.setClipToPadding(false); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(ink.dp(28) + bars.left, ink.dp(16) + bars.top, ink.dp(28) + bars.right, 0); scroll.setPadding(0, 0, 0, ink.dp(20) + bars.bottom); return insets;
        });
        list.addView(ink.link("Back", this::finish));
        TextView title = ink.text("Still and your health data", 32, ink.ink, ink.casual); title.setPadding(0, ink.dp(18), 0, ink.dp(18)); list.addView(title);
        for (String line : new String[]{
            "Still reads three things from Health Connect: today’s steps, workout minutes and meditation minutes.",
            "It uses them only to tick off the habits you set up, like 8,000 steps a day.",
            "The numbers stay on this phone. Still doesn’t send them anywhere, not to its assistant and not to your Mac.",
            "Still never writes to Health Connect. You can turn any of this off in Health Connect at any time."}) {
            TextView text = ink.text(line, 18, ink.ink, ink.sans); text.setPadding(0, ink.dp(8), 0, ink.dp(8)); list.addView(text);
        }
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        getWindow().setStatusBarColor(ink.paper); getWindow().setNavigationBarColor(ink.paper);
        setContentView(page); page.requestApplyInsets();
    }
}
