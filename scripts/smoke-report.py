#!/usr/bin/env python3
"""Emulator-only: shake-to-report and crash capture against a local companion. Uses no Codex queries.

Clears the debug app's data. Start a companion first, for example with a throwaway token/data dir:
  STILL_TOKEN_FILE=/tmp/t STILL_DATA_DIR=/tmp/d PORT=9139 node backend/server.mjs
then run: STILL_TOKEN_FILE=/tmp/t STILL_TEST_PORT=9139 python3 scripts/smoke-report.py
"""
import importlib.util, json, os, pathlib, subprocess, time, urllib.request
root = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('ui', root/'scripts/smoke-android.py'); ui = importlib.util.module_from_spec(spec); spec.loader.exec_module(ui)
port = os.environ.get('STILL_TEST_PORT', '9137')
token = pathlib.Path(os.environ.get('STILL_TOKEN_FILE', root/'.local/token')).read_text().strip()
app = 'dev.still.launcher.debug'

def api(path):
    request = urllib.request.Request(f'http://127.0.0.1:{port}{path}', headers={'Authorization': 'Bearer '+token})
    return json.load(urllib.request.urlopen(request))
def wait(check, what, seconds=20):
    for _ in range(seconds):
        result = check()
        if result: return result
        time.sleep(1)
    raise AssertionError('Timed out waiting for '+what)
def shake():
    # Emulator console sensor injection: three jolts well above 2.2 g, spaced past the per-jolt debounce.
    for _ in range(3):
        ui.run('emu', 'sensor', 'set', 'acceleration', '35:0:9.8'); time.sleep(0.15)
        ui.run('emu', 'sensor', 'set', 'acceleration', '0:9.8:0'); time.sleep(0.1)
def bounds(label):
    for node in ui.tree().iter('node'):
        if node.get('text') == label or node.get('content-desc') == label:
            return list(map(int, __import__('re').findall(r'\d+', node.get('bounds'))))
    raise AssertionError('Missing UI element: '+label)

ui.run('install', '-r', str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))
ui.run('shell', 'pm', 'clear', app); ui.no_prompts()
ui.run('shell', 'am', 'start', '-n', app+'/dev.still.launcher.MainActivity'); time.sleep(3); ui.dismiss_whats_new()
ui.open_settings(); ui.tap_scrolling('https://your-mac.ts.net:8444'); ui.type_text(f'http://10.0.2.2:{port}'); ui.run('shell', 'input', 'keyevent', '4')
ui.tap_scrolling('Pairing token (leave blank to keep)'); time.sleep(1); ui.type_text(token); ui.run('shell', 'input', 'keyevent', '4')
ui.tap_scrolling('Save connection'); ui.run('shell', 'input', 'keyevent', '4'); time.sleep(1)

def type_slowly(text):
    # A busy emulator's keyboard drops keys from one long `input text`; a word at a time lands.
    for i, word in enumerate(text.split(' ')): ui.type_text((' ' if i else '') + word); time.sleep(0.6)
def open_report():
    for attempt in range(3):
        shake(); time.sleep(1.5)
        if any(n.get('text') == 'Report' for n in ui.tree().iter('node')): return
    raise AssertionError('Shake did not open the report screen')
def keyboard():
    try: return 'mInputShown=true' in ui.run('shell', 'dumpsys', 'input_method')
    except subprocess.CalledProcessError: return None  # A busy emulator's dumpsys sometimes fails; ask again.
def keyboard_is(up, what): wait(lambda: keyboard() == up, what, 8)
def new_report(before):
    return wait(lambda: next((r for r in api('/v1/reports')['reports'] if r['id'] not in before and r['kind'] == 'report'), None), 'report upload')
def caption(): return [t for t in ui.texts() if t in ('Screenshot', 'Marked · will be sent')]
def mark():
    x1, y1, x2, y2 = bounds('Screenshot. Draw to mark it.')  # The view; the screenshot is centred in it.
    cx, cy = (x1+x2)//2, (y1+y2)//2
    ui.run('shell', 'input', 'swipe', str(cx-150), str(cy-150), str(cx+50), str(cy+50), '400')

before = {r['id'] for r in api('/v1/reports')['reports']}
open_report()
keyboard_is(True, 'the keyboard to rise with the report page')
nodes = list(ui.tree().iter('node'))
assert any(n.get('content-desc') == 'Screenshot. Tap to mark it.' for n in nodes), 'the screenshot thumbnail should always be there'
assert not any(n.get('content-desc', '').startswith('Kind:') or n.get('content-desc') == 'Add screenshot' for n in nodes), 'no kind picker or screenshot toggle'
assert 'Tap to mark it up. Only sent if marked.' in ui.texts() and caption() == ['Screenshot'], ui.texts()

# Marked: the screenshot and the marked copy are sent.
ui.tap('Screenshot. Tap to mark it.'); time.sleep(0.8); keyboard_is(False, 'the keyboard to stay down while marking'); ui.tap('Circle'); mark()
ui.tap('Done'); time.sleep(0.8); keyboard_is(True, 'the keyboard to return with the note')
assert caption() == ['Marked · will be sent'], ui.texts()
ui.tap('What happened, or what should change?'); time.sleep(2); type_slowly('Smoke test: make the app list larger'); time.sleep(2); ui.run('shell', 'input', 'keyevent', '4')
ui.tap('Send')
report = new_report(before)
full = api('/v1/reports/'+report['id'])
assert full['note'] == 'Smoke test: make the app list larger' and full['screen'] == 'home' and full['kind'] == 'report', full
assert full['images'] == ['screen', 'marked'], full['images']
assert any(e['name'] == 'settings' and e['kind'] == 'screen' for e in full['events']), 'activity trail missing'
assert 'Still' in full['log'], 'own logcat missing'

# Opened and marked, then cleared (and a tap beside the screenshot, which marks nothing): nothing is sent but the words.
time.sleep(2); open_report(); keyboard_is(True, 'the keyboard to rise again')
ui.tap('Screenshot. Tap to mark it.'); time.sleep(0.8); mark(); ui.tap('Clear'); time.sleep(0.3)
x1, y1, x2, y2 = bounds('Screenshot. Draw to mark it.'); ui.run('shell', 'input', 'tap', str(x1+3), str((y1+y2)//2))
ui.run('shell', 'input', 'keyevent', '4'); time.sleep(0.8); keyboard_is(True, 'the keyboard to return after Back')
assert caption() == ['Screenshot'], ui.texts()
ui.tap('What happened, or what should change?'); time.sleep(2); type_slowly('Smoke test: words only'); time.sleep(2); ui.run('shell', 'input', 'keyevent', '4')
ui.tap('Send')
plain = api('/v1/reports/'+new_report(before | {report['id']})['id'])
assert plain['note'] == 'Smoke test: words only' and plain['images'] == [], plain.get('images')

ui.run('shell', 'am', 'crash', app); time.sleep(2)
# The crash is already on disk; end the dying process (as dismissing Android's crash dialog would) before relaunching.
ui.run('shell', 'am', 'force-stop', app); time.sleep(1)
ui.run('shell', 'am', 'start', '-n', app+'/dev.still.launcher.MainActivity')
crash = wait(lambda: next((r for r in api('/v1/reports')['reports'] if r['kind'] == 'crash' and r['id'] not in before), None), 'crash upload', 30)
assert api('/v1/reports/'+crash['id'])['events'][0]['stack'], 'crash stack missing'
print('PASS: shake opened report with the thumbnail and keyboard up (down while marking, back after Done); a marked screenshot uploaded as screen + marked with trail/logs; cleared marks sent the note alone, no images; forced crash reported after relaunch.')
print('Report', report['id'], 'plain', plain['id'], 'crash', crash['id'])
