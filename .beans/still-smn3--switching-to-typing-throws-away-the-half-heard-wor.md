---
# still-smn3
title: Switching to typing throws away the half-heard words instead of overwriting what I type
status: todo
type: bug
created_at: 2026-11-20T12:10:27Z
updated_at: 2026-11-20T12:10:27Z
---

Phone report b311c0c6-3760-4c83-b99d-06df4cc266d2 (0.9.4). To type a few letters to open an app, Pedro taps the home button then T fast. Seconds later the speech model loads, transcribes the ~3 s of near-silence into nonsense ('Oh, that's—yeah.', 'Tidied up.') and replaces what he already typed. Telemetry: home_listen → home_listen_type 100 ms later → speech_model_loaded ~3 s → home_listen_heard 3.1 s audio. Also wants a quicker one-step way to type a few letters to open an app.
