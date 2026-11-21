#!/usr/bin/env python3
"""Emulator-only: Better transcription's tiers (Transcribe.java) against the local fake of ChatGPT's dictation endpoint.

Uses no ChatGPT quota and no real sign-in: the debug hook `debugResponses` points Still at scripts/fake-responses.mjs,
and `debugTierTranscribe` runs files/home-listen.wav (copied from scripts/fixtures/dictation.wav) through the tiers
without any UI, writing {text, tier, fallback} to files/tier-transcribe.json. Clears the debug app's data.
The speech model isn't downloaded, so the on-device tier answers "" here; what's checked is which tier ran and why.

  ANDROID_SERIAL=emulator-5556 FAKE_PORT=9161 python3 scripts/smoke-transcribe.py
"""
import importlib.util, json, os, pathlib, subprocess, time, urllib.request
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
        assert r['tier'] == 'DEVICE' and r['fallback'] == 'timeout' and time.time() - started < 8, r

        events = [json.loads(l) for l in ui.run('shell', 'run-as', app, 'cat', 'files/diagnostics.jsonl').splitlines() if l.strip()]
        cloud = [e for e in events if e.get('name') == 'dictation_cloud']
        assert len(cloud) >= 7, cloud
        assert not any('jazz' in json.dumps(e).lower() or 'lorem' in json.dumps(e).lower() for e in events), 'diagnostics must never hold the words'
        print('PASS: off by default (no upload), cloud tier with AAC/M4A, no speech never uploaded, fallback on 429/500/bad reply/made-up length/timeout, dictation_cloud without words.')
    finally:
        fake.terminate()

if __name__ == '__main__': main()
