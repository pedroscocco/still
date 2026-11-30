# Blocks outside Still without accessibility

30 November 2026. Spike for the bean "Blocks outside Still without accessibility". It follows proposal 2 of [Why Nubank and Play Protect flag Still](2026-11-30-why-banks-flag-still.md). A working prototype is on branch `t3/blocks-without-accessibility`, behind the experiment **Blocks without accessibility** (`usageblocks`).

## The short answer

**It works, and it doesn't need accessibility or the overlay permission, as long as Still is the default home screen.**

- Still learns which app is in front by polling `UsageStatsManager.queryEvents` for `ACTIVITY_RESUMED`, using the usage access it already has.
- It covers the app by starting the existing `BlockActivity`. Android lets **the default home app** start activities from the background. The system log names this exemption `BAL_ALLOW_ALLOWLISTED_COMPONENT`. When Still isn't home, the same start is refused (`BAL_BLOCK`).
- On the emulator, the block screen starts **0.2–0.4 s after the tap** that opens a blocked app with a 250–500 ms poll. That's **faster than today's accessibility watch** measured the same way (0.9–1.8 s).
- The cost is about **0.5 ms of CPU per poll, in Still and the system together**, and only while the screen is on and some block holds an app. With the 500 ms default that's roughly 0.1% of one core while the screen is on, and nothing while it's off. No foreground service, no notification, no WorkManager and no alarms.
- **Websites can't be blocked this way.** Usage events name the browser, never the page.

**Recommendation:** make this the way app blocks work outside Still. Keep the accessibility service only for blocked websites (and the pebble, until the voice keyboard replaces it). Still can then ask for the accessibility switch only when a block lists a website. Pedro can test it with Nubank first: turn the experiment on, switch Still's accessibility service off, and use the phone for a few days.

## How the prototype works

`UsageBlocksExperiment` and `UsageBlocksWatch`, behind the `experiment_usageblocks` switch. Off means nothing runs.

1. **Where it runs.** On a `HandlerThread` in Still's own process. It starts when the switch turns on, and again whenever the process starts (`StillApp.onCreate`, via a new `Experiment.Background` hook).
2. **When it polls.** Only while the screen is on: `ACTION_SCREEN_ON` and `ACTION_SCREEN_OFF` are registered at run time, and the thread does nothing between them. While no block holds an app, it only checks `blockedPackages()` every 10 s, without asking the system anything.
3. **What it reads.** `queryEvents` since the newest event it has already seen. On Android 15 and later this uses `UsageEventsQuery` with `setEventTypes(ACTIVITY_RESUMED)`, so the system filters the events. The newest `ACTIVITY_RESUMED` package is "what's in front". It reads package names and times only.
4. **What it decides.** It uses `BlockWatch.decide`, the same choice the accessibility watch makes (never-blocked apps, locked or not, calls). While a blocked app stays in front, it asks `Blocks` again every 2 s. That makes a timed unlock running out, a block's hours starting, the day changing and a call ending all cover the app again, within 2 s, without extra timers.
5. **How it covers.** `startActivity(BlockActivity.intent(...))` from the application context, the same intent the accessibility watch uses, with a 1.5 s debounce. Covering doesn't change in any other way.
6. **The accessibility service.** When Still's accessibility service is on, the experiment doesn't cover anything, so two watches never cover the same app. In the Blocked apps page, the "Opened from a notification or recents, they aren't caught" line goes away while the experiment can catch them (Still is home and has usage access), through a new `Experiment.BlocksOutside` hook.
7. **Settings.** Settings › Experiments shows whether it's ready, or what it needs ("Make Still your home", "Allow usage access").

Not built in the prototype: the "A minute left." toast before a timed unlock ends, and blocked websites.

## Measurements

All on an Android 16 (API 36) Pixel 9a emulator (arm64, google_apis image), with Still as home and Clock, YouTube and Calendar blocked. Each run is 6 trials per path (5 for accessibility). Times are medians, from the moment of the tap. The tap time and the system log come from the device's own clock.

- **Notification:** Chrome in front, pull down the shade, tap Clock's running-timer notification.
- **Recents:** from home, open recents, tap the Clock card.

| Watch | Path | Clock resumed | Block screen started (median / max) | Block screen's first frame (median / max) |
|---|---|---|---|---|
| Usage events, 250 ms poll | Notification | 128 ms | **315 / 524 ms** | 1027 / 1469 ms |
| | Recents | 45 ms | **239 / 326 ms** | 765 / 1205 ms |
| Usage events, 500 ms poll | Notification | 93 ms | **412 / 615 ms** | 1277 / 2148 ms |
| | Recents | 21 ms | **388 / 794 ms** | 775 / 1249 ms |
| Usage events, 1000 ms poll | Notification | 196 ms | **834 / 1077 ms** | 1594 / 1879 ms |
| | Recents | 62 ms | **835 / 1081 ms** | 1298 / 1619 ms |
| Accessibility (today) | Notification | n/a | 1761 / 2168 ms (missed 1 of 5) | 2355 / 2548 ms |
| | Recents | n/a | 927 / 1337 ms | 1774 / 2287 ms |

How to read it:

- **"Started"** is when the system accepted the block screen's start. The usage watch is that fast because `ACTIVITY_RESUMED` is recorded the moment the activity resumes, before the app has drawn anything. The usage event reached Still 21–200 ms after the tap. The rest is waiting for the next poll, which adds half the interval on average.
- **"First frame"** is Android's `Displayed` time. It includes the window transition while the blocked app is still animating in, and the emulator's slow software rendering. On a real phone both columns should be shorter. The gap between them is the same whichever watch starts the screen.
- In the notification path, Clock drew its first frame about 220–460 ms after the tap. So with a 250–500 ms poll, the blocked app is seen **for a few hundred milliseconds at most**, often only during its opening animation. That's about what the accessibility watch does today, or better.
- The accessibility watch was slower here. It waits for a window event and then checks the active window's root, which may not belong to the new app yet. In one of 5 notification trials it didn't cover Clock at all within 3 s. I didn't look into that further, since it's outside this spike.
- A 4-minute wait in Chrome before the next notification tap made no difference. The watch was still running, and covered Clock in 354 ms.

### Battery and CPU

CPU time from `/proc`, with Chrome in front, a blocked app set, and the screen on:

| Measure | Result |
|---|---|
| The watch's own thread, 250 ms poll | 110 ms of CPU in 100 s (about 0.11% of one core) |
| Still plus system_server, 50 ms poll vs. experiment off, 60 s each | +230 ms in Still, and about +430 ms in system_server (noisy) |
| Per poll | about 0.27 ms in Still, about 0.5 ms with system_server, plus one binder call |
| The watch's thread with the screen off, 40 s | 20 ms, all of it just after the screen went off; then nothing |

What this means:

- With the **500 ms** default it's about 120 polls a minute, or about 60 ms of CPU a minute (0.1% of one core), only while the screen is on. The phone is awake anyway then, so it causes no extra wake-ups. On a real phone that should be well under 1% of a day's battery. That's an estimate from these CPU numbers, not a measurement on a phone battery.
- **Screen off: nothing.** No alarms, no jobs, no wake locks.
- **No blocks: nothing,** apart from a cheap in-process check every 10 s while the screen is on.

### Foreground service, WorkManager or alarms?

None of them is needed, and none would help:

- **The default home's process stays alive and isn't frozen.** With Chrome in front, `dumpsys activity processes` showed Still at `oom adj 600, state HOME` (`HOME_APP_ADJ`). The cached-app freezer only freezes processes at 900 and above. Android also holds the home process (`mHomeProcess`), and that's what the background-start exemption checks. If memory pressure kills it, it comes back the next time home is shown (Home, or Back to home from the block screen), and the watch starts with it, because `StillApp` starts it.
- **A foreground service doesn't allow starting activities from the background.** It hasn't since Android 10: it isn't on the list of exemptions. [1] It would only keep the process at a higher priority, at the cost of a permanent notification and a type to declare. `specialUse` needs a Play Console justification, and `dataSync` is capped at 6 hours a day on Android 15+. [2] It isn't worth it unless the process turns out to be killed often on Pedro's phone.
- **WorkManager** runs at most every 15 minutes, and **alarms** about once a minute at best while idle. Both are far too slow to watch what's in front. They could only restart the watch, and the home process already comes back by itself.
- **Event-driven alternatives don't exist for a normal app.** `UsageStatsManager.registerAppUsageObserver` and `registerUsageSessionObserver` are system APIs (`OBSERVE_APP_USAGE`, signature or privileged). `ActivityManager.getRunningTasks` and `getRunningAppProcesses` only return Still's own. So polling is the only way, and it's cheap.

## Starting the block screen from the background (Android 14–16)

Android refuses activity starts from the background unless one of a list of exemptions applies. [1] What applies to Still:

| Exemption | Applies to Still? | Seen on API 36 |
|---|---|---|
| **The default home app** ("Always allow home application to start activities" in AOSP's `BackgroundActivityStartController`; it checks the home process's uid, or the default home package) | **Yes, while Still is home** | `BAL_ALLOW_ALLOWLISTED_COMPONENT` on every cover, from notification, recents and another app |
| A visible window of its own | Only right after leaving Still's home | `BAL_ALLOW_VISIBLE_WINDOW` for a launch straight from home |
| A bound accessibility service (today's path) | Only with the service on | `BAL_ALLOW_TOKEN` (per implementation.md) |
| `SYSTEM_ALERT_WINDOW`, with a visible overlay window on Android 15+ | Would work, but it's an overlay signal (`UNKNOWN_OVERLAYS`) and one more sensitive permission | Not tried |
| A foreground service | **No**, not an exemption | — |
| A full-screen-intent notification | Only shows full screen while the phone is locked or the screen is off. Otherwise it's a heads-up notification the user must tap. `USE_FULL_SCREEN_INTENT` is meant for calls and alarms from Android 14 | Not suitable |
| Not home, none of the above | — | **`BAL_BLOCK`: "Background activity launch blocked!"**, and the blocked app stays in front |

Two details from testing:

- The exemption follows the **process that hosted home**. Right after the home role moved to the Pixel launcher, Still's old process could still cover apps, until it was restarted. After that, every attempt was refused. So the experiment says plainly that it needs Still to be home, and in release builds it doesn't try when Still isn't home.
- Android 15's PendingIntent opt-in rules and Android 17's sender-side opt-in for `IntentSender` don't affect this. Still starts its own activity directly, not through someone else's PendingIntent. [1][3]

The home exemption has been in AOSP since background-start restrictions began in Android 10, and it's still there in Android 16 (API 36), as measured. Google could narrow it in a later release. If it does, the fallback is the overlay permission (exemption 4), which is worse for the banks.

## What can't work without accessibility

| Feature | Without accessibility | Alternatives |
|---|---|---|
| Blocked apps opened from notifications, recents, links or another launcher | **Works** (this experiment) | — |
| Timed unlocks running out, hours starting, day change, call ending while the app stays in front | **Works**, within 2 s (rechecks) | — |
| "A minute left." toast | Not built yet, but easy (same recheck) | — |
| **Blocked websites** in browsers | **No.** Usage events and every other public API name the browser, never the page or address | (1) **Block the browser app instead** for blocks that list sites (blunt). (2) A **local VPN** (`VpnService`) that refuses DNS for the listed domains. It works in every browser and app, sees only the domain names asked for, and needs no accessibility. But it takes over Android's single VPN slot (no Tailscale at the same time, which matters for the companion), shows a key icon, and some banks also distrust an unknown VPN. (3) **Private DNS** with a filtering provider (NextDNS and similar) that Pedro sets up himself, outside Still. (4) Keep accessibility **only for site blocks**, and say so on the page. Recommended for now: (4), with (2) as a separate spike if site blocks matter to Pedro |
| The dictation pebble | No (it types into other apps) | The voice keyboard (`InputMethodService`), another agent's task |
| Covering split-screen or freeform windows reliably | Partly. `ACTIVITY_RESUMED` fires for each resumed app, but the cover takes the whole screen | Same as today, in practice |
| Still not the default home | **No.** The cover is refused (`BAL_BLOCK`) | The overlay permission (an `UNKNOWN_OVERLAYS` risk), or accessibility as today |
| Usage access switched off by the user | Nothing is caught. The experiment panel says so, and the Blocked apps line comes back | — |

One honest gap: someone determined can switch off usage access, or make another launcher the default home, to get around blocks. Today the accessibility switch has the same kind of gap. The commitment-lock text in Blocks still mentions only the accessibility switch. If this graduates, that text should mention usage access too (not changed here).

## Does it fix Nubank?

Very likely, for blocks. Usage access isn't one of the capabilities the Play Integrity "app access risk" verdict reports (capture, control, overlays). [4] Starting Still's own activity draws no overlay over the bank app. Nothing here is an accessibility service. The previous note's evidence is that the accessibility service is what Nubank reacts to. Pedro's test from that note covers this: with the experiment on and the service off, Nubank should open. **Not tested with Nubank.** That needs Pedro's phone.

## Recommendation

1. **Graduate this into Blocks after Pedro has tried it for a few days.** When Still is home and has usage access, use the usage-events watch for app blocks, and stop sending people to Settings › Accessibility for them. Keep the 500 ms poll. 250 ms halves the wait for about 0.1% more of a core while the screen is on. Pick 250 ms if the brief flash of the app bothers Pedro.
2. **Ask for the accessibility switch only when a block lists a website,** and say that this is the only reason. Move the "A minute left." toast into the shared recheck.
3. **Don't add a foreground service** unless diagnostics show the watch dying (watch for `exp_usageblocks_watch start` after long gaps with no Still activity). Then make it a `specialUse` service whose notification explains why, starting it only while some block holds an app.
4. If site blocks turn out to matter without accessibility, run a separate spike on a **local DNS-filtering VPN**, and check it against Tailscale (the companion) and Nubank.

## How to try it

Settings › Experiments › **Blocks without accessibility**. It needs Still as home and usage access, and the panel offers both. Turn Still's accessibility service off in Android's settings to test it alone. While the service is on, the experiment steps aside.

On an emulator, debug builds read `experiment_usageblocks_poll_ms` (a long, in the `still` prefs) to try other intervals, and log `StillUsageBlocks: cover … late=…` lines with the time from the resume event to the cover.

## Sources

1. Android Developers, *Restrictions on starting activities from the background*. <https://developer.android.com/guide/components/activities/background-starts>
2. Android Developers, *Foreground service timeouts*. <https://developer.android.com/develop/background-work/services/fgs/timeout>
3. Android Developers, *Secure background activity launches*. <https://developer.android.com/guide/components/activities/secure-bal>
4. Android Developers, *Play Integrity API: app access risk*. <https://developer.android.com/google/play/integrity/app-access-risk>
5. AOSP, `BackgroundActivityStartController` (`frameworks/base/services/core/java/com/android/server/wm/`): the home app exemption.
