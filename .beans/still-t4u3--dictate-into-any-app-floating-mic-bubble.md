---
# still-t4u3
title: 'Dictate into any app: floating mic bubble'
status: completed
type: feature
priority: normal
created_at: 2026-11-15T20:24:38Z
updated_at: 2026-11-15T20:48:14Z
---

Pedro: like Wispr Flow's Android app — a floating icon over every app; talk and the text goes into whatever text box is focused. Reuses Still's dictation (and the LLM clean-up once ready).

## Checklist

- [x] Research Wispr Flow / accessibility vs IME / restricted settings; choose approach (docs/implementation.md#dictate-anywhere)
- [x] AccessibilityService with minimal events/flags; bubble only on focused editable, non-password fields
- [x] Bubble: ink pebble, listening and transcribing states, draggable, snaps to edge, remembers position
- [x] Insert at cursor via ACTION_SET_TEXT, clipboard + ACTION_PASTE fallback, clipboard if the field is gone
- [x] One clean-up hook (`DictateService.cleanUp`) for the LLM pass
- [x] Settings › Dictation entry with deep link and restricted-settings help
- [x] Diagnostics without text
- [x] Emulator test: insert a transcript into another app's field
- [x] What's new entry with screenshot
- [x] Build, lint, backend tests; commit

## Summary of Changes

- `DictateService` (new): an AccessibilityService (only `typeViewFocused` and `typeWindowStateChanged`, `canRetrieveWindowContent`, nothing else) that shows a 48dp ink pebble as a `TYPE_ACCESSIBILITY_OVERLAY` while an editable, non-password field outside Still has input focus. Tap to listen (filled stop pebble that swells with the voice), tap to stop (fading pebble while transcribing), words inserted at the cursor with `ACTION_SET_TEXT` (keeping existing text and selection placement), falling back to clipboard + `ACTION_PASTE`, or the clipboard alone if the field is gone. Draggable, glides to the nearer edge, remembers side and height. Model released 90 s after the last use. Diagnostics hold package, method, length and timing only.
- Clean-up (after merging main): raw words inserted first, then `Cleanup.run` with empty field context; the tidy text replaces the raw words only if they're still exactly in place (`DictateService.tidy`/`swap`). A new dictation cancels a pending pass. Emulator-verified with a local fake.
- Settings › Dictation: "Dictate in any app" with state, Allow the microphone, Turn on/off (Accessibility settings, highlighting Still), and the restricted-settings step with an App info link. One line added to `MainActivity`.
- Manifest service + `res/xml/dictate_service.xml` + `res/values/dictate_strings.xml`.
- Docs: implementation (approach and why, privacy, restricted settings), validation, README; What's new 0.7.0 entry with `dictate-anywhere.jpg`.
- Pedro's phone currently reports `ACCESS_RESTRICTED_SETTINGS: deny` for Still, so the App info › Allow restricted settings step is needed there.


## Decision
Pedro (2026-11-15): in other apps, send only the spoken words to the clean-up, never the field text.
