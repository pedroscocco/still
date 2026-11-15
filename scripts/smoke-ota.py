#!/usr/bin/env python3
"""Emulator-only OTA test with debug builds and a throwaway companion. Uses no Codex queries; clears the debug app.

Installs v10 with adb, publishes v11: Still downloads it while open and installs once it is out of view
(asking once if Android requires approval). Then publishes v12, which must install with no prompt at all.
"""
import hashlib, importlib.util, json, os, pathlib, secrets, subprocess, tempfile, time
root = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('ui', root/'scripts/smoke-android.py'); ui = importlib.util.module_from_spec(spec); spec.loader.exec_module(ui)
app, port = 'dev.still.launcher.debug', os.environ.get('STILL_TEST_PORT', '9141')
work = pathlib.Path(tempfile.mkdtemp(prefix='still-ota-')); releases = work/'releases'; releases.mkdir()
token = secrets.token_hex(32); (work/'token').write_text(token)
env = dict(os.environ, ANDROID_HOME=os.environ.get('ANDROID_HOME', str(pathlib.Path.home()/'Library/Android/sdk')))

def build(code):
    subprocess.run([str(root/'android/gradlew'), '-p', str(root/'android'), ':app:assembleDebug', f'-PstillVersionCode={code}', f'-PstillVersionName=0.3.{code}-test', '-q'], env=env, check=True, stdout=subprocess.DEVNULL)
    out = work/f'v{code}.apk'; out.write_bytes((root/'android/app/build/outputs/apk/debug/app-debug.apk').read_bytes()); return out
def publish(apk, code):
    (releases/'still.apk').write_bytes(apk.read_bytes())
    (releases/'latest.json').write_text(json.dumps({'versionCode': code, 'versionName': f'0.3.{code}-test', 'applicationId': app, 'sha256': hashlib.sha256(apk.read_bytes()).hexdigest()}))
def installed(): return next(int(l.split('versionCode=')[1].split()[0]) for l in ui.run('shell', 'dumpsys', 'package', app).splitlines() if 'versionCode=' in l)
def wait_for(code, seconds=40):
    for _ in range(seconds):
        if installed() == code: return True
        time.sleep(1)
    return False
def leave_still(): ui.run('shell', 'input', 'keyevent', '3')  # HOME: the emulator's own launcher, so Still stops.
def open_still(): ui.run('shell', 'am', 'start', '-n', app+'/dev.still.launcher.MainActivity'); time.sleep(3); ui.dismiss_whats_new()

apks = {code: build(code) for code in (10, 11, 12)}
server = subprocess.Popen(['node', str(root/'backend/server.mjs')], cwd=root, env=dict(os.environ, PORT=port, STILL_TOKEN_FILE=str(work/'token'), STILL_RELEASE_DIR=str(releases), STILL_DATA_DIR=str(work/'data')), stdout=subprocess.DEVNULL)
try:
    time.sleep(1)
    ui.run('install', '-r', '-d', str(apks[10])); ui.run('shell', 'pm', 'clear', app); ui.no_prompts(); assert installed() == 10
    open_still()
    ui.open_settings(); ui.tap_scrolling('https://your-mac.ts.net:8444'); ui.type_text(f'http://10.0.2.2:{port}'); ui.run('shell', 'input', 'keyevent', '4')
    ui.tap('Pairing token (leave blank to keep)'); ui.type_text(token); ui.run('shell', 'input', 'keyevent', '4'); ui.tap_scrolling('Save connection')
    ui.run('shell', 'appops', 'set', app, 'REQUEST_INSTALL_PACKAGES', 'allow')

    publish(apks[11], 11); leave_still(); open_still(); time.sleep(4)  # Resume checks and stages v11.
    leave_still()
    if wait_for(11, 25): first = 'silent'
    else:
        open_still(); ui.tap('Install')
        for _ in range(15):
            if any(n.get('text', '').casefold() == 'update' for n in ui.tree().iter('node')): ui.tap('Update'); break
            time.sleep(1)
        assert wait_for(11), 'v11 was not installed after approval'; first = 'approved once'
    print('v10 -> v11:', first)

    time.sleep(35)  # Android holds off a second silent update from the same installer for ~30 s.
    publish(apks[12], 12); open_still(); time.sleep(4); leave_still()
    assert wait_for(12), 'v12 was not installed automatically'
    texts = [n.get('text', '') for n in ui.tree().iter('node')]
    assert not any(t.casefold() in ('update', 'install') for t in texts), 'an install prompt appeared'
    open_still(); ui.open_settings(); ui.tap_scrolling('Save connection'); assert any(n.get('text') == f'http://10.0.2.2:{port}' for n in ui.tree().iter('node')), 'settings lost'
    events = json.loads(subprocess.check_output(['node', '-e', f'''fetch("http://127.0.0.1:{port}/v1/diagnostics",{{headers:{{Authorization:"Bearer {token}"}}}}).then(r=>r.json()).then(j=>console.log(JSON.stringify(j.events.filter(e=>e.name.startsWith("update")).map(e=>e.name+" "+e.detail))))''']))
    print('Update diagnostics:', events)
    assert any(e.startswith('updated 11 -> 12') for e in events), 'update completion not reported'
    print('PASS: v11 staged and installed (' + first + '); v12 installed silently in the background; settings kept.')
finally:
    server.terminate()
