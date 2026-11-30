---
# still-9qem
title: 'Play: in-app accessibility disclosure'
status: completed
type: task
priority: normal
created_at: 2026-11-30T11:46:12Z
updated_at: 2026-11-30T12:07:56Z
parent: still-0gdm
---

Play's AccessibilityService policy requires an in-app prominent disclosure with affirmative consent (separate from other disclosures) before Still sends the person to Settings › Accessibility, plus a video of it for the Play Console declaration. Copy and placement in docs/play/permission-declarations.md. Both builds. What's new entry; check by eye and with check-motion; record the declaration video on the emulator.

## Checklist

- [x] Disclosure dialog in Still's style (`AccessibilityDisclosure`, `Ink.show`), copy from permission-declarations.md tightened
- [x] Shown before every path that opens Android's accessibility settings while the switch is off (Dictation panel, Catch them everywhere, block form)
- [x] No thanks changes nothing; Agree runs the caller's choice and opens settings
- [x] Checked by eye on the emulator, light and dark
- [x] check-motion on the dialog's open
- [x] Declaration video recorded (emulator, debug build)
- [x] What's new entry (0.11.0) with screenshot
- [x] docs/implementation.md, docs/play/permission-declarations.md, docs/play/README.md, DESIGN.md updated

## Summary of Changes

New `AccessibilityDisclosure.java`: Still's own dialog ("Still’s accessibility switch", No thanks / Agree) shown every time before Still opens Android's accessibility settings while the switch is off. `DictateService.openSettings` became `showSettings` (no check), and all three turn-on paths (Settings › Dictation's Turn on in Android settings, Blocked apps' Catch them everywhere, the block form's Turn on the accessibility switch) now go through the disclosure; the pebble/blocks-only preference is written only on Agree. Diagnostics `accessibility_disclosure` agree/no_thanks. Same in both builds. Verified on API 36 emulator: No thanks leaves prefs and screen unchanged; Agree opens Accessibility settings at Still's entry. Video of the flow kept outside Git (scratchpad; Pedro uploads it unlisted for the Play declaration). The dialog uses the stock system dialog animation, unchanged.
