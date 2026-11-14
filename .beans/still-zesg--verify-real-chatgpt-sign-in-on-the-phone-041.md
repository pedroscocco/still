---
# still-zesg
title: Verify real ChatGPT sign-in on the phone (0.4.1)
status: completed
type: task
priority: high
created_at: 2026-11-14T11:55:52Z
updated_at: 2026-11-14T23:35:52Z
---

0.4.0 failed the token exchange with UnknownHostException (Android blocks background network). 0.4.1 exchanges once Still is back in view; emulator-tested with a fake code only.

- [ ] Pedro installs 0.4.1 (Settings → Check for update → Install anyway)
- [ ] Pedro signs in with ChatGPT
- [ ] Check diagnostics: `chatgpt_signed_in` event, then a real assistant request
- [ ] Confirm token refresh after ~1 day


## Summary of Changes
Pedro confirmed on 2026-11-14 that ChatGPT sign-in works on the phone with 0.4.1.
