package dev.still.launcher;

import android.app.Activity;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Settings › Dictation › Vocabulary: the words dictation should spell your way ({@link Vocabulary}). At the top, a
 * small form: the word, and what it sounds like when it comes out wrong ("tail scale, tales"), then Add. Under it,
 * your words in a wash panel, each with its "sounds like" line and a Remove link; tap one to change it in the form.
 * With more than {@link #FIND_FROM} words a search field filters the list.
 */
final class VocabularyPage {
    private VocabularyPage() {}
    static final int FIND_FROM = 8;

    static void build(Activity a, Ink ink, ScrollView scroll, LinearLayout content) {
        TextView intro = ink.text("Names and words to spell your way. Add what each one sounds like when dictation gets it wrong, and it’s fixed as you dictate, with or without tidying up. Tap a word to change it.", 15, ink.soft, ink.sans);
        intro.setPadding(0, ink.dp(4), 0, ink.dp(4)); content.addView(intro);

        TextView formTitle = ink.text("Add a word", 20, ink.ink, ink.casual); formTitle.setPadding(0, ink.dp(22), 0, ink.dp(8)); formTitle.setAccessibilityHeading(true); content.addView(formTitle);
        EditText term = ink.field("A name or word, like Tailscale", false); term.setSingleLine(true);
        term.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); term.setTypeface(ink.sans);
        term.setImeOptions(EditorInfo.IME_ACTION_NEXT); term.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Vocabulary.MAX_LENGTH)});
        content.addView(term);
        EditText sounds = ink.field("Sounds like… tail scale, tales", false); sounds.setSingleLine(true);
        sounds.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); sounds.setTypeface(ink.sans);
        sounds.setImeOptions(EditorInfo.IME_ACTION_DONE); sounds.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Vocabulary.MAX_ALIASES * (Vocabulary.MAX_LENGTH + 2))});
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = ink.dp(10); content.addView(sounds, sl);
        TextView note = ink.text("Optional. Separate them with commas; up to " + Vocabulary.MAX_ALIASES + ".", 14, ink.soft, ink.sans); note.setPadding(0, ink.dp(6), 0, 0); content.addView(note);

        LinearLayout actions = new LinearLayout(a); actions.setGravity(Gravity.CENTER_VERTICAL); actions.setPadding(0, ink.dp(10), 0, ink.dp(4)); actions.setClipChildren(false); actions.setClipToPadding(false);
        content.addView(actions);

        TextView listTitle = ink.text("Your words", 20, ink.ink, ink.casual); listTitle.setPadding(0, ink.dp(26), 0, ink.dp(8)); listTitle.setAccessibilityHeading(true); content.addView(listTitle);
        EditText find = ink.search("Find a word"); content.addView(find);
        LinearLayout list = new LinearLayout(a); list.setOrientation(LinearLayout.VERTICAL); list.setPadding(ink.dp(18), ink.dp(8), ink.dp(12), ink.dp(8));
        list.setBackground(ink.shape(ink.wash, 24, false));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2); ll.topMargin = ink.dp(10); content.addView(list, ll);

        String[] editing = {null}; // The term being changed in the form, or null when adding.
        Runnable[] render = new Runnable[1], formMode = new Runnable[1];
        Runnable clearForm = () -> { editing[0] = null; term.setText(""); sounds.setText(""); formMode[0].run(); };
        Runnable save = () -> {
            String word = term.getText().toString().trim();
            if (word.isEmpty()) { term.requestFocus(); return; }
            List<String> aliases = new ArrayList<>();
            for (String s : sounds.getText().toString().split(",")) if (!s.isBlank()) aliases.add(s);
            List<Vocabulary.Entry> entries = new ArrayList<>(Vocabulary.entries(a)); int at = -1;
            for (int i = 0; i < entries.size(); i++) { // The one being changed, or the same word typed again: replaced where it stands.
                String t = entries.get(i).term;
                if (t.equals(editing[0]) || t.equalsIgnoreCase(Vocabulary.normalize(List.of(new Vocabulary.Entry(word))).get(0).term)) { if (at < 0) at = i; entries.remove(i--); }
            }
            Vocabulary.Entry entry = new Vocabulary.Entry(word, aliases);
            if (at < 0 && entries.size() >= Vocabulary.MAX_TERMS) { Toast.makeText(a, "That’s " + Vocabulary.MAX_TERMS + " words. Remove one to add another.", Toast.LENGTH_SHORT).show(); return; }
            entries.add(at < 0 ? 0 : at, entry); // New words go first, where you'll see them.
            Vocabulary.save(a, entries);
            Diagnostics.action("vocabulary_" + (editing[0] == null ? "add" : "change"), aliases.size() + " aliases");
            clearForm.run(); render[0].run();
            term.clearFocus(); sounds.clearFocus();
            android.view.inputmethod.InputMethodManager imm = a.getSystemService(android.view.inputmethod.InputMethodManager.class); if (imm != null) imm.hideSoftInputFromWindow(term.getWindowToken(), 0);
        };
        Button add = ink.pill("Add", true, save);
        Button cancel = ink.link("Cancel", () -> { clearForm.run(); term.clearFocus(); sounds.clearFocus(); }); cancel.setPadding(ink.dp(18), 0, ink.dp(12), 0);
        actions.addView(add, new LinearLayout.LayoutParams(-2, ink.dp(52))); actions.addView(cancel);
        formMode[0] = () -> {
            boolean changing = editing[0] != null;
            formTitle.setText(changing ? "Change “" + editing[0] + "”" : "Add a word"); add.setText(changing ? "Save" : "Add");
            cancel.setVisibility(changing ? View.VISIBLE : View.GONE);
        };
        formMode[0].run();
        sounds.setOnEditorActionListener((v, id, e) -> { if (id == EditorInfo.IME_ACTION_DONE) { save.run(); return true; } return false; });

        render[0] = () -> {
            List<Vocabulary.Entry> entries = Vocabulary.entries(a);
            find.setVisibility(entries.size() > FIND_FROM ? View.VISIBLE : View.GONE);
            String filter = entries.size() > FIND_FROM ? find.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
            list.removeAllViews();
            if (entries.isEmpty()) {
                TextView none = ink.text("None yet. Add the names you say most: people, places, apps.", 15, ink.soft, ink.sans); none.setPadding(0, ink.dp(8), 0, ink.dp(8)); list.addView(none);
                return;
            }
            int shown = 0;
            for (Vocabulary.Entry entry : entries) {
                if (!filter.isEmpty() && !(entry.term + " " + String.join(" ", entry.aliases)).toLowerCase(Locale.ROOT).contains(filter)) continue;
                shown++;
                LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setMinimumHeight(ink.dp(60));
                LinearLayout words = new LinearLayout(a); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(0, ink.dp(8), 0, ink.dp(8));
                TextView name = ink.text(entry.term, 20, ink.ink, ink.casual); name.setSingleLine(true); name.setEllipsize(android.text.TextUtils.TruncateAt.END); words.addView(name);
                if (!entry.aliases.isEmpty()) {
                    TextView like = ink.text("sounds like " + String.join(", ", entry.aliases), 14, ink.soft, ink.sans);
                    like.setMaxLines(2); like.setEllipsize(android.text.TextUtils.TruncateAt.END); like.setPadding(0, ink.dp(2), 0, 0); words.addView(like);
                }
                row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                Button remove = ink.link("Remove", () -> {
                    List<Vocabulary.Entry> now = new ArrayList<>(Vocabulary.entries(a)); now.removeIf(x -> x.term.equals(entry.term)); Vocabulary.save(a, now);
                    if (entry.term.equals(editing[0])) clearForm.run();
                    Diagnostics.action("vocabulary_remove", ""); render[0].run();
                });
                remove.setPadding(ink.dp(12), 0, ink.dp(6), 0); remove.setContentDescription("Remove " + entry.term); row.addView(remove);
                ripple(a, words);
                words.setContentDescription(entry.term + (entry.aliases.isEmpty() ? "" : ", sounds like " + String.join(", ", entry.aliases)) + ". Change");
                words.setOnClickListener(v -> {
                    editing[0] = entry.term; term.setText(entry.term); sounds.setText(String.join(", ", entry.aliases)); formMode[0].run();
                    scroll.smoothScrollTo(0, 0); sounds.requestFocus(); sounds.setSelection(sounds.length());
                    android.view.inputmethod.InputMethodManager imm = a.getSystemService(android.view.inputmethod.InputMethodManager.class); if (imm != null) imm.showSoftInput(sounds, 0);
                });
                list.addView(row);
            }
            if (shown == 0) { TextView none = ink.text("No matching words.", 15, ink.soft, ink.sans); none.setPadding(0, ink.dp(8), 0, ink.dp(8)); list.addView(none); }
        };
        render[0].run();
        find.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int x, int y, int z) {} public void onTextChanged(CharSequence s, int x, int y, int z) { render[0].run(); } public void afterTextChanged(Editable e) {}
        });
    }

    /** The plain system ripple, as links have (DESIGN.md: Link). */
    private static void ripple(Activity a, View view) {
        android.util.TypedValue value = new android.util.TypedValue(); a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        view.setBackgroundResource(value.resourceId);
    }
}
