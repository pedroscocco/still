package dev.still.launcher;

import android.app.Application;

/** Installs crash capture before any activity code runs, hands Android the theme choice (Appearance), and keeps a placed habit widget current. */
public class StillApp extends Application {
    @Override public void onCreate() { super.onCreate(); Diagnostics.init(this); Appearance.apply(this); Updater.afterLaunch(this); HabitWidget.watch(this); /* A placed habit widget follows habitsChanged. */ LastTake.sweepLater(this);
        Experiment.Background background = Experiments.hook(this, Experiment.Background.class); if (background != null) background.start(this); // Experiments hook: work of its own in Still's process.
    }
}
