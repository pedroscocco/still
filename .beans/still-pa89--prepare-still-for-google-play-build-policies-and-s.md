---
# still-pa89
title: 'Prepare Still for Google Play: build, policies and store listing'
status: completed
type: task
priority: normal
created_at: 2026-11-30T11:36:56Z
updated_at: 2026-11-30T11:46:22Z
parent: still-0gdm
---

Play-ready build (AAB, play flavor without self-update), permission declarations (accessibility, usage stats, exact alarm, notification listener), Play App Signing plan with the existing key, privacy policy, Data safety answers, store listing text, testing track plan.

## Checklist

- [x] Research account types, Play App Signing, policies (cited in docs/play/README.md)
- [x] `play` build type without self-update or USE_EXACT_ALARM; sideload build unchanged
- [x] scripts/build-play.sh (upload key in .local, passwords never printed, manifest check)
- [x] targetSdk 36 meets Play's 2026 requirement
- [x] Validate (backend tests, assembleDebug, lintDebug, unit tests) and build the AAB once
- [x] docs/play: privacy policy draft, Data safety, permission declarations, store listing, checklist
- [x] Coordinate with the bank-flag audit (docs/notes/2026-11-30-why-banks-flag-still.md on t3/bank-app-safety-audit)
- [x] Defer the in-app accessibility disclosure to its own bean

## Summary of Changes

- New build type `play` (`initWith release`, own signing config from `STILL_PLAY_KEYSTORE`). Debug and release tasks, outputs and behaviour are unchanged.
- `Updater` and `InstallReceiver` moved to `android/app/src/selfupdate` (debug + release only). `src/play` has a no-op `Updater` (`SUPPORTED = false`) and a manifest that removes REQUEST_INSTALL_PACKAGES, UPDATE_PACKAGES_WITHOUT_USER_ACTION, USE_EXACT_ALARM and InstallReceiver. The Play AAB contains no PackageInstaller code. Settings hides "Check for update" when unsupported; the unknown-sources prompt moved into `Updater.askInstallPermission`.
- `scripts/build-play.sh`: creates/uses `.local/play-upload.jks`, builds `:app:bundlePlay`, copies the bundle to `.local/play/still-<version>.aab`, refuses a bundle with forbidden permissions, prints the upload key fingerprint.
- docs/play/: README (recommendations, signing plan, ranked policy risks, sources), checklist, permission-declarations, data-safety, privacy-policy, store-listing. docs/implementation.md gains "Google Play build".
- Deferred: "Play: in-app accessibility disclosure" (still-9qem), required before the accessibility declaration can be filed.
- No What's new entry: nothing visible changes in the sideloaded build.
