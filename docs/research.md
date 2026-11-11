# Research and initial decisions

Research date: 2026-11-11. Sources establish platform capabilities; they do not constitute validation on the owner's hardware. Recheck API behavior and distribution policy when implementation begins.

## Platform findings

- Android supports a user-selected Home application through [RoleManager / ROLE_HOME](https://developer.android.com/reference/android/app/role/RoleManager#ROLE_HOME). This enables a custom launcher without a custom OS.
- Minimalist phone [does not replace lock-screen content](https://faq.minimalistphone.com/en/article/after-installing-minimalist-phone-my-lock-screen-remained-unchanged-is-this-expected-134x3yx/). Matching wallpaper is separate from replacing authentication.
- [KeyguardManager](https://developer.android.com/reference/android/app/KeyguardManager) permits lock-screen interaction and activities shown over it; secure dismissal still requires authentication when appropriate. [AOSP Keyguard](https://github.com/aosp-mirror/platform_frameworks_base/blob/main/packages/SystemUI/docs/device-entry/keyguard.md) lives within the system UI implementation.
- Third-party launchers retain system dependencies for navigation. See [Niagara's gesture-navigation notes](https://help.niagaralauncher.app/article/7-gesture-navigation).
- A device-owner controller can enforce supported device policies. See [dedicated-device provisioning](https://developer.android.com/work/dpc/dedicated-devices), [security management](https://developer.android.com/work/dpc/security), and [DevicePolicyManager](https://developer.android.com/reference/android/app/admin/DevicePolicyManager). A work-profile owner is not equivalent to whole-device ownership.
- [Lock task mode](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode) restricts interaction to allowlisted apps. It differs from user-exitable screen pinning and requires evaluation before everyday phone use.
- [Maps URLs](https://developers.google.com/maps/documentation/urls/get-started) can open directions with a specified destination and travel mode without an API key. Resolve ambiguity before constructing the URL.
- [AccessibilityService](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) exposes UI inspection/actions subject to platform and target-app behavior. It is not universal semantic access to apps.
- [Google Play's Accessibility API policy](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en) prohibits autonomous initiation, planning, and execution through that API, with a qualifying accessibility-tool exception; deterministic automation is distinguished. Sideloading does not remove Android's technical restrictions.
- [VoiceInteractionService](https://developer.android.com/reference/android/service/voice/VoiceInteractionService) provides a system-supported custom voice-assistant integration point. Actual invocation and hotword support require device testing.
- [GrapheneOS usage guidance](https://grapheneos.org/usage) covers sandboxed Google Play and app compatibility. Using official GrapheneOS does not grant an ordinary app unrestricted privileges.
- [GrapheneOS build documentation](https://grapheneos.org/build) illustrates the additional work involved in maintaining an OS fork, including vendor files, signing, verified boot, and updates.
- [Olauncher](https://github.com/tanujnotes/olauncher) is a minimal launcher implementation worth studying. Its repository identifies GPL-3.0 licensing; decide the project's licensing approach before incorporating code.

## Initial decisions

1. Start with a launcher and typed actions over a maintained Android OS.
2. Preserve the existing secure lock screen.
3. Separate presentation, action execution, model interpretation, and policy enforcement.
4. Prefer API/intents integrations; defer arbitrary UI automation.
5. Add device-owner management after validating the interaction model.
6. Treat personal sideloading as a working assumption, not a confirmed distribution strategy.
7. Keep Still as a temporary codename; no permanent package namespace or license yet.

## Open questions

- Which phone and Android version will be used? Can a spare device be reset for management experiments?
- Which existing services comprise the owner's stack?
- Which essential apps must work, and what offline behavior is required?
- Is voice processing local, remote, or selectable? What context may leave the device?
- Should restrictions be easy to override, deliberately inconvenient, or administratively enforced?
- Will this remain personal software or become installable by others?
- Does a later lock-screen goal require visual customization, assistant access, or actual authentication-flow changes?
