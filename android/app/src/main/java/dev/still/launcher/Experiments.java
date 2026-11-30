package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.List;

/** The experiments registry and Settings › Experiments (see {@link Experiment}, docs/implementation.md#experiments). */
final class Experiments {
    private Experiments() {}

    /** One line per experiment. Removing an experiment is deleting its line here and its own files. */
    private static final List<Experiment> ALL = List.of(
        new HermesExperiment(),
        new CatchupExperiment(),
        new UsageBlocksExperiment()
    );

    static List<Experiment> all() { return ALL; }
    static boolean on(Context c, Experiment e) { return c.getSharedPreferences("still", 0).getBoolean("experiment_" + e.id(), false); }
    static void set(Context c, Experiment e, boolean on) {
        c.getSharedPreferences("still", 0).edit().putBoolean("experiment_" + e.id(), on).apply();
        if (on) e.on(c); else e.off(c);
        Diagnostics.action("exp_" + e.id() + "_switch", on ? "on" : "off");
    }
    /** The experiment that's on and takes this hook, or null: then the app does what it always did. */
    static <T> T hook(Context c, Class<T> kind) {
        for (Experiment e : ALL) if (kind.isInstance(e) && on(c, e)) return kind.cast(e);
        return null;
    }

    /** Settings › Experiments: a panel per experiment with its switch, its line, and its own rows while on. */
    static void page(Activity a, Ink ink, LinearLayout content, java.util.function.Function<Experiment, Experiment.Pages.Host> hosts) {
        content.addView(ink.text("Ideas being tried out. Each one is off until you turn it on, and turning it off puts Still back the way it was.", 15, ink.soft, ink.sans));
        for (Experiment e : ALL) {
            LinearLayout panel = new LinearLayout(a); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(ink.dp(18), ink.dp(8), ink.dp(18), ink.dp(12));
            panel.setBackground(ink.shape(ink.wash, 24, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = ink.dp(18); content.addView(panel, lp);
            Switch toggle = new Switch(a); toggle.setText(e.title()); toggle.setTextSize(17); toggle.setTypeface(ink.medium); toggle.setTextColor(ink.ink);
            toggle.setMinHeight(ink.dp(48)); toggle.setChecked(on(a, e)); panel.addView(toggle);
            TextView line = ink.text(e.description(), 15, ink.soft, ink.sans); panel.addView(line);
            LinearLayout extra = new LinearLayout(a); extra.setOrientation(LinearLayout.VERTICAL); panel.addView(extra);
            Runnable rows = () -> {
                extra.removeAllViews();
                if (on(a, e)) { e.settings(a, ink, extra); if (e instanceof Experiment.Pages p) p.rows(a, ink, extra, hosts.apply(e)); }
                extra.setVisibility(extra.getChildCount() > 0 ? View.VISIBLE : View.GONE);
            };
            rows.run();
            toggle.setOnCheckedChangeListener((v, checked) -> {
                set(a, e, checked); rows.run();
                if (checked && e instanceof Experiment.Pages) toggle.postDelayed(() -> { if (toggle.isAttachedToWindow() && on(a, e)) hosts.apply(e).open("settings"); }, 280); // Its settings page, once the switch has visibly moved.
            });
        }
    }
}
