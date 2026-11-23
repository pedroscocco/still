package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The voice-sample page for a dictation just done (report 3a3ff5dc): hold the stop button on the report page, in the
 * composer or on home, or hold the dictation pebble after its words land. It's its own screen so it opens over whatever
 * you were doing (a half-written report stays as it was underneath, and from the pebble, Back returns to the other
 * app), and the page itself is {@link VoiceSamplesPage} with the recording from {@link LastTake}. After Send it closes.
 */
public final class SampleActivity extends Activity {
    /** Opens it for the last dictation (from an activity, or with a new task from the dictation pebble). */
    static void open(Context from, String surface) {
        Diagnostics.action("voice_sample_hold", surface);
        Intent i = new Intent(from, SampleActivity.class); if (!(from instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        from.startActivity(i);
    }

    private Runnable untrace = () -> {};
    private Ink ink; private VoiceSamplesPage page; private LinearLayout content; private boolean destroyed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); Diagnostics.init(this); ink = new Ink(this);
        getWindow().setStatusBarColor(ink.paper); getWindow().setNavigationBarColor(ink.paper);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            view.setPadding(ink.dp(28) + bars.left, ink.dp(16) + bars.top, ink.dp(28) + bars.right, ink.dp(12) + bars.bottom); return insets;
        });
        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(0, ink.dp(8), 0, ink.dp(8));
        TextView title = ink.text("Voice sample", 32, ink.ink, ink.casual); title.setAccessibilityHeading(true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1)); head.addView(ink.link("Back", this::finish)); root.addView(head);
        ScrollView scroll = new ScrollView(this); content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setClipChildren(false); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root); root.requestApplyInsets();
        untrace = Motion.trace(scroll, new String[]{"sample_scroll"}, new java.util.function.IntSupplier[]{scroll::getScrollY}); // check-motion: the page scrolling what Send says into view.
        Diagnostics.screen("voice_sample_dictation");
        LastTake.load(this, take -> {
            if (destroyed) return;
            page = new VoiceSamplesPage(this, ink, content, take, this::finish);
            if (take == null) { TextView gone = ink.text("That recording is gone: the last dictation is kept for ten minutes. You can record a new sample here.", 15, ink.ink, ink.sans); gone.setPadding(0, ink.dp(12), 0, 0); content.addView(gone, 0); }
        });
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code == VoiceSamplesPage.ASK_MIC && page != null) page.micPermission(results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED);
    }
    @Override protected void onResume() { super.onResume(); Keyboard.resumed(this, true); }
    @Override protected void onPause() { Keyboard.resumed(this, false); Keyboard.cancel(); if (page != null) page.pause(); super.onPause(); }
    @Override protected void onDestroy() { destroyed = true; untrace.run(); if (page != null) page.leave(); super.onDestroy(); }
}
