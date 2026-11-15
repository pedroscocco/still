#!/usr/bin/env bash
# Check the phone's report inbox every 5 minutes and ping the coordinator when something is new.
# Needs the webhook URL in .local/reports-webhook-url. Run from the deployed checkout (~/code/still).
# Remove with: scripts/install-heartbeat.sh uninstall
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME=dev.still.report-heartbeat
PLIST="$HOME/Library/LaunchAgents/$NAME.plist"
launchctl bootout "gui/$(id -u)/$NAME" 2>/dev/null || true
rm -f "$PLIST"
[ "${1:-}" = "uninstall" ] && { echo "Removed the report heartbeat."; exit 0; }
NODE="$(command -v node)" || { echo "Install Node 22+ first." >&2; exit 1; }
[ -s "$ROOT/.local/reports-webhook-url" ] || echo "Warning: $ROOT/.local/reports-webhook-url is missing; new reports will be logged, not sent." >&2
mkdir -p "$(dirname "$PLIST")" "$ROOT/.local/logs"
cat > "$PLIST" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$NAME</string>
  <key>ProgramArguments</key><array><string>$NODE</string><string>$ROOT/scripts/report-heartbeat.mjs</string></array>
  <key>EnvironmentVariables</key><dict><key>PATH</key><string>$(dirname "$NODE"):/opt/homebrew/bin:/usr/bin:/bin</string></dict>
  <key>WorkingDirectory</key><string>$ROOT</string>
  <key>StartInterval</key><integer>300</integer>
  <key>RunAtLoad</key><true/>
  <key>StandardOutPath</key><string>$ROOT/.local/logs/$NAME.log</string>
  <key>StandardErrorPath</key><string>$ROOT/.local/logs/$NAME.log</string>
</dict></plist>
PLIST
plutil -lint "$PLIST" >/dev/null
launchctl bootstrap "gui/$(id -u)" "$PLIST"
echo "Installed $NAME. Log: $ROOT/.local/logs/$NAME.log"
