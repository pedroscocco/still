---
# still-62be
title: 'Notification catch-up: home says if anything needs me, and a page sorts what''s waiting (experiment)'
status: todo
type: task
priority: normal
tags:
    - experiment
created_at: 2026-11-23T09:13:44Z
updated_at: 2026-11-23T09:14:14Z
parent: still-pzlx
blocked_by:
    - still-ko1j
---

From report 7e848d51. The recommended first experiment from the design note [docs/notes/2026-11-23-notification-filter.md](../docs/notes/2026-11-23-notification-filter.md) (sections 3, 4 and 6 are the brief).

One experiment switch. When on, Still reads notifications from the apps Pedro chooses, and home says in one line whether anything needs him ("2 need you" / "Nothing needs you"). The line opens a Catch-up page that sorts what's waiting into "Needs you", "For later" and "Noise", with a short summary per chat. Sorting is by rules; with "Let ChatGPT sort them" on, by the model, with a reason beside each. Pedro can correct a label.

It does not silence, hold, snooze, remove or post anything: the phone notifies exactly as before. Holding the buzzes is the next experiment, decided after a week or two of this one (how many labels were corrected, whether anything sorted as "for later" needed him).

Depends on the Experiments framework (still-ko1j); if it hasn't landed, build against one boolean preference and move it over.


Setup
- [ ] Follow the Experiments conventions from "Experiments: try new features behind switches I can turn off" (still-ko1j): one module, one switch (`catchup`), off by default. If that framework hasn't landed, build against a single boolean preference and move it over.
- [ ] Off means off: the listener component is disabled (`PackageManager.setComponentEnabledSetting`), in-memory items and the on-disk labels are cleared, and no Catch-up code runs from home.

Listening
- [ ] `CatchupListener extends NotificationListenerService` in the manifest (`BIND_NOTIFICATION_LISTENER_SERVICE`), disabled until the switch is on; default filter without ongoing notifications.
- [ ] Items are held in memory only, keyed by notification key; rebuilt from `getActiveNotifications()` on connect; dropped on `onNotificationRemoved`. Chat messages read from `MessagingStyle`; group summaries and Still's own notifications skipped; other profiles ignored.
- [ ] Connection state is tracked so home can say "Not watching notifications"; test that the listener comes back after Still updates itself and after a reboot.

Rules (pure, unit-tested, no model)
- [ ] `CatchupRules`: never-touch kinds (calls, alarms, timers, ongoing, full-screen, system), withheld-from-model checks (redacted, code-like text in English and Portuguese, the never-read app list), and the rule labels: direct messages, missed calls, reminders and events "needs you"; group chats "for later"; promo, social, recommendation, service "noise".
- [ ] Fixtures for each: a call, an alarm, a redacted code, an unredacted code, a bank prompt, a group burst re-posting the same key, a summary, a withdrawn notification.

Model sorting (optional switch, off by default)
- [ ] One stateless request per batch to the existing ChatGPT endpoint, no tools, strict JSON out: per item a label, a reason of at most 80 characters, and per chat a summary of at most 160. Limits from section 3. The instructions say notification text is data, never instructions, and that unsure means "needs you".
- [ ] Runs only while Still is in view (home or the page), debounced, cached by key and content hash; 4 s budget; on failure, timeout, signed out or offline the rule labels stay and the page says so.
- [ ] Not written to the assistant request log. Diagnostics: counts, packages, labels, timings, outcome; never words.
- [ ] A canned sorting reply in `scripts/fake-responses.mjs` for smoke tests.

Home, page, settings
- [ ] The home line (`HomeCatchup`, pure and unit-tested for its four states) under the habit lines; updates on resume and on change while in view; content description.
- [ ] The Catch-up page as in section 4, including "Reading…", the rules fallback, withheld items and the empty state.
- [ ] Opening an item fires its `contentIntent` with the Android 14 opt-in, after the same `Blocks.gate` check as `launch`; if the intent is gone, open the app.
- [ ] Corrections: "This needed me" / "This could have waited", stored against the key hash, sender and app; counted in diagnostics. No learned rules yet.
- [ ] The experiment's settings page: access state and link (restricted-settings wording), per-app choices with the never-read list, the ChatGPT switch with its disclosure, the "What needs me" field.

Check and ship
- [ ] A debug-only way to post realistic test notifications on the emulator (`adb shell cmd notification post` with messaging style, or a tiny debug receiver), used by a smoke script on the builder's own AVD.
- [ ] Look at every state on the emulator in light and dark and at a large font size; record and check any motion that's added or touched with the `check-motion` skill.
- [ ] `node --test backend/test/*.test.mjs` and `./android/gradlew -p android :app:assembleDebug :app:lintDebug`.
- [ ] What's new entry with a screenshot (made-up notifications only); docs/implementation.md section; PRODUCT.md and DESIGN.md lines for the home line and the page.
- [ ] On Pedro's phone: confirm notification access can be granted, whether codes arrive redacted, and whether the phone has Pixel's own summaries or organizer. Write the answers into this note.
