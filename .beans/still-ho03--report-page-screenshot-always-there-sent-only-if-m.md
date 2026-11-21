---
# still-ho03
title: 'Report page: screenshot always there, sent only if marked; drop the kind picker'
status: completed
type: bug
priority: normal
created_at: 2026-11-21T15:00:58Z
updated_at: 2026-11-21T15:13:52Z
---

Phone report d431c780-8563-4f04-bee2-ea96a5059555 (0.9.7): show the screenshot on the report page always, but only send it if he taps it and marks it up. Remove the Bug/kind dropdown entirely; he says what he wants in the text.

## Checklist

- [x] Screenshot always shown as a thumbnail; picture toggle removed
- [x] Send only when marked (screen + marked); unmarked or cleared sends no image; Clear added; strokes must start on the image
- [x] Kind picker removed; phone sends kind "report"; backend defaults a missing kind to "report", old kinds still accepted
- [x] Keyboard: up on open, down while marking, back after Done/Back, down while dictating
- [x] Expand/collapse as one motion (traced, slow-motion, animations-off checked)
- [x] smoke-report.py updated and passing
- [x] What's new entry + screenshot
- [x] DESIGN.md, PRODUCT.md, docs/implementation.md
- [x] Validations: assembleDebug, lintDebug, unit tests, backend tests

## Summary of Changes

- `ReportDialog`: the screenshot is always a thumbnail under the note, captioned "Screenshot / Tap to mark it up. Only sent if marked." or "Marked · will be sent / Tap to change it or clear the marks." The kind chip, its popup and the picture toggle are gone (and the unused `ic_shot`/`ic_chevron_down` drawables). Markup gains Clear; a touch that starts beside the letterboxed image no longer counts as a mark. When marked, the report carries both `screenshot` (screen.jpg) and `annotated` (marked.jpg); otherwise no image. `kind` is always `"report"`.
- Motion: before, the page faded to empty paper and the markup faded in. Now the screenshot itself grows from the thumbnail to the page (and back) on the root's overlay, 300 ms decelerating, while the words/tools crossfade. Only the note column makes room for the keyboard, so the open screenshot never moves with the keyboard; folding back reserves the keyboard's last height so the thumbnail lands once while the keyboard rises. Traced as `shot_top/bottom/left` and `keyboard_top`.
- Debug-only `--ez debugReport true` opens the report without a shake (small additive change in MainActivity).
- Backend: `kind` optional, defaults to `report`; old kinds still valid. Tests cover both. `inspect.mjs` needed no change (prints stored JSON; new reports read `"kind": "report"`).
- `scripts/smoke-report.py`: marked report → images `[screen, marked]`; marked-then-cleared plus a tap beside the image → images `[]`.
- What's new 0.9.8 entry with `report-screenshot-only-if-marked.jpg`; docs updated.
