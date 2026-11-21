# Validation

## Automated checks

- Backend tests cover bearer authentication, conversation validation/limits, idempotent submission, conflicting IDs, concurrent query rejection, sanitized runner failures, job expiry, release metadata, stdin-based Codex invocation, and process timeouts.
- Android debug build and lint are run locally and in GitHub Actions. Lint permits warnings for English-only strings and a newer available Gradle version; no lint errors are baselined or suppressed.
- Release APK is built with the personal signing key and checked with `apksigner verify`.

## Report smoke test

`scripts/smoke-report.py` uses no Codex usage. Against a companion on `STILL_TEST_PORT` (a throwaway token/data directory is fine), it pairs the debug app, injects a shake through the emulator's sensor console, selects Request, draws a circle, writes a note, and sends. It then checks the stored note, screen, both images, activity trail, and logs. Finally it runs `am crash`, relaunches, and checks that a crash report with a stack trace arrives. It clears the debug app's data.

`scripts/smoke-keyboard.py` uses no companion or quota. It clears the debug app, makes it the home app, runs the shortcut-sheet, add-mode, app-and-home-gesture and T sequence from report 36c604f6, and checks the keyboard shows (`dumpsys input_method` `mInputShown`) on the sheet, the composer and the report page; then it drops one keyboard request (`debugImeDrop`) and checks `Keyboard` recovers and logs `ime_show_failed` / `ime_show_recovered`.

## OTA smoke test

`scripts/smoke-ota.py` builds numbered debug APKs (v10–v12), runs its own throwaway companion, installs v10 with adb, and publishes v11 then v12. It passes when each update is staged while Still is open and installed after Still leaves the foreground with no prompt, and settings survive. It uses no Codex usage and clears the debug app's data.

## Assistant smoke test

`scripts/smoke-android.py` installs and clears the debug app on `emulator-5554` (override `ANDROID_SERIAL` and `ADB` if needed). It checks the home screen (clock, no buttons besides the assistant), Settings behind a long-press, app suggestions, and an instant local launch of Clock. Then, against `scripts/fake-responses.mjs` (a local fake of the ChatGPT stream, enabled only in debug builds), it checks the mic/send button, that a directions prompt opens Google Maps, the request body (model, low effort, `store: false`, installed apps, local time), that coming straight back offers the request again and **Try something else** tells the model what it did, a streamed single-turn answer with no reply box, and refusal of an `intent://` link. It also checks the dictation clean-up pass through the `debugDictation` hook: the tidied text replaces the raw transcript, the request uses `gpt-6-luna`, low effort and no tools, and both a reply slower than 3 s and an "answer" instead of a cleaned transcript leave the raw text. Set `FAKE_PORT` if another run already uses 9150. With `STILL_TEST_DICTATION=1` it also downloads the real speech model in the app and transcribes `scripts/fixtures/dictation.wav`. It uses no ChatGPT or Codex quota. Don't point it at a personal phone: it clears the debug app's data.

The shared helpers (`open_settings`, `tap_scrolling`, `no_prompts`) are used by the other smoke scripts.

## Better transcription smoke test

`scripts/smoke-transcribe.py` checks `Transcribe`'s tiers without the speech model or any UI wiring, against the fake `/backend-api/transcribe` in `scripts/fake-responses.mjs` (its reply is set with `POST /fake/transcribe-mode`). It copies `scripts/fixtures/dictation.wav` to the debug app's `files/home-listen.wav` and runs it through the `debugTierTranscribe` hook. It checks that with the setting off (the default) nothing is uploaded; that once **Better transcription** is turned on in Settings the clip goes up as AAC in M4A (about 10 KB) with the sign-in headers and the cloud text comes back; that no speech is never uploaded; that a 429, a 500, a non-JSON reply, an implausibly long reply and a reply slower than the budget all fall back to the on-device tier; and that the `dictation_cloud` diagnostics never hold the words. Set `ANDROID_SERIAL` and `FAKE_PORT`. It uses no ChatGPT quota and clears the debug app's data.

## Observed locally

A real Codex query succeeded directly, then the Android emulator smoke test passed pairing, chat, and history restoration after process restart. The authenticated Tailscale HTTPS health endpoint also returned 200. These are separate checks; the initial emulator chat used host-loopback HTTP in the debug build.

The release app also fetched an update over the Tailscale HTTPS endpoint, verified it, presented Android’s installer, and successfully upgraded from internal versionCode 1 to 2 in the emulator. `scripts/smoke-update.py` reproduces the flow when an older signed release is installed and a newer one is published. It requires `STILL_TEST_URL` and clears the emulator release app data.

Diagnostics and reports (0.2.0): backend tests cover authentication, field stripping, deduplication, limits, crash/runner incidents, image storage, the status queue, and restart persistence. The report smoke test passed on the emulator, including shake, markup, upload, and a forced crash reported on relaunch.

OTA (0.3.0): on the emulator, v10 (installed by adb) → v11 and v11 → v12 both installed silently in the background. Updates committed within about 30 seconds of the previous one required approval; Still now retries those quietly. The manual Check for update path also installed v12 → v13. `scripts/smoke-update.py` predates silent installs and expects Android's prompt.

Assistant (0.4.0), on the emulator: `smoke-android.py` passed with dictation. That covered the in-app model download (~35 s) with hash verification, and English and Portuguese recordings transcribed identically to the Mac. Model load was ~17 s cold and ~2 s warm, with 1.5–3 s per sentence; the emulator was ~13× slower than an M-series Mac. The real ChatGPT endpoint was probed from the Mac with the Codex CLI's existing sign-in: `gpt-6.1-terra` at low effort returned a correct tool call in ~2.5 s and a streamed answer in ~2.2 s. On the emulator, the sign-in request opened OpenAI's login page, and the in-app callback listener rejected a forged `state`. A complete sign-in, token refresh, and real-endpoint requests from the phone haven't been tested; they need the owner's login.

Dictate anywhere (0.7.0), on the emulator (Android 16): with the service enabled over adb (`settings put secure enabled_accessibility_services dev.still.launcher.debug/dev.still.launcher.DictateService`), the speech model pushed into the debug app and `scripts/fixtures/dictation.wav` copied to `files/dictate-anywhere.wav`, focusing First name in Contacts' Create contact showed the tonal mic at the right edge. A tap turned it into the filled stop pebble; a second tap transcribed the fixture and Contacts' field read "AnaAnaAna Open Spotify and play something calm for working." with the earlier text kept, a space added and the cursor after the words (`dictate_anywhere_insert com.google.android.contacts set_text, 49 chars`). With the clean-up pass pointed at a local fake (`debugResponses`) that changed "for working" to "for work", the raw words went in first and were then replaced in place (`dictation_cleanup cleaned 172 ms`, `dictate_anywhere_tidy … swapped`), the text around them unchanged; the request held only the transcript, no field text. Not yet checked: the live microphone from the service, the paste fallback, and password fields (handled by `isPassword()` and the input type), which need the phone or another app.

## Limits

An emulator cannot establish real-phone reliability, background behavior under every OEM, or real-device Tailscale connectivity. Phone-control capabilities are not implemented or claimed. An OTA install should also be exercised on the target phone before depending on it for routine updates.

Sign-in fix (0.4.1): on the phone, 0.4.0's code exchange failed with `UnknownHostException` while Still was in the background. In 0.4.1 the exchange runs once Still is in view. On the emulator, a callback with the real `state` and a fake code brought Still back to the front, and OpenAI's token endpoint rejected the code as expected, which shows the request is made. A forged `state` is still refused. Silent updates on the phone were rejected by Play Protect (`INSTALL_FAILED_VERIFICATION_FAILURE`, "Harmful app blocked"). From 0.4.1, Still then asks once in the foreground, where Play Protect offers "Install anyway".

What's new (0.5.0), on the emulator: after installing over 0.4.x-era data the card opened on the home screen at the newest of eight entries; closing it and relaunching showed nothing. A debug entries file with one added entry then opened the card on just that entry (1 of 9, New), quoting a report filed on the emulator with "Fixed". The arrows and a sideways swipe stepped back and forward through earlier entries, and Settings › What's new reopened it. The companion lookup of older reports (`?ids=`) is covered by the backend tests, not yet against the phone. `backend/test/whatsnew.test.mjs` checks the bundled entries. Smoke scripts close the card when it appears.

Assistant return (0.5.1), on the emulator: the composer's button showed Dictate when empty and Send with text; Send opened Maps for a directions prompt. Back in Still within 30 s showed the request with Try something else and Clear; Try something else sent the note and showed the fake's text answer, and Clear emptied the composer. Coming back after 32 s landed on home with an empty composer. Before this change the composer kept the previous prompt after an action.
