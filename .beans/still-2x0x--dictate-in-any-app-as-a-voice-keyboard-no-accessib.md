---
# still-2x0x
title: Dictate in any app as a voice keyboard (no accessibility)
status: in-progress
type: feature
priority: normal
created_at: 2026-11-30T11:42:26Z
updated_at: 2026-11-30T11:48:42Z
parent: still-0gdm
---

Replace the accessibility pebble with an InputMethodService voice keyboard so dictation in other apps needs no accessibility service (Nubank blocks any enabled non-Play accessibility service). Weigh the keyboard-switch friction. See docs/notes/2026-11-30-why-banks-flag-still.md, proposal 1.

## Checklist

- [x] VoiceKeyboard (InputMethodService) panel: talk, live words, stop, T back to keyboard
- [x] Reuses Listen / Transcribe / Vocabulary / Cleanup / LastTake (hold stop for a voice sample)
- [x] Live words as composing text, final text committed once
- [x] Refuses password, private (no personalized learning), sensitive-hint and non-text fields
- [x] Microphone permission through MicActivity
- [x] Settings › Dictation › Voice keyboard (steps, switch, try field); accessibility flow untouched
- [x] Unit tests (VoiceKeyboardTest)
- [ ] Emulator test: Messages/EditText app, Chrome address bar, password field
- [ ] Screenshots light and dark
- [ ] check-motion on the panel and its animations
- [ ] What's new entry (0.11.0) with screenshot
- [ ] docs/implementation.md, DESIGN.md
- [ ] Validation: backend tests, assembleDebug, lintDebug, compilePlayJavaWithJavac
