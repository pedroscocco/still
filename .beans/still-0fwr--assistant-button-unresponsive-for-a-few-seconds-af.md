---
# still-0fwr
title: Assistant button unresponsive for a few seconds after opening Still
status: completed
type: bug
priority: normal
tags:
    - report
created_at: 2026-11-15T12:58:05Z
updated_at: 2026-11-15T13:11:38Z
---

Phone report 5161e963-a626-402e-a42d-015929e3f4c3 (bug, 0.4.1, home).

- [x] Read report timeline and find root cause
- [x] Measure before on emulator
- [x] Move launch/tap-path work off the main thread; stop preloading the speech model
- [x] Measure after; check suggestions and dictation still work
- [x] What's new entry (0.5.1) and docs

## Summary of Changes

Root cause: opening the assistant did heavy work in exactly the window Pedro cares about. (1) It preloaded the ~670 MB Parakeet model on a worker (2.8–3.6 s, up to 4 threads, ~700 MB RAM) every time the composer opened. On the phone, which had just been killed for low memory, the load finished 6.8 s after the composer opened. (2) `Actions.installed` (a PackageManager query plus a label per app) ran on the main thread inside the tap: 69–612 ms on the emulator. (3) Keystore decrypts (greeting first name, companion token for the update check and What's new) and diagnostics outbox writes ran on the main thread; the outbox lock is shared with the uploader, which rewrites the whole file at launch.

Fix (MainActivity, Diagnostics): no model preload (it loads on mic tap, while you speak); the app list loads in the background on resume and is cached (with a synchronous fallback only if you send before it's ready); the greeting uses a cached first name that is refreshed off the main thread; the update check and the What's new report fetch build `api()` on the worker; and diagnostics events are appended by a writer thread (crashes are still written synchronously).

Emulator (cold start, tap 0.2–0.5 s after first frame, 3 runs each): composer built 199/327/725 ms after the tap before vs 25/82/149 ms after, and no model load right after opening. Suggestions and dictation still work (model loaded on mic tap in 2.1 s).
