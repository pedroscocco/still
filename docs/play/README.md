# Still on Google Play

30 November 2026, for the bean "Prepare Still for Google Play". This is research and a plan. Nothing is published yet. Read it with [docs/notes/2026-11-30-why-banks-flag-still.md](../notes/2026-11-30-why-banks-flag-still.md) (bean "Why Play Protect and Nubank flag Still", branch `t3/bank-app-safety-audit`). That note found that Nubank blocks *any* accessibility service from an app Play didn't install, and that it recommends Play distribution (its proposal 6). This folder is how to do that.

Files here:

- [checklist.md](checklist.md): who does what, in order, from account creation to an internal-test install on Pedro's phone.
- [permission-declarations.md](permission-declarations.md): Play Console declaration texts, and the in-app disclosure Play requires before the accessibility switch.
- [data-safety.md](data-safety.md): answers for the Data safety form.
- [privacy-policy.md](privacy-policy.md): the policy, published at <https://pedroscocco.github.io/still-privacy/>.
- [store-listing.md](store-listing.md): title, short and full description, and the screenshots needed.

## Recommendations in one place

- **Account:** a **personal** developer account. Pedro is one person with no company, and an organisation account needs a legal entity and a D-U-N-S number (up to 30 days to get) [A2]. The personal account's 12-testers-for-14-days rule applies only to **production** access [A1]. **Internal testing** has no such requirement, takes up to 100 testers, and a build reaches them within seconds or minutes, often without a full policy review [A3]. Still only needs internal testing, possibly for good.
- **Package name:** keep `dev.still.launcher`. A Play package name is permanent and can never be reused, so choose once. This one is already the app's identity everywhere (companion update checks, What's new, widgets, Health Connect). A different id would put two Stills on one phone. Same id plus a different signing key means a Play install and a sideloaded install can't replace each other. That's what we want: exactly one Still on the phone, and a clean break from the build Play Protect flagged.
- **Signing:** let Google generate and hold the **app signing key** (Play App Signing, the default), and sign uploads with a **new upload key**, `.local/play-upload.jks`, which `scripts/build-play.sh` creates. **Don't** upload the existing sideload key (`.local/still.jks`) with PEPK, even though it's possible (RSA 3072 qualifies [A4]). Reasons:
  1. The current certificate is the one Play Protect has flagged as harmful for weeks. Reusing it carries that reputation into the Play build for no benefit.
  2. The only benefit of a shared key would be updating the sideloaded install in place. Still is already uninstalled on Pedro's phone, so there's nothing to update.
  3. Google recommends separate upload and signing keys. A lost upload key can be reset in Play Console, but a lost signing key can't [A4].
  4. The sideload key stays exactly as it is, for `scripts/release.py` and the emulator. Preserve it as before.

  Consequence: switching a phone between the Play build and the sideloaded build means uninstalling first. Still has `allowBackup="false"`, so that loses Still's settings, habits and pairing. Pick one channel per phone. While the phone runs the Play build, keep `.local/no-phone-install` in place so `install-phone.sh` doesn't try (it would fail on the signature anyway).
- **Developer verification:** a Play Console account covers apps distributed on Play. Play registers 99% of apps automatically, and the rest are registered by hand in Play Console [A6]. Enforcement started on 30 September 2026 for installs from participating stores in Brazil, Indonesia, Singapore and Thailand, and goes global in 2027 [A6]. Pedro's phone is in Brazil. If sideloaded builds should keep working past 2027, register the sideload key's SHA-256 under the same package in the console as well. Or keep using adb, which stays allowed [A6].

## The `play` build

`./android/gradlew -p android :app:bundlePlay`, or `scripts/build-play.sh` signed with the upload key, writes `.local/play/still-<version>.aab`.

- New **build type `play`** (`initWith release`). It isn't a product flavor, so the existing tasks and output paths (`assembleDebug`, `assembleRelease`, `apk/debug/app-debug.apk`, `apk/release`) are unchanged, and so are `release.py`, `install-phone.sh` and every smoke script. Debug and the sideloaded release build exactly what they built before.
- **Self-update moved to `src/selfupdate/`** (`Updater.java`, `InstallReceiver.java`). Only `debug` and `release` compile it. `src/play/` has a stub `Updater` (same calls, doing nothing, `SUPPORTED = false`), so the Play AAB has no `PackageInstaller` code, no `canRequestPackageInstalls`, and no link to the "install unknown apps" setting. Settings hides **Check for update** when `Updater.SUPPORTED` is false.
- **`src/play/AndroidManifest.xml`** removes `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `USE_EXACT_ALARM` and the `InstallReceiver`. Without the exact-alarm permission, the focus timer's end alarm falls back to `setAndAllowWhileIdle`, which `Focus.java` already does when exact alarms aren't allowed. It may be a little late in Doze; the count on screen is always right.
- **Target SDK 36** (Android 16) meets Play's requirement for new apps and updates from 31 August 2026 [A5]. Builds are arm64 only, which satisfies the 64-bit rule.
- `build-play.sh` refuses to finish if the bundle still mentions any of the removed permissions or the receiver. It prints the upload key's SHA-256, which is public, never the password.

Everything else is identical to the sideloaded release, including the accessibility service, usage access, Health Connect, notification listener (Catch-up, disabled by default), microphone, location, Bluetooth and NFC.

## Policy risks, ranked

1. **AccessibilityService (DictateService) — high.** Launchers and assistants are named as *not* accessibility tools, so `isAccessibilityTool` must stay `false` [P1]. Declaring it true to dodge disclosure is a policy violation, and Google's Play Protect guidance singles that out [P3]. Non-tool use is allowed, with three conditions [P1]:
   - an in-app prominent disclosure, separate from other disclosures, with affirmative consent, shown before Still sends you to Settings › Accessibility;
   - a Play Console declaration with a **video** of that disclosure and consent flow;
   - a mention in the store listing.

   Both of Still's uses look permissible. Dictation inserts text only after the person taps. Blocking is rule-based ("if a blocked app opens, show the block screen"), which the policy explicitly allows as deterministic automation [P1]. The weak point is the policy's "use narrower APIs when possible" [P2]: a reviewer could argue dictation belongs in a keyboard (`InputMethodService`), which the bank note also recommends. Since 0.11.0 Still shows its own disclosure with **No thanks** and **Agree** before it ever opens Android's accessibility settings to turn the switch on (the long text in `dictate_service_description` lives in Android's settings, which doesn't count on its own [P1]). The final copy and the declaration video steps are in [permission-declarations](permission-declarations.md#the-in-app-disclosure).
2. **Nubank may still block — medium–high, not a Play policy issue.** A Play-installed app with accessibility on reports as `KNOWN_CONTROLLING` instead of `UNKNOWN_CONTROLLING`. Nobody knows whether Nubank tolerates that (see the bank note). Test it before calling this solved: install from Play with accessibility **off**, then **on**.
3. **ChatGPT sign-in and the Codex backend — medium.** Still signs in through OpenAI's Codex OAuth client and calls `chatgpt.com/backend-api/codex` and `/transcribe`. These aren't public APIs for third-party apps. Play's Device and Network Abuse policy forbids accessing "application programming interfaces (APIs), or services in an unauthorized manner" [P4]. For one person on internal testing this is unlikely to come up, but it's a real risk for any public listing. It's also against OpenAI's terms to ship it to others.
4. **Health Connect (READ_STEPS, READ_EXERCISE, READ_MINDFULNESS) — medium.** This needs the Health apps declaration, with a justification for each data type [P5]. Habits that count steps, exercise and mindful minutes are a fitness use. Denials are common when justifications are vague. If it's refused, drop the three permissions from the `play` manifest with `tools:node="remove"`; `HealthSource` already handles "not granted".
5. **Generative AI content — medium-low.** Apps that generate content with AI must let users report or flag offensive output in the app [P6]. Shake-to-report covers this only while paired to a Mac, so it's fine for Pedro alone but not for strangers.
6. **Usage access (PACKAGE_USAGE_STATS) — low.** There's no Play declaration form. Usage access is a special access the person grants in Android settings. It must serve core functionality (habits: time in an app; blocks) and be covered in Data safety and the privacy policy [P2].
7. **Notification listener (Catch-up experiment) — low.** There's no Play declaration. The person grants it in Android settings, and the service is disabled until the experiment is switched on. It does make the bank and Play Protect heuristics worse (bank note §2). If the experiment doesn't graduate, remove it from the `play` manifest.
8. **Location — low.** Only `ACCESS_COARSE/FINE_LOCATION` are declared; there's no `ACCESS_BACKGROUND_LOCATION`, so no background-location declaration is needed [P2]. Caveat: place-conditioned blocks read location when a blocked app opens, from the accessibility service. Android only allows that while Still counts as foreground, and the reviewer may ask. Data safety lists precise and approximate location (weather is rounded to about 1 km).
9. **RECORD_AUDIO — low.** It's a normal runtime permission, asked in context (the talk button, dictation) and covered in Data safety. Audio leaves the phone only with cloud transcription on (OpenAI) or when the person saves a voice sample (their Mac).
10. **Exact alarms — resolved.** `USE_EXACT_ALARM` is restricted to apps whose core function is an alarm, timer or calendar [P2]. The `play` build drops it, and the focus timer uses an inexact alarm. `SCHEDULE_EXACT_ALARM` was considered and not added, because it would mean another special access screen for one chime.
11. **Self-update — resolved.** Apps on Play may not update themselves by any means other than Play, and `REQUEST_INSTALL_PACKAGES` may not be used for self-updates [P7]. The `play` build drops it.
12. **QUERY_ALL_PACKAGES — not used.** Still declares `<queries>` for launcher intents instead, which needs no declaration. If it's ever added, launchers are a permitted use with a declaration [P2].
13. **Launcher category — fine.** A home app (`CATEGORY_HOME`) is an ordinary Play app. List it under **Personalization**.

## Sources

- [A1] Play Console Help, *App testing requirements for new personal developer accounts*. <https://support.google.com/googleplay/android-developer/answer/14151465>
- [A2] Play Console Help, *Required information to create a Play Console developer account* (D-U-N-S for organisations). <https://support.google.com/googleplay/android-developer/answer/13628312>
- [A3] Play Console Help, *Set up an open, closed, or internal test* (internal: up to 100 testers, available within seconds, may not be reviewed). <https://support.google.com/googleplay/android-developer/answer/9845334>
- [A4] Play Console Help, *Use Play App Signing* (PEPK upload of an existing key, upload key reset). <https://support.google.com/googleplay/android-developer/answer/9842756>
- [A5] Play Console Help, *Target API level requirements for Google Play apps* (API 36 from 31 August 2026). <https://support.google.com/googleplay/android-developer/answer/11926878>
- [A6] Android Developers, *Android developer verification* (30 September 2026 in BR/ID/SG/TH, global in 2027; Play registers 99% of apps automatically; limited distribution accounts). <https://developer.android.com/developer-verification>
- [P1] Play Console Help, *Use of the AccessibilityService API*. <https://support.google.com/googleplay/android-developer/answer/10964491>
- [P2] Play Console Help, *Permissions and APIs that Access Sensitive Information* (narrower APIs, QUERY_ALL_PACKAGES, exact alarms, background location). <https://support.google.com/googleplay/android-developer/answer/16558241>
- [P3] Google, *Developer guidance for Google Play Protect warnings*. <https://developers.google.com/android/play-protect/warning-dev-guidance>
- [P4] Play Console Help, *Device and Network Abuse*. <https://support.google.com/googleplay/android-developer/answer/9888379>
- [P5] Android Developers, *Publish your health app on Google Play* / *Declare access to Health Connect data types*; Play Console Help, *Health Connect policy requirement FAQs*. <https://developer.android.com/health-and-fitness/health-connect/publish>, <https://support.google.com/googleplay/android-developer/answer/12991134>
- [P6] Play Console Help, *AI-Generated Content*. <https://support.google.com/googleplay/android-developer/answer/13985936>
- [P7] Play Console Help, *Use of the REQUEST_INSTALL_PACKAGES permission*. <https://support.google.com/googleplay/android-developer/answer/12085295>

These pages were read on 30 November 2026. Play policy changes several times a year, so check the console's own wording when filling in each form.
