---
# still-swjr
title: Vocabulary with aliases and automatic correction
status: completed
type: task
priority: normal
created_at: 2026-11-21T15:18:15Z
updated_at: 2026-11-21T15:49:26Z
parent: still-k0w6
---

Phase 3, task 6 (port T3 Code customWords, MIT). Plan: docs/notes/2026-11-21-voice-research.md

## Checklist
- [x] Port T3 Code customWords.ts to pure Vocabulary.java (credit, MIT notice)
- [x] JUnit tests: T3's cases plus our own (tail scale, no over-correction)
- [x] Storage: entries (term + up to 8 aliases), migrate dictationVocabulary
- [x] Apply after speech-to-text at every insertion point (composer, report, home listen, dictate anywhere)
- [x] Apply after clean-up (in Cleanup.run)
- [x] Clean-up prompt lists terms and aliases
- [x] Settings › Dictation › Vocabulary subpage list editor
- [x] Emulator check, light and dark
- [x] What's new entry with screenshot
- [x] Docs (implementation.md Dictation)
- [x] Validations

## Summary of Changes
- New pure `Vocabulary.java`: a port of T3 Code's `customWords.ts` (MIT notice kept in the class comment). Entries are a term plus up to 8 aliases (at most 100 terms). Exact aliases and terms match first, then fuzzy 1–4-word windows (edit distance with a Soundex boost, threshold 0.18), keeping case and possessives. Keys under 4 characters match only exactly.
- Still's additions against over-correction: the Soundex boost needs both words to have at least 5 letters and at most 25% of the letters changed (otherwise "Porto" claimed "port" and "Wispr" claimed "whisper"). A one-word title-case term never changes only the case ("Still" leaves "still" alone).
- `VocabularyTest`: T3's alias and boundary sentence (Latin, CJK, possessives, C#) and its fuzzy/alias cases, plus Still's own tests: tail scale → Tailscale, common words untouched, near misses, migration, JSON, the prompt. The same T3 sentence was checked on the emulator through `debugDictation`, because Android's ICU regex differs from the JVM's: it rejects `UNICODE_CHARACTER_CLASS`, which is now replaced with `\p{Z}`.
- Storage: JSON in the `dictationWords` pref. The first read migrates `dictationVocabulary` into terms without aliases; the old key is left in place.
- Hooks, one `Vocabulary.apply(context, text)` line each, right after speech-to-text: `MainActivity.insertDictation` (composer, including the home "type instead" fill and the "Also heard" offer), `MainActivity.sendHeard` (home listen), `ReportDialog.insertDictation` (report) and `DictateService.confirm` (dictate anywhere). After clean-up it runs once, inside `Cleanup.run`, on the accepted model text.
- Clean-up prompt: lists each term with "may be heard as: …" aliases and tells the model to write the term for an alias or a sound-alike. The anti-answer rules and the length guard are unchanged. `Cleanup.vocabulary()` and `MAX_VOCABULARY` are removed.
- Settings › Dictation: the 600-character text box is replaced by a "Vocabulary" link to its own page (`VocabularyPage.java`). The page has an add form (word, "Sounds like…"), the list in a wash panel with Remove, tap-to-change, and a search field past 8 words. Checked by eye on the emulator in light and dark, including migration, add, change and remove.
- What's new entry 0.10.0 with `dictation-vocabulary.jpg`; implementation.md updated.
