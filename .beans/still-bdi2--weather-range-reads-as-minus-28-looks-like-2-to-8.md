---
# still-bdi2
title: 'Weather range reads as minus: 2°–8° looks like 2 to -8'
status: completed
type: bug
priority: normal
created_at: 2026-11-21T15:00:58Z
updated_at: 2026-11-21T15:07:13Z
---

Phone report 3118b31b-ae03-4340-bca4-c74385335019 (0.9.7): home weather line '8° Partly cloudy · 2°–8°' — the en dash after the degree sign reads like a minus. Make the low/high unambiguous.

## Checklist

- [x] Range reads "2° to 8°" (no dash beside a degree sign)
- [x] Negatives use U+2212 everywhere temperatures appear; checked in the mono face (digit-wide, clearly a minus)
- [x] Screen-reader description: "8 degrees, partly cloudy. Low 2 degrees, high 8 degrees."
- [x] Lines cached by 0.9.7 are rewritten on read
- [x] Fits one line at 1080 px, default and 1.15× font; larger sizes tighten, then put the range on its own line
- [x] Unit tests (negatives, zero, both negative, speech, cache upgrade, fitting)
- [x] Checked by eye on the emulator, light and dark
- [x] What's new entry with screenshot; DESIGN.md updated
- [x] Validations run

## Summary of Changes

- `Weather.line/range/temp`: home line is now "8°  Partly cloudy  ·  2° to 8°"; negatives use a true minus (U+2212), which Recursive Mono draws digit-wide, e.g. "−3°  Snow  ·  −5° to −1°". Chose "to" over arrows or "low/high" because it is plain language like the rest of home, one character longer than the dash, and needs no new glyphs.
- `Weather.upgrade` rewrites lines cached in the old "2°–8°" / "-3°" form, so the old look doesn't linger for up to 3 hours after updating.
- `Weather.spoken` provides the content description ("minus 3 degrees, snow. Low minus 5 degrees, high minus 1 degree.").
- `Weather.fit` + `MainActivity.fitWeather`: if the line is too wide (large font sizes, long negative lines), the double spaces tighten first, and then the range moves to its own line, never splitting mid-phrase.
- `WeatherTest` (6 tests), What's new entry `0.9.8-weather-range` with `weather-low-to-high.jpg`, DESIGN.md data line.
- No motion was added or changed.
