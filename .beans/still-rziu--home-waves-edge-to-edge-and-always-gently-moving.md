---
# still-rziu
title: 'Home waves: edge to edge and always gently moving'
status: completed
type: bug
priority: normal
created_at: 2026-11-18T16:39:29Z
updated_at: 2026-11-18T16:45:11Z
---

Phone report d63f5e9a-bb58-46ca-a221-a6f671d8e579 (0.9.0, home): Pedro wants the two ink waves above the greeting to span the full screen width, edge to edge, and to drift slowly all the time.
- [x] Waves span the full width (no side margins), both lines
- [x] Slow, constant motion while home is visible; paused when not visible / screen off (battery)
- [x] Respects reduced-motion setting
- [x] What's new entry crediting the report

## Summary of Changes
- `Ink.WaterLine`: both lines now run from the parent's left edge to its right, past the 28dp gutters, with the round caps just off screen. The echo is now edge to edge too; it keeps its position, thinner stroke and ~43% alpha.
- Constant calm drift while home is in view: the swell moves at 0.12 rad/s and the echo the other way at 0.08 rad/s. Each breathes ±7% (11 s and 13 s, out of step). It ticks at ~30 fps and asks the display for 30 Hz (`setRequestedFrameRate`, API 35+). The tide on coming home, the pen draw-in, the ripple from the pebble and touch ripples all add on top of the drift.
- Lifecycle: the loop starts when the view becomes visible (`onVisibilityAggregated`) and stops on pause, screen off, leaving home or detach. With animations off it never starts.
- DESIGN.md (water line, Motion rules, Do's/Don'ts), README and the Motion.java doc describe the drift.
- What's new entry `0.9.1-home-waves` with a screenshot. versionCode 16 / versionName 0.9.1 in build.gradle.
- Emulator (Still_rziu AVD, 5556): frames 1 s apart differ 20 s after launch, with crests moving opposite ways. Edge to edge in light and dark. Each 5 s: ~147 frames while visible, 0 with the screen off, 0 with animator scale 0 (static). The touch ripple still works over the drift. The assistant-return ripple uses the same path but wasn't exercised on the emulator.
