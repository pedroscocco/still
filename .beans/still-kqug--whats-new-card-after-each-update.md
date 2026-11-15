---
# still-kqug
title: What's new card after each update
status: completed
type: feature
created_at: 2026-11-15T12:40:41Z
updated_at: 2026-11-15T12:55:00Z
---

Copy Cutline's What's new sheet: once per new entry after an update, date, cropped screenshot or icon, title, short bullets, the user's own report quoted with Fixed, arrows to earlier entries, reopen from Settings.

- [x] Entries + images bundled in the APK (assets/whatsnew), checked by a backend test
- [x] Card: date/version, framed screenshot or icon, title, bullets, "Fixed" with the user's own words
- [x] Opens once per new entry on the home screen; arrows and swipe step through earlier entries
- [x] Settings › About › What's new reopens it
- [x] Report notes from the phone's own record or the paired companion (`GET /v1/reports?ids=`), never in Git
- [x] Screenshot helper (`scripts/whatsnew-shot.py`), process in AGENTS.md, docs
- [x] Seeded with 8 entries (0.2.0–0.5.0), 5 emulator screenshots
- [x] Version 0.5.0 (code 7); verified on emulator-5554

## Summary of Changes

Added `WhatsNew.java` (entries, seen state, report memory, the card) and wired it into `MainActivity` (onResume on home, Settings › About) and `ReportDialog` (remembers sent reports). Entries live in `android/app/src/main/assets/whatsnew/` (bundled, so the card works offline and without the optional companion). The companion gained `GET /v1/reports?ids=` so the phone can quote reports it didn't file itself. Smoke scripts close the card. Not yet seen on the real phone, and none of the seeded entries link a phone report (none of the open reports are fixed yet).
