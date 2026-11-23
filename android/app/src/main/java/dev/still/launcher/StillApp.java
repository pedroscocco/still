package dev.still.launcher;

import android.app.Application;

/** Installs crash capture before any activity code runs, hands Android the theme choice (Appearance), and keeps a placed habit widget current. */
public class StillApp extends Application {
    @Override public void onCreate() { super.onCreate(); Diagnostics.init(this); Appearance.apply(this); Updater.afterLaunch(this); HabitWidget.watch(this); LastTake.sweepLater(this); } // A placed habit widget follows habitsChanged.
}
