---
# still-8pb9
title: Typing suggests matching apps
status: completed
type: feature
priority: normal
created_at: 2026-11-20T08:35:42Z
updated_at: 2026-11-20T08:43:28Z
---

Phone report 084e652f-4315-407d-b8bd-1e766ef5e4fb. In the typed composer, show ~3 apps whose name matches what's typed (prefix or anywhere in the name, e.g. 'castle' finds the Castle climbing app). Tap to open.

## Checklist

- [x] Matching and ranking in `AppMatch` (prefix, word start, anywhere; case and accents ignored; recent first)
- [x] Composer pills show the app's name only, through `launch` (block gate)
- [x] Recently opened apps remembered on launch
- [x] Unit tests (`AppMatchTest`)
- [x] Verified on emulator (own AVD, port 5562)
- [x] What's new entry + screenshot
- [x] Docs (implementation.md, DESIGN.md), smoke check updated
- [x] Validations

## Summary of Changes

The composer already had a basic "Open <app>" suggestion row; it's now what the report asked for. New `AppMatch` ranks the cached app list (no PackageManager per keystroke): name prefix, then word start ("castle" → "Climbing Castle"), then mid-word (2+ letters), with a last try ignoring spaces ("whats app" → WhatsApp). Case and accents are ignored and a leading "open " is dropped. Among equals, the last 20 apps launched from Still (prefs `app_recent`, recorded in `MainActivity.launch`) come first. Pills show just the name (single line, ellipsized), max three, hidden when empty or no match; tapping goes through `launch` so blocks apply. Go and the send pebble are untouched. `Actions.match` removed. MainActivity edits: 3 lines in `assistant()` and 1 in `launch()`.

Validation: `node --test` 25/25 pass; `assembleDebug lintDebug` pass; all JVM unit tests pass (8 new); `smoke-android.py` PASS on emulator-5562 (updated its suggestion check from "Open Clock" to "Clock"). Checked on the emulator: "ma" → Maps, Gmail; tapping Camera opened it; afterwards "c" put Camera first. Not tested on device: a blocked app tapped from a suggestion (same `launch` → `Blocks.gate` path as before, unchanged).
