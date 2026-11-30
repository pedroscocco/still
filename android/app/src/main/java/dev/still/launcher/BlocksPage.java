package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Consumer;

/**
 * Block settings, beside the Habits pages: the list of blocks, and the add/edit form (apps, habits, when it opens,
 * and how). Built into MainActivity's page root; all reads and writes go through {@link Blocks}. See DESIGN.md, Blocks.
 */
final class BlocksPage {
    private BlocksPage() {}

    /** Fills {@code root} (under its heading) with the blocks. Returns the listener that keeps their state current. */
    static Habits.Listener list(Activity a, Ink ink, LinearLayout root, Blocks blocks, Habits habits, List<Actions.App> installed, Consumer<Block> edit, Runnable addHabit) {
        TextView intro = ink.text("Apps and websites that wait until today’s habits are done.", 16, ink.soft, ink.sans);
        intro.setPadding(0, 0, 0, ink.dp(14)); root.addView(intro);
        // Opened from a notification, recents or anywhere else, a blocked app is covered only while the accessibility service
        // is on. Off, one line says so and offers to catch them; on, one quiet line warns about bank apps (AccessibilityDisclosure).
        LinearLayout outside = new LinearLayout(a); outside.setOrientation(LinearLayout.VERTICAL); outside.setPadding(0, 0, 0, ink.dp(10)); root.addView(outside);
        Runnable[] outsideRender = new Runnable[1];
        outsideRender[0] = () -> {
            outside.removeAllViews(); boolean on = DictateService.enabled(a);
            Experiment.BlocksOutside other = Experiments.hook(a, Experiment.BlocksOutside.class); boolean caught = other != null && other.catchesOutside(a); // Experiments hook: caught without the accessibility switch.
            outside.setVisibility(blocks.all().isEmpty() || (caught && !on) ? View.GONE : View.VISIBLE);
            if (on) { AccessibilityDisclosure.bankNote(a, ink, outside, outsideRender[0]); return; }
            if (caught) return;
            outside.addView(ink.text("Opened from a notification or recents, they aren’t caught.", 15, ink.soft, ink.sans));
            outside.addView(ink.link("Catch them everywhere", () -> DictateService.turnOnForBlocks(a)));
        };
        outsideRender[0].run();
        outside.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { if (focused && outside.isAttachedToWindow()) outsideRender[0].run(); }); // Back from Android's settings.
        ScrollView scroll = new ScrollView(a); LinearLayout rows = new LinearLayout(a); rows.setOrientation(LinearLayout.VERTICAL); rows.setClipChildren(false); rows.setClipToPadding(false);
        scroll.addView(rows); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Map<String, String> names = names(a, installed);
        List<Block> all = blocks.all(); List<Runnable> renders = new ArrayList<>();
        for (Block b : all) {
            LinearLayout row = new LinearLayout(a); row.setOrientation(LinearLayout.VERTICAL); row.setMinimumHeight(ink.dp(76)); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, ink.dp(8), 0, ink.dp(8)); row.setBackground(ink.pressable(ink.shape(ink.paper, 20, false))); row.setOnClickListener(v -> edit.accept(b));
            List<String> labels = new ArrayList<>(); for (String p : b.apps) labels.add(names.getOrDefault(p, p)); labels.addAll(b.sites);
            TextView title = ink.text(String.join(", ", labels), 22, ink.ink, ink.casual); title.setPadding(0, 0, 0, 0); title.setMaxLines(2); row.addView(title);
            TextView meta = ink.text("", 14, ink.soft, ink.mono); meta.setPadding(0, ink.dp(2), 0, 0); row.addView(meta);
            String whenText = b.when.text();
            if (!whenText.isEmpty()) { TextView whenLine = ink.text(whenText, 14, ink.soft, ink.mono); whenLine.setPadding(0, ink.dp(2), 0, 0); row.addView(whenLine); }
            TextView lockLine = ink.text("", 14, ink.soft, ink.mono); lockLine.setPadding(0, ink.dp(2), 0, 0); row.addView(lockLine);
            renders.add(() -> {
                BlockLock lock = blocks.lockOf(b.id);
                lockLine.setVisibility(lock == null ? View.GONE : View.VISIBLE); if (lock != null) lockLine.setText(lock.statusText(habits.today()));
                Blocks.Status s = blocks.status(b.keys().get(0));
                String how = b.style == Block.Style.TIMED ? b.minutes + " min per habit done" : b.ruleText();
                String now = s == null ? "" : !s.applies() ? " · not now" : s.openForDay() ? " · open today" : s.unlockEndsAt() > 0 ? " · unlocked for now" : " · locked";
                meta.setText(how + now); row.setContentDescription(title.getText() + ", " + how + now + (whenText.isEmpty() ? "" : ", " + whenText) + (lock == null ? "" : ", locked until " + lock.untilText()) + ". Change block.");
            });
            rows.addView(row);
        }
        LinearLayout foot = new LinearLayout(a); foot.setOrientation(LinearLayout.VERTICAL); foot.setPadding(0, ink.dp(all.isEmpty() ? 4 : 18), 0, 0); foot.setClipChildren(false); foot.setClipToPadding(false);
        boolean noHabits = habits.count() == 0;
        if (all.isEmpty()) foot.addView(ink.text(noHabits ? "Add a habit first: a block opens once its habits are done." : "Nothing is blocked.", 17, ink.ink, ink.casual));
        LinearLayout pillRow = new LinearLayout(a); pillRow.setPadding(0, ink.dp(12), 0, 0); pillRow.setClipChildren(false); pillRow.setClipToPadding(false);
        pillRow.addView(noHabits ? ink.pill("Add a habit", true, addHabit) : ink.pill("Block apps", all.isEmpty(), () -> edit.accept(null)), new LinearLayout.LayoutParams(-2, ink.dp(52)));
        foot.addView(pillRow); rows.addView(foot);
        Runnable render = () -> { for (Runnable r : renders) r.run(); };
        render.run(); return render::run;
    }

    /** Fills {@code root} with the add or edit form; {@code existing} null adds. {@code done} returns to the list. */
    static Habits.Listener edit(Activity a, Ink ink, LinearLayout root, Blocks blocks, Habits habits, List<Actions.App> installed, Block existing, Runnable done) {
        ScrollView scroll = new ScrollView(a); LinearLayout form = new LinearLayout(a); form.setOrientation(LinearLayout.VERTICAL); form.setClipChildren(false); form.setClipToPadding(false);
        scroll.addView(form); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        BlockLock lock = existing == null ? null : blocks.lockOf(existing.id); boolean held = lock != null;
        Block snap = held ? lock.snapshot : null;
        Map<String, String> names = names(a, installed);
        LinkedHashSet<String> apps = new LinkedHashSet<>(existing == null ? List.of() : existing.apps), sites = new LinkedHashSet<>(existing == null ? List.of() : existing.sites), chosen = new LinkedHashSet<>(existing == null ? List.of() : existing.habits);
        Block.Rule[] rule = {existing == null ? Block.Rule.ALL : existing.rule}; Block.Style[] style = {existing == null ? Block.Style.DAY : existing.style};
        BlockWhen[] when = {existing == null ? BlockWhen.ALWAYS : existing.when};
        String[] tag = {existing == null ? null : existing.tag};

        form.addView(label(ink, "Apps", false));
        TextView appList = ink.text("", 17, ink.ink, ink.casual); form.addView(appList);
        Button pick = ink.link("Choose apps", () -> {}); form.addView(pick);
        if (held) form.addView(heldNote(ink, "Locked until " + lock.untilText() + ": these stay blocked. You can add more."));
        Runnable typedSite = sitesSection(a, ink, form, sites, held ? snap.sites : List.of(), held ? lock.untilText() : "");

        form.addView(label(ink, "Habits", true));
        LinearLayout habitPanel = panel(a, ink); form.addView(habitPanel);

        // Tag to unlock: an NFC tag that counts as one more habit, done once tapped that day.
        form.addView(label(ink, "Tag to unlock", true));
        LinearLayout tagPanel = panel(a, ink); tagPanel.setPadding(ink.dp(18), ink.dp(12), ink.dp(18), ink.dp(4)); form.addView(tagPanel);

        form.addView(label(ink, "How it opens", true));
        LinearLayout stylePanel = panel(a, ink); form.addView(stylePanel);
        TextView ruleLabel = label(ink, "Opens when", true); form.addView(ruleLabel);
        LinearLayout rulePanel = panel(a, ink); form.addView(rulePanel);
        LinearLayout needRow = numberRow(a, ink, existing != null && existing.rule == Block.Rule.SOME ? existing.need : 2, "Need"); EditText need = (EditText) needRow.getChildAt(0); TextView needOf = (TextView) needRow.getChildAt(1);

        LinearLayout minutesRow = numberRow(a, ink, existing == null ? Block.DEFAULT_MINUTES : existing.minutes, "Minutes per unlock"); EditText minutes = (EditText) minutesRow.getChildAt(0);
        ((TextView) minutesRow.getChildAt(1)).setText(held ? "min per habit (" + snap.minutes + " at most)" : "min per habit done");
        TextView ruleNote = heldNote(ink, ""); if (held) form.addView(ruleNote);

        Runnable[] render = new Runnable[1];
        render[0] = () -> {
            List<String> labels = new ArrayList<>(); for (String p : apps) labels.add(names.getOrDefault(p, p));
            appList.setText(labels.isEmpty() ? "None yet" : String.join(", ", labels)); appList.setTextColor(labels.isEmpty() ? ink.soft : ink.ink);
            pick.setText(labels.isEmpty() ? "Choose apps" : "Change apps");
            Block shape = Block.create(apps.isEmpty() ? List.of("-") : apps, List.of("-"), Block.Rule.ONE, 1, Block.Style.DAY, 15); // Only for the self-defeating check.
            habitPanel.removeAllViews();
            List<Habit> all = habits.all();
            if (all.isEmpty()) habitPanel.addView(ink.text("No habits yet. Add one on the Habits page.", 15, ink.soft, ink.sans));
            for (Habit h : all) {
                boolean kept = held && snap.habits.contains(h.id); // Held by the lock: stays chosen.
                boolean never = !kept && Blocks.selfDefeating(shape, h); if (never) chosen.remove(h.id);
                boolean on = chosen.contains(h.id);
                String note = never ? "Times a blocked app" : h.kind == Habit.Kind.MANUAL ? (kept ? "Held" : "") : h.targetText() + (kept ? " · held" : "");
                habitPanel.addView(choice(a, ink, h.name, on, note, !never, () -> {
                    if (kept && chosen.contains(h.id)) { Toast.makeText(a, "Locked until " + lock.untilText() + ": “" + h.name + "” stays in this block.", Toast.LENGTH_LONG).show(); return; }
                    if (!chosen.remove(h.id)) chosen.add(h.id); render[0].run();
                }));
            }
            int m = Math.max(1, chosen.size() + (tag[0] == null ? 0 : 1)); boolean day = style[0] == Block.Style.DAY;
            tagPanel(a, ink, tagPanel, tag, rule[0], style[0], held ? snap.tag : null, held ? lock.untilText() : "",
                candidate -> held ? looser(snap, apps, chosen, rule[0], number(need), style[0], number(minutes), candidate) : null, render[0]);
            ruleLabel.setVisibility(day ? View.VISIBLE : View.GONE); rulePanel.setVisibility(day ? View.VISIBLE : View.GONE);
            rulePanel.removeAllViews();
            String[] ruleTitles = {"All of them are done", "Any one is done", "Some are done"}; Block.Rule[] rules = {Block.Rule.ALL, Block.Rule.ONE, Block.Rule.SOME};
            for (int i = 0; i < rules.length; i++) {
                Block.Rule r = rules[i]; boolean open = !held || r == rule[0] || looser(snap, apps, chosen, r, number(need), style[0], number(minutes), tag[0]) == null;
                rulePanel.addView(choice(a, ink, ruleTitles[i], rule[0] == r, open ? "" : "Held", open, () -> { rule[0] = r; render[0].run(); }));
            }
            if (rule[0] == Block.Rule.SOME) { needOf.setText("of " + m + (tag[0] == null ? " habits" : ", with the tag")); rulePanel.addView(needRow); }
            stylePanel.removeAllViews();
            boolean dayOpen = !held || snap.style == Block.Style.DAY, timedOpen = !held || snap.style == Block.Style.TIMED; // A held block keeps how it opens.
            stylePanel.addView(choice(a, ink, "For the rest of the day", day, dayOpen || day ? "" : "Held", dayOpen || day, () -> { style[0] = Block.Style.DAY; render[0].run(); }));
            stylePanel.addView(choice(a, ink, "A few minutes per habit", !day, timedOpen || !day ? "" : "Held", timedOpen || !day, () -> { style[0] = Block.Style.TIMED; render[0].run(); }));
            if (held) {
                ruleNote.setText(snap.style == Block.Style.TIMED ? "Locked until " + lock.untilText() + ": it keeps opening a few minutes per habit, and new habits can’t bank more."
                    : "Locked until " + lock.untilText() + ": it keeps needing " + (snap.rule == Block.Rule.ALL ? "all" : needText(snap)) + " of the habits it had.");
                form.removeView(ruleNote); form.addView(ruleNote, form.indexOfChild(day ? rulePanel : stylePanel) + 1);
            }
            if (!day) {
                stylePanel.addView(minutesRow);
                TextView note = ink.text("Each habit done banks one unlock, once a day. It never opens for the whole day; use an unlock from the block screen when you want it.", 15, ink.soft, ink.sans);
                note.setPadding(ink.dp(10), ink.dp(2), ink.dp(10), ink.dp(8)); stylePanel.addView(note);
            }
        };
        pick.setOnClickListener(v -> pickApps(a, ink, blocks, installed, existing, apps, held ? snap.apps : List.of(), held ? lock.untilText() : "", render[0]));
        render[0].run();
        form.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { if (focused && form.isAttachedToWindow()) render[0].run(); }); // Back from NFC settings.

        // When it applies: hours, places, a device (all optional, combined with AND).
        form.addView(label(ink, "When it applies", true));
        BlockWhenForm.section(a, ink, form, when, held ? snap.when : null, held ? lock.untilText() : "");

        // Commitment lock: an existing block can be locked until a day; while locked it can only get stricter.
        Runnable[] lockFlow = new Runnable[1];
        if (existing != null) {
            form.addView(label(ink, "Lock", true));
            LinearLayout lockPanel = panel(a, ink); lockPanel.setPadding(ink.dp(18), ink.dp(12), ink.dp(18), ink.dp(4)); form.addView(lockPanel);
            if (held) {
                lockPanel.addView(ink.text("Locked until " + lock.untilText(), 20, ink.ink, ink.casual));
                if (habits.today().isAfter(lock.until)) { // Held by real time: the phone's date was moved forward in this boot.
                    TextView moved = ink.text("The phone’s date moved forward, so it ends once that day has really passed.", 15, ink.soft, ink.sans); moved.setPadding(0, ink.dp(6), 0, 0); lockPanel.addView(moved);
                }
                for (String point : heldPoints(snap, lock.habits, habits, names)) {
                    TextView t = ink.text(point, 15, ink.soft, ink.sans); t.setPadding(0, ink.dp(6), 0, 0); lockPanel.addView(t);
                }
                TextView end = ink.text("It ends by itself after that day. Nothing ends it early.", 15, ink.soft, ink.sans); end.setPadding(0, ink.dp(6), 0, 0); lockPanel.addView(end);
            } else {
                lockPanel.addView(ink.text("Lock it until a day you choose. Until then it can only get stricter, and nothing ends it early.", 15, ink.soft, ink.sans));
            }
            lockPanel.addView(ink.link(held ? "Lock for longer…" : "Lock until…", () -> lockFlow[0].run()));
        }

        LinearLayout actions = new LinearLayout(a); actions.setGravity(Gravity.CENTER_VERTICAL); actions.setPadding(0, ink.dp(26), 0, ink.dp(10)); actions.setClipChildren(false); actions.setClipToPadding(false);
        if (existing != null) {
            Button delete = ink.link("Delete block", () -> Ink.show(new AlertDialog.Builder(a).setTitle("Delete this block?")
                .setMessage("Its apps open freely again.").setNegativeButton("Keep", null).setPositiveButton("Delete", (d, w) -> {
                    try { blocks.delete(existing.id); Diagnostics.action("block_delete", ""); done.run(); } catch (IllegalStateException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
                }), ink));
            delete.setEnabled(!held); if (held) delete.setTextColor(ink.hint);
            actions.addView(delete, new LinearLayout.LayoutParams(0, -2, 1));
        } else actions.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        lockFlow[0] = () -> {
            Block b;
            try { typedSite.run(); b = existing.edited(apps, sites, chosen, rule[0], number(need), style[0], number(minutes), tag[0]).withWhen(when[0]); }
            catch (IllegalArgumentException e) { Motion.reject(actions); Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); return; }
            chooseLockDay(a, ink, habits.today(), held ? lock.until : null, until -> confirmLock(a, ink, b, until, habits, names, () -> {
                try {
                    if (!b.equals(blocks.find(b.id))) blocks.save(b); // The form as it is now is what gets locked.
                    blocks.lockUntil(b.id, until); Diagnostics.action("block_lock", until.toString());
                    done.run();
                } catch (IllegalArgumentException | IllegalStateException e) { Motion.reject(actions); Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
            }));
        };
        actions.addView(ink.pill(existing == null ? "Add" : "Save", true, () -> {
            try {
                int n = number(need), mins = number(minutes); typedSite.run(); // A site still in the field counts, as if Add was tapped.
                Block b = (existing == null ? Block.create(apps, sites, chosen, rule[0], n, style[0], mins, tag[0]) : existing.edited(apps, sites, chosen, rule[0], n, style[0], mins, tag[0])).withWhen(when[0]);
                blocks.save(b); Diagnostics.action(existing == null ? "block_add" : "block_edit", b.rule.name() + " " + b.style.name());
                done.run();
            } catch (IllegalArgumentException | IllegalStateException e) { Motion.reject(actions); Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
        }), new LinearLayout.LayoutParams(-2, ink.dp(52)));
        form.addView(actions);
        return () -> render[0].run();
    }

    private static int number(EditText field) { try { return Integer.parseInt(field.getText().toString().trim()); } catch (NumberFormatException e) { return 0; } }

    /** Launcher apps by package, for names: from the launcher's cached app list (refreshed off the main thread on resume). */
    private static Map<String, String> names(Activity a, List<Actions.App> installed) { Map<String, String> out = new HashMap<>(); for (Actions.App app : apps(a, installed)) out.putIfAbsent(app.packageName(), app.label()); return out; }
    /** The cached list, or a fresh one only if it hasn't loaded yet (a first launch straight into this page). */
    private static List<Actions.App> apps(Activity a, List<Actions.App> installed) { return installed == null || installed.isEmpty() ? Actions.installed(a) : installed; }

    /** The launcher's app list, several at a time; apps already in another block aren't offered (an app belongs to one block). */
    private static void pickApps(Activity a, Ink ink, Blocks blocks, List<Actions.App> installed, Block existing, Set<String> apps, List<String> kept, String until, Runnable after) {
        List<Actions.App> offered = new ArrayList<>(); Set<String> seen = new HashSet<>();
        for (Actions.App app : apps(a, installed)) {
            Block other = blocks.blockFor(app.packageName());
            if (BlockWatch.never(a, app.packageName())) continue; // Phone, emergency, Settings, Still: never blocked.
            if ((other == null || (existing != null && other.id.equals(existing.id))) && seen.add(app.packageName())) offered.add(app);
        }
        String[] labels = new String[offered.size()]; boolean[] on = new boolean[offered.size()];
        for (int i = 0; i < labels.length; i++) { labels[i] = offered.get(i).label(); on[i] = apps.contains(offered.get(i).packageName()); }
        Ink.show(new AlertDialog.Builder(a).setTitle("Which apps?").setMultiChoiceItems(labels, on, (d, i, checked) -> {
                if (!checked && kept.contains(offered.get(i).packageName())) { // Held by the lock: it stays ticked.
                    on[i] = true; ((AlertDialog) d).getListView().setItemChecked(i, true); // The dialog already wrote false into on[].
                    Toast.makeText(a, "Locked until " + until + ": " + labels[i] + " stays blocked.", Toast.LENGTH_SHORT).show(); return;
                }
                on[i] = checked;
            })
            .setNegativeButton("Cancel", null).setPositiveButton("Done", (d, w) -> {
                apps.clear(); for (int i = 0; i < on.length; i++) if (on[i]) apps.add(offered.get(i).packageName()); after.run();
            }), ink);
    }

    /**
     * Websites: the block's sites (each with Remove, or "Held" while a lock holds it), then an "Add a website" field
     * that keeps only the domain of what's typed. Returns what Save runs first: it adds a site still in the field,
     * throwing IllegalArgumentException (showable) if it isn't a web address.
     */
    private static Runnable sitesSection(Activity a, Ink ink, LinearLayout form, Set<String> sites, List<String> kept, String until) {
        form.addView(label(ink, "Websites", true));
        LinearLayout list = new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); form.addView(list);
        LinearLayout addRow = new LinearLayout(a); addRow.setGravity(Gravity.CENTER_VERTICAL); addRow.setPadding(0, ink.dp(4), 0, 0);
        EditText field = ink.field("Add a website", false); field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setTypeface(ink.sans); field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE); field.setContentDescription("Add a website");
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
        addRow.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        Runnable[] render = new Runnable[1];
        Runnable typed = () -> {
            String t = field.getText().toString(); if (t.isBlank()) return;
            String d = Sites.normalise(t); if (d == null) throw new IllegalArgumentException("“" + t.trim() + "” isn’t a website address, like youtube.com.");
            sites.add(d); field.setText(""); render[0].run();
        };
        Runnable add = () -> { try { typed.run(); } catch (IllegalArgumentException e) { Motion.reject(field); Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); } };
        Button addLink = ink.link("Add", add); addLink.setPadding(ink.dp(16), 0, 0, 0); addRow.addView(addLink);
        field.setOnEditorActionListener((v, id, e) -> { add.run(); return true; });
        form.addView(addRow);
        TextView note = ink.text("Its other addresses count too (youtube.com covers m.youtube.com). Works in Chrome, Brave, Firefox, Edge and Samsung Internet, and needs Still’s accessibility switch.", 15, ink.soft, ink.sans);
        note.setPadding(0, ink.dp(8), 0, 0); form.addView(note);
        if (!DictateService.enabled(a)) form.addView(ink.link("Turn on the accessibility switch", () -> DictateService.turnOnForBlocks(a)));
        render[0] = () -> {
            list.removeAllViews();
            for (String d : sites) {
                LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(48));
                row.addView(ink.text(d, 17, ink.ink, ink.casual), new LinearLayout.LayoutParams(0, -2, 1));
                if (kept.contains(d)) {
                    TextView h = ink.text("Held", 13, ink.soft, ink.mono); h.setContentDescription("Locked until " + until + ": " + d + " stays blocked."); row.addView(h);
                } else {
                    Button remove = ink.link("Remove", () -> { sites.remove(d); render[0].run(); }); remove.setContentDescription("Remove " + d); row.addView(remove);
                }
                list.addView(row);
            }
        };
        render[0].run();
        return typed;
    }

    /** Whether this rule (or tag) would make the form looser than the lock's snapshot (its reason), or null. */
    private static String looser(Block snap, Collection<String> apps, Collection<String> habits, Block.Rule rule, int need, Block.Style style, int minutes, String tag) {
        try { return Block.loosens(snap, snap.edited(apps, habits, rule, rule == Block.Rule.SOME ? need : 1, style, minutes, tag)); } // Keeps snap's when: only the rule and tag are compared.
        catch (IllegalArgumentException e) { return null; } // Not a valid block yet; Save says why.
    }

    /** "all 3", "any one", "any 2". */
    private static String needText(Block b) {
        return switch (b.rule) { case ALL -> b.habits.size() == 1 ? "its one habit" : "all " + b.habits.size(); case ONE -> "any one"; case SOME -> "any " + b.need; };
    }

    /** What a lock on {@code b} holds, one short sentence each: the apps, the rule, the habit floors. */
    static List<String> heldPoints(Block b, Map<String, BlockLock.Held> held, Habits habits, Map<String, String> names) {
        List<String> out = new ArrayList<>(), apps = new ArrayList<>(), hs = new ArrayList<>(), floors = new ArrayList<>();
        for (String p : b.apps) apps.add(names.getOrDefault(p, p));
        apps.addAll(b.sites);
        for (String id : b.habits) {
            Habit h = habits.find(id); if (h == null) continue; hs.add(h.name);
            BlockLock.Held x = held.get(id);
            if (x != null && x.kind().automatic()) floors.add(h.name + " stays at " + String.format(Locale.getDefault(), "%,d %s", x.target(), x.kind().unit) + " or more.");
        }
        out.add(join(apps) + (apps.size() == 1 ? " stays" : " stay") + " blocked, and the block can’t be deleted.");
        List<String> gates = new ArrayList<>(hs); if (b.tag != null) gates.add("its tag"); // The tag counts as one more habit in the rule.
        int n = gates.size();
        out.add(b.style == Block.Style.TIMED ? "It keeps giving at most " + b.minutes + " min " + (n == 1 ? "for " : "for each of ") + join(gates) + ", once a day."
            : "It keeps needing " + (n == 1 ? "" : b.rule == Block.Rule.ALL ? "all of " : b.rule == Block.Rule.ONE ? "any one of " : "any " + b.need + " of ") + join(gates) + ", and opens for the rest of the day.");
        out.addAll(floors);
        if (b.tag != null) out.add("Its tag stays, and can’t be swapped for another.");
        if (!b.when.always()) out.add("It keeps applying at least as often as now: " + b.when.text() + ".");
        out.add("Its habits can’t be deleted or counted another way. You can still add apps and raise targets.");
        return out;
    }
    private static String join(List<String> xs) {
        if (xs.isEmpty()) return "nothing"; if (xs.size() == 1) return xs.get(0);
        return String.join(", ", xs.subList(0, xs.size() - 1)) + " and " + xs.get(xs.size() - 1);
    }

    /** Asks how long: the end of today, a week, a month, or a chosen day (always after {@code after}, the current lock's last day, if any). */
    private static void chooseLockDay(Activity a, Ink ink, LocalDate today, LocalDate after, Consumer<LocalDate> chosen) {
        LocalDate[] days = {today, today.plusWeeks(1), today.plusMonths(1)};
        String[] titles = {"Until the end of today", "For a week, until " + BlockLock.day(days[1]), "For a month, until " + BlockLock.day(days[2])};
        List<String> labels = new ArrayList<>(); List<LocalDate> values = new ArrayList<>();
        for (int i = 0; i < days.length; i++) if (after == null || days[i].isAfter(after)) { labels.add(titles[i]); values.add(days[i]); }
        labels.add("Choose a day…"); values.add(null);
        Ink.show(new AlertDialog.Builder(a).setTitle(after == null ? "Lock until…" : "Lock for longer").setItems(labels.toArray(new String[0]), (d, i) -> {
            if (values.get(i) != null) { chosen.accept(values.get(i)); return; }
            LocalDate first = after == null ? today : after.plusDays(1), start = first.isAfter(today.plusWeeks(1)) ? first : today.plusWeeks(1);
            DatePickerDialog picker = new DatePickerDialog(a, (v, y, m, dd) -> chosen.accept(LocalDate.of(y, m + 1, dd)), start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth());
            ZoneId zone = ZoneId.systemDefault();
            picker.getDatePicker().setMinDate(first.atStartOfDay(zone).toInstant().toEpochMilli());
            picker.getDatePicker().setMaxDate(today.plusDays(BlockLock.MAX_DAYS).atStartOfDay(zone).toInstant().toEpochMilli());
            picker.show();
        }).setNegativeButton("Cancel", null), ink);
    }

    /**
     * What could strand a locked block, one calm line each: a tag it can't open without, and habits counted through the
     * Mac companion (GitHub, a script), which need the Mac to be reachable.
     */
    static List<String> lockRisks(Block b, Habits habits) {
        List<String> out = new ArrayList<>(), mac = new ArrayList<>();
        for (String id : b.habits) { Habit h = habits.find(id); if (h != null && (h.kind == Habit.Kind.GITHUB_COMMITS || h.kind == Habit.Kind.WEBHOOK)) mac.add("“" + h.name + "”"); }
        if (b.tag != null) {
            int n = b.habits.size() + 1;
            boolean needed = b.habits.isEmpty() || (b.style == Block.Style.DAY && (b.rule == Block.Rule.ALL || (b.rule == Block.Rule.SOME && b.need >= n)));
            out.add(needed ? "If you lose the tag, it stays shut until the lock ends." : "If you lose the tag, only its habits open it until the lock ends.");
        }
        if (!mac.isEmpty()) out.add(join(mac) + (mac.size() == 1 ? " counts" : " count") + " only while Still can reach your Mac.");
        return out;
    }

    /** The calm confirmation: exactly what can't change until the end of {@code until}. */
    private static void confirmLock(Activity a, Ink ink, Block b, LocalDate until, Habits habits, Map<String, String> names, Runnable lock) {
        Map<String, BlockLock.Held> held = new HashMap<>();
        for (String id : b.habits) { Habit h = habits.find(id); if (h != null) held.put(id, new BlockLock.Held(h.target, h.kind, h.app)); }
        StringBuilder message = new StringBuilder("Until the end of " + BlockLock.day(until) + ", this block can only get stricter.\n");
        for (String point : heldPoints(b, held, habits, names)) message.append("\n• ").append(point);
        for (String risk : lockRisks(b, habits)) message.append("\n\n").append(risk);
        message.append("\n\nStill has no way to end it early. Turning off its accessibility switch, or changing the phone’s clock, can get around it.");
        if (!DictateService.switchedOn(a) && !DictateService.enabled(a)) message.append("\n\nStill’s accessibility switch is off now, so these apps are held only when opened from Still, not from notifications or recents." + (b.sites.isEmpty() ? "" : " Its websites aren’t covered at all until it’s on."));
        Ink.show(new AlertDialog.Builder(a).setTitle("Lock until " + BlockLock.day(until) + "?").setMessage(message)
            .setNegativeButton("Not now", null).setPositiveButton("Lock", (d, w) -> lock.run()), ink);
    }

    /**
     * The "Tag to unlock" panel: how NFC stands, the tag if there is one (what it does under the chosen rule), and Add,
     * Change or Remove. {@code kept} is the lock's tag (it stays); {@code refuse} gives a lock's reason against a new tag.
     */
    private static void tagPanel(Activity a, Ink ink, LinearLayout panel, String[] tag, Block.Rule rule, Block.Style style, String kept, String until,
                                 java.util.function.Function<String, String> refuse, Runnable render) {
        panel.removeAllViews();
        Tags.State nfc = Tags.state(a);
        if (tag[0] == null) {
            panel.addView(ink.text("Hold any NFC tag to the phone, like a sticker on your gym bag. Tapping it then counts as one habit done that day.", 15, ink.soft, ink.sans));
            if (nfc == Tags.State.NONE) { TextView t = ink.text("This phone has no NFC.", 15, ink.soft, ink.sans); t.setPadding(0, ink.dp(6), 0, ink.dp(8)); panel.addView(t); }
            else if (nfc == Tags.State.OFF) panel.addView(ink.link("Turn on NFC", () -> Tags.openSettings(a)));
            else panel.addView(ink.link("Add a tag", () -> registerTag(a, ink, hash -> {
                String why = refuse.apply(hash);
                if (why != null) { Motion.reject(panel); Toast.makeText(a, "Locked until " + until + ". " + why, Toast.LENGTH_LONG).show(); return; }
                tag[0] = hash; render.run();
            })));
            return;
        }
        panel.addView(ink.text("Tag added", 20, ink.ink, ink.casual));
        String what = style == Block.Style.TIMED ? "Tapping it banks one unlock, once a day."
            : rule == Block.Rule.ALL ? "It’s needed too: the block opens once its habits are done and the tag is tapped."
            : rule == Block.Rule.ONE ? "Tapping it opens the block for the day on its own, like any one habit."
            : "It counts as one of the habits.";
        TextView t = ink.text(what, 15, ink.soft, ink.sans); t.setPadding(0, ink.dp(6), 0, 0); panel.addView(t);
        if (kept != null && kept.equals(tag[0])) { TextView h = ink.text("Locked until " + until + ": the tag stays.", 15, ink.soft, ink.sans); h.setPadding(0, ink.dp(6), 0, ink.dp(8)); panel.addView(h); return; }
        if (nfc == Tags.State.OFF) { TextView o = ink.text("NFC is off, so the tag can’t be read.", 15, ink.soft, ink.sans); o.setPadding(0, ink.dp(6), 0, 0); panel.addView(o); }
        LinearLayout links = new LinearLayout(a);
        if (nfc == Tags.State.ON) links.addView(ink.link("Change tag", () -> registerTag(a, ink, hash -> { tag[0] = hash; render.run(); })));
        else if (nfc == Tags.State.OFF) links.addView(ink.link("Turn on NFC", () -> Tags.openSettings(a)));
        links.addView(ink.link("Remove", () -> { tag[0] = null; render.run(); }));
        panel.addView(links);
    }

    /** Asks for a tag to be held to the phone, reading it with reader mode until one is read or the dialog closes. */
    private static void registerTag(Activity a, Ink ink, Consumer<String> chosen) {
        AlertDialog[] dialog = new AlertDialog[1]; List<Consumer<byte[]>> heard = new ArrayList<>(1);
        heard.add(uid -> {
            if (Tags.random(uid)) { Toast.makeText(a, "This card shows a new ID each time. Use a sticker or a key fob.", Toast.LENGTH_LONG).show(); return; }
            Diagnostics.action("block_tag_added", "");
            if (dialog[0] != null) dialog[0].dismiss();
            Motion.confirm(a.getWindow().getDecorView()); chosen.accept(Tags.hash(uid));
        });
        dialog[0] = Ink.show(new AlertDialog.Builder(a).setTitle("Hold your tag to the phone")
            .setMessage("Any NFC tag works: a sticker or a key fob. Still keeps only a scrambled copy of its ID, and writes nothing to it.")
            .setNegativeButton("Cancel", null).setOnDismissListener(d -> Tags.stop(a, heard.get(0))), ink);
        Tags.listen(a, heard.get(0));
    }

    private static TextView heldNote(Ink ink, String text) {
        TextView t = ink.text(text, 15, ink.soft, ink.sans); t.setPadding(0, ink.dp(6), 0, 0); return t;
    }

    private static TextView label(Ink ink, String title, boolean spaced) {
        TextView t = ink.text(title, 20, ink.ink, ink.casual); t.setPadding(0, ink.dp(spaced ? 22 : 4), 0, ink.dp(8)); t.setAccessibilityHeading(true); return t;
    }
    private static LinearLayout panel(Activity a, Ink ink) {
        LinearLayout p = new LinearLayout(a); p.setOrientation(LinearLayout.VERTICAL); p.setPadding(ink.dp(6), ink.dp(6), ink.dp(6), ink.dp(6));
        p.setBackground(ink.shape(ink.wash, 24, false)); p.setClipChildren(false); p.setClipToPadding(false); return p;
    }
    /** A number field on the panel with its unit beside it ("2 of 3 habits", "15 min per habit done"). */
    private static LinearLayout numberRow(Activity a, Ink ink, int value, String description) {
        LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(ink.dp(10), ink.dp(8), ink.dp(10), ink.dp(8));
        EditText field = ink.field("", true); field.setInputType(InputType.TYPE_CLASS_NUMBER); field.setTypeface(ink.mono); field.setSingleLine(true); field.setMinWidth(ink.dp(84));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)}); field.setText(String.valueOf(value)); field.setContentDescription(description);
        row.addView(field, new LinearLayout.LayoutParams(-2, -2));
        TextView unit = ink.text("", 16, ink.soft, ink.mono); unit.setPadding(ink.dp(12), 0, 0, 0); row.addView(unit);
        return row;
    }

    /** One choice on a wash panel: the chosen one an ink pill with a check (lifted 2dp), the rest accent text; a closed one faint with its note. */
    private static View choice(Activity a, Ink ink, String title, boolean selected, String note, boolean open, Runnable toggle) {
        LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(52)); row.setPadding(ink.dp(16), 0, ink.dp(14), 0);
        TextView label = ink.text(title, 16, selected ? ink.onAccent : open ? ink.accent : ink.soft, open ? ink.medium : ink.sans);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (!note.isEmpty()) { TextView n = ink.text(note, 13, selected ? ink.onAccent : ink.soft, ink.mono); n.setPadding(ink.dp(8), 0, selected ? ink.dp(8) : 0, 0); row.addView(n); }
        if (selected) {
            row.setBackground(ink.shape(ink.accent, 20, false)); ink.lift(row, 2);
            ImageView tick = new ImageView(a); tick.setImageResource(R.drawable.ic_check); tick.setImageTintList(ColorStateList.valueOf(ink.onAccent));
            row.addView(tick, new LinearLayout.LayoutParams(ink.dp(20), ink.dp(20)));
        } else row.setBackground(ink.pressable(ink.shape(ink.wash, 20, false)));
        if (open) row.setOnClickListener(v -> toggle.run());
        row.setContentDescription(title + (selected ? ", selected" : "") + (note.isEmpty() ? "" : ", " + note));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = ink.dp(2); lp.bottomMargin = ink.dp(2); row.setLayoutParams(lp);
        return row;
    }
}
