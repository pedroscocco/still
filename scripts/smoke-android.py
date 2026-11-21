#!/usr/bin/env python3
"""Emulator smoke test for the home screen and single-turn assistant, plus UI helpers for the other smoke scripts.

Uses debug-build test hooks and a local fake of the ChatGPT stream (scripts/fake-responses.mjs), so it uses
no ChatGPT or Codex quota. Clears the debug app's data. Set STILL_TEST_DICTATION=1 to also download the
~670 MB speech model in the emulator and transcribe a sample recording.
"""
import json, os, pathlib, re, subprocess, time, xml.etree.ElementTree as ET
root = pathlib.Path(__file__).resolve().parent.parent
adb = os.environ.get('ADB', str(pathlib.Path.home()/'Library/Android/sdk/platform-tools/adb'))
serial = os.environ.get('ANDROID_SERIAL', 'emulator-5554')
app = 'dev.still.launcher.debug'

def run(*args): return subprocess.check_output([adb, '-s', serial, *args], text=True)
def tree():
    for attempt in range(4):
        run('shell', 'rm', '-f', '/sdcard/still-ui.xml')
        try:
            run('shell', 'uiautomator', 'dump', '/sdcard/still-ui.xml')  # Now and then killed on a busy emulator: try again.
            result = ET.fromstring(run('shell', 'cat', '/sdcard/still-ui.xml'))
            if list(result): return result
        except (subprocess.CalledProcessError, ET.ParseError): pass
        time.sleep(1)
    raise AssertionError('No UI tree')
def has(description): return any(n.get('content-desc') == description for n in tree().iter('node'))
def texts(): return [n.get('text', '') for n in tree().iter('node')]
def tap(label):
    for item in tree().iter('node'):
        if item.get('text', '').casefold() == label.casefold() or item.get('content-desc') == label:
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', item.get('bounds')))
            run('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2)); return
    raise AssertionError('Missing UI element: '+label)
def tap_scrolling(label):
    """Tap an element that may be below the fold, scrolling down to find it."""
    for _ in range(8):
        try: return tap(label)
        except AssertionError: run('shell', 'input', 'swipe', '540', '1800', '540', '900', '300'); time.sleep(0.5)
    raise AssertionError('Missing UI element: '+label)
def no_prompts(package=app):
    """Pre-grant location so the first-run weather prompt doesn't cover the home screen in tests."""
    run('shell', 'pm', 'grant', package, 'android.permission.ACCESS_COARSE_LOCATION')
def type_text(value): run('shell', 'input', 'text', value.replace(' ', '%s'))
def top(): return run('shell', 'dumpsys', 'activity', 'activities').split('topResumedActivity=')[1].split('\n')[0]
def dismiss_whats_new():
    """After an install over an older build, the What's new card opens once on the home screen; close it."""
    if 'Got it' in texts(): tap('Got it'); time.sleep(1)
def start(package=app, *extras):
    run('shell', 'am', 'start', '-n', package+'/dev.still.launcher.MainActivity', *extras); time.sleep(2)
    if not extras: time.sleep(1); dismiss_whats_new()
def open_settings():
    """Settings is hidden behind a long-press on the home screen."""
    for attempt in range(3):  # A long-press right after a cold start can land before the first frame settles.
        run('shell', 'input', 'swipe', '540', '1300', '540', '1300', '1200'); time.sleep(2)
        if 'Settings' in texts(): return
    raise AssertionError('long-press did not open Settings')

def main():
    run('install', '-r', '-d', str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))  # -d: smoke-ota leaves a higher test version
    run('shell', 'pm', 'clear', app)
    run('shell', 'pm', 'grant', app, 'android.permission.ACCESS_COARSE_LOCATION')
    port = os.environ.get('FAKE_PORT', '9150')  # Override when another test run already uses 9150.
    log = f'/tmp/still-fake-last-{port}.json'
    fake = subprocess.Popen(['node', str(root/'scripts/fake-responses.mjs')], env=dict(os.environ, PORT=port, FAKE_LOG=log), stdout=subprocess.DEVNULL)
    try:
        time.sleep(1); start()
        ui = texts(); assert any(re.fullmatch(r'\d{1,2}:\d{2}', t) for t in ui), 'clock missing'
        assert not {'Apps', 'Settings'} & set(ui), 'home should have no buttons besides the assistant'
        open_settings(); assert 'Sign in with ChatGPT' in texts(); run('shell', 'input', 'keyevent', '4')

        tap('Talk to the assistant'); time.sleep(1); assert has('Dictate'), 'without the speech model, the home button opens the composer, which offers dictation'
        type_text('Cloc')
        assert 'Clock' in texts() and has('Send'), 'app suggestions or send button missing'
        type_text('k'); run('shell', 'input', 'keyevent', '66'); time.sleep(3)
        assert 'deskclock' in top(), 'typing an app name should open it without the model: ' + top()
        run('shell', 'input', 'keyevent', '3'); time.sleep(1)

        hook = ['--es', 'debugResponses', f'http://10.0.2.2:{port}/responses', '--es', 'debugPrompt']
        start(app, *hook, "'Get me directions to the Barbican'"); time.sleep(4)
        assert 'com.google.android.apps.maps' in top(), 'directions should open Maps: ' + top()
        sent = json.load(open(log))['body']
        assert sent['model'] == 'gpt-6.1-terra' and sent['reasoning'] == {'effort': 'low'} and sent['store'] is False and sent['stream'] is True
        assert 'Installed apps' in sent['instructions'] and 'Local time:' in sent['input'][0]['content'][0]['text']
        # Straight back after an action: the request is offered again; "Try something else" asks the model to avoid what it did.
        start()  # Back to Still (the debug build isn't the emulator's home app, so the Home key wouldn't land here).
        assert 'Try something else' in texts() and 'Get me directions to the Barbican' in texts(), 'coming straight back should offer the request again'
        tap('Try something else'); time.sleep(4)
        assert 'came straight back' in json.load(open(log))['body']['input'][0]['content'][0]['text'], 'retry should tell the model what it did'
        assert any('Moorgate' in t for t in texts()), 'retry answer missing'
        tap('Done'); time.sleep(1)

        start(app, *hook, "'How long is a marathon at 5 min per km?'"); time.sleep(4)
        ui = texts(); assert any('3 hours 31 minutes' in t for t in ui) and 'Continue in ChatGPT' in ui, 'answer screen missing'
        assert not any(n.get('class') == 'android.widget.EditText' for n in tree().iter('node')), 'answers must be single-turn (no reply box)'
        tap('Done'); time.sleep(1)

        # The stream is cut after the action: the app still opens, coming back shows no connection error, and the request log has it all.
        start(app, *hook, "'Open the clock and cut the line'"); time.sleep(5)
        assert 'deskclock' in top(), 'the action should run before the stream is cut: ' + top()
        start(); assert not any('reach ChatGPT' in t for t in texts()), 'a cut stream after an action must not show a connection error'
        log_lines = [json.loads(l) for l in run('shell', 'run-as', app, 'cat', 'files/requests.jsonl').splitlines() if l.strip()]
        latest = {}
        for r in log_lines: latest[r['id']] = r
        cut = [r for r in latest.values() if r['text'] == 'Open the clock and cut the line'][-1]
        assert cut['mode'] == 'composer_typed' and cut['outcome'] == 'action' and 'deskclock' in cut['target'] and cut.get('tailError'), f'request log: {cut}'
        assert any(r['outcome'] == 'opened_by_name' and r['text'] == 'Clock' for r in latest.values()), 'opening by name should be logged'
        assert any(r['mode'] == 'retry' and r.get('retryOf') for r in latest.values()), 'Try something else should be logged as a retry'

        start(app, *hook, "'evil link please'"); time.sleep(4)
        assert 'That link can’t be opened.' in texts() and app in top(), 'unsafe link was not refused'

        # Dictation clean-up (no speech model needed): raw text first, then the tidied text; slow or "answering" replies keep the raw text.
        def composer(): return [n.get('text', '') for n in tree().iter('node') if n.get('class') == 'android.widget.EditText']
        dictate = ['--es', 'debugResponses', f'http://10.0.2.2:{port}/responses', '--es', 'debugDictation']
        start(app, *dictate, "'um send the build to tail scale by friday'"); time.sleep(3)
        assert composer() == ['Send the build to Tailscale by friday.'], f'clean-up not applied: {composer()}'
        sent = json.load(open(log))['body']
        assert sent['model'] == 'gpt-6-luna' and sent['reasoning'] == {'effort': 'low'} and sent['store'] is False and 'tools' not in sent
        assert 'never talking to you' in sent['instructions'] and '<transcript>' in sent['input'][0]['content'][0]['text']
        start(app, *dictate, "'say this slowly'"); time.sleep(5)
        assert composer() == ['say this slowly'] and 'Tidied up.' not in texts(), f'slow clean-up should keep the raw text: {composer()}'
        start(app, *dictate, "'whats the capital of france'"); time.sleep(3)
        assert composer() == ['whats the capital of france'], f'an answer must not replace the transcript: {composer()}'

        if os.environ.get('STILL_TEST_DICTATION') == '1':
            run('shell', 'input', 'keyevent', '3'); start(); open_settings(); tap('Download speech model'); tap('Download')
            for _ in range(240):
                if 'verified' in run('shell', 'run-as', app, 'ls', 'files/models/parakeet-tdt-0.6b-v3-int8'): break
                time.sleep(5)
            else: raise AssertionError('speech model download did not finish')
            wav = root/'scripts/fixtures/dictation.wav'
            run('push', str(wav), '/data/local/tmp/still-dictation.wav')
            run('shell', f"run-as {app} sh -c 'cat /data/local/tmp/still-dictation.wav > files/dictation.wav'")
            start(app, '--es', 'debugTranscribe', 'dictation.wav'); time.sleep(25)
            composer = [n.get('text', '') for n in tree().iter('node') if n.get('class') == 'android.widget.EditText']
            assert any('spotify' in t.lower() for t in composer), f'unexpected transcription: {composer}'
        print('PASS: home, hidden settings, instant app launch, model action (Maps), send button, retry after coming straight back, single-turn answer, cut stream after an action, request log, unsafe link refused, dictation clean-up (applied, timeout, rejected answer)'
              + (', on-device dictation' if os.environ.get('STILL_TEST_DICTATION') == '1' else '') + '.')
    finally:
        fake.terminate()

if __name__ == '__main__': main()
