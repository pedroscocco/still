package dev.still.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.*;

/**
 * Experiment "Catch-up" (docs/notes/2026-11-23-notification-filter.md §6): Still reads notifications from the apps
 * Pedro chooses, home says in one line whether anything needs him, and a page sorts what's waiting into "Needs you",
 * "For later" and "Noise". It never silences, holds, snoozes, removes or posts anything: the phone notifies exactly
 * as before. Off: the listener component is disabled and everything it kept is forgotten.
 */
final class CatchupExperiment implements Experiment, Experiment.HomeLine, Experiment.Pages {
    public String id() { return "catchup"; }
    public String title() { return "Catch-up"; }
    public String description() { return "Home says in one line whether a notification needs you, and a page sorts what’s waiting. Nothing is silenced or removed."; }

    public void on(Context c) { CatchupListener.enable(c, true); }
    public void off(Context c) { CatchupListener.enable(c, false); CatchupStore.get(c).clear(); }

    public String title(String which) { return which.equals("settings") ? "Catch-up" : "Catch up"; }

    public void rows(Activity a, Ink ink, LinearLayout panel, Pages.Host host) {
        boolean allowed = CatchupListener.accessAllowed(a); int apps = CatchupStore.get(a).chosen().size();
        panel.addView(ink.text(!allowed ? "Needs notification access, and the apps to read." : apps == 0 ? "No apps chosen yet." : "Reading " + apps + (apps == 1 ? " app." : " apps."), 14, ink.soft, ink.sans));
        panel.addView(ink.link("Catch-up settings", () -> host.open("settings")));
        panel.addView(ink.link("Open catch-up", () -> host.open("")));
    }

    // ---- Home ----

    public View homeLine(Activity a, Ink ink, Pages.Host host) { return new HomeLineView(a, ink, () -> host.open("")); }

    /** Home's one line: "2 need you", "Nothing needs you", "Not watching notifications", or nothing (DESIGN.md, Catch-up). */
    private static final class HomeLineView extends TextView implements CatchupStore.Watcher {
        private static long askedRebind;
        private final Ink ink; private final CatchupStore store; private boolean viewing; private HomeCatchup.Shown shown; private ValueAnimator fade; private final Runnable[] swap = new Runnable[1];
        HomeLineView(Activity a, Ink ink, Runnable open) {
            super(a); this.ink = ink; store = CatchupStore.get(a);
            setTextSize(16); setTypeface(ink.mono); setTextColor(ink.soft); setLineSpacing(0, 1.12f); setFontFeatureSettings("'tnum'");
            setPadding(0, ink.dp(4), 0, ink.dp(4)); setMinHeight(ink.dp(48)); setGravity(Gravity.CENTER_VERTICAL); setSingleLine(true); setEllipsize(TextUtils.TruncateAt.END);
            setOnClickListener(v -> open.run());
            show(HomeCatchup.of(store.watching(), store.count(CatchupRules.Label.NEEDS), store.size()), false);
        }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); store.watch(this); }
        @Override protected void onDetachedFromWindow() { store.unwatch(this); view(false); if (fade != null) fade.cancel(); super.onDetachedFromWindow(); }
        @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); view(visibility == VISIBLE); if (visibility == VISIBLE) changed(); }
        private void view(boolean on) {
            if (on == viewing) return; viewing = on; store.viewing(on);
            if (on && !store.connected() && System.currentTimeMillis() - askedRebind > 60_000) { askedRebind = System.currentTimeMillis(); CatchupListener.rebind(getContext()); } // Not bound after an update: ask again, at most once a minute.
        }
        public void changed() { show(HomeCatchup.of(store.watching(), store.count(CatchupRules.Label.NEEDS), store.size()), isAttachedToWindow() && getWindowVisibility() == VISIBLE); } // Not isShown(): that's false while the line itself is hidden, and appearing should fade in too.

        /** In place, with the greeting slot's soft crossfade (140 ms out, 280 ms in) when it changes while in view. */
        private void show(HomeCatchup.Shown next, boolean animate) {
            if (Objects.equals(next, shown)) return;
            HomeCatchup.Shown was = shown; shown = next;
            Runnable apply = () -> {
                if (next == null) { setVisibility(GONE); return; }
                setText(next.text()); setTextColor(next.strong() ? ink.ink : ink.soft); setContentDescription(next.spoken()); setVisibility(VISIBLE);
            };
            if (animate && Motion.on() && fade != null && fade.isRunning() && swap[0] != null && next != null) { swap[0] = apply; return; } // Still fading out: land on the newest instead of starting again.
            if (fade != null) fade.cancel();
            if (!animate || !Motion.on()) { fade = null; apply.run(); setAlpha(1); return; }
            traced(this, "catchup_line_alpha");
            boolean appearing = was == null || getVisibility() != VISIBLE;
            if (appearing) apply.run();
            swap[0] = appearing ? null : apply;
            fade = crossfade(this, appearing, next == null, swap);
        }
    }

    // ---- Pages ----

    public void page(Activity a, Ink ink, LinearLayout content, String which, Pages.Host host) {
        if (which.equals("settings")) settingsPage(a, ink, content, host);
        else content.addView(new CatchupPage(a, ink, host), new LinearLayout.LayoutParams(-1, -2));
    }

    /** The Catch-up page: what's waiting, sorted, and a tap away (DESIGN.md, Catch-up). Nothing here clears or answers anything. */
    private static final class CatchupPage extends FrameLayout implements CatchupStore.Watcher {
        private final Activity a; private final Ink ink; private final Pages.Host host; private final CatchupStore store;
        private final TextView since, status; private final LinearLayout list; private ValueAnimator breath, fade; private final Runnable[] listSwap = new Runnable[1];
        private boolean viewing, noiseOpen; private String drawn = "";

        CatchupPage(Activity a, Ink ink, Pages.Host host) {
            super(a); this.a = a; this.ink = ink; this.host = host; store = CatchupStore.get(a); setClipChildren(false);
            LinearLayout column = new LinearLayout(a); column.setOrientation(LinearLayout.VERTICAL); column.setClipChildren(false); addView(column, new LayoutParams(-1, -2));
            since = ink.text("", 14, ink.soft, ink.mono); since.setPadding(0, 0, 0, ink.dp(2)); column.addView(since);
            status = ink.text("", 14, ink.soft, ink.mono); status.setPadding(0, 0, 0, 0); status.setVisibility(GONE); column.addView(status);
            list = new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); list.setClipChildren(false); column.addView(list, new LinearLayout.LayoutParams(-1, -2));
            column.addView(ink.link("Catch-up settings", () -> host.open("settings")), new LinearLayout.LayoutParams(-2, ink.dp(48)) {{ topMargin = ink.dp(22); }});
            render(false);
        }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); store.watch(this); }
        @Override protected void onDetachedFromWindow() { store.unwatch(this); view(false); Motion.stop(breath); breath = null; if (fade != null) fade.cancel(); super.onDetachedFromWindow(); }
        @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); view(visibility == VISIBLE); if (visibility == VISIBLE) changed(); }
        private void view(boolean on) { if (on != viewing) { viewing = on; store.viewing(on); } }
        public void changed() { render(isShown()); }

        /** Draws what's waiting; when it changes in view, it settles in once with the soft fade. */
        private void render(boolean animate) {
            showStatus();
            List<CatchupStore.Item> items = store.items(); Map<CatchupRules.Label, List<CatchupStore.Item>> by = new EnumMap<>(CatchupRules.Label.class);
            for (CatchupRules.Label l : CatchupRules.Label.values()) by.put(l, new ArrayList<>());
            StringBuilder sig = new StringBuilder(store.watching() + "|" + store.chosen().size() + "|" + noiseOpen + "|" + store.modelOn());
            for (CatchupStore.Item i : items) { CatchupRules.Label l = store.label(i); by.get(l).add(i); sig.append(i.hash).append(l).append(store.reason(i)); }
            for (List<CatchupStore.Item> chat : chats(by.get(CatchupRules.Label.LATER))) sig.append(store.summary(chat));
            String now = sig.toString(); if (now.equals(drawn)) return; boolean first = drawn.isEmpty(); drawn = now;
            since.setText(sinceLine(items)); since.setVisibility(items.isEmpty() ? GONE : VISIBLE);
            Runnable fill = () -> fill(items, by);
            if (!animate || first || !Motion.on()) { if (fade != null) fade.cancel(); fade = null; fill.run(); list.setAlpha(1); return; }
            traced(list, "catchup_list_alpha");
            if (fade != null && fade.isRunning() && listSwap[0] != null) { listSwap[0] = fill; return; } // Still fading out: land on the newest.
            listSwap[0] = fill; fade = crossfade(list, false, false, listSwap);
        }
        /** "Reading…" breathing while the model works; a quiet word when it couldn't. */
        private void showStatus() {
            CatchupStore.Model m = store.model(); String text = switch (m) {
                case READING -> "Reading…";
                case FAILED -> "Sorted by rules for now.";
                case SIGNED_OUT -> "Sorted by rules. Sign in to ChatGPT to let it sort.";
                default -> null;
            };
            if (!store.modelOn() || store.size() == 0) text = null;
            boolean reading = m == CatchupStore.Model.READING && text != null;
            if (!reading) { Motion.stop(breath); breath = null; status.setAlpha(1); }
            if (text == null) { status.setVisibility(GONE); return; }
            status.setText(text); status.setVisibility(VISIBLE);
            if (reading && breath == null) breath = Motion.breathe(status, 0.35f, 1f);
        }
        private String sinceLine(List<CatchupStore.Item> items) {
            long first = Long.MAX_VALUE; Set<String> apps = new LinkedHashSet<>();
            for (CatchupStore.Item i : items) { first = Math.min(first, i.note.at()); apps.add(i.note.app()); }
            if (items.isEmpty()) return "";
            List<String> names = new ArrayList<>(apps); int shown = names.size() > 3 ? 2 : names.size(); String more = names.size() > shown ? " +" + (names.size() - shown) : "";
            return "Since " + time(first) + " · " + String.join(", ", names.subList(0, shown)) + more;
        }

        private void fill(List<CatchupStore.Item> items, Map<CatchupRules.Label, List<CatchupStore.Item>> by) {
            list.removeAllViews();
            if (!store.watching()) {
                empty("Not watching notifications.", CatchupListener.accessAllowed(a) ? "Android hasn’t connected Still yet. It usually does within a minute; turning notification access off and on again helps."
                    : "Allow notification access for Still, so Catch-up can read the apps you chose.");
                if (!CatchupListener.accessAllowed(a)) list.addView(ink.link("Allow in Android settings", () -> allowAccess(a)));
                return;
            }
            if (store.chosen().isEmpty()) { empty("No apps chosen yet.", "Choose the apps whose notifications Catch-up reads."); list.addView(ink.link("Choose apps", () -> host.open("settings"))); return; }
            if (items.isEmpty()) { empty("Nothing waiting.", "Notifications from the apps you chose show up here, sorted. Nothing is removed from Android’s shade."); return; }
            List<CatchupStore.Item> needs = by.get(CatchupRules.Label.NEEDS), later = by.get(CatchupRules.Label.LATER), noise = by.get(CatchupRules.Label.NOISE);
            if (!needs.isEmpty()) { heading("Needs you"); for (CatchupStore.Item i : needs) list.addView(needRow(i)); }
            if (!later.isEmpty()) { heading("For later"); for (List<CatchupStore.Item> chat : chats(later)) list.addView(laterRow(chat)); }
            if (!noise.isEmpty()) noise(noise);
        }
        private void empty(String title, String line) {
            TextView t = ink.text(title, 22, ink.ink, ink.casual); t.setPadding(0, ink.dp(28), 0, ink.dp(4)); list.addView(t);
            list.addView(ink.text(line, 15, ink.soft, ink.sans));
        }
        private void heading(String title) {
            TextView t = ink.text(title, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(26), 0, ink.dp(4)); t.setAccessibilityHeading(true); list.addView(t);
        }
        /** One thing that needs you: who, why, and where from. */
        private View needRow(CatchupStore.Item i) {
            String why = store.reason(i); if (why == null) why = i.note.latest(); if (why.isBlank()) why = CatchupRules.why(i.note, CatchupRules.Label.NEEDS);
            return row(i.note.who(), why, meta(i.note.app(), i.note.at(), i.withheld != null), List.of(i));
        }
        /** One chat or app that can wait: "Family · 12 messages" over its summary. */
        private View laterRow(List<CatchupStore.Item> chat) {
            CatchupStore.Item last = chat.get(0); int count = 0; boolean withheld = false;
            for (CatchupStore.Item i : chat) { count += i.note.count(); withheld |= i.withheld != null; }
            String title = last.note.who() + (count > 1 ? " · " + count + (last.note.messages().isEmpty() ? " notifications" : " messages") : "");
            String summary = store.summary(chat); if (summary == null) summary = last.note.latest();
            return row(title, summary, meta(last.note.app(), last.note.at(), withheld), chat);
        }
        private String meta(String app, long at, boolean withheld) { return app + " · " + time(at) + (withheld && store.modelOn() ? " · not read by ChatGPT" : ""); }
        private View row(String who, String why, String meta, List<CatchupStore.Item> items) {
            LinearLayout r = new LinearLayout(a); r.setOrientation(LinearLayout.VERTICAL); r.setPadding(ink.dp(12), ink.dp(8), ink.dp(12), ink.dp(8));
            r.setBackground(ink.pressable(ink.shape(ink.paper, 16, false))); r.setMinimumHeight(ink.dp(48));
            TextView w = ink.text(who, 22, ink.ink, ink.casual); w.setPadding(0, 0, 0, 0); w.setMaxLines(2); w.setEllipsize(TextUtils.TruncateAt.END); r.addView(w);
            if (why != null && !why.isBlank()) { TextView y = ink.text(why, 15, ink.soft, ink.sans); y.setPadding(0, ink.dp(2), 0, 0); y.setMaxLines(3); y.setEllipsize(TextUtils.TruncateAt.END); r.addView(y); }
            TextView m = ink.text(meta, 13, ink.soft, ink.mono); m.setPadding(0, ink.dp(4), 0, 0); r.addView(m);
            r.setContentDescription(who + ". " + (why == null ? "" : why + ". ") + meta + ". Hold to correct.");
            CatchupStore.Item latest = items.get(0);
            r.setOnClickListener(v -> open(latest));
            r.setOnLongClickListener(v -> { correct(who, items); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(-ink.dp(12), ink.dp(2), -ink.dp(12), 0); r.setLayoutParams(lp); // Its words line up with the headings; the press reaches past them.
            return r;
        }
        /** "9 others: Wolt, Temu", opening to a plain list. */
        private void noise(List<CatchupStore.Item> noise) {
            Set<String> apps = new LinkedHashSet<>(); for (CatchupStore.Item i : noise) apps.add(i.note.app());
            List<String> names = new ArrayList<>(apps);
            String line = noise.size() + (noise.size() == 1 ? " other: " : " others: ") + String.join(", ", names.subList(0, Math.min(3, names.size()))) + (names.size() > 3 ? "…" : "");
            heading("Noise");
            TextView t = ink.text(line, 16, ink.soft, ink.sans); t.setMinHeight(ink.dp(48)); t.setGravity(Gravity.CENTER_VERTICAL);
            t.setBackground(ink.pressable(ink.shape(ink.paper, 16, false))); t.setPadding(ink.dp(12), 0, ink.dp(12), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(-ink.dp(12), 0, -ink.dp(12), 0); t.setLayoutParams(lp);
            t.setContentDescription(line + (noiseOpen ? ". Hide them." : ". Show them."));
            t.setOnClickListener(v -> { noiseOpen = !noiseOpen; render(false); });
            list.addView(t);
            if (!noiseOpen) return;
            for (CatchupStore.Item i : noise) {
                String words = i.note.latest(); String text = i.note.who() + (words.isBlank() || words.equals(i.note.who()) ? "" : " · " + words);
                TextView n = ink.text(text, 15, ink.soft, ink.sans); n.setMaxLines(2); n.setEllipsize(TextUtils.TruncateAt.END); n.setMinHeight(ink.dp(48)); n.setGravity(Gravity.CENTER_VERTICAL);
                n.setBackground(ink.pressable(ink.shape(ink.paper, 16, false))); n.setPadding(ink.dp(12), 0, ink.dp(12), 0);
                LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2); np.setMargins(-ink.dp(12), 0, -ink.dp(12), 0); n.setLayoutParams(np);
                n.setContentDescription(text + ". " + i.note.app() + ". Hold to correct.");
                n.setOnClickListener(v -> open(i)); n.setOnLongClickListener(v -> { correct(i.note.who(), List.of(i)); return true; });
                list.addView(n);
            }
        }
        /** Hold: "This needed me" / "This could have waited", as a system dialog of two choices. */
        private void correct(String who, List<CatchupStore.Item> items) {
            android.widget.ArrayAdapter<String> choices = new android.widget.ArrayAdapter<>(a, android.R.layout.simple_list_item_1, new String[]{"This needed me", "This could have waited"}) {
                @Override public View getView(int position, View convert, android.view.ViewGroup parent) {
                    TextView t = (TextView) super.getView(position, convert, parent); t.setTypeface(ink.sans); t.setTextColor(ink.ink); t.setTextSize(17); return t; // Material's list keeps its own face otherwise.
                }
            };
            Ink.show(new AlertDialog.Builder(a).setTitle(who).setAdapter(choices, (d, which) -> {
                CatchupRules.Label to = which == 0 ? CatchupRules.Label.NEEDS : CatchupRules.Label.LATER;
                for (CatchupStore.Item i : items) if (store.label(i) != to) store.correct(i, to);
            }), ink);
        }
        /** Opens the notification as its own tap would, through the block check; if it's gone, the app. */
        private void open(CatchupStore.Item i) {
            String pkg = i.note.pkg();
            host.launch(pkg, () -> {
                PendingIntent pi = i.open;
                if (pi != null) try {
                    ActivityOptions options = ActivityOptions.makeBasic();
                    if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED); // Android 14: Still lends its right to start the app.
                    pi.send(a, 0, null, null, null, null, options.toBundle()); Diagnostics.action("exp_catchup_open", pkg + " notification"); return;
                } catch (PendingIntent.CanceledException e) { /* Gone: open the app instead. */ }
                Intent launch = a.getPackageManager().getLaunchIntentForPackage(pkg);
                if (launch != null) { a.startActivity(launch); Diagnostics.action("exp_catchup_open", pkg + " app"); }
                else Diagnostics.action("exp_catchup_open", pkg + " nothing");
            });
        }
    }

    /**
     * The greeting slot's soft crossfade as one motion: out in 140 ms (accelerating), {@code swap} at the faintest
     * frame, in over 280 ms (settling), so no frame repeats at the turn. {@code appearing} only fades in (280 ms);
     * {@code leaving} only fades out (140 ms) and then swaps (which hides it). Cancelling lands it at rest.
     */
    private static ValueAnimator crossfade(View v, boolean appearing, boolean leaving, Runnable[] swap) {
        long out = appearing ? 0 : 140, in = leaving ? 0 : 280; float from = appearing ? 0 : v.getVisibility() == View.VISIBLE ? v.getAlpha() : 0; // Out from wherever it is: a fade cut short never flashes back to full.
        android.view.animation.Interpolator accel = new AccelerateInterpolator();
        ValueAnimator a = ValueAnimator.ofFloat(0, 1); a.setDuration(out + in); a.setInterpolator(null);
        Runnable turn = () -> { Runnable r = swap[0]; swap[0] = null; if (r != null) r.run(); }; // swap[0] is null once done: callers retarget it while it's still set.
        a.addUpdateListener(x -> {
            float t = x.getAnimatedFraction() * (out + in);
            if (t < out) { v.setAlpha(from * (1 - accel.getInterpolation(t / out))); return; }
            turn.run();
            v.setAlpha(in == 0 ? 0 : Motion.SETTLE.getInterpolation((t - out) / in));
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator x) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator x) { turn.run(); if (!cancelled) v.setAlpha(1); } // Cut short: the next fade carries on from here.
        });
        if (appearing) v.setAlpha(0);
        a.start(); return a;
    }

    /** Debug builds, for scripts/motion-check.py --trace: the view's opacity (×1000) on every frame of one crossfade. */
    private static void traced(View v, String name) {
        Runnable stop = Motion.trace(v, new String[]{name}, new java.util.function.IntSupplier[]{() -> Math.round(v.getAlpha() * 1000)});
        v.postDelayed(stop, 700);
    }

    /** Groups items by chat, newest chat first, each newest first. */
    private static List<List<CatchupStore.Item>> chats(List<CatchupStore.Item> items) {
        Map<String, List<CatchupStore.Item>> out = new LinkedHashMap<>();
        for (CatchupStore.Item i : items) out.computeIfAbsent(i.chat, k -> new ArrayList<>()).add(i);
        return new ArrayList<>(out.values());
    }
    private static String time(long at) { return DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(at)); }

    static void allowAccess(Activity a) {
        Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, CatchupListener.component(a).flattenToString());
        try { a.startActivity(i); } catch (Exception e) { a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
    }

    // ---- Settings page ----

    private static LinearLayout section(Activity a, Ink ink, LinearLayout parent, String title) {
        TextView t = ink.text(title, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(26), 0, ink.dp(8)); t.setAccessibilityHeading(true); parent.addView(t);
        LinearLayout panel = new LinearLayout(a); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(ink.dp(18), ink.dp(12), ink.dp(18), ink.dp(12));
        panel.setBackground(ink.shape(ink.wash, 24, false)); parent.addView(panel); return panel;
    }

    private void settingsPage(Activity a, Ink ink, LinearLayout content, Pages.Host host) {
        CatchupStore store = CatchupStore.get(a);
        content.addView(ink.text("Catch-up reads notifications from the apps you choose, so home can say whether anything needs you and a page can sort what’s waiting. It changes nothing about how your phone notifies: nothing is silenced, held or removed.", 15, ink.soft, ink.sans));

        LinearLayout access = section(a, ink, content, "Notification access");
        TextView state = ink.text("", 15, ink.soft, ink.sans); access.addView(state);
        LinearLayout accessRows = new LinearLayout(a); accessRows.setOrientation(LinearLayout.VERTICAL); access.addView(accessRows);
        Runnable refresh = () -> {
            boolean allowed = CatchupListener.accessAllowed(a);
            state.setText(!allowed ? "Not allowed yet. Still reads only the apps you choose below, and keeps nothing it reads."
                : store.connected() ? "Allowed. Catch-up is reading." : "Allowed. Android hasn’t connected Still yet; it usually does within a minute.");
            accessRows.removeAllViews();
            accessRows.addView(ink.link(allowed ? "Notification access in Android settings" : "Allow in Android settings", () -> allowAccess(a)));
            if (!allowed) {
                accessRows.addView(ink.text("If Android says it’s a restricted setting: open App info, tap the three-dot menu, choose Allow restricted settings, then allow it again.", 14, ink.soft, ink.sans));
                accessRows.addView(ink.link("Open App info", () -> a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.getPackageName())))));
            }
        };
        refresh.run();
        access.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { if (focused && access.isAttachedToWindow()) refresh.run(); }); // Back from Android's settings.

        LinearLayout apps = section(a, ink, content, "Apps");
        apps.addView(ink.text("Choose the apps to read. Banking, authenticator and password apps are never read.", 15, ink.soft, ink.sans));
        Set<String> seen = store.seen(); Map<String, String> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); Map<String, String> others = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> listed = new HashSet<>();
        for (String pkg : seen) if (!pkg.equals(a.getPackageName()) && listed.add(pkg)) names.put(CatchupStore.label(a, pkg) + "\n" + pkg, pkg);
        for (String pkg : store.chosen()) if (listed.add(pkg)) names.put(CatchupStore.label(a, pkg) + "\n" + pkg, pkg);
        for (Actions.App app : Actions.installed(a)) if (!app.packageName().equals(a.getPackageName()) && listed.add(app.packageName())) others.put(app.label() + "\n" + app.packageName(), app.packageName());
        if (!names.isEmpty()) { TextView t = ink.text("Seen lately", 14, ink.soft, ink.mono); t.setPadding(0, ink.dp(10), 0, 0); apps.addView(t); }
        for (Map.Entry<String, String> e : names.entrySet()) apps.addView(appRow(a, ink, store, e.getKey().split("\n")[0], e.getValue()));
        if (!others.isEmpty()) { TextView t = ink.text(names.isEmpty() ? "Installed" : "Other apps", 14, ink.soft, ink.mono); t.setPadding(0, ink.dp(10), 0, 0); apps.addView(t); }
        for (Map.Entry<String, String> e : others.entrySet()) apps.addView(appRow(a, ink, store, e.getKey().split("\n")[0], e.getValue()));

        LinearLayout model = section(a, ink, content, "Let ChatGPT sort them");
        Switch sw = new Switch(a); sw.setText("Let ChatGPT sort them"); sw.setTextSize(16); sw.setTypeface(ink.sans); sw.setTextColor(ink.ink); sw.setMinHeight(ink.dp(48)); sw.setChecked(store.modelOn());
        sw.setOnCheckedChangeListener((v, on) -> store.modelOn(on)); model.addView(sw);
        model.addView(ink.text("Sends the sender and text of notifications from the apps you choose to OpenAI with your ChatGPT account. Codes, sign-in prompts and hidden notifications never go."
            + (ChatGpt.signedIn(a) ? "" : " Needs ChatGPT sign-in (Settings › Assistant)."), 15, ink.soft, ink.sans));
        TextView needs = ink.text("What needs me", 17, ink.ink, ink.medium); needs.setPadding(0, ink.dp(14), 0, ink.dp(2)); model.addView(needs);
        model.addView(ink.text("In your words, sent with each batch.", 14, ink.soft, ink.sans));
        android.widget.EditText note = ink.field("Anything from Ana. Couriers and anything arriving today. Work only if someone asks me a question. Never promotions.", true);
        note.setMinLines(3); note.setGravity(Gravity.TOP); note.setText(store.note()); note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        Handler later = new Handler(Looper.getMainLooper()); Runnable save = () -> store.note(note.getText().toString().trim());
        note.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {} public void onTextChanged(CharSequence s, int st, int b, int c) {}
            public void afterTextChanged(Editable s) { later.removeCallbacks(save); later.postDelayed(save, 600); }
        });
        note.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() { public void onViewAttachedToWindow(View v) {} public void onViewDetachedFromWindow(View v) { later.removeCallbacks(save); save.run(); } });
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2); np.topMargin = ink.dp(6); np.bottomMargin = ink.dp(6); model.addView(note, np);
        content.addView(new View(a), new LinearLayout.LayoutParams(-1, ink.dp(24)));
    }

    /** One app: its name, and the hand-drawn check when chosen. Never-read apps are faint and can't be chosen. */
    private static View appRow(Activity a, Ink ink, CatchupStore store, String label, String pkg) {
        LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setMinimumHeight(ink.dp(48));
        boolean never = CatchupRules.neverRead(pkg, label);
        TextView name = ink.text(label, 16, never ? Ink.alpha(ink.soft, 0.62f) : ink.ink, ink.sans); r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (never) { r.addView(ink.text("Never read", 13, ink.soft, ink.mono)); r.setContentDescription(label + ", never read"); return r; }
        ImageView check = new ImageView(a); Drawable d = a.getDrawable(R.drawable.ic_check).mutate(); d.setTint(ink.accent); check.setImageDrawable(d);
        r.addView(check, new LinearLayout.LayoutParams(ink.dp(22), ink.dp(22)));
        Runnable paint = () -> { boolean on = store.chosen().contains(pkg); check.setVisibility(on ? View.VISIBLE : View.INVISIBLE); r.setStateDescription(on ? "Read" : "Not read"); };
        paint.run();
        r.setBackground(ink.pressable(ink.shape(ink.wash, 12, false)));
        r.setOnClickListener(v -> { store.choose(pkg, !store.chosen().contains(pkg)); paint.run(); });
        r.setContentDescription(label);
        return r;
    }
}
