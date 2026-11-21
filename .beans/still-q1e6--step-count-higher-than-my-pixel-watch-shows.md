---
# still-q1e6
title: Step count higher than my Pixel Watch shows
status: completed
type: bug
priority: normal
created_at: 2026-11-21T09:45:58Z
updated_at: 2026-11-21T09:47:10Z
parent: still-v7dn
---

Phone report 1ca5ff52-b289-4f0f-9f0d-d11cbbdc34aa (0.9.5): Still's steps habit said ~9,000 while the Pixel Watch said ~7,000. HealthSource already uses Health Connect's STEPS_COUNT_TOTAL aggregate since local midnight; Habits.report keeps the day's maximum. Find the cause (likely several step sources merged by Health Connect's priority, e.g. phone sensor plus Fitbit/Pixel Watch) and fix it.

## Checklist

- [x] Check each candidate cause against the code
- [x] Fix: Health Connect totals replace the day's value (no stale maximum)
- [x] Diagnostic: per-app step totals logged on Health refresh
- [x] Steps habit chooses its source (All sources or one app), shown as "from Fitbit"
- [x] Unit tests for the pure logic
- [x] Emulator test with two step origins (total vs per-app filter)
- [x] What's new entry with screenshot
- [x] Docs (implementation.md, README)
- [x] Validations (assembleDebug, lintDebug, unit tests, backend tests)

## Summary of Changes

**Cause.** Still was reading the right number: Health Connect's aggregate for steps since local midnight. But that aggregate is "All sources". It de-duplicates overlapping records using the priority list, yet it still adds every listed app's steps at times when the other apps have no record. So a phone step counter (Google Fit, or the phone's own) fills the watch's gaps, and the total ends up above the Pixel Watch's number, which is Fitbit's alone. On the emulator, Fitbit at 7,000 plus 2,000 phone-only steps gave 9,009, matching the report.

I checked the other candidates:
- Time range, timezone and day boundary: correct. The range runs from local midnight of Habits.today(); answers land on the day they were asked for.
- Yesterday's backfill: written to yesterday, never today.
- Double reporting: no. Each habit gets the value once, and several step habits don't add up.
- Stale maximum: a real bug. Habits.report kept the day's highest value, so when Health Connect's total fell (late, de-duplicated data, or an app taken out of the list), Still held the higher number.

**Changes.**
- `Reporter.total` (new default method) and `Habits.report(..., exact)`. Health Connect values replace the day's value even when lower. Other sources are unchanged. This is a small additive change to the habit model.
- A STEPS habit can count one app. Its `Habit.app` holds the data origin package, and its refresh is an aggregate request with `addDataOriginsFilter`. Changing the source measures differently, so today starts over and a commitment lock holds it.
- Edit page: "Steps from" lists All sources (Health Connect's total) and the apps with steps in the last 7 days, with their steps today. A new steps habit starts with Fitbit when it has written steps. The habit's row says "· from Fitbit".
- Diagnostic: `steps_sources` logs `total=… <package>=… sum=…` for today, at most every 5 minutes, with package names and counts only.
- `StepSources` (pure) with `StepSourcesTest`. `HealthTestWriter` gets `--ei endMinutesAgo`.
- Docs in implementation.md. What's new 0.9.6 with screenshot `steps-source.jpg`.

**Verified on an emulator** (two test APKs installed under the Fitbit and Google Fit package names):
- Per-app filter: 7,000 from Fitbit.
- All sources: 9,009.
- After removing Google Fit from the priority list, the total dropped to 7,000 and Still followed.

**Not verified:** Pedro's real sources. His next `steps_sources` line will show them.
