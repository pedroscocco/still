# From zero to an internal-test install

In order. **Pedro** = only Pedro can do it (his identity, payment, or his phone). **Coordinator** = an agent in `~/code/still` can do it. Internal testing needs none of the 12-tester, 14-day closed test; that applies only to production.

## 1. Account (Pedro, about 1–3 days, mostly waiting)

1. **Pedro:** pick the Google account that will own Still on Play. A dedicated one is fine, but it must have 2-Step Verification turned on.
2. **Pedro:** go to <https://play.google.com/console/signup> and choose **Yourself (personal account)**.
   - Enter your legal name, address and a contact email. The email is shown publicly on listings.
   - Enter your phone number and confirm it.
   - Answer the questions about your experience and your app plans.
3. **Pedro:** pay the one-time US$25 registration fee.
4. **Pedro:** verify your identity with a government ID when Play asks. Approval usually takes hours to a few days. If Play Console asks to verify access to a physical Android device, do that on the phone with the Play Console app.

## 2. Create the app (Pedro, 10 minutes)

5. **Pedro:** in Play Console › **Create app**:
   - App name: "Still"
   - Default language: English (United States)
   - Type: App
   - Price: Free
   - Accept the declarations.

   Then open **Test and release › App integrity › App signing** and keep the default, **Google-generated app signing key**. Don't upload a key. See the signing plan in [README](README.md).

## 3. Build (coordinator)

6. **Coordinator:** merge `t3/google-play-build` into `~/code/still`.
7. **Coordinator:** run `scripts/build-play.sh`.
   - The first run creates `.local/play-upload.jks` and `.local/play-upload-password`. Back both up privately next to the sideload key.
   - It writes `.local/play/still-<version>.aab` and prints the upload key's SHA-256.
   - Bump the version first only through the normal release flow. Every upload needs a new `versionCode`.
8. **Coordinator:** make sure `.local/no-phone-install` exists while the phone runs the Play build, so `install-phone.sh` never tries to sideload over it.

## 4. Policy work before the first upload (coordinator builds, Pedro checks by eye)

9. **Coordinator:** build the in-app accessibility disclosure (bean "Play: in-app accessibility disclosure"; copy in [permission-declarations.md](permission-declarations.md)).
   - It goes into both builds. It's honest everywhere, and the sideloaded build loses nothing.
   - Add a What's new entry.
   - Check it on the emulator and with `check-motion`.
10. **Coordinator:** record the disclosure video on the emulator: Agree goes to settings; No thanks stays in Still with the feature off. **Pedro:** upload it unlisted to YouTube or Drive.
11. **Coordinator:** fill in the privacy policy's brackets and publish it, for example to GitHub Pages from a new public repo `still-privacy`. **Pedro:** creates the repo if the coordinator has no access, and approves the text, since it carries his name.
12. **Coordinator:** take the store screenshots and make the feature graphic and the 512 px icon ([store-listing.md](store-listing.md)).

## 5. App content forms (Pedro in Play Console, texts ready to paste)

13. **Pedro:** fill in Play Console › **Policy and programs › App content**:
    - **Privacy policy:** the URL from step 11.
    - **Ads:** no ads.
    - **App access:** "All functionality is available without special access". The ChatGPT features need the reviewer's own ChatGPT account, so say so in the notes field.
    - **Content rating:** fill in the questionnaire (utility app, no user-to-user sharing, AI-generated text answers). Expect Everyone or PEGI 3.
    - **Target audience:** 18+.
    - **News app:** no. **Government app:** no. **Financial features:** none.
    - **Data safety:** answers in [data-safety.md](data-safety.md).
    - **Health apps:** Health Connect declaration, texts in [permission-declarations.md](permission-declarations.md).
    - **Accessibility API declaration:** the text and video link from [permission-declarations.md](permission-declarations.md).
14. **Pedro:** fill in the **Main store listing** from [store-listing.md](store-listing.md), with the category set to Personalization. An internal test works with a temporary listing for up to 48 hours, but finishing it now avoids a second pass.

## 6. Internal test (Pedro, 15 minutes)

15. **Pedro:** go to **Test and release › Testing › Internal testing › Testers**. Create an email list with your own Google account (the one signed in to the Play Store on your phone), then save.
16. **Pedro:** go to **Internal testing › Create new release** and upload `.local/play/still-<version>.aab` (the coordinator can put the file somewhere convenient).
    - Release name: the version.
    - Notes: "First Play build."
    - Then **Next › Save and publish**. If the console asks for a declaration this build doesn't need (exact alarm, install packages), stop: the wrong bundle was uploaded.
17. **Pedro:** copy the **opt-in link** from the Testers tab. Open it on the phone, signed in as the tester account, and tap **Accept invite**.

## 7. Install and test on the phone (Pedro)

18. **Pedro:** from the opt-in page, follow "download it on Google Play" and **Install**. It can take a few minutes after publishing before the button appears.
    - Still is currently uninstalled, so this is a fresh install.
    - Never install a sideloaded Still over it: that fails on the signature by design.
19. **Pedro:** set Still as the home app. Pair the companion again: Settings › Your Mac, URL and token. Sign in to ChatGPT again.
20. **Pedro:** test Nubank, the reason for all this:
    1. Open Nubank with Still installed and its accessibility switch **off**. It should open now that Play is the installer.
    2. Turn the switch **on** (through the new disclosure), then open Nubank again.
    3. Report both results with shake-to-report. If (2) is still blocked, Play alone doesn't satisfy Nubank. The fix is then the bank note's proposal 1: dictation as a keyboard instead of accessibility.
21. **Pedro:** in Play Protect (Play Store › profile › Play Protect), confirm Still is no longer flagged.

## Later, only if Still goes public

- **Personal account:** run a closed test with at least 12 testers opted in for 14 days in a row, then apply for production access.
- **Before any public listing:** resolve the ChatGPT/Codex sign-in risk and the AI-content reporting requirement ([README](README.md#policy-risks-ranked), risks 3 and 5).
- **Sideloaded builds on other phones after the 2027 developer-verification rollout:** register the sideload key's SHA-256 for `dev.still.launcher` in Play Console.
