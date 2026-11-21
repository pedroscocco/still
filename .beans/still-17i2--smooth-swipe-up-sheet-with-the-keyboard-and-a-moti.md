---
# still-17i2
title: Smooth swipe-up sheet with the keyboard, and a motion-check skill
status: todo
type: bug
created_at: 2026-11-21T11:33:08Z
updated_at: 2026-11-21T11:33:08Z
---

Pedro's screen recording (2026-11-21, 0.9.6): opening the swipe-up sheet is jittery. Coordinator's frame analysis: the sheet rises and decelerates (quarter-res y 562→473 over ~100 ms), then the keyboard inset kicks in and the sheet accelerates again (473→430→374→337) before settling: two motions stitched with a velocity jump. Also build a reusable skill to record and check animations so every future change is verified.
