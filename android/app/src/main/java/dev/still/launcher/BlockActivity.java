package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * The block screen over an app opened outside Still (a notification, recents, another launcher), started by
 * {@link BlockWatch}. Its own task, left out of recents, so it sits over the app without joining it. Back, or leaving it,
 * goes home, never into the app. Once the app opens (a habit ticked here, a source refresh, an unlock used) it simply
 * finishes, and the app underneath is there to use.
 */
public final class BlockActivity extends Activity {
    static final String EXTRA_PACKAGE = "package";
    private BlockScreen screen; private boolean opened;

    static Intent intent(Context c, String pkg) {
        return new Intent(c, BlockActivity.class).putExtra(EXTRA_PACKAGE, pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); Diagnostics.init(this);
        String pkg = getIntent().getStringExtra(EXTRA_PACKAGE);
        Blocks blocks = Blocks.get(this);
        if (pkg == null || BlockWatch.never(this, pkg) || !blocks.isLockedNow(pkg)) { finish(); return; } // Opened meanwhile: nothing to cover.
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(new Ink(this).paper));
        screen = new BlockScreen(this, pkg, () -> { opened = true; finish(); }); // The app is underneath: just step aside.
        screen.setOnCancelListener(d -> home());
        screen.show(); // onResume refreshes habit sources.
    }
    /** Coming into view (first, or back from Health Connect, usage access or elsewhere): ask the sources again, so the rows aren't stale. */
    @Override protected void onResume() {
        super.onResume(); if (screen == null) return;
        screen.returned(); Habits habits = Habits.get(this); habits.checkDay();
        screen.checking(true); habits.refresh(() -> { if (screen != null) screen.checking(false); });
    }
    // A habit source's access request from a row here (HabitSource.requestAccess): as MainActivity does, so the row updates and a "Don't allow" is remembered.
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == HabitSources.HEALTH_REQUEST) for (HabitSource source : HabitSources.all()) if (source.accessResult(this, code, RESULT_OK, null)) break;
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        for (HabitSource source : HabitSources.all()) if (source.accessResult(this, request, result, data)) break;
    }

    /** Home, never back into the blocked app. */
    private void home() {
        if (opened || isFinishing()) return;
        Diagnostics.action("block_cover_home", "");
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { Diagnostics.error("block_cover_home", e); }
        finish();
    }
    @Override protected void onDestroy() { if (screen != null && screen.isShowing()) screen.dismiss(); screen = null; super.onDestroy(); }
}
