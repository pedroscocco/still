package dev.still.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * Block settings, beside the Habits pages: the list of blocks, and the add/edit form (apps, habits, when it opens,
 * and how). Built into MainActivity's page root; all reads and writes go through {@link Blocks}. See DESIGN.md, Blocks.
 */
final class BlocksPage {
    private BlocksPage() {}

    /** Fills {@code root} (under its heading) with the blocks. Returns the listener that keeps their state current. */
    static Habits.Listener list(Activity a, Ink ink, LinearLayout root, Blocks blocks, Habits habits, Consumer<Block> edit, Runnable addHabit) {
        TextView intro = ink.text("Apps that wait until today’s habits are done.", 16, ink.soft, ink.sans);
        intro.setPadding(0, 0, 0, ink.dp(14)); root.addView(intro);
        // Opened from a notification, recents or anywhere else, a blocked app is covered only while the accessibility service is on.
        LinearLayout outside = new LinearLayout(a); outside.setOrientation(LinearLayout.VERTICAL); outside.setPadding(0, 0, 0, ink.dp(10)); root.addView(outside);
        Runnable outsideRender = () -> {
            outside.removeAllViews(); boolean on = DictateService.enabled(a);
            outside.setVisibility(on || blocks.all().isEmpty() ? View.GONE : View.VISIBLE);
            if (on) return;
            outside.addView(ink.text("Opened from a notification or recents, they aren’t caught.", 15, ink.soft, ink.sans));
            outside.addView(ink.link("Catch them everywhere", () -> DictateService.turnOnForBlocks(a)));
        };
        outsideRender.run();
        outside.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> { if (focused && outside.isAttachedToWindow()) outsideRender.run(); }); // Back from Android's settings.
        ScrollView scroll = new ScrollView(a); LinearLayout rows = new LinearLayout(a); rows.setOrientation(LinearLayout.VERTICAL); rows.setClipChildren(false); rows.setClipToPadding(false);
        scroll.addView(rows); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Map<String, String> names = names(a);
        List<Block> all = blocks.all(); List<Runnable> renders = new ArrayList<>();
        for (Block b : all) {
            LinearLayout row = new LinearLayout(a); row.setOrientation(LinearLayout.VERTICAL); row.setMinimumHeight(ink.dp(76)); row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, ink.dp(8), 0, ink.dp(8)); row.setBackground(ink.pressable(ink.shape(ink.paper, 20, false))); row.setOnClickListener(v -> edit.accept(b));
            List<String> labels = new ArrayList<>(); for (String p : b.apps) labels.add(names.getOrDefault(p, p));
            TextView title = ink.text(String.join(", ", labels), 22, ink.ink, ink.casual); title.setPadding(0, 0, 0, 0); title.setMaxLines(2); row.addView(title);
            TextView meta = ink.text("", 14, ink.soft, ink.mono); meta.setPadding(0, ink.dp(2), 0, 0); row.addView(meta);
            renders.add(() -> {
                Blocks.Status s = blocks.status(b.apps.get(0));
                String how = b.style == Block.Style.TIMED ? b.minutes + " min per habit done" : b.ruleText();
                String now = s == null ? "" : s.openForDay() ? " · open today" : s.unlockEndsAt() > 0 ? " · unlocked for now" : " · locked";
                meta.setText(how + now); row.setContentDescription(title.getText() + ", " + how + now + ". Change block.");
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
    static Habits.Listener edit(Activity a, Ink ink, LinearLayout root, Blocks blocks, Habits habits, Block existing, Runnable done) {
        ScrollView scroll = new ScrollView(a); LinearLayout form = new LinearLayout(a); form.setOrientation(LinearLayout.VERTICAL); form.setClipChildren(false); form.setClipToPadding(false);
        scroll.addView(form); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean held = existing != null && blocks.heldByLock(existing);
        Map<String, String> names = names(a);
        LinkedHashSet<String> apps = new LinkedHashSet<>(existing == null ? List.of() : existing.apps), chosen = new LinkedHashSet<>(existing == null ? List.of() : existing.habits);
        Block.Rule[] rule = {existing == null ? Block.Rule.ALL : existing.rule}; Block.Style[] style = {existing == null ? Block.Style.DAY : existing.style};

        form.addView(label(ink, "Apps", false));
        TextView appList = ink.text("", 17, ink.ink, ink.casual); form.addView(appList);
        Button pick = ink.link("Choose apps", () -> {}); form.addView(pick);

        form.addView(label(ink, "Habits", true));
        LinearLayout habitPanel = panel(a, ink); form.addView(habitPanel);

        form.addView(label(ink, "How it opens", true));
        LinearLayout stylePanel = panel(a, ink); form.addView(stylePanel);
        TextView ruleLabel = label(ink, "Opens when", true); form.addView(ruleLabel);
        LinearLayout rulePanel = panel(a, ink); form.addView(rulePanel);
        LinearLayout needRow = numberRow(a, ink, existing != null && existing.rule == Block.Rule.SOME ? existing.need : 2, "Need"); EditText need = (EditText) needRow.getChildAt(0); TextView needOf = (TextView) needRow.getChildAt(1);

        LinearLayout minutesRow = numberRow(a, ink, existing == null ? Block.DEFAULT_MINUTES : existing.minutes, "Minutes per unlock"); EditText minutes = (EditText) minutesRow.getChildAt(0);
        ((TextView) minutesRow.getChildAt(1)).setText("min per habit done");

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
                boolean never = Blocks.selfDefeating(shape, h); if (never) chosen.remove(h.id);
                boolean on = chosen.contains(h.id);
                habitPanel.addView(choice(a, ink, h.name, on, never ? "Times a blocked app" : h.kind == Habit.Kind.MANUAL ? "" : h.targetText(), !never, () -> {
                    if (!chosen.remove(h.id)) chosen.add(h.id); render[0].run();
                }));
            }
            int m = Math.max(1, chosen.size()); boolean day = style[0] == Block.Style.DAY;
            ruleLabel.setVisibility(day ? View.VISIBLE : View.GONE); rulePanel.setVisibility(day ? View.VISIBLE : View.GONE);
            rulePanel.removeAllViews();
            rulePanel.addView(choice(a, ink, "All of them are done", rule[0] == Block.Rule.ALL, "", true, () -> { rule[0] = Block.Rule.ALL; render[0].run(); }));
            rulePanel.addView(choice(a, ink, "Any one is done", rule[0] == Block.Rule.ONE, "", true, () -> { rule[0] = Block.Rule.ONE; render[0].run(); }));
            rulePanel.addView(choice(a, ink, "Some are done", rule[0] == Block.Rule.SOME, "", true, () -> { rule[0] = Block.Rule.SOME; render[0].run(); }));
            if (rule[0] == Block.Rule.SOME) { needOf.setText("of " + m + " habits"); rulePanel.addView(needRow); }
            stylePanel.removeAllViews();
            stylePanel.addView(choice(a, ink, "For the rest of the day", day, "", true, () -> { style[0] = Block.Style.DAY; render[0].run(); }));
            stylePanel.addView(choice(a, ink, "A few minutes per habit", !day, "", true, () -> { style[0] = Block.Style.TIMED; render[0].run(); }));
            if (!day) {
                stylePanel.addView(minutesRow);
                TextView note = ink.text("Each habit done banks one unlock, once a day. It never opens for the whole day; use an unlock from the block screen when you want it.", 15, ink.soft, ink.sans);
                note.setPadding(ink.dp(10), ink.dp(2), ink.dp(10), ink.dp(8)); stylePanel.addView(note);
            }
        };
        pick.setOnClickListener(v -> pickApps(a, ink, blocks, existing, apps, render[0]));
        render[0].run();

        if (held) { TextView why = ink.text(Blocks.LOCKED, 15, ink.soft, ink.sans); why.setPadding(0, ink.dp(18), 0, 0); form.addView(why); }

        LinearLayout actions = new LinearLayout(a); actions.setGravity(Gravity.CENTER_VERTICAL); actions.setPadding(0, ink.dp(26), 0, ink.dp(10)); actions.setClipChildren(false); actions.setClipToPadding(false);
        if (existing != null) {
            Button delete = ink.link("Delete block", () -> Ink.show(new AlertDialog.Builder(a).setTitle("Delete this block?")
                .setMessage("Its apps open freely again.").setNegativeButton("Keep", null).setPositiveButton("Delete", (d, w) -> {
                    try { blocks.delete(existing.id); Diagnostics.action("block_delete", ""); done.run(); } catch (IllegalStateException e) { Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
                }), ink));
            delete.setEnabled(!held); if (held) delete.setTextColor(ink.hint);
            actions.addView(delete, new LinearLayout.LayoutParams(0, -2, 1));
        } else actions.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        actions.addView(ink.pill(existing == null ? "Add" : "Save", true, () -> {
            try {
                int n = number(need), mins = number(minutes);
                Block b = existing == null ? Block.create(apps, chosen, rule[0], n, style[0], mins) : existing.edited(apps, chosen, rule[0], n, style[0], mins);
                blocks.save(b); Diagnostics.action(existing == null ? "block_add" : "block_edit", b.rule.name() + " " + b.style.name());
                done.run();
            } catch (IllegalArgumentException | IllegalStateException e) { Motion.reject(actions); Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show(); }
        }), new LinearLayout.LayoutParams(-2, ink.dp(52)));
        form.addView(actions);
        return () -> render[0].run();
    }

    private static int number(EditText field) { try { return Integer.parseInt(field.getText().toString().trim()); } catch (NumberFormatException e) { return 0; } }

    /** Launcher apps by package, for names. */
    private static Map<String, String> names(Activity a) { Map<String, String> out = new HashMap<>(); for (Actions.App app : Actions.installed(a)) out.putIfAbsent(app.packageName(), app.label()); return out; }

    /** The launcher's app list, several at a time; apps already in another block aren't offered (an app belongs to one block). */
    private static void pickApps(Activity a, Ink ink, Blocks blocks, Block existing, Set<String> apps, Runnable after) {
        List<Actions.App> offered = new ArrayList<>(); Set<String> seen = new HashSet<>();
        for (Actions.App app : Actions.installed(a)) {
            Block other = blocks.blockFor(app.packageName());
            if (BlockWatch.never(a, app.packageName())) continue; // Phone, emergency, Settings, Still: never blocked.
            if ((other == null || (existing != null && other.id.equals(existing.id))) && seen.add(app.packageName())) offered.add(app);
        }
        String[] labels = new String[offered.size()]; boolean[] on = new boolean[offered.size()];
        for (int i = 0; i < labels.length; i++) { labels[i] = offered.get(i).label(); on[i] = apps.contains(offered.get(i).packageName()); }
        Ink.show(new AlertDialog.Builder(a).setTitle("Which apps?").setMultiChoiceItems(labels, on, (d, i, checked) -> on[i] = checked)
            .setNegativeButton("Cancel", null).setPositiveButton("Done", (d, w) -> {
                apps.clear(); for (int i = 0; i < on.length; i++) if (on[i]) apps.add(offered.get(i).packageName()); after.run();
            }), ink);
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
