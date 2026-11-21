---
# still-swjr
title: Vocabulary with aliases and automatic correction
status: in-progress
type: task
priority: normal
created_at: 2026-11-21T15:18:15Z
updated_at: 2026-11-21T15:20:18Z
parent: still-k0w6
---

Phase 3, task 6 (port T3 Code customWords, MIT). Plan: docs/notes/2026-11-21-voice-research.md

## Checklist
- [ ] Port T3 Code customWords.ts to pure Vocabulary.java (credit, MIT notice)
- [ ] JUnit tests: T3's cases plus our own (tail scale, no over-correction)
- [ ] Storage: entries (term + up to 8 aliases), migrate dictationVocabulary
- [ ] Apply after speech-to-text at every insertion point (composer, report, home listen, dictate anywhere)
- [ ] Apply after clean-up (in Cleanup.run)
- [ ] Clean-up prompt lists terms and aliases
- [ ] Settings › Dictation › Vocabulary subpage list editor
- [ ] Emulator check, light and dark
- [ ] What's new entry with screenshot
- [ ] Docs (implementation.md Dictation)
- [ ] Validations
