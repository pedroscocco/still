---
# still-qa1o
title: Opening an app from the shortcut sheet shows the keyboard over bare home for a frame
status: todo
type: bug
created_at: 2026-11-21T12:03:19Z
updated_at: 2026-11-21T12:03:19Z
---

Found while checking still-17i2. Tapping a shortcut calls closeNow() and launch() rebuilds home, so for a frame or two (seen in a 3x slow emulator recording) the keyboard sits over home without the sheet before the app's window covers it. Consider keeping the sheet in place under the opening app and removing it once covered, without breaking the block screen path. Check with scripts/motion-check.py --record --slow 3.
