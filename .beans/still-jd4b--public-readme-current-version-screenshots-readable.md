---
# still-jd4b
title: 'Public README: current version, screenshots, readable for visitors'
status: completed
type: task
priority: normal
created_at: 2026-12-08T19:12:30Z
updated_at: 2026-12-08T19:20:26Z
---

The repo is public now. README.md still says Version 0.6 (app is 0.11.0), has no images, and is one dense wall written for Pedro. Rewrite it for a visitor: what Still is, 3-5 fresh emulator screenshots (mock data only), short feature list for 0.11.0, honest limits, install/dev sections, links to docs.

- [x] Fresh screenshots in docs/images/
- [x] README rewritten for 0.11.0
- [x] Check docs for other stale version claims
- [x] Validation

## Summary of Changes

- README.md rewritten for visitors and for 0.11.0: a two-sentence opening, a row of five screenshots, short sections for home, the assistant and its validated actions, dictation (Parakeet, Better transcription, Tidy up), the voice keyboard, habits, blocks, What's new, Experiments and the Mac companion, an honest Limits list, Install and status (sideload builds, Play internal test in docs/play, privacy policy link), and tightened Quick start, Development and Documents. Dropped `codex login` from the quick start: the companion's Codex runner only serves app versions before 0.4.0 (docs/setup.md still lists it as a requirement; left alone).
- docs/images/: home.jpg, answer.jpg, voice-keyboard.jpg, habits.jpg, blocks.jpg (540 px wide JPEGs, 34–109 KB). Taken on an own emulator (Still_jd4b, port 5556) with the debug build, the fake ChatGPT server for the answer, the debug fake speech model for the voice keyboard, and made-up habits (Read, Write, Stretch) and a YouTube/Chrome block seeded into the debug app's prefs. Mock location: central London (public weather only). Light theme only.
- docs/architecture.md: "Version 0.4 implements…" now says 0.11 and mentions habits and blocks.
- docs/implementation.md, Boundaries: removed the stale claims that there is no app blocking and that blocks apply only to launches from Still; it now says outside launches are caught with the accessibility switch or the Blocks without accessibility experiment, and nothing uses device-owner rights.
- Validation: `node --test backend/test/*.test.mjs` 47/47 pass; `:app:assembleDebug :app:lintDebug` succeeds (no Android code touched).
