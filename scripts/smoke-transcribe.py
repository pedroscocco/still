#!/usr/bin/env python3
"""Emulator-only: Better transcription's tiers (Transcribe.java) against the local fake of ChatGPT's dictation endpoint.

Uses no ChatGPT quota and no real sign-in: the debug hook `debugResponses` points Still at scripts/fake-responses.mjs,
and `debugTierTranscribe` runs files/home-listen.wav (copied from scripts/fixtures/dictation.wav) through the tiers
without any UI, writing {text, tier, fallback} to files/tier-transcribe.json. Clears the debug app's data.
The speech model isn't downloaded, so the on-device tier answers "" in the first part; what's checked is which tier
ran and why. The second part drives every entry point (home send, home T, composer, report, dictate anywhere) with
the tier off, on, and failing, using files/fake-parakeet.txt as a stand-in for the on-device model (debug builds), and
checks silence, signed out and airplane mode. Dictate anywhere uses Contacts' "Create contact" form on the emulator.

  ANDROID_SERIAL=emulator-5556 FAKE_PORT=9161 python3 scripts/smoke-transcribe.py
"""
import importlib.util, json, os, pathlib, re, struct, subprocess, time, urllib.request
root = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('ui', root/'scripts/smoke-android.py'); ui = importlib.util.module_from_spec(spec); spec.loader.exec_module(ui)
app = ui.app
port = os.environ.get('FAKE_PORT', '9150')
log = f'/tmp/still-fake-last-{port}.json'; uploads = f'/tmp/still-fake-last-{port}-transcribe.json'

def mode(name):
    urllib.request.urlopen(urllib.request.Request(f'http://127.0.0.1:{port}/fake/transcribe-mode', data=name.encode(), method='POST'))
def tier(*extras, wait=40):
    """Runs the hook and returns its result."""
    ui.run('shell', 'run-as', app, 'rm', '-f', 'files/tier-transcribe.json')
    ui.start(app, '--es', 'debugResponses', f'http://10.0.2.2:{port}/responses', '--es', 'debugTierTranscribe', 'home-listen.wav', *extras)
    for _ in range(wait * 2):
        try: return json.loads(ui.run('shell', 'run-as', app, 'cat', 'files/tier-transcribe.json'))
        except (subprocess.CalledProcessError, json.JSONDecodeError): time.sleep(0.5)
    raise AssertionError('no result from debugTierTranscribe')
def uploaded():
    try: return json.load(open(uploads))
    except FileNotFoundError: return None
def fresh():
    if os.path.exists(uploads): os.remove(uploads)

def main():
    ui.run('install', '-r', '-d', str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))
    ui.run('shell', 'pm', 'clear', app); ui.no_prompts()
    ui.run('push', str(root/'scripts/fixtures/dictation.wav'), '/data/local/tmp/still-home-listen.wav')
    ui.run('shell', f"run-as {app} sh -c 'mkdir -p files && cat /data/local/tmp/still-home-listen.wav > files/home-listen.wav'")
    fake = subprocess.Popen(['node', str(root/'scripts/fake-responses.mjs')], env=dict(os.environ, PORT=port, FAKE_LOG=log), stdout=subprocess.DEVNULL)
    try:
        time.sleep(1); fresh()
        # Off by default: on-device, and nothing leaves the phone.
        r = tier(); assert r['tier'] == 'DEVICE' and r['fallback'] == 'off', r
        assert uploaded() is None, 'audio must not be uploaded while Better transcription is off'

        ui.start()
        for _ in range(10):  # The What's new card opens on home after the install; on a busy machine it can take a while.
            if 'Got it' in ui.texts(): ui.tap('Got it'); time.sleep(1); break
            time.sleep(1)
        ui.open_settings(); ui.tap_scrolling('Better transcription'); time.sleep(1)
        assert 'dictationCloud" value="true"' in ui.run('shell', 'run-as', app, 'cat', 'shared_prefs/still.xml'), 'the setting did not turn on'
        ui.run('shell', 'input', 'keyevent', '4')

        mode('ok'); fresh(); r = tier()
        assert r == {'text': 'Play some jazz on Spotify, please.', 'tier': 'CLOUD', 'fallback': None}, r
        sent = uploaded(); assert sent['extension'] == 'm4a' and sent['mime'] == 'audio/mp4' and sent['container'] == 'mp4', sent
        assert 4000 < sent['bytes'] < 20000, f"2.5 s at 32 kbps should be ~10 KB, got {sent['bytes']}"
        assert sent['headers']['authorization'] == 'Bearer debug' and sent['headers']['chatgpt-account-id'] == 'debug' and sent['headers']['user-agent'] == 'codex-cli', sent['headers']

        fresh(); r = tier('--ef', 'debugVoiceSeconds', '0')
        assert r['tier'] == 'DEVICE' and r['fallback'] == 'no_speech' and uploaded() is None, 'no speech must never be uploaded'
        for name, reason in [('429', 'http 429'), ('500', 'http 500'), ('garbage', 'bad_response'), ('long', 'rejected too_long')]:
            mode(name); r = tier(); assert r['tier'] == 'DEVICE' and r['fallback'] == reason, (name, r)
        mode('slow'); started = time.time(); r = tier()
        assert r['tier'] == 'DEVICE' and r['fallback'] == 'timeout' and time.time() - started < 15, r
        # The budget covers the round trip (2 s + 30 ms/s); encoding is timed apart (2-5 s with the emulator's software AAC encoder).
        late = [e['detail'] for e in events() if e.get('name') == 'dictation_cloud' and 'timeout' in e.get('detail', '')][-1]
        assert int(re.search(r'(\d+) ms', late).group(1)) < 3000, late

        logged = [json.loads(l) for l in ui.run('shell', 'run-as', app, 'cat', 'files/diagnostics.jsonl').splitlines() if l.strip()]
        cloud = [e for e in logged if e.get('name') == 'dictation_cloud']
        assert len(cloud) >= 7, cloud
        assert not any('jazz' in json.dumps(e).lower() or 'lorem' in json.dumps(e).lower() for e in logged), 'diagnostics must never hold the words'
        print('PASS: off by default (no upload), cloud tier with AAC/M4A, no speech never uploaded, fallback on 429/500/bad reply/made-up length/timeout, dictation_cloud without words.')
        entry_points()
    finally:
        fake.terminate()
        try: ui.run('shell', 'cmd', 'connectivity', 'airplane-mode', 'disable')
        except subprocess.CalledProcessError: pass

# ---- Every entry point through the tiers ----

DEVICE_HEARS = 'play some jazz on spotify please'      # files/fake-parakeet.txt: what "Parakeet" hears in any speech.
DEVICE = 'Play some jazz on spotify please.'           # ...after the fake clean-up (capitalised, full stop).
CLOUD = 'Play some jazz on Spotify, please.'           # The fake endpoint's text (the clean-up leaves it as it is).
STILL_BUSY = ('Transcribing…', 'Tidying up…', 'Listening…', 'Getting ready…')

def put(name, path):
    ui.run('push', str(path), f'/data/local/tmp/still-{name}')
    ui.run('shell', f"run-as {app} sh -c 'cat /data/local/tmp/still-{name} > files/{name}'")
def silence(path, seconds=3):
    data = b'\0\0' * 16000 * seconds
    path.write_bytes(b'RIFF' + struct.pack('<I', 36 + len(data)) + b'WAVEfmt ' + struct.pack('<IHHIIHH', 16, 1, 1, 16000, 32000, 2, 16) + b'data' + struct.pack('<I', len(data)) + data)
def hook(*extras, signed_in=True):
    ui.start(app, *(['--es', 'debugResponses', f'http://10.0.2.2:{port}/responses'] if signed_in else []), *extras)
_screen = None
def screen():
    """One dump, reused by fields() and texts() inside settled(), so the value and the status line are from the same moment."""
    return _screen if _screen is not None else ui.tree()
def fields(): return [n.get('text', '') for n in screen().iter('node') if n.get('class') == 'android.widget.EditText']
def texts(): return [n.get('text', '') for n in screen().iter('node')]
def settled(read, what, seconds=40):
    """Waits until read() has a value and the status line no longer says it's working (both from one dump)."""
    global _screen
    try:
        for _ in range(seconds * 2):
            _screen = ui.tree(); value = read(); shown = texts()
            if value and not any(t in shown for t in STILL_BUSY): return value
            _screen = None; time.sleep(0.5)
    finally: _screen = None
    raise AssertionError(f'{what} did not settle: {ui.texts()}')
def home():
    for _ in range(6):
        texts = ui.texts()
        if 'Done' in texts: ui.tap('Done'); time.sleep(1); continue
        if ui.has('Talk to the assistant') and not any(t in texts for t in ('Report', 'Settings')): return
        ui.run('shell', 'input', 'keyevent', '4'); time.sleep(1)
    raise AssertionError('could not get back to home: ' + str(ui.texts()))
def events(): return [json.loads(l) for l in ui.run('shell', 'run-as', app, 'cat', 'files/diagnostics.jsonl').splitlines() if l.strip()]
def tier_of(path):
    found = [e['detail'] for e in events() if e.get('name') == path + '_tier']
    assert found, f'no {path}_tier event'; return found[-1]

def composer(wav='dictation.wav', signed_in=True):
    hook('--es', 'debugTranscribe', wav, signed_in=signed_in)
    return settled(lambda: next((t for t in texts() if t.startswith('Didn’t catch') or t.startswith('Couldn’t')), '') or (fields() or [''])[0], 'the composer')  # An empty field reads as its hint: the status comes first.
def home_send():
    home(); os.path.exists(log) and os.remove(log)
    ui.tap('Talk to the assistant'); time.sleep(1)
    words = settled(lambda: DEVICE_HEARS if DEVICE_HEARS in texts() else '', 'the live words', 20)  # The preview is always on-device.
    ui.tap(words)
    for _ in range(60):
        try:
            body = json.load(open(log))['body']
            if body['model'] == 'gpt-6.1-terra': return body['input'][0]['content'][0]['text'].strip().splitlines()[-1]
        except (FileNotFoundError, json.JSONDecodeError, KeyError): pass
        time.sleep(0.5)
    raise AssertionError('home did not send: ' + str(ui.texts()))
def home_type():
    home(); ui.tap('Talk to the assistant'); time.sleep(1)
    settled(lambda: DEVICE_HEARS if DEVICE_HEARS in texts() else '', 'the live words', 20)
    before = sum(e.get('name') == 'home_listen_tier' for e in events())
    ui.tap('Type instead')
    for _ in range(60):  # The composer opens at once with the words so far; the final text follows.
        if sum(e.get('name') == 'home_listen_tier' for e in events()) > before: break
        time.sleep(0.5)
    time.sleep(1); value = settled(lambda: (fields() or [''])[0], 'the composer after T')
    ui.run('shell', 'input', 'keyevent', '4'); return value
def report():
    home(); hook('--es', 'debugReportTranscribe', 'dictation.wav')
    time.sleep(3); value = settled(lambda: (fields() or [''])[0], 'the report note', 60)
    ui.run('shell', 'input', 'keyevent', '4'); time.sleep(0.5); ui.run('shell', 'input', 'keyevent', '4'); return value
def pebble():
    m = re.search(r'Still dictation, frame=\[Rect\((\d+), (\d+) - (\d+), (\d+)\)\]', ui.run('shell', 'dumpsys', 'window', 'windows'))
    return tuple(map(int, m.groups())) if m else None
def anywhere():
    ui.run('shell', 'am', 'force-stop', 'com.google.android.contacts')
    ui.run('shell', 'am', 'start', '-a', 'android.intent.action.INSERT', '-t', 'vnd.android.cursor.dir/contact'); time.sleep(4)
    boxes = [n for n in ui.tree().iter('node') if n.get('class') == 'android.widget.EditText']
    time.sleep(4)  # `uiautomator dump` suspends other accessibility services while it runs: let Still's reconnect. No dumps until the words are in.
    for attempt in range(4):  # Just after the app restarts, the service reconnects; a fresh focus brings the pebble.
        # "Last name", just above Company (the first field the dump lists); in Contacts on API 36 the pebble shows for the name fields.
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', boxes[0].get('bounds'))); ui.run('shell', 'input', 'tap', str((x1+x2)//2), str(y1 - 120 - 210 * (attempt % 2)))
        for _ in range(8):
            f = pebble()
            if f: break
            time.sleep(0.5)
        if f: break
    else: raise AssertionError('the dictation pebble did not appear')
    ui.run('shell', 'input', 'tap', str((f[0]+f[2])//2), str((f[1]+f[3])//2)); time.sleep(1.5)
    f = pebble(); time.sleep(4)  # Open: the test WAV plays as the microphone.
    tidied = sum(e.get('name') == 'dictate_anywhere_tidy' for e in events())
    ui.run('shell', 'input', 'tap', str(f[2] - (f[3]-f[1])//2), str((f[1]+f[3])//2))  # The tick, at the pill's far end.
    for _ in range(80):  # Signed in, the clean-up runs after the insert and logs its outcome: then the field is final.
        time.sleep(0.5)
        if sum(e.get('name') == 'dictate_anywhere_tidy' for e in events()) > tidied: break
    # Contacts' name fields don't show their text in the dump, so read what Still did: the length it inserted (the
    # tier's words, before the clean-up) and whether the clean-up swapped them (the fake tidies only lowercase text).
    ui.run('shell', 'am', 'force-stop', 'com.google.android.contacts')
    log = events(); insert = [e['detail'] for e in log if e.get('name') == 'dictate_anywhere_insert']; tidy = [e['detail'] for e in log if e.get('name') == 'dictate_anywhere_tidy']
    assert insert and 'set_text' in insert[-1], f'dictate anywhere inserted nothing: {insert}'
    chars = int(re.search(r'(\d+) chars', insert[-1]).group(1))
    if chars == len(CLOUD) and not tidy[-1].endswith('swapped'): return CLOUD
    if chars == len(DEVICE_HEARS) and tidy[-1].endswith('swapped'): return DEVICE
    raise AssertionError(f'dictate anywhere: {insert[-1]}, {tidy[-1]}')

def entry_points():
    put('fake-parakeet.txt', write(DEVICE_HEARS)); put('dictation.wav', root/'scripts/fixtures/dictation.wav')
    put('dictate-anywhere.wav', root/'scripts/fixtures/dictation.wav')
    quiet = pathlib.Path(f'/tmp/still-silence-{port}.wav'); silence(quiet); put('silence.wav', quiet)
    ui.run('shell', 'settings', 'put', 'secure', 'enabled_accessibility_services', f'{app}/dev.still.launcher.DictateService')
    ui.run('shell', 'settings', 'put', 'secure', 'accessibility_enabled', '1')
    paths = [('composer', composer, 'dictation'), ('home send', home_send, 'home_listen'), ('home T', home_type, 'home_listen'),
             ('report', report, 'report_listen'), ('dictate anywhere', anywhere, 'dictate_anywhere')]
    for setting, transcribe_mode, want, why in [('false', 'ok', DEVICE, 'off'), ('true', 'ok', CLOUD, None), ('true', '500', DEVICE, 'http 500')]:
        hook('--ez', 'debugCloud', setting); mode(transcribe_mode); home()
        for name, run, path in paths:
            fresh(); got = run()
            assert got == want, f'{name}, cloud {setting} {transcribe_mode}: {got!r}, wanted {want!r}'
            detail = tier_of(path)
            assert detail.startswith('cloud' if why is None else 'device') and (why is None or why in detail), f'{name}: {detail}'
            assert (uploaded() is None) == (setting == 'false'), f'{name}: uploaded {uploaded()} with cloud {setting}'
        print(f'PASS: every entry point with Better transcription {"on" if setting == "true" else "off"}' + (f', endpoint {transcribe_mode}' if setting == 'true' else '') + f': {want!r}')

    hook('--ez', 'debugCloud', 'true'); mode('ok')
    fresh(); got = composer('silence.wav')
    assert got == 'Didn’t catch anything.' and uploaded() is None and 'no_speech' in tier_of('dictation'), f'silence: {got!r} {uploaded()}'
    put('home-listen.wav', quiet); home(); fresh(); ui.tap('Talk to the assistant'); time.sleep(5); ui.tap('Listening…')
    for _ in range(20):
        if 'Didn’t catch anything.' in ui.texts(): break
        time.sleep(0.5)
    else: raise AssertionError('home after silence: ' + str(ui.texts()))
    assert uploaded() is None and 'no_speech' in tier_of('home_listen'), uploaded()
    put('home-listen.wav', root/'scripts/fixtures/dictation.wav')
    print('PASS: silence says "Didn’t catch anything." and uploads nothing')

    ui.run('shell', 'am', 'force-stop', app); fresh()  # A fresh process without the debug sign-in: signed out.
    got = composer(signed_in=False)
    assert got == DEVICE_HEARS and uploaded() is None and 'signed_out' in tier_of('dictation'), f'signed out: {got!r}'
    print('PASS: signed out goes on-device (no clean-up, no upload)')

    ui.run('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable'); time.sleep(3); fresh()
    started = time.time(); got = composer(); took = time.time() - started
    ui.run('shell', 'cmd', 'connectivity', 'airplane-mode', 'disable')
    assert got in (DEVICE_HEARS, DEVICE) and uploaded() is None and 'offline' in tier_of('dictation'), f'offline: {got!r} {tier_of("dictation")}'
    assert took < 12, f'offline took {took:.1f} s'  # Includes starting the app and reading the screen; the tier itself skips at once.
    print(f'PASS: airplane mode goes on-device at once ({took:.1f} s to the words, app start included)')

    all_events = events()
    assert not any('jazz' in json.dumps(e).lower() or 'spotify' in json.dumps(e).lower() for e in all_events if e.get('kind') != 'error'), 'diagnostics must never hold the words'
    print('PASS: <path>_tier logged for every path, never words')

def write(text):
    path = pathlib.Path(f'/tmp/still-fake-parakeet-{port}.txt'); path.write_text(text + '\n'); return path

if __name__ == '__main__': main()
