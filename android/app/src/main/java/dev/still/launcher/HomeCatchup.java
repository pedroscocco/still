package dev.still.launcher;

/**
 * What home's Catch-up line says (experiment "catchup"; DESIGN.md, Catch-up): "2 need you" in ink, "Nothing needs
 * you" in soft ink, "Not watching notifications" in soft ink, or no line at all. Never a name or a word of a
 * notification. Pure, so the four states are unit-tested; {@link CatchupExperiment} draws it.
 */
final class HomeCatchup {
    private HomeCatchup() {}

    /** {@code strong}: drawn in ink (something needs you) rather than soft. {@code spoken}: for a screen reader. */
    record Shown(String text, boolean strong, String spoken) {}

    /**
     * {@code watching}: notification access is granted and the listener is connected. {@code needs}: items labelled
     * "needs you"; {@code waiting}: every item Catch-up holds. Null means no line.
     */
    static Shown of(boolean watching, int needs, int waiting) {
        if (!watching) return new Shown("Not watching notifications", false, "Notifications: not watching. Open catch-up.");
        if (needs > 0) { String t = needs + (needs == 1 ? " needs you" : " need you"); return new Shown(t, true, "Notifications: " + t + ". Open catch-up."); }
        if (waiting > 0) return new Shown("Nothing needs you", false, "Notifications: nothing needs you. Open catch-up.");
        return null;
    }
}
