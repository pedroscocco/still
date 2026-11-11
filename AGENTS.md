# Still development

Read README.md and docs/implementation.md before changing the app/service protocol.

- Android client: `android/`, Java/native views, Android 13+.
- Mac companion: `backend/`, Node 22+, no runtime package dependencies.
- Validate backend changes with `node --test backend/test/*.test.mjs`.
- Validate Android changes with `./android/gradlew -p android :app:assembleDebug :app:lintDebug`.
- Real device smoke scripts consume Codex usage and clear the specified app's data; use only an emulator.
- `.local/` contains private pairing/signing data and releases. Never print or commit secrets. Preserve the existing signing key for updates.
- Keep the release client HTTPS-only. The companion binds to localhost behind Tailscale Serve.
- Assistant replies are text, never device commands. Add future actions through an explicitly validated protocol.
- Do not claim phone actions or device-owner enforcement exist until implemented and tested.
- Keep docs aligned with what is delivered; the original roadmap includes future work.
