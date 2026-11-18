---
# still-14n2
title: 'Blocks: only in certain places'
status: completed
type: task
priority: normal
tags:
    - phase-2
created_at: 2026-11-18T11:04:58Z
updated_at: 2026-11-18T13:17:58Z
parent: still-v7dn
blocked_by:
    - still-ti34
---

- [x] Geofenced blocks (home, work): at any of the places, or only away from all of them
- [x] "Use where I am now" plus a name (150 m, or 1.5× accuracy); no map
- [x] Framework LocationManager only, no Play services; checked lazily when a blocked app is opened, fix cached 3 min
- [x] Unsure (no fix, approximate accuracy straddling the edge) applies; block screen says "Checking where you are…"
- [x] Calm permission explanation before asking (precise location)
- [x] Lock: adding a place, at↔away, removing/shrinking an "at" place, adding/growing an "away" place are refused
- [x] Emulator: place set with `adb emu geo fix`; "away from Home" opened at home, blocked ~5 km away

## Summary of Changes

Shared work for still-73pk, still-14n2 and still-e757: one `BlockWhen` model on `Block.when` (hours, places, devices, combined with AND), evaluated in one place (`Blocks.status`), so the launcher gate, the block screen and BlockWatch all obey it. Unsure (no fix, no permission) counts as applying. Lock snapshot carries `when`; `BlockWhen.loosens` refuses anything that applies less often. UI: "When it applies" panel on the block edit page (`BlockWhenForm`), a mono line on the block list and block screen. Docs: docs/implementation.md (Blocks › When it applies), DESIGN.md. What's new: 0.9.0-block-when with block-when.jpg. Validation: assembleDebug, lintDebug, testDebugUnitTest (79 tests) and backend tests (16) pass. MainActivity: one line forwarding permission results to `BlockWhenForm.permissionResult`.

Decision: no geofencing. Framework geofences (`addProximityAlert`) keep location running and need background location to fire behind other apps; a lazy check when an app opens is all a block needs. Each check asks fused, GPS and network at once (first answer wins), since the emulator's fused provider never turns GPS on. Not covered: arriving at a place while an app stays open (noticed on its next opening).
