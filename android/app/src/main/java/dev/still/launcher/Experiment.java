package dev.still.launcher;

import android.app.Activity;
import android.content.Context;
import android.widget.LinearLayout;

/**
 * One idea being tried out, behind its own switch in Settings › Experiments (see {@link Experiments} and
 * docs/implementation.md#experiments). Off by default, and off means Still behaves exactly as if it didn't exist.
 *
 * An experiment reaches the rest of the app only through the hook interfaces below, each called from one marked
 * place ("Experiments hook"). A new kind of hook is added here, with its call site, when an experiment needs it.
 */
interface Experiment {
    /** Lowercase letters and digits. Names its switch ({@code experiment_<id>}), its diagnostics ({@code exp_<id>_…}) and its companion routes ({@code /v1/experiments/<id>/…}). */
    String id();
    String title();
    /** One line, shown under the switch. */
    String description();
    /** Extra rows under the switch, shown only while it's on: what it needs, a test. */
    default void settings(Activity a, Ink ink, LinearLayout panel) {}
    /** Switched off: drop anything it keeps or runs, so the app is back to how it was. */
    default void off(Context c) {}

    /**
     * Hook in MainActivity.ask (and the composer, the answer page and home's send): the assistant's requests go to
     * another assistant instead of ChatGPT. Its reply is text for the answer page and nothing else: the listener's
     * {@code action} is never called, and Actions never sees what it says.
     */
    interface Answers {
        /** Shown quietly where it answers, e.g. "Hermes". */
        String who();
        /** Starts answering off the main thread: {@code text} as it streams, then {@code answered} or {@code failed}. */
        Assistant.Running ask(Context c, String prompt, Assistant.Listener listener);
        /** Done on its answer page: the next request starts a new conversation. */
        default void end(Context c) {}
    }
}
