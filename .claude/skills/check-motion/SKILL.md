---
name: check-motion
description: "Record and check an animation in Still frame by frame before reporting it done: track an edge per frame, plot position and speed, and flag double motions, re-accelerations, stalls, jumps and dropped frames. Use whenever you add or touch anything that moves (sheets, pages, presses, the keyboard riding a view), and when Pedro sends a screen recording of something that feels janky."
user-invocable: true
argument-hint: "[video.mp4 | what to record]"
---

# Check motion

Still's motion is part of the reward for doing hard things (PRODUCT.md principles 6 and 7), so every animation is
recorded and checked, not reasoned about. This skill is plain instructions plus one script,
`scripts/motion-check.py` (Python 3.9+, ffmpeg/ffprobe, no packages), so any agent (Claude, Codex, a human) can follow it.

## What "pleasant" means here

From DESIGN.md › Motion:

- **Everything ends in stillness.** A motion explains a state change, then rests. Nothing settles and then moves again.
- **Decelerate in, accelerate out.** Arrivals slow to rest (factor 2); exits speed up as they leave.
- **One continuous motion.** Speed rises (or starts at the finger's speed) and falls once. Two speed peaks mean two
  motions stitched together: the 0.9.6 shortcut sheet settled, then the keyboard inset lifted it again.
- **The finger hands over, it doesn't hand off.** When a finger lets go, the animation carries on at the finger's speed:
  no repeated frame, no pause, no jump in speed at release.
- **No double moves.** Two things that arrive together (a sheet and the keyboard) are planned as one: the moving view
  goes once to where it will finally rest.
- **Remove animations is respected.** With animator duration scale 0, it simply appears in its final state.

## Three ways to get the curve

Use at least the trace (exact) plus a video (what the eye sees). They share the same analysis.

1. **Trace (preferred, deterministic).** Debug builds can log the exact values the app drew at every vsync:
   `Motion.trace(view, names, suppliers)` logs `name frameTimeNanos value` under tag `StillMotion`, read just before
   each frame is drawn. It is off unless you run `adb shell setprop log.tag.StillMotion DEBUG`, and compiled out of
   release builds. It measures the *curve*, independent of how well the emulator records video. `ShortcutSheet` traces
   `sheet_top` and `keyboard_top`; add your own trace for the view you're changing (remove nothing that exists).
2. **Video.** `adb shell screenrecord` on your emulator, or a recording Pedro sends. The script probes one pixel column
   (`--probe x=1000`) or row (`--probe y=…`) per frame and finds the first pixel brighter (`--brighter 238`) or darker
   (`--darker N`) than a threshold, starting at `--from`. Pick a column that crosses only the moving edge.
   Emulator recordings are coarse (often 20–30 fps, irregular); judge shape, not frame pacing, from them.
3. **Slow motion (`--slow 5`).** Sets all three animation scales to 5 while recording, then divides times back.
   Still's animators and the system's keyboard animation both slow down, so even a slow emulator captures the shape
   of the curve. Frame gaps in slow mode say nothing about real-time jank; ignore them there.

Real fingers: `adb shell input swipe` usually lets go at zero speed, which hides hand-off problems. Debug builds take
`am start -n dev.still.launcher.debug/dev.still.launcher.MainActivity --es debugSwipe x,y0,y1,ms`: a steady swipe
delivered one move per frame, so the release has a real speed. Use it to test flicks (`540,1500,1100,60`), normal
swipes (`540,1500,1000,160`), slow drags (`540,1600,900,500`) and swipes down (`540,800,1300,160`).

## Recipe

Your own emulator only (AGENTS.md: your own AVD, port 5556 or above, never emulator-5554, never a personal phone):

```sh
export ANDROID_SERIAL=emulator-5560                      # yours
adb install -r -d android/app/build/outputs/apk/debug/app-debug.apk
adb shell setprop log.tag.StillMotion DEBUG
SW="am start -n dev.still.launcher.debug/dev.still.launcher.MainActivity --es debugSwipe"

# Trace + video + gfxinfo, real time:
python3 scripts/motion-check.py --record --trace \
  --do "$SW 540,1500,1000,160" --do "sleep 2" --do "input keyevent BACK" --do "sleep 1.5" \
  --probe x=1000 --from 150 --brighter 238 --out /tmp/motion --name open-back

# Trace only (fastest loop while tuning):
python3 scripts/motion-check.py --trace-only --do "$SW 540,1500,1000,160" --do "sleep 2" --do "input keyevent BACK" --do "sleep 1.5" --out /tmp/motion --name tune

# Shape in slow motion (a video you can look at):
python3 scripts/motion-check.py --record --slow 5 --do "input swipe 540 1500 540 900 150" --do "sleep 4" \
  --do "input keyevent BACK" --do "sleep 3" --probe x=1000 --from 150 --brighter 238 --out /tmp/motion --name slow

# A recording Pedro sent (private: never commit it or its frames):
python3 scripts/motion-check.py ~/path/video.mp4 --probe x=1000 --from 600 --brighter 238 --out /tmp/motion --name pedro
```

`--do` runs device shell commands in order. `--window 1.2-2.6` analyses part of a video; `--trace-file` re-analyses a
saved `NAME-trace.txt`. Keep outputs out of the repo (scratch or /tmp).

## Reading the output

The script splits each series into separate motions (at 150 ms of stillness, `--rest-ms`) and prints, per motion,
frames, duration, travel, peak speed, the number of speed peaks, the worst frame gap and every position, then flags:

| Flag | Means | Usually |
|---|---|---|
| `N speed peaks` / `re-acceleration` | slowed by 30%+ then sped up again | two motions stitched; a settle that starts slower than the finger |
| `stall` | a frame that didn't move between moving ones | an animator's first frame repeating the start value at a hand-off |
| `jump` | one frame far faster than its neighbours | a layout change applied without compensating, or a dropped frame |
| `direction flip` | moved back | an overshoot (intended only for springs) or a fight between two drivers |
| `gap N ms` | a frame took longer than `--gap-ms` (20) while moving | dropped frames: work on the UI thread at that moment |

It writes `NAME.png` (position on top, smoothed speed below, red lines at flags), `NAME-sheet.png` (every frame of the
first video motion, probe line in red), `NAME.csv`, `NAME.txt`, and with `--trace` `NAME-trace.txt`. Look at both
images yourself (open them), not only the flags. Also read the `gfxinfo` block (`dumpsys gfxinfo <pkg> framestats`,
reset before the interaction): janky frames, percentiles, and frames over 16.7 ms. The emulator is slow, so compare
before and after on the same emulator rather than against absolute numbers.

A flag on the finger's own part (the drag before release) or an expected reversal (letting go of a short pull, which
sinks back) is not a defect; say so in your report.

## Checklist before reporting done

1. Record the **before** (stash nothing: build the base commit's APK into scratch, or record first) and the **after**,
   same gestures, same emulator.
2. Trace every path you touched: open and close each way (Back, swipe down, tap outside, the action that leaves the
   screen), slow drag, normal swipe and flick, and a short pull that should sink back.
3. Every arrival: one speed peak, no stall or jump at the hand-off, ends at rest without moving again.
4. Every exit: speeds up as it leaves; a swipe-driven exit leaves at least as fast as the finger.
5. Things that move together (a view and the keyboard) are one planned motion, not one chasing the other.
6. No new frame gaps compared with before (trace and gfxinfo); note emulator-only gaps honestly.
7. Remove animations (`settings put global animator_duration_scale 0`, and the window and transition scales): it
   appears and goes at once and lands in the right place. Restore the scales to 1.
8. Look at the contact sheet and plots by eye; check the change on the emulator screen too (AGENTS.md).
9. In your report: absolute paths of the before/after plots and contact sheets, what you checked, what still flags
   and why, and what only Pedro's phone can tell (real refresh rate, his keyboard, real fingers).
