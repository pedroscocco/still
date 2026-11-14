package dev.still.launcher;

import android.app.Application;

/** Installs crash capture before any activity code runs. */
public class StillApp extends Application {
    @Override public void onCreate() { super.onCreate(); Diagnostics.init(this); Updater.afterLaunch(this); }
}
