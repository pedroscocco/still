# Still development

Read README.md and docs/implementation.md before changing the app/service protocol.

- Android client: `android/`, Java/native views, Android 13+.
- Mac companion: `backend/`, Node 22+, no runtime package dependencies.
- Validate backend changes with `node --test backend/test/*.test.mjs`.
- Validate Android changes with `./android/gradlew -p android :app:assembleDebug :app:lintDebug`.
- Smoke scripts clear the specified app's data; use only an emulator. `smoke-android.py` uses a local fake of the ChatGPT stream (debug builds only) and no quota.
- The assistant runs on the phone (ChatGPT sign-in, `gpt-6.1-terra`). It may only act through the validated tools in `Actions.java`; add capabilities there, never by interpreting free text.
- This repository is public on GitHub. Never commit secrets, report text or screenshots, real voice recordings, tailnet hostnames, phone addresses or personal emails.
- `.local/` contains private pairing/signing data and releases. Never print or commit secrets. Preserve the existing signing key for updates.
- Keep the release client HTTPS-only. The companion binds to localhost behind Tailscale Serve.
- Assistant replies are text, never device commands. Add future actions through an explicitly validated protocol.
- Do not claim phone actions or device-owner enforcement exist until implemented and tested.
- Bug reports and requests from the phone: in the deployed checkout (`~/code/still`), run `node scripts/inspect.mjs reports new`, then `report <id>`. Images are in `.local/observability/reports/<id>/`. Mark them with `update <id> in_progress|done|wont_fix "<resolution>"`. Reports contain private screenshots; don't copy them into Git.
- The report heartbeat (`scripts/report-heartbeat.mjs`, LaunchAgent `dev.still.report-heartbeat` via `scripts/install-heartbeat.sh` in `~/code/still`) POSTs new report ids to the webhook in `.local/reports-webhook-url`; never print that URL. Check it with `node scripts/report-heartbeat.mjs --dry-run`.
- Releasing: after `scripts/release.py` in `~/code/still`, run `scripts/install-phone.sh` to install straight onto Pedro's phone over adb/Tailscale (address in `.local/phone-adb`). If the phone isn't reachable it says so and the phone updates itself the normal way (one tap). After a phone reboot, adb needs re-enabling: Pedro turns on Wireless debugging, then `adb connect <tailscale-ip>:<port shown>` and `adb tcpip 5555`.
- What's new: every change Pedro can see, and every fixed phone report, gets an entry in `android/app/src/main/assets/whatsnew/entries.json` (newest first: `id`, `version`, `date`, `title`, 1–4 short `points`, `image` or `icon`, and `reports` with the ids of reports it fixes). For the image, show the change on the emulator and run `python3 scripts/whatsnew-shot.py <name> <top> <bottom>` to save a cropped JPEG beside it; use an `icon` when there's nothing to see. Never use report screenshots (private) or put report text in the entry; the phone quotes Pedro's words itself. `node --test backend/test/*.test.mjs` checks the file. See docs/implementation.md#whats-new.
- Pleasant is a core value (PRODUCT.md principles 6–7). Check every visible change on the emulator by eye, and record and check every animation you add or touch with the `check-motion` skill (`.claude/skills/check-motion/SKILL.md`, plain steps around `scripts/motion-check.py` that any agent can follow): no velocity jumps, stalls, double motions or dropped frames you introduced. Report what you checked.
- Experiments (new ideas Pedro can switch off): follow docs/implementation.md#experiments. One `Experiment` per idea in its own files (`<Name>Experiment.java`, `backend/experiments/<id>.mjs`), one line in each registry (`Experiments.ALL`, `backend/experiments/index.mjs`), and reach the app only through `Experiment` hook interfaces at call sites marked `// Experiments hook`. Off by default; off is exactly the app as before (no UI, work, permissions or network). Deleting its files and registry lines must remove it. Diagnostics `exp_<id>_…`, prefs `experiment_<id>`, routes `/v1/experiments/<id>/…`.
- Keep docs aligned with what is delivered; the original roadmap includes future work.
- Work is tracked with [beans](https://github.com/hmans/beans) in `.beans/` (`beans prime` explains usage). If your task names a bean, keep its checklist current and add a `## Summary of Changes` when done.

## Working alongside other agents

Several agents often work on Still at once, each in its own git worktree, coordinated through beans.

- Your brief names your bean. Set it `in-progress`, tick its checklist as you go, and finish with `## Summary of Changes` and `completed`. Put anything you deferred in a new bean (same parent), not in chat.
- Stay inside your bean's scope. If you need a change in shared code another task owns (e.g. the habit model), make the smallest additive change and say so in your summary.
- Commit early and often on your branch (network errors can kill a session). Check `git status` first: never commit emulator dumps or scratch files. Don't push to main, merge, bump the version, or release; the coordinator does that.
- What's new: add your entry at the top of `whatsnew/entries.json` with the version your brief gives (don't bump the app version), and a screenshot via `scripts/whatsnew-shot.py` under a unique name if there's something to see. The coordinator resolves ordering conflicts when merging.
- Emulator: never use emulator-5554 when others might be running. Create your own AVD (`Still_<bean>_Pixel_9a_API_36`) on the next free port (5556, 5558, …), run the fake ChatGPT server on your own `FAKE_PORT`, and never `pkill` processes you didn't start. Delete your AVD when done.
- Before reporting done, run the AGENTS.md validation commands and report the results honestly, including anything you couldn't test.
