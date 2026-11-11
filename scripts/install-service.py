#!/usr/bin/env python3
"""Install the companion as a per-user macOS LaunchAgent (no sudo)."""
import os, pathlib, plistlib, shutil, subprocess
root = pathlib.Path(__file__).resolve().parent.parent
node = shutil.which('node')
codex = shutil.which('codex')
if not node or not codex:
    raise SystemExit('Install Node 22+ and Codex CLI first.')
subprocess.run([node, str(root / 'scripts/setup.mjs')], cwd=root, check=True)
local = root / '.local'
plist = pathlib.Path.home() / 'Library/LaunchAgents/dev.still.companion.plist'
plist.parent.mkdir(parents=True, exist_ok=True)
data = {
    'Label': 'dev.still.companion', 'ProgramArguments': [node, str(root / 'backend/server.mjs')],
    'WorkingDirectory': str(root), 'RunAtLoad': True, 'KeepAlive': True,
    'EnvironmentVariables': {'PATH': str(pathlib.Path(codex).parent)+':'+str(pathlib.Path(node).parent)+':/opt/homebrew/bin:/usr/bin:/bin', 'HOME': str(pathlib.Path.home())},
    'StandardOutPath': str(local/'service.log'), 'StandardErrorPath': str(local/'service-error.log'),
    'ThrottleInterval': 10,
}
with plist.open('wb') as f: plistlib.dump(data, f)
subprocess.run(['launchctl','bootout',f'gui/{os.getuid()}/dev.still.companion'], capture_output=True)
subprocess.run(['launchctl','bootstrap',f'gui/{os.getuid()}',str(plist)],check=True)
print('Installed dev.still.companion. Keep this checkout at its current path while the service uses it.')
