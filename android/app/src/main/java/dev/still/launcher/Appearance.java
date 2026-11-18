package dev.still.launcher;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

/**
 * Light, Dark or System (the default): the one place Still decides which print it shows. The choice is handed to
 * Android as this app's own night mode ({@link UiModeManager#setApplicationNightMode}, framework, Android 12+, no
 * permission), which persists it and recreates Still's visible activities at once, so every activity, dialog and
 * {@link Ink} built from one reads the chosen print from res/values(-night) and the matching bar icons from the theme.
 * Surfaces Android doesn't theme for Still use {@link #night} and {@link #print}: the dictation pebble (another app's
 * screen) and the habit widget (another launcher's).
 */
final class Appearance {
    enum Choice {
        SYSTEM("System"), LIGHT("Light"), DARK("Dark");
        final String label;
        Choice(String label) { this.label = label; }
    }
    private static final String KEY = "theme";

    private Appearance() {}

    static Choice choice(Context c) {
        String saved = c.getSharedPreferences("still", 0).getString(KEY, Choice.SYSTEM.name());
        for (Choice choice : Choice.values()) if (choice.name().equals(saved)) return choice;
        return Choice.SYSTEM;
    }
    /** Saves and applies a choice: Still's activities restyle at once, and the pebble (it listens) and the widget follow. */
    static void choose(Context c, Choice choice) {
        if (choice == choice(c)) return;
        c.getSharedPreferences("still", 0).edit().putString(KEY, choice.name()).apply();
        Diagnostics.action("theme_setting", choice.name().toLowerCase(java.util.Locale.ROOT));
        apply(c); HabitWidget.update(c);
    }
    /** Hands the saved choice to Android. Also called at start, so Android's copy can't drift from the setting. */
    static void apply(Context c) {
        UiModeManager modes = c.getSystemService(UiModeManager.class); if (modes == null) return;
        Choice choice = choice(c);
        modes.setApplicationNightMode(choice == Choice.LIGHT ? UiModeManager.MODE_NIGHT_NO : choice == Choice.DARK ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_AUTO); // AUTO: follow the system.
    }

    /** Whether the chosen print is ink-night: Light and Dark say so; System asks the system itself (not this app's override). */
    static boolean night(Context c) {
        return switch (choice(c)) {
            case LIGHT -> false; case DARK -> true;
            case SYSTEM -> (Resources.getSystem().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        };
    }
    /** {@code c} with the day or night print, for drawing outside Still's own activities. */
    static Context print(Context c, boolean night) {
        Configuration config = new Configuration(c.getResources().getConfiguration());
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return c.createConfigurationContext(config);
    }
}
