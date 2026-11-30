# Permission declarations

Texts to paste into Play Console › App content, one section per restricted permission or API in the `play` build. Self-update and exact-alarm permissions aren't in the `play` build, so they need no declaration (see [README](README.md#the-play-build)).

## AccessibilityService API (required)

**Prerequisite (built in 0.11.0):** the in-app prominent disclosure with consent (below). Record a short screen video of it for the declaration: open the panel, show the disclosure, tap **Agree** and land in Android's accessibility settings; then do it again and tap **No thanks** and stay in Still with the feature off. Upload the video unlisted to YouTube or Google Drive and paste the link.

**Is this an accessibility tool?** No. Leave `isAccessibilityTool="false"` as it is. Launchers and assistants are named as not eligible.

**Describe how your app uses the AccessibilityService API** (keep within the field's limit):

> Still is a home screen app. Its accessibility service is optional, off by default, and does two user-requested things.
>
> 1. **Dictate in any app.** When the user is typing in another app's text field, Still shows a small microphone button at the screen edge. Only when the user taps it does Still record. It transcribes the speech on the device and inserts the text into the focused field, using ACTION_SET_TEXT or paste. The service reads only window types and bounds (to know whether a keyboard is showing) and the focused editable node. It never acts in password fields, never taps or navigates, and never acts without a tap.
> 2. **App and website blocks the user sets up.** When an app the user blocked in Still comes to the front, Still shows its own block screen over it, and Back goes home. The service reads only the package name of the window in front. For websites the user blocked, while a supported browser (Chrome, Brave, Firefox, Edge, Samsung Internet) is in front, it reads the text of that browser's address bar node to match it against the blocked sites. The block is a fixed rule set by the user (if blocked app X opens, show the block screen); nothing is planned or decided autonomously. The user can always turn the service off or uninstall Still, and blocks never prevent that.
>
> No data read through the service is stored or sent to anyone. The only exception is diagnostics: the package name of the app involved (or the name of a blocked site that matched), never any text, sent only to the user's own paired computer if they set one up.

**Does the app collect or share personal and sensitive data through the API?** No (see above). If the form insists on the diagnostics note, answer "Yes, only app package names and matched blocked-site names, sent to the user's own computer".

### The in-app disclosure

Built in 0.11.0 (`AccessibilityDisclosure`, both builds; see [implementation](../implementation.md#the-accessibility-switch)). Still's own dialog, shown every time before Still opens Android's accessibility settings while the switch is off: from Settings › Dictation's **Turn on in Android settings**, Blocked apps' **Catch them everywhere**, and the block form's **Turn on the accessibility switch**. Two buttons, **No thanks** and **Agree**. Only **Agree** opens settings; **No thanks** changes nothing. It's separate from every other disclosure. Final copy:

> **Still’s accessibility switch**
>
> Turning it on in Android settings lets Still do two things you set up.
>
> • **Dictate in any app.** While you type, a small wave appears at the edge. Tap it and speak, and Still types your words into the box you’re in. It never touches password boxes.
>
> • **Block apps and sites everywhere.** When an app you blocked opens, Still sees which app it is and covers it. In Chrome, Brave, Firefox, Edge and Samsung Internet it reads the web address, to catch sites you blocked.
>
> It reads nothing else on screen, and shares nothing it sees.
>
> Some bank apps, like Nubank, refuse to open while it’s on. You can turn it off any time, here in Still or in Android settings.
>
> [No thanks] [Agree]

Where the switch shows as on (Settings › Dictation, Blocked apps), a quiet line repeats the bank warning, "Some bank apps, like Nubank, refuse to open while Still’s accessibility switch is on.", with **Switch it off** (`disableSelf()`) and **Accessibility settings**.

The declaration video was recorded on the emulator (debug build, light theme): Settings › Dictation › Turn on in Android settings, the disclosure, Agree, Android's accessibility settings with Still's entry highlighted; then back, the disclosure again, No thanks, still in Still with the switch off. Re-record it from a `play` build before submitting if the reviewer asks for the store build.

## Health Connect (required: Health apps declaration)

Play Console › App content › Health apps. Choose the fitness and wellness category. Data types and justifications:

- **Steps (read):** "Users can create a daily habit such as 'Walk 8,000 steps'. Still reads today's step count to show progress and tick the habit off. Read-only, on device, not stored beyond today's habit state and not shared."
- **Exercise (read):** "Users can create a habit such as 'Exercise 30 minutes'. Still reads today's exercise sessions to total the minutes. Read-only, on device, not shared."
- **Mindfulness (read):** "Users can create a habit such as 'Meditate 10 minutes'. Still reads today's mindfulness sessions to total the minutes. Read-only, on device, not shared."

Still shows its rationale screen (`HealthRationaleActivity`, the `VIEW_PERMISSION_USAGE` alias) as Health Connect requires, and the privacy policy covers it. If Google refuses, drop the three permissions from `src/play/AndroidManifest.xml` with `tools:node="remove"`.

## Usage access (PACKAGE_USAGE_STATS)

There's no dedicated Play form. If the console or a reviewer asks, use:

> Still is a home screen with habits and app blocks. With the user's permission, granted in Android's Usage access settings, it reads today's foreground time for apps the user picked, to track habits such as "less than 30 minutes of Instagram" and show screen time this week. Data stays on the device.

## Notification listener (Catch-up experiment)

There's no dedicated Play form. The service is disabled until the user turns on the Catch-up experiment and grants notification access. If asked:

> Optional experiment, off by default. When the user turns it on and grants notification access, Still reads notifications from apps the user chose, to sort them into "needs you", "for later" and "noise" on its Catch-up screen. It only reads; it never dismisses, replies or sends notification content off the device.

## Location (foreground only)

There's no form, because `ACCESS_BACKGROUND_LOCATION` isn't declared. Approximate location is used for weather. Precise location is used only for blocks the user limits to places.

## Microphone (RECORD_AUDIO)

There's no form. It's asked in context, the first time the user taps talk or dictation.

## Exact alarms, install packages

Not in the `play` build. If the console still shows an exact-alarm or REQUEST_INSTALL_PACKAGES declaration prompt, an old bundle was uploaded: rebuild with `scripts/build-play.sh`, which checks the manifest.
