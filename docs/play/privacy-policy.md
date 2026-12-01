# Still privacy policy

Published at <https://pedroscocco.github.io/still-privacy/> (public repository `pedroscocco/still-privacy`). Edit here, then copy the policy part to that repository.

**Where to host it.** Play needs a public, active URL that isn't a PDF and isn't geofenced. The companion is reachable only over Pedro's tailnet, so it can't host this page. Options, simplest first:

1. **GitHub Pages** from a small public repository, for example `still-privacy` with this file as `index.md`. It's free, versioned and needs no server. The Still repository itself can stay private.
2. **Google Sites**, a single page. Free, no Git needed.
3. Any static host, such as Netlify, Cloudflare Pages or a personal domain.

Use the same URL in Play Console's **App content › Privacy policy** field and in the store listing.

---

# Privacy policy for Still

*Last updated: 1 December 2026*

Still is a home screen (launcher) for Android made by Pedro Scocco ("I"). This policy says what Still does with your data. Questions: open an issue at <https://github.com/pedroscocco/still-privacy/issues>.

## The short version

Still has no account of its own, no ads, no analytics SDKs and no tracking. Most of what it does happens on your phone. Data leaves the phone only:

- to services you sign in to or turn on yourself (ChatGPT, cloud transcription),
- to the weather service, as your approximate location,
- or to a computer you pair Still with yourself (the "companion" on your own Mac).

The developer runs no server that receives your data. I don't sell or share your data with anyone.

## What Still uses, and why

**Your apps.** Still lists the apps installed on your phone so you can open them, add shortcuts, block them, and so the assistant can open the right app. The list stays on the phone, except that app names are included in assistant requests (see ChatGPT below).

**Location.** Approximate location (rounded to about 1 km) is sent to Open-Meteo (open-meteo.com) to show the weather on the home screen. If you add a block that applies only at certain places, Still checks your precise location on the phone when a blocked app opens. That location is not stored or sent anywhere.

**Microphone.** Still records audio only after you tap the talk or dictation button. Speech is transcribed on the phone by default. If you turn on cloud transcription, the recording is sent to OpenAI under your own ChatGPT sign-in, to be transcribed. Recordings are not kept unless you save one as a voice sample yourself.

**Accessibility service.** If you turn it on in Android's settings, Still's accessibility service does two optional things:
- **Dictate in any app:** it sees whether a keyboard is showing and which text box you're typing in, so it can type your dictated words there. It stays away from password fields.
- **Blocked apps and sites:** it sees which app is in front (by its package name). In supported browsers it reads the web address in the address bar to tell whether a site you blocked is open.

Still doesn't read or keep anything else on screen. Addresses are never stored or sent. Only the name of a blocked site it matched may be noted in diagnostics sent to your own paired computer.

**Voice keyboard (optional).** If you pick "Still voice" as a keyboard, it works like the talk button: it records only while you tap it, transcribes as described above, and types the words into the text box. It doesn't record in password, PIN or card fields, or in incognito browser tabs, and it doesn't keep what you type.

**Usage access.** If you allow it, Still reads how long you've used chosen apps today, to track habits such as "less than 30 minutes of Instagram". With the optional "Blocks without accessibility" experiment, it also checks which app is in front, to cover apps you blocked. This stays on the phone.

**Health Connect.** If you allow it, Still reads your steps, exercise sessions and mindfulness minutes from Health Connect, read-only, to tick off habits. These values stay on the phone. Still never writes to Health Connect or shares this data.

**Notifications (Catch-up, optional experiment, off by default).** If you switch the experiment on and allow notification access, Still reads notifications from the apps you choose, to sort them into what needs you and what can wait. It only reads them, and the summaries stay on the phone.

**Bluetooth and NFC.** These are used only for blocks you set up: whether a paired device you chose is connected, or reading an NFC tag you registered to unlock a block. There's no scanning, and nothing leaves the phone.

**The assistant (ChatGPT).** If you sign in with your own ChatGPT account, your prompt is sent to OpenAI under your account to get a reply, together with your first name, a short "about you" if you wrote one, and the names of your installed apps. OpenAI's privacy policy applies to that data: <https://openai.com/policies/privacy-policy>. Still stores your sign-in token on the phone only.

**The companion (optional).** You can pair Still with a companion program running on your own computer. Paired, Still sends that computer:
- error and crash diagnostics,
- a log of assistant requests and their outcomes,
- reports you choose to send (with a screenshot only if you mark it),
- voice samples you choose to save,
- habit values you set up there.

The companion is software you run yourself. I don't receive this data.

## Storage, security and deletion

- Data on the phone stays in Still's private storage and is excluded from Android backups.
- Everything Still sends uses encrypted connections (HTTPS).
- Uninstalling Still deletes everything it stored on the phone.
- Data on your own paired computer is yours to delete.
- Data sent to OpenAI or Open-Meteo is governed by their policies.

## Children

Still isn't directed at children under 13.

## Changes

If this policy changes, the new version will be posted here with a new date.
