---
# still-1idj
title: Tap the clock to open Clock, the weather to open Weather
status: in-progress
type: feature
priority: normal
created_at: 2026-11-29T00:39:30Z
updated_at: 2026-11-29T00:39:55Z
---

Report 0e34cf65 (0.10.8): tapping the home clock should open the clock app and tapping the weather line should open the weather app. Pedro's phone has Google Clock (com.google.android.deskclock) and Pixel Weather (com.google.android.apps.weather).

- [ ] Clock tap → default clock app (AlarmClock.ACTION_SHOW_ALARMS, fallbacks)
- [ ] Weather tap → Pixel Weather if installed, fallbacks
- [ ] Press feedback, respects blocks
- [ ] What's new
