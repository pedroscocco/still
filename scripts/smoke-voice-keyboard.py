#!/usr/bin/env python3
"""Emulator-only: Still's voice keyboard (VoiceKeyboard.java) in other apps, no accessibility service.

Clears the debug app's data. Uses files/fake-parakeet.txt as the speech model (debug builds) and
files/voice-keyboard.wav (scripts/fixtures/dictation.wav) as the microphone, so it needs no download and no ChatGPT
quota (Better transcription and clean-up stay off: signed out). Checks, in Google Messages: live words as composing
text, the final words committed once, X throwing a recording away, holding stop opening the voice-sample page, and T
going back to Gboard. In Chrome: the address bar (the words go in, Go works), a page's password box (refused, the wave
disabled). (Private and PIN-hint fields are covered by VoiceKeyboardTest.) Diagnostics never hold the words.

  ANDROID_SERIAL=emulator-5560 FAKE_PORT=9171 python3 scripts/smoke-voice-keyboard.py
"""
import importlib.util, json, os, pathlib, random, re, time, urllib.parse
root = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('ui', root/'scripts/smoke-android.py'); ui = importlib.util.module_from_spec(spec); spec.loader.exec_module(ui)
app = ui.app
IME = f'{app}/dev.still.launcher.VoiceKeyboard'; GBOARD = 'com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME'
HEARS = 'Hello from the voice keyboard.'
PORT = os.environ.get('FAKE_PORT', '9171')  # The password page's local server: your own port.
assert ui.serial.startswith('emulator-') and ui.serial != 'emulator-5554', 'use your own emulator (ANDROID_SERIAL=emulator-5556 or above)'

def put(name, path):
    ui.run('push', str(path), f'/data/local/tmp/still-vk-{name}')
    ui.run('shell', f"run-as {app} sh -c 'mkdir -p files && cat /data/local/tmp/still-vk-{name} > files/{name}'")
def events():
    try: return [json.loads(l) for l in ui.run('shell', 'run-as', app, 'cat', 'files/diagnostics.jsonl').splitlines() if l.strip()]
    except Exception: return []
def named(name): return [e['detail'] for e in events() if e.get('name') == name]
import xml.etree.ElementTree as ET, subprocess
def tree():
    """Every window, the keyboard's included (plain `uiautomator dump` shows only the app's)."""
    for _ in range(4):
        try:
            ui.run('shell', 'uiautomator', 'dump', '--windows', '/sdcard/still-vk-ui.xml')
            t = ET.fromstring(ui.run('shell', 'cat', '/sdcard/still-vk-ui.xml'))
            if list(t): return t
        except (subprocess.CalledProcessError, ET.ParseError): pass
        time.sleep(1)
    raise AssertionError('No UI tree')
def texts(): return [n.get('text', '') for n in tree().iter('node')]
def node(pred):
    for n in tree().iter('node'):
        if pred(n): return n
def bounds(n): x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds'))); return (x1 + x2) // 2, (y1 + y2) // 2
def tap_desc(desc, long=False):
    n = node(lambda n: n.get('content-desc') == desc)
    assert n is not None, f'no {desc!r} on screen: {texts()}'
    x, y = bounds(n)
    if long: ui.run('shell', 'input', 'swipe', str(x), str(y), str(x), str(y), '900')
    else: ui.run('shell', 'input', 'tap', str(x), str(y))
def calm():
    """A slow emulator now and then shows "isn't responding" for the system or an app: let it wait."""
    w = node(lambda n: n.get('text') == 'Wait')
    if w is not None: ui.run('shell', 'input', 'tap', *map(str, bounds(w))); time.sleep(1)
def wait(cond, what, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        if cond(): return
        calm(); time.sleep(0.5)
    raise AssertionError(f'timed out: {what}')
def current_ime(): return ui.run('shell', 'settings', 'get', 'secure', 'default_input_method').strip()
def field_text(cls='android.widget.EditText'):
    n = node(lambda n: n.get('class') == cls and n.get('focused') == 'true')
    if n is None: n = node(lambda n: n.get('class') == cls)
    return n.get('text', '') if n is not None else None
def panel_up(): return node(lambda n: n.get('content-desc') in ('Talk', 'Stop and put the words in')) is not None

def messages():
    ui.run('shell', 'am', 'force-stop', 'com.google.android.apps.messaging')
    ui.run('shell', 'am', 'start', '-a', 'android.intent.action.SENDTO', '-d', f'sms:555{random.randint(1000000, 9999999)}')  # A new conversation: no draft from an earlier run.
    def tapped():  # The compose box can move while Messages settles: find it and tap it until the keyboard shows.
        calm(); n = node(lambda n: n.get('class') == 'android.widget.EditText')
        if n is None: return False
        ui.run('shell', 'input', 'tap', *map(str, bounds(n))); time.sleep(2); return panel_up()
    wait(tapped, 'the voice keyboard over Messages', 120)

def chrome(url):
    ui.run('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', url, '-p', 'com.android.chrome'); time.sleep(4)
    for _ in range(5):  # Chrome's first-run screens, once per fresh emulator.
        shown = texts(); hit = next((l for l in ('Use without an account', 'Accept & continue', 'No thanks', 'No, thanks', 'Got it', 'Skip') if l in shown), None)
        if hit is None: time.sleep(2); continue  # Another may still come (the notifications prompt arrives late).
        n = node(lambda n: n.get('text') == hit); ui.run('shell', 'input', 'tap', *map(str, bounds(n))); time.sleep(3)

def main():
    ui.run('install', '-r', '-d', str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))
    ui.run('shell', 'pm', 'clear', app); ui.no_prompts()
    ui.run('shell', 'pm', 'grant', app, 'android.permission.RECORD_AUDIO')
    fake = pathlib.Path('/tmp/still-vk-fake-parakeet.txt'); fake.write_text(HEARS + '\n')
    put('fake-parakeet.txt', fake); put('voice-keyboard.wav', root/'scripts/fixtures/dictation.wav')
    assert 'DictateService' not in ui.run('shell', 'settings', 'get', 'secure', 'enabled_accessibility_services'), 'this test runs with no accessibility service'
    ui.run('shell', 'ime', 'enable', GBOARD); ui.run('shell', 'ime', 'set', GBOARD)
    ui.run('shell', 'ime', 'enable', IME); ui.run('shell', 'ime', 'set', IME)

    if os.environ.get('ONLY_CHROME'): return chrome_checks()
    # Messages: listen, live words as composing text, stop, the final words once.
    messages(); assert field_text() in ('', 'Text message', None), field_text()
    tap_desc('Talk'); wait(lambda: HEARS in (field_text() or ''), 'live words in the Messages box', 40)
    tap_desc('Stop and put the words in'); wait(lambda: named('voice_keyboard_insert'), 'the final words')
    time.sleep(1.5); got = field_text()
    assert got == HEARS, f'Messages box after stop: {got!r}'
    assert 'commit' in named('voice_keyboard_insert')[-1] and 'com.google.android.apps.messaging' in named('voice_keyboard_insert')[-1]
    print('PASS: Messages: live words as composing text, then the final words committed once')

    # A second dictation is spaced from the first; X throws one away.
    tap_desc('Talk'); wait(lambda: (field_text() or '').count('Hello') >= 2, 'live words after the first', 40)
    tap_desc('Throw this away'); time.sleep(2)
    assert field_text() == HEARS, f'X left: {field_text()!r}'
    assert named('voice_keyboard_cancel') and 'x' in named('voice_keyboard_cancel')[-1]
    tap_desc('Talk'); wait(lambda: (field_text() or '').count('Hello') >= 2, 'live words again', 40)
    before = len(named('voice_keyboard_insert')); tap_desc('Stop and put the words in')
    wait(lambda: len(named('voice_keyboard_insert')) > before, 'the second insert'); time.sleep(1.5)
    assert field_text() == HEARS + ' ' + HEARS, f'second dictation: {field_text()!r}'
    print('PASS: X drops the recording and the live words; a second dictation lands spaced after the first')

    # Hold stop: the words land, then the voice-sample page opens over Messages.
    tap_desc('Talk'); wait(lambda: (field_text() or '').count('Hello') >= 3, 'live words for the sample', 40)
    tap_desc('Stop and put the words in', long=True)
    wait(lambda: 'SampleActivity' in ui.top(), 'the voice-sample page', 40)
    assert any('keyboard' in d for d in named('voice_keyboard_sample_hold') + named('voice_sample_hold')), named('voice_sample_hold')
    ui.run('shell', 'input', 'keyevent', '4'); time.sleep(2)
    assert 'messaging' in ui.top(), ui.top()
    print('PASS: holding stop puts the words in, then opens the voice-sample page; Back returns to Messages')

    # T: back to Gboard.
    messages(); tap_desc('Back to your keyboard'); time.sleep(2)
    assert current_ime() == GBOARD, current_ime()
    print('PASS: T switches back to the previous keyboard (Gboard)')

    chrome_checks()

def chrome_checks():
    # Chrome: the address bar (URI field with Go) and a page's password box.
    ui.run('shell', 'ime', 'set', IME)
    chrome('about:blank')
    bar = node(lambda n: n.get('resource-id', '').endswith('url_bar') or n.get('resource-id', '').endswith('search_box_text'))
    assert bar is not None, texts()
    ui.run('shell', 'input', 'tap', *map(str, bounds(bar))); wait(panel_up, 'the voice keyboard over Chrome\'s address bar')
    assert 'Go' in texts(), 'the address bar\'s Go'
    tap_desc('Talk'); time.sleep(6); before = len(named('voice_keyboard_insert')); tap_desc('Stop and put the words in')
    wait(lambda: len(named('voice_keyboard_insert')) > before, 'the address bar insert'); time.sleep(1.5)
    assert 'com.android.chrome commit' in named('voice_keyboard_insert')[-1], named('voice_keyboard_insert')[-1]
    assert any(HEARS.rstrip('.') in t for t in texts()), f'address bar: {texts()}'
    print('PASS: Chrome address bar: the words go in, and the field\'s Go is offered')

    page = pathlib.Path('/tmp/still-vk-page'); page.mkdir(exist_ok=True)
    (page/'password.html').write_text('<meta name=viewport content="width=device-width"><input type=password autofocus style="font-size:40px;width:90%;margin-top:40px">')
    server = subprocess.Popen(['python3', '-m', 'http.server', PORT, '--bind', '127.0.0.1', '--directory', str(page)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(1)
    chrome(f'http://10.0.2.2:{PORT}/password.html')
    def refused():  # Chrome doesn't show the page's nodes to uiautomator: the box is where this page puts it (Pixel 9a, 1080 px wide).
        if 'Still never listens in password or PIN boxes.' in texts(): return True
        ui.run('shell', 'input', 'tap', '480', '484'); time.sleep(2); return False
    try: wait(refused, 'the refusal in a password box', 60)
    except AssertionError: server.terminate(); raise
    talk = node(lambda n: n.get('content-desc') == 'Talk'); assert talk is not None and talk.get('enabled') == 'false', 'the wave must be disabled'
    listens = len(named('voice_keyboard_listen')); tap_desc('Talk'); time.sleep(2)
    assert len(named('voice_keyboard_listen')) == listens, 'listened in a password box'
    assert any('password' in d for d in named('voice_keyboard_refused')), named('voice_keyboard_refused')
    server.terminate()
    print('PASS: a password box: refused, the wave disabled, nothing recorded')

    log = json.dumps(events()).lower()
    assert 'hello from' not in log and 'voice keyboard.' not in log, 'diagnostics must never hold the words'
    print('PASS: diagnostics hold packages, lengths and timings, never words')
    ui.run('shell', 'ime', 'set', GBOARD)

if __name__ == '__main__': main()
