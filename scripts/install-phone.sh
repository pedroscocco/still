#!/usr/bin/env bash
# Install the latest release straight onto the phone over adb (Tailscale), skipping the update prompt.
# The phone's adb address (e.g. 100.x.y.z:5555) is in .local/phone-adb. If the phone can't be reached,
# nothing breaks: it gets the update the normal way from the companion.
# Reaching it needs wireless debugging paired once, then `adb tcpip 5555` (lost when the phone reboots).
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
APK="$ROOT/.local/releases/still.apk"
# Pedro can pause phone installs (e.g. while a banking app objects to Still): touch .local/no-phone-install.
[ -f "$ROOT/.local/no-phone-install" ] && { echo "Phone installs are paused (.local/no-phone-install); not installing."; exit 0; }
ADDR="${PHONE_ADB:-$(cat "$ROOT/.local/phone-adb" 2>/dev/null)}"
[ -n "$ADDR" ] || { echo "No phone address in .local/phone-adb; the phone will update itself."; exit 0; }
[ -f "$APK" ] || { echo "No release at $APK; run scripts/release.py first." >&2; exit 1; }
"$ADB" connect "$ADDR" >/dev/null 2>&1
if [ "$("$ADB" -s "$ADDR" get-state 2>/dev/null)" != "device" ]; then
  echo "Phone not reachable at $ADDR (rebooted, or adb off); it will update itself with one tap."; exit 0
fi
"$ADB" -s "$ADDR" install -r "$APK" | tail -1
"$ADB" -s "$ADDR" shell dumpsys package dev.still.launcher | grep -m1 versionName | sed 's/^ */Phone now has /'
