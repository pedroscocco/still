---
# still-q1e6
title: Step count higher than my Pixel Watch shows
status: todo
type: bug
created_at: 2026-11-21T09:45:58Z
updated_at: 2026-11-21T09:45:58Z
parent: still-v7dn
---

Phone report 1ca5ff52-b289-4f0f-9f0d-d11cbbdc34aa (0.9.5): Still's steps habit said ~9,000 while the Pixel Watch said ~7,000. HealthSource already uses Health Connect's STEPS_COUNT_TOTAL aggregate since local midnight; Habits.report keeps the day's maximum. Find the cause (likely several step sources merged by Health Connect's priority, e.g. phone sensor plus Fitbit/Pixel Watch) and fix it.
