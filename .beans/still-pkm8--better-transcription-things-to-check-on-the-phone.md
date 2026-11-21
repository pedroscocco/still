---
# still-pkm8
title: 'Better transcription: things to check on the phone after wiring'
status: todo
type: task
created_at: 2026-11-21T17:56:18Z
updated_at: 2026-11-21T17:56:18Z
parent: still-k0w6
---

Found while wiring Better transcription into every entry point (still-is4d); not fixed there.

- [ ] AAC encoding took 0.9–5.5 s on the emulator (software encoder), logged as `encoded in … ms` in `dictation_cloud`. The cloud budget excludes encoding, so a slow encoder adds straight to the wait. Check the phone's numbers in diagnostics; if it's more than ~200 ms, encode while listening (the clip grows as you speak) or fall back to WAV for short clips.
- [ ] Home listen start: when the first words arrive while "Listening…" is still fading in, the greeting slot dips twice (trace `hello_alpha` at the start of a listen). Pre-existing; shows clearly with the debug stand-in model, which hears instantly. Check on the phone and make the first words wait for the placeholder or take over its fade.
- [ ] Dictate anywhere in Contacts (emulator, API 36): the pebble doesn't appear for the Company field, though it does for First and Last name. Check whether Company is reported as non-editable or the focus event is missed.
- [ ] On home, "Thinking…" starts as the words fade to the final text (the swap and the hint change in the same frame). Consider landing the words first.
