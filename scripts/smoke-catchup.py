#!/usr/bin/env python3
"""Emulator smoke test for the Catch-up experiment (CatchupExperiment): switching it on, notification access, the
home line, the page (rules, then sorted by the fake ChatGPT), a correction, opening an item, a slow model, a
withdrawn notification, and switching it off.

Use your own emulator only (ANDROID_SERIAL), never a phone: it clears the debug app's data and posts made-up
notifications as the shell (`cmd notification post`). In debug builds a shell notification's tag "App|id" names
the made-up app it stands for. Runs scripts/fake-responses.mjs on FAKE_PORT (default 9150), so it uses no quota.
"""
import json, os, pathlib, re, subprocess, sys, time
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from importlib import import_module
s = import_module('smoke-android')
root, app = s.root, s.app
LISTENER = app + '/dev.still.launcher.CatchupListener'

def post(tag, title, text, *extra):
    s.run('shell', ' '.join(['cmd', 'notification', 'post', *extra, '-t', f"'{title}'", f"'{tag}'", f"'{text}'"]))
def chat(tag, conversation, *messages):
    args = ['-S', 'messaging', '--conversation', f"'{conversation}'"]
    for m in messages: args += ['--message', f"'{m}'"]
    post(tag, conversation, 'x', *args)
def node(label):
    for n in s.tree().iter('node'):
        if n.get('text') == label or n.get('content-desc') == label: return n
def press(label, hold=False):
    n = node(label); assert n is not None, 'missing ' + label
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds'))); x, y = (x1 + x2) // 2, (y1 + y2) // 2
    s.run('shell', 'input', 'swipe', str(x), str(y), str(x), str(y), '900') if hold else s.run('shell', 'input', 'tap', str(x), str(y))
def scroll_press(label, cls=None):
    for _ in range(12):
        hits = [n for n in s.tree().iter('node') if n.get('text') == label and (cls is None or n.get('class') == cls)]
        if hits:
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', hits[0].get('bounds'))); s.run('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)); return
        s.run('shell', 'input', 'swipe', '540', '1800', '540', '900', '300'); time.sleep(0.6)
    raise AssertionError('missing ' + label)
def back(n=1):
    for _ in range(n): s.run('shell', 'input', 'keyevent', '4'); time.sleep(1)
def prefs(): return s.run('shell', 'run-as', app, 'sh', '-c', "'cat shared_prefs/catchup.xml 2>/dev/null; true'")
def component_enabled():
    out = s.run('shell', 'dumpsys', 'package', app)
    return 'dev.still.launcher.CatchupListener' in out.split('enabledComponents:')[1].split('Permissions')[0] if 'enabledComponents:' in out else False

def main():
    assert s.serial != 'emulator-5554' or os.environ.get('STILL_SHARED_EMULATOR_OK'), 'use your own emulator (ANDROID_SERIAL)'
    subprocess.run([s.adb, '-s', s.serial, 'uninstall', app], capture_output=True)  # pm clear keeps component state; a fresh install starts from the manifest's (disabled).
    s.run('install', '-r', '-d', str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))
    s.run('shell', 'pm', 'clear', app); s.no_prompts()
    s.run('shell', 'am', 'force-stop', 'com.android.shell')  # Clears notifications earlier runs posted.
    s.run('shell', 'cmd', 'notification', 'redact_otp_from_untrusted_listeners', 'false')
    port = os.environ.get('FAKE_PORT', '9150'); log = f'/tmp/still-fake-last-{port}.json'
    if os.path.exists(log): os.remove(log)
    fake = subprocess.Popen(['node', str(root/'scripts/fake-responses.mjs')], env=dict(os.environ, PORT=port, FAKE_LOG=log), stdout=subprocess.DEVNULL)
    hook = ['--es', 'debugResponses', f'http://10.0.2.2:{port}/responses']
    try:
        time.sleep(1); s.start(app, *hook); time.sleep(1); s.dismiss_whats_new()
        assert not component_enabled(), 'the listener must ship disabled'
        # Switching it on opens its settings page; access is granted the way the owner would (here by the shell).
        s.open_settings(); scroll_press('Experiments', 'android.widget.Button'); time.sleep(1.2)
        press('Catch-up'); time.sleep(2)
        assert 'Notification access' in s.texts() and component_enabled(), 'switching on should enable the listener and open its page'
        assert any(t.startswith('Not allowed yet') for t in s.texts())
        s.run('shell', 'cmd', 'notification', 'allow_listener', LISTENER); time.sleep(2)
        chat('WhatsApp|family', 'Family', 'Ana:Sunday lunch at 13:00?', 'Rui:I can bring dessert', 'Ana:Pedro, can you bring the wine?')
        chat('WhatsApp|marta', 'Marta', 'Marta:Running late, start without me', 'Marta:Does Thursday still work for you?')
        post('Wolt|promo', 'Weekend deal', '20% off your next order, tonight only')
        post('Messages|code', 'Google', 'G-482913 is your Google verification code.')
        time.sleep(2)
        back(); scroll_press('Catch-up settings'); time.sleep(1.5); scroll_press('Shell'); time.sleep(1)
        assert 'com.android.shell' in prefs(), 'choosing an app should be saved'
        back(3); time.sleep(1.5)
        ui = s.texts(); assert '2 need you' in ui, f'home line (rules: Marta and the code need you): {ui}'
        assert node('Notifications: 2 need you. Open catch-up.') is not None, 'home line content description'
        press('2 need you'); time.sleep(1.5); ui = s.texts()
        assert 'Catch up' in ui and 'Needs you' in ui and 'For later' in ui and 'Marta' in ui, f'page: {ui}'
        assert any(t.startswith('Family') for t in ui) and 'G-482913 is your Google verification code.' in ui
        # Corrections: hold Family (for later by the rules), "This needed me".
        press(next(t for t in ui if t.startswith('Family')), hold=True); time.sleep(1); press('This needed me'); time.sleep(1.5)
        p = prefs(); assert 'corrections' in p and 'Family' not in p and 'wine' not in p, 'a correction is hashes, the app and labels'
        assert 'exp_catchup_correct' in s.run('shell', 'run-as', app, 'cat', 'files/diagnostics.jsonl')
        back(); time.sleep(1.5); assert '3 need you' in s.texts(), 'a correction sticks'
        # Opening an item: the shell can't attach a content intent (it may not send as another package) and has no
        # launcher activity, so only the fallback path is checked here: through the block gate, then "nothing" to open.
        press('3 need you'); time.sleep(1.5); press('Marta'); time.sleep(1.5)
        assert 'exp_catchup_open com.android.shell nothing' in s.run('shell', 'logcat', '-d', '-s', 'Still'), 'tapping an item should try to open it'
        back(); time.sleep(1)

        # Sorted by the (fake) model: reasons, a summary, the code never sent.
        scroll_to = s.open_settings; scroll_to(); scroll_press('Experiments', 'android.widget.Button'); time.sleep(1); scroll_press('Catch-up settings'); time.sleep(1.2)
        scroll_press('Let ChatGPT sort them', 'android.widget.Switch'); time.sleep(0.5); back(3); time.sleep(1)
        press(next(t for t in s.texts() if 'need' in t)); time.sleep(3.5); ui = s.texts()
        assert 'Marta asked you something' in ui and any('not read by ChatGPT' in t for t in ui), f'sorted page: {ui}'
        assert 'Noise' in ui, f'the offer should be noise: {ui}'
        sent = json.load(open(log))['body']; text = sent['input'][0]['content'][0]['text']
        assert '482913' not in text and 'com.android.shell|' not in text and 'tools' not in sent and sent['store'] is False, 'what was sent'
        assert sent['prompt_cache_key'].startswith('still-catchup') and sent['text']['format']['type'] == 'json_schema'
        assert not [l for l in s.run('shell', 'run-as', app, 'sh', '-c', "'cat files/requests.jsonl 2>/dev/null; true'").splitlines() if 'Marta' in l], 'never in the request log'
        assert 'Thursday' not in s.run('shell', 'run-as', app, 'cat', 'files/diagnostics.jsonl'), 'never in diagnostics'
        # A slow model: rules stay, the page says so.
        chat('Signal|slow', 'Tiago', 'Tiago:say this slowly'); time.sleep(6.5)
        assert 'Sorted by rules for now.' in s.texts(), f'timeout: {s.texts()}'
        # Withdrawn (here: snoozed by the shell) notifications leave the page.
        key = next(l for l in s.run('shell', 'cmd', 'notification', 'list').splitlines() if '|Signal|slow|' in l).strip()
        s.run('shell', f"cmd notification snooze --for 600000 '{key}'"); time.sleep(1.5)
        assert 'Tiago' not in s.texts(), 'a withdrawn notification should leave the page'

        # Off: listener disabled, everything forgotten, home as before.
        back(); s.open_settings(); scroll_press('Experiments', 'android.widget.Button'); time.sleep(1); press('Catch-up'); time.sleep(1)
        assert not component_enabled() and 'apps' not in prefs() and 'corrections' not in prefs(), 'off should disable and forget'
        back(2); time.sleep(1); ui = s.texts()
        assert not any('need' in t or 'watching' in t for t in ui), f'home without the line: {ui}'
        print('PASS: catch-up on (listener enabled, access), home line, page by rules, correction stored as hashes and sticking, opening an item, sorting by the fake model (code withheld, no request log, no words in diagnostics), timeout fallback, withdrawn item, off (disabled and forgotten).')
    finally:
        fake.terminate()

if __name__ == '__main__': main()
