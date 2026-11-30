---
# still-qv5m
title: Bank warning where Still asks for accessibility
status: completed
type: task
priority: normal
created_at: 2026-11-30T11:42:26Z
updated_at: 2026-11-30T12:07:56Z
parent: still-0gdm
---

One line wherever Still sends Pedro to Settings > Accessibility: some bank apps (Nubank) won't open while this is on. Optionally a Still button that switches the service off (disableSelf). See docs/notes/2026-11-30-why-banks-flag-still.md, proposal 3.

## Checklist

- [x] Bank warning in the disclosure itself
- [x] Quiet bank line where the switch shows as on: Settings › Dictation, Blocked apps
- [x] One tap to Android's accessibility settings
- [x] Switch it off via `disableSelf()`, behaviour checked on the emulator
- [x] Light and dark screenshots checked by eye

## Summary of Changes

Wherever Still shows its accessibility switch as on (Settings › Dictation › Dictate in any app; Habits › Blocked apps when it has blocks), one soft line: "Some bank apps, like Nubank, refuse to open while Still’s accessibility switch is on." with **Switch it off** and **Accessibility settings**. Switch it off calls `disableSelf()` on the connected service (a static weak reference added to `DictateService`); on the API 36 emulator `enabled_accessibility_services` empties immediately and the panel redraws as off (after 350 ms). If the service isn't bound, it opens Android's settings instead. The Dictation panel's old "Turn off in Android settings" (pebble on, no blocks) is replaced by the bank note's links. Diagnostics `accessibility_switch_off`. The disclosure (still-9qem) carries the same warning.
