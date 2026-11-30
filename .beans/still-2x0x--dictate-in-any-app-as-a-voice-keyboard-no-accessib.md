---
# still-2x0x
title: Dictate in any app as a voice keyboard (no accessibility)
status: completed
type: feature
priority: normal
created_at: 2026-11-30T11:42:26Z
updated_at: 2026-11-30T13:06:59Z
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
- [x] Emulator test: Messages/EditText app, Chrome address bar, password field
- [x] Screenshots light and dark
- [x] check-motion on the panel and its animations
- [x] What's new entry (0.11.0) with screenshot
- [x] docs/implementation.md, DESIGN.md
- [x] Validation: backend tests, assembleDebug, lintDebug, compilePlayJavaWithJavac

## Summary of Changes

- `VoiceKeyboard` (InputMethodService, "Still voice"): fixed-height paper panel with T (back to your keyboard, hold for the picker), the big wave (stop while listening; hold stop for a voice sample), ⌫ (X while listening), the field's Enter word for single-line fields. Reuses `Listen` (Silero, gain, whole-clip final, Better transcription tier), `Vocabulary`, `Cleanup` (dictated words only), `LastTake` (new surface `keyboard`, also accepted by the companion's `backend/samples.mjs`).
- Live words as composing text, final text committed once; one character either side of the cursor read only for spacing; words never land in a field other than the one spoken for.
- Refuses password variations, `IME_FLAG_NO_PERSONALIZED_LEARNING`, PIN/password/card-code hints (EN/PT) and non-text fields.
- `MicActivity` asks for the microphone on the keyboard's behalf.
- Settings › Dictation › Voice keyboard (above the pebble, recommended, mentions banks); the accessibility rows are untouched. Small additive change in `DictateService.check`: the pebble hides while Still's keyboard is up.
- Tests: `VoiceKeyboardTest` (8), `scripts/smoke-voice-keyboard.py` (Messages, Chrome address bar, Chrome password box). check-motion on the swap, words fade and Remove animations; fixed a two-driver scale jump and a double crossfade.
- What's new 0.11.0 entry with `voice-keyboard.jpg`; docs/implementation.md (#voice-keyboard), DESIGN.md, README.
