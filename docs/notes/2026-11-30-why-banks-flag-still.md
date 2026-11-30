# Why Nubank and Play Protect flag Still

30 November 2026. Research and code audit for the bean "Why Play Protect and Nubank flag Still". No changes to the app's behaviour came out of it (see [What changed](#what-changed)).

## The short answer

It isn't simply that Still is sideloaded. It's a sideloaded app with an **accessibility service switched on**. Android and the banks treat that combination as the signature of the Brazilian banking trojans that empty Pix accounts.

- **Nubank:** almost certainly blocks because Still's accessibility service was on. The service is called "Still" in Settings › Accessibility. It runs both "Dictate in any app" (the pebble) and "blocked apps outside Still". Any app from outside Google Play with an enabled accessibility service is reported to Nubank as one that "could control the device". Nubank asks you to uninstall that app. *High confidence, about 85%.*
- **Play Protect:** "Harmful app" is Google's on-device and cloud classifier. Google doesn't say why it flags a given app. Still's manifest and code have the shape the classifier looks for: an accessibility service, a notification listener, an overlay drawn over other apps, typing and pasting into other apps' text boxes, reading a browser's address bar, covering other apps with its own screen, and installing APKs silently. Every one of those has an honest use in Still. *Medium confidence that this combination is the cause, about 60%. Only Google can confirm it, through an appeal.*

Nothing in the audit looks like actual malware: no dynamic code loading, no reflection, no SMS, no device admin, no screen capture, no cleartext in release builds, and no permission that isn't used.

## 1. How Nubank and other Brazilian banks decide an app is suspicious

### What Nubank sees

Google's **Play Integrity API** gives a bank's app an "app access risk" verdict. It lists other apps that are running and could:

- **capture** the screen (screen recorders, accessibility services),
- **control** the device and the bank app's inputs and outputs (remote-control apps, accessibility services), or
- draw **overlays** on top of it.

Apps installed by Google Play or preinstalled on the phone come back as `KNOWN_…`. **Every other app comes back as `UNKNOWN_…`**, Still included. Accessibility services that passed Google Play's enhanced accessibility review are left out. A service can only pass that review if it's on Play with `isAccessibilityTool="true"`, or after a review request through Google's issue tracker. [1]

Google's fraud-prevention guide suggests that apps "ask the user to disable or uninstall apps that can capture the screen before allowing them to proceed". It quotes **Nubank** as an early-access partner of this verdict. [2] That matches what Pedro saw: Still was named, called suspicious, and he was told to uninstall it.

Banks can also do this without Google. `AccessibilityManager.getEnabledAccessibilityServiceList()` has listed every enabled accessibility service since Android 4. Anti-fraud vendors such as Guardsquare recommend restricting a bank app while an unknown one is enabled. [3]

### Other apps with the same experience (strong evidence)

- **Grace Launcher**, another sideloaded launcher with an accessibility service, was hit in October 2026. Nubank's message: *"We detected that the 'Grace Launcher' app has suspicious characteristics and, for your security, we have interrupted access to your Nubank account."* The reporter said Nubank worked fine while the launcher's accessibility permission was off. The maintainer's guess was an allowlist. [4]
- A developer of an accessibility app for blind users complained on Reclame Aqui that Nubank blocked their account only while their accessibility service was on. [5]
- In other Reclame Aqui cases, Nubank says the phone had malware "with access to other apps, including banking apps". It names the app and asks for it to be uninstalled, or for a factory reset. [5]

### Other banks

- **Itaú** confirms it blocks its app while a remote-access program is running. In Idec's 2023 test it was the only bank to do so. [6]
- **Banco do Brasil, Bradesco, Inter, Caixa and Santander** say they fight this fraud, but they don't publish their rules. Anti-fraud SDKs (Zimperium, Guardsquare, Promon, Appdome and others) tell banks to check for unauthorised accessibility services. [3][7] Expect the same block from any of them. I found no public statement of which vendor Nubank uses (unknown).

### Why accessibility in particular: the Pix trojans

- **PixStealer** (Check Point, 2021) uses accessibility to open the bank app, tap through to Pix and type the attacker's CPF. [8]
- **BrasDex** (ThreatFabric, 2022) uses accessibility to log keystrokes in Brazilian bank apps. Its "Automated Transfer System" then walks through the Pix screens on its own. [9]
- **PixPirate** (Cleafy/IBM, 2023–24) nags the user to turn on accessibility. It shows a fake screen while it drives the bank app underneath and sends a Pix. [10][11]
- **PixRevolution** (Zimperium, March 2026) streams the screen to an operator, who swaps in their own Pix key at the moment of confirmation. [12]

All of these need the same things: an accessibility service that can read other apps' windows, perform actions and set text, plus an overlay. Still's dictation pebble needs exactly those to do its job.

### What does and doesn't trigger a block (our best reading)

| Signal | Triggers Nubank? | Confidence |
|---|---|---|
| An **enabled** accessibility service from an app not installed by Play | **Yes**: the main trigger | High |
| An app Play Protect has flagged (the Play Integrity "Play Protect verdict" says risky apps are installed) | Possibly. It's a separate signal banks can read | Medium |
| A floating overlay over other apps | Yes when shown over the bank app (`UNKNOWN_OVERLAYS`). Still's pebble only shows over text boxes | Medium |
| Screen capture or recording | Yes (`UNKNOWN_CAPTURING`). Still doesn't capture other apps' screens | High |
| Installed from outside Play (no accessibility) | Not by itself. Many sideloaded apps sit beside Nubank fine | Medium |
| Usage access, location, notification access (not in use), NFC, Bluetooth | No evidence they're checked | Medium |
| "Apps that can control your device" | That's the accessibility service: Android's own warning wording for it | High |

## 2. Why Play Protect says "Harmful app", and what clears it

- Google's guidance names `RECEIVE_SMS`, `READ_SMS`, **notification listener** and **accessibility** as the four permissions that make an app downloaded from a browser, messaging app or file manager high risk. Play Protect blocks those installs automatically, and Brazil was a pilot market in 2024. [13][14] Still declares two of the four. The Catch-up notification listener counts even though it's disabled by default: the declaration is in the manifest.
- **Live threat detection** also watches what apps do on the phone, whatever their source. [15] Pebble insertion uses `ACTION_SET_TEXT`, with paste as the fallback. Blocks cover other apps with a full-screen activity and read the address bar of supported browsers. Updates install silently with `USER_ACTION_NOT_REQUIRED`. A behavioural model trained on Pix trojans can easily match all of that.
- Silent self-updates fail with `INSTALL_FAILED_VERIFICATION_FAILURE` because Play Protect is the package verifier. It refuses a flagged app unless the person approves in the foreground. Still already falls back to asking, and that's where "Install anyway" appears.
- **Restricted settings** (Android 13, extended in Android 15): apps not installed through a store-style session installer have to be allowed by hand ("Allow restricted settings") before accessibility, notification access, usage access or overlays can be turned on. [16] That's friction, not the flag itself.
- **Advanced Protection Mode** (from Android 17.2, March 2026) stops non-accessibility-tool apps from using accessibility at all while it's on. [17] Pedro doesn't use it as far as we know.

### Getting it cleared

1. **Appeal.** Google's developer guidance has a "File a Play Protect appeal" form: <https://support.google.com/googleplay/android-developer/contact/protectappeals>. Google asks you to check the app against its Unwanted Software principles and the definition of a Potentially Harmful App first. It singles out an `isAccessibilityTool` value that's true when the app isn't an accessibility tool. [13] Still declares `false`, which is honest and correct. Expect slow, opaque results, and an appeal doesn't stop the separate "send app for security check" prompt. [13] *Low–medium confidence it would work while the accessibility service and silent self-install are in the same app.*
2. **Developer verification.** From 30 September 2026, apps installed or updated through participating stores on certified devices in Brazil, Indonesia, Singapore and Thailand must come from a verified developer. It goes global in 2027. adb and an "advanced flow" for power users still work. [18][19] Google's launch notes speak of "participating stores", so Still's own installer over adb and its self-update may not be affected yet. I couldn't confirm this, and it will catch up with us in 2027. Registration is free for a "limited distribution" account (up to 20 devices, no government ID). [18] Registering doesn't clear a Play Protect verdict, but it ties the APK to a known developer, which can only help.
3. **Play Integrity** only matters to *other* apps (Nubank) reading a verdict about the phone. Still doesn't use it and doesn't need to. What helps is having Still installed **by Google Play**. Then a Play-installed app with accessibility on reports as `KNOWN_CONTROLLING` instead of `UNKNOWN_CONTROLLING`, and banks mostly act on unknown apps. [1] We can't yet say whether Nubank tolerates `KNOWN_CONTROLLING`. *Medium confidence.*

## 3. Still's features ranked by how likely they are to be the trigger

1. **The accessibility service (`DictateService`), when switched on.** It drives both the pebble and blocked apps outside Still, so it's on whenever either is used. Its config can read window content, retrieve interactive windows and report view IDs, and it listens to events from every app. In code it draws a `TYPE_ACCESSIBILITY_OVERLAY`, sets text, pastes, writes the clipboard, reads browser address bars and starts a cover activity over other apps. **This is the Nubank trigger.** High confidence.
2. **Silent self-install** (`REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, a `PackageInstaller` session with `USER_ACTION_NOT_REQUIRED`). Droppers look like this. Likely part of the Play Protect verdict, not of Nubank's. Medium.
3. **The declared notification listener** (`CatchupListener`, disabled by default). It's one of Google's four "high-risk when sideloaded" permissions, even unused. Contributes to Play Protect. Medium–low.
4. **Usage access** (`PACKAGE_USAGE_STATS`): an app that knows which app is in front is a trojan's targeting step. Low.
5. **Everything else** (microphone, location, Bluetooth, NFC, exact alarm, reorder tasks, notifications, health read): ordinary for a launcher with habits and blocks. Very low.

Not present, and therefore not the trigger: SMS, call log, contacts, device admin, overlay permission (`SYSTEM_ALERT_WINDOW`), screen capture (`MediaProjection`), gesture dispatch or global actions, `QUERY_ALL_PACKAGES`, dynamic code loading, reflection, obfuscation, cleartext traffic in release. The only native library is sherpa-onnx's speech engine, at a pinned, checksummed version.

## What changed

The audit found nothing to remove:

- Every permission in the release manifest is used: `ACCESS_NETWORK_STATE` (transcription and offline checks), `SET_ALARM` (alarm actions), `REORDER_TASKS` (keyboard focus recovery), `VIBRATE` (focus chime), `USE_EXACT_ALARM` (focus end), `NFC`, `BLUETOOTH_CONNECT` and fine location (block conditions), usage stats (habits), and the health permissions (habits).
- The merged release manifest matches the source. sherpa-onnx and the Kotlin standard library add no permissions or components.
- Debug hooks (the fake ChatGPT endpoint, test WAVs, `debug*` intent extras, the exported `HealthTestWriter` and `TagTestReceiver`) are either in `src/debug` or behind `BuildConfig.DEBUG`. Release builds allow no cleartext. The `http://127.0.0.1:1455` address is the ChatGPT sign-in callback on the phone's own loopback, as in the Codex CLI.
- No class is unreferenced.
- The accessibility service already declares `isAccessibilityTool="false"`, which is honest. It shows a full plain-language disclosure, and it refuses password fields.

So the only change is this document. Removing more would mean removing features, which this task asked us to propose rather than build.

## Proposals (not built)

The key fact: **any** enabled accessibility service from an app not installed by Play will trip Nubank. Making Still's service smaller or quieter won't stop that. The only things that do are not having one on, or having Still installed by Play (untested with Nubank). In order of value:

1. **Dictate in any app as a voice keyboard (an `InputMethodService`) instead of an accessibility pebble.** This is the Android-native way to put text into other apps (compare Gboard's voice typing or FUTO Voice Input). It needs no accessibility, no overlay and no `SET_TEXT`, and it never sees password fields. The keyboard switcher gets you to it. App Access Risk doesn't list keyboards. Some banks force their own keyboard on PIN screens, which is fine. The cost is the one [implementation](../implementation.md#dictate-anywhere) already names: you switch away from Gboard to dictate, then back again. Android 13+ shows a keyboard-switch button in the navigation bar, which makes that a single tap each way. *Recommended. Medium–high confidence it fixes the Nubank problem for dictation.*
2. **Blocked apps outside Still without accessibility.** Watch the app in front with `UsageStatsManager` events (Still already holds usage access), and cover it from a foreground service. That needs a way to start an activity from the background: the overlay permission, which is itself an `UNKNOWN_OVERLAYS` signal while drawn, or a full-screen-intent notification. Blocked *websites* can't work without accessibility, since reading the address bar needs it. Worth a spike to measure how quickly the cover appears. *Medium confidence.*
3. **Until then, keep the accessibility service off by default, and say so.** Wherever Still sends Pedro to Settings › Accessibility (Dictation panel, Blocks), add one line: "Some bank apps, like Nubank, won't open while this is on." Optionally add a home long-press shortcut to the accessibility settings so it's quick to switch off before banking. Android doesn't let an app switch its own service *on*. It can switch itself *off* (`disableSelf()`), so an "off until I turn it on again" button inside Still is possible. Cheap, honest, no new risk.
4. **A separate "Still Tools" app for the accessibility features.** It isolates the risk: Still itself is clean, and Play Protect's verdict lands on the small app. Nubank will still block while that app's service is on. It helps Play Protect more than Nubank, and it adds a second signed APK to update. *Only if 1 and 2 don't cover everything.*
5. **Move Catch-up's notification listener out of the main manifest** if the experiment doesn't graduate (into the tools app, or delete it). That drops one of Google's four high-risk declarations.
6. **Distribute through Google Play** (an internal or closed testing track is enough for one person). The installer becomes Play: restricted settings go away, the Play Protect verdict is Play's own review, App Access Risk reports `KNOWN_`, and silent updates come from Play. Then **drop self-install** (`REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `Updater`, `InstallReceiver`) from the Play build. Costs: Play's accessibility declaration and review, and Play's update cadence instead of instant OTA from the Mac. Also **register for developer verification** (free limited distribution) before the 2027 global rollout.
7. **File a Play Protect appeal** after steps 1, 5 and 6 or a subset, when the APK is as clean as it will get. Appealing the current build is unlikely to change anything.

## What Pedro can safely test

Nothing here touches Pedro's phone; these are steps for him to choose.

1. **Install the current Still (0.10.9) and don't turn on its accessibility service.** That means no Dictate in any app and no blocks outside Still, though blocks inside Still still work. Then open Nubank.
   - Nubank opens: Play Protect's flag alone isn't enough to block, and the accessibility service is the trigger. Go on to step 2.
   - Still blocked: the Play Protect "harmful" verdict (or Nubank's own list) is enough by itself. The fix then needs the appeal and Play distribution, not just turning the service off.
2. **Turn Still's accessibility service on, then open Nubank.** We expect the block. Turn it off again and reopen Nubank to confirm it recovers without uninstalling.

Cautions: Nubank may ask him to re-verify his identity (face check) after a block. That's an inconvenience, not a risk to the account. If he's nervous, do step 1 only. No special build is needed for either test: the current release with the service left off is the "accessibility removed" case. Install it the normal way. Play Protect will still warn and ask for "Install anyway".

## Sources

1. Android Developers, *Play Integrity API: app access risk*. <https://developer.android.com/google/play/integrity/app-access-risk>
2. Android Developers, *Fraud prevention: check the device environment* (quotes Nubank as an early-access partner). <https://developer.android.com/security/fraud-prevention/environment>
3. Guardsquare, *How to protect the Android accessibility service*. <https://guardsquare.com/blog/protecting-against-android-accessibility-services-threats>
4. GitHub, Galaxy-rio/GraceLauncher issue #132, "Grace Launcher 'block' Nubank" (Oct 2026). <https://github.com/Galaxy-rio/GraceLauncher/issues/132>
5. Reclame Aqui, Nubank complaints, e.g. "Não consigo acessar o APP" and "Meu acesso à conta foi bloqueado por ter um app nocivo". <https://www.reclameaqui.com.br/nubank/nao-consigo-acessar-o-app_NXBIdakr8uvC3sXg/>, <https://www.reclameaqui.com.br/nubank/meu-acesso-a-conta-foi-bloqueado-por-ter-um-app-nocivo-e-nao-consigo-acessa_f03Rg9NbDrifVwGI/> (seen through search summaries; the site refuses automated fetches)
6. Idec, *Idec testa aplicativos de bancos e aponta fragilidade contra golpe do acesso remoto* (2023). <https://idec.org.br/release/idec-testa-aplicativos-de-bancos-e-aponta-fragilidade-contra-golpe-do-acesso-remoto>
7. Zimperium, *BrasDex* glossary entry. <https://zimperium.com/glossary/brasdex>
8. Check Point Research, *PixStealer: a new wave of Android banking trojans abusing accessibility services* (2021). <https://research.checkpoint.com/2021/pixstealer-a-new-wave-of-android-banking-trojans-abusing-accessibility-services/>
9. ThreatFabric, *BrasDex: a new Brazilian ATS Android banker* (2022). <https://www.threatfabric.com/blogs/double-trouble-in-latam>
10. IBM, *PixPirate: the Brazilian financial malware you can't see*. <https://www.ibm.com/think/insights/pixpirate-brazilian-financial-malware>
11. Dark Reading, *'PixPirate' RAT invisibly triggers wire transfers from Android devices*. <https://m.darkreading.com/application-security/pixpirate-rat-invisibly-triggers-wire-transfers-android-devices>
12. Zimperium, *PixRevolution: the agent-operated Android trojan hijacking Brazil's Pix payments in real time* (Mar 2026). <https://zimperium.com/blog/pixrevolution-the-agent-operated-android-trojan-hijacking-brazils-pix-payments-in-real-time>
13. Google, *Developer guidance for Google Play Protect warnings*. <https://developers.google.com/android/play-protect/warning-dev-guidance>
14. Google Security Blog, *Piloting new ways to protect Android users from financial fraud* (Feb 2024), and TI Inside, *Google launches pilot of new Play Protect against fraud in Brazil* (Jun 2024). <https://security.googleblog.com/2024/02/>, <https://tiinside.com.br/en/26/06/2024/Google-launches-pilot-of-new-Play-Protect-against-fraud-in-Brazil/>
15. TechCrunch, *Google adds live threat detection and screen-sharing protection to Android* (May 2024). <https://techcrunch.com/2024/05/15/google-adds-live-threat-detection-and-screen-sharing-protection-to-android>
16. Android Authority, *Android 15 restricted settings for sideloaded apps*; Kaspersky, *Restricted settings in Android 13 and 14*. <https://androidauthority.com/android-15-restricted-settings-sideloading-3481098>, <https://www.kaspersky.com/blog/android-restricted-settings/49991/>
17. Malwarebytes, *Google cracks down on Android apps abusing accessibility* (Mar 2026). <https://www.malwarebytes.com/blog/mobile/2026/03/google-cracks-down-on-android-apps-abusing-accessibility>
18. Android Developers Blog, *Android developer verification rolling out to all developers* (Mar 2026). <https://android-developers.googleblog.com/2026/03/android-developer-verification-rolling-out-to-all-developers.html>
19. Android Developers, *Android developer verification*, and Help Net Security, *Google sets timeline for Android developer verification enforcement* (Jun 2026). <https://developer.android.com/developer-verification>, <https://www.helpnetsecurity.com/2026/06/19/android-developer-verification-rollout-markets/>
