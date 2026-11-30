package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * Still's accessibility switch, asked for honestly. Before Still ever sends you to Android's accessibility settings to
 * turn the switch on, it says in its own dialog what the switch lets it do and what it never does, and that some bank
 * apps refuse to open while it's on; only Agree goes on to Android's settings, and No thanks changes nothing (Google
 * Play's prominent-disclosure rule for the AccessibilityService API). Wherever Still shows the switch as on, a quiet
 * line repeats the bank warning with a one-tap way to switch it off. See docs/implementation.md#the-accessibility-switch
 * and docs/play/permission-declarations.md.
 */
final class AccessibilityDisclosure {
    private AccessibilityDisclosure() {}

    static final String TITLE = "Still’s accessibility switch", AGREE = "Agree", NO_THANKS = "No thanks";
    static final String BANKS = "Some bank apps, like Nubank, refuse to open while it’s on. You can turn it off any time, here in Still or in Android settings.";

    /**
     * Opens Android's accessibility settings at Still's entry. If the switch is off, the disclosure comes first, and
     * {@code agreed} runs (then settings open) only on Agree. If it's already on there's nothing to ask for: it runs and
     * settings open (to turn it off, or to look).
     */
    static void openSettings(Activity a, Runnable agreed) {
        if (DictateService.switchedOn(a)) { agreed.run(); DictateService.showSettings(a); return; }
        Ink ink = new Ink(a);
        Ink.show(new AlertDialog.Builder(a).setTitle(TITLE).setMessage(text(ink))
            .setNegativeButton(NO_THANKS, (d, w) -> Diagnostics.action("accessibility_disclosure", "no_thanks"))
            .setPositiveButton(AGREE, (d, w) -> { Diagnostics.action("accessibility_disclosure", "agree"); agreed.run(); DictateService.showSettings(a); }), ink);
    }

    /** The disclosure's words: what the switch does, each in a bullet with its name in the medium face, what it never does, and the banks. */
    static CharSequence text(Ink ink) {
        SpannableStringBuilder s = new SpannableStringBuilder("Turning it on in Android settings lets Still do two things you set up.\n\n");
        int[] dictate = bullet(s, "Dictate in any app.", " While you type, a small wave appears at the edge. Tap it and speak, and Still types your words into the box you’re in. It never touches password boxes.");
        s.append("\n");
        int[] block = bullet(s, "Block apps and sites everywhere.", " When an app you blocked opens, Still sees which app it is and covers it. In Chrome, Brave, Firefox, Edge and Samsung Internet it reads the web address, to catch sites you blocked.");
        s.append("\nIt reads nothing else on screen, and shares nothing it sees.\n\n");
        int banks = s.length(); s.append(BANKS);
        // Spans go on once the text is whole: a paragraph span would otherwise stretch over everything appended after it.
        for (int[] b : new int[][]{dictate, block}) {
            s.setSpan(new TypefaceSpan(ink.medium), b[0], b[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new BulletSpan(ink.dp(12), ink.accent, ink.dp(2.5f)), b[0], b[2], Spanned.SPAN_PARAGRAPH);
        }
        s.setSpan(new ForegroundColorSpan(ink.soft), banks, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }
    /** Appends one bullet paragraph; returns where it starts, where its lead ends, and where the paragraph ends. */
    private static int[] bullet(SpannableStringBuilder s, String lead, String rest) {
        int start = s.length(); s.append(lead); int leadEnd = s.length(); s.append(rest).append("\n");
        return new int[]{start, leadEnd, s.length()};
    }

    /**
     * Where the switch shows as on (Settings › Dictation, Blocked apps): one quiet line about bank apps, then Switch it off
     * (the service switches itself off with {@code disableSelf}, so it's one tap and Android's switch really goes off)
     * and Accessibility settings. {@code changed} runs once the switch has gone, to redraw.
     */
    static void bankNote(Activity a, Ink ink, LinearLayout into, Runnable changed) {
        into.addView(ink.text("Some bank apps, like Nubank, refuse to open while Still’s accessibility switch is on.", 14, ink.soft, ink.sans));
        LinearLayout links = new LinearLayout(a); links.setOrientation(LinearLayout.HORIZONTAL);
        links.addView(ink.link("Switch it off", () -> turnOff(a, changed)));
        Button settings = ink.link("Accessibility settings", () -> DictateService.showSettings(a)); settings.setPadding(ink.dp(12), 0, ink.dp(12), 0); links.addView(settings);
        into.addView(links);
    }

    /** Switches the service off from inside Still. If it isn't connected right now (on but not bound yet), Android's settings open instead. */
    static void turnOff(Activity a, Runnable changed) {
        if (!DictateService.turnOffSelf()) { DictateService.showSettings(a); return; }
        Diagnostics.action("accessibility_switch_off", "still");
        // Android drops the service from its enabled list straight away; the bound list that enabled() reads follows a moment later.
        new Handler(Looper.getMainLooper()).postDelayed(changed, 350);
    }
}
