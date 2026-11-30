# Data safety form answers

Play Console › App content › Data safety. These answers describe the `play` build at 0.10.9. In Google's terms, "collected" means the app sends the data off the device. Data that's only processed on the phone isn't collected. We answer conservatively: anything Still sends anywhere is listed as collected, including to OpenAI under the person's own sign-in and to the person's own paired Mac. Google's exemptions (user-initiated transfers, the user's own server) are arguable, and over-declaring is safe while under-declaring is a policy violation.

## Overview questions

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** (HTTPS only; `usesCleartextTraffic="false"` in release) |
| Do you provide a way for users to request that their data is deleted? | **Yes**: uninstalling deletes everything on the phone; nothing is held by the developer. Deletion URL: the privacy policy's "Storage, security and deletion" section |
| Independent security review | No |
| UPI / Families | No |

## Data types

**Shared** (sent to a third party): Google treats a transfer the person starts, to a service they expect, as not sharing. Sending a prompt to the person's own ChatGPT account is exactly that, so mark **Shared: No** throughout and explain it in the purpose.

| Category › Type | Collected | Shared | Ephemeral? | Required or optional | Purposes | Where it goes |
|---|---|---|---|---|---|---|
| Location › Approximate location | Yes | No | Yes | Optional (weather shows without it) | App functionality | Open-Meteo, rounded to about 1 km |
| Location › Precise location | **No** | | | | | Read on the phone only, for place-conditioned blocks |
| Personal info › Name | Yes | No | Yes | Optional | App functionality | OpenAI (the first name the person gives the assistant) |
| Messages › Other in-app messages | **No** | | | | | Still has no messaging |
| Audio › Voice or sound recordings | Yes | No | No | Optional | App functionality | OpenAI only with cloud transcription on (ephemeral); the person's own Mac only when they save a voice sample |
| App activity › Other user-generated content | Yes | No | No | Optional | App functionality, Analytics (debugging the assistant) | Prompts to OpenAI; the request log and reports to the person's own Mac |
| App activity › Installed apps | Yes | No | Yes | Optional | App functionality | App names in assistant requests to OpenAI |
| App activity › App interactions | Yes | No | No | Optional | Analytics | Screen and action events in diagnostics, to the person's own Mac when paired |
| App info and performance › Crash logs | Yes | No | No | Optional | Analytics | The person's own Mac, when paired |
| App info and performance › Diagnostics | Yes | No | No | Optional | Analytics | The person's own Mac, when paired |
| Photos and videos › Photos | Yes | No | No | Optional | App functionality | Report screenshots, only if the person marks one, to their own Mac |
| Health and fitness › Fitness info | **No** | | | | | Steps, exercise and mindfulness are read from Health Connect and stay on the phone |
| Device or other IDs | **No** | | | | | Diagnostics use a random install id, not a device identifier. If the reviewer disagrees, declare "Device or other IDs" for Analytics |
| Financial, Contacts, Calendar, Files and docs, Web browsing history, Emails, SMS | No | | | | | Blocked-site matching reads the address bar on the phone only; nothing is stored or sent |

Before submitting, check every row against the code (`Diagnostics.java`, `RequestLog.java`, `Assistant.java`, `Weather.java`, `VoiceSamples*.java`, `ReportDialog.java`). Update it whenever something new leaves the phone.

## Data handled only on the device (no Data safety entry, but cover it in the privacy policy)

- Accessibility events (focused field, which app is in front, a browser's address bar).
- Usage stats (time in an app).
- Health Connect reads.
- Notifications read by Catch-up.
- Precise location for blocks.
- Bluetooth connection state.
- NFC tag ids.
- Audio transcribed on the phone.
