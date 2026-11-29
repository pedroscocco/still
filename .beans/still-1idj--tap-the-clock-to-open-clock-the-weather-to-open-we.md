---
# still-1idj
title: Tap the clock to open Clock, the weather to open Weather
status: completed
type: feature
priority: normal
created_at: 2026-11-29T00:39:30Z
updated_at: 2026-11-29T00:52:29Z
---

Report 0e34cf65 (0.10.8): tapping the home clock should open the clock app and tapping the weather line should open the weather app. Pedro's phone has Google Clock (com.google.android.deskclock) and Pixel Weather (com.google.android.apps.weather).

- [x] Clock tap → default clock app (AlarmClock.ACTION_SHOW_ALARMS, fallbacks)
- [x] Weather tap → Pixel Weather if installed, fallbacks
- [x] Press feedback, respects blocks
- [x] What's new

## Summary of Changes

- `HomeTaps` picks what home's clock and weather line open. Clock: `AlarmClock.ACTION_SHOW_ALARMS` when a single app answers it, else Google Clock, AOSP DeskClock or Samsung Clock, else nothing. Weather: Pixel Weather, then other common weather apps, then Yr's web forecast for the weather's place (Weather now stores the rounded lat/lon with the line), else nothing. Unit-tested in `HomeTapsTest`.
- MainActivity: clock and weather go through the block gate (`Blocks.gate`), log `launch_app … (home clock|weather)` and count toward recent apps. Paper ripple 12dp past the gutter, 48dp+ target with no layout change (padding offset by negative margins), hold still opens Settings, swipe-up still opens shortcuts, TalkBack actions "Open Clock" / "Open Weather". An empty weather line isn't tappable.
- Manifest queries `SHOW_ALARMS`. What's new 0.10.9 entry with screenshot, DESIGN.md "Clock and weather", docs/implementation.md "Home and weather".
- Not tested on the emulator: a blocked clock/weather app (same gate call as every launch), an installed weather app (none on the emulator).
