#!/usr/bin/env python3
"""Update an already-installed older release in the emulator via HTTPS.
Requires STILL_TEST_URL, a running companion publishing a newer signed release,
and an older release installed as dev.still.launcher. Clears release app data.
"""
import importlib.util, os, pathlib, time
spec=importlib.util.spec_from_file_location('ui',pathlib.Path(__file__).with_name('smoke-android.py'))
ui=importlib.util.module_from_spec(spec); spec.loader.exec_module(ui)
run,tap,type_text,tree=ui.run,ui.tap,ui.type_text,ui.tree
url=os.environ['STILL_TEST_URL']
run('shell','pm','clear','dev.still.launcher'); ui.no_prompts('dev.still.launcher')
run('shell','am','start','-n','dev.still.launcher/.MainActivity'); time.sleep(3)
ui.open_settings(); ui.tap_scrolling('https://your-mac.ts.net:8444'); type_text(url); run('shell','input','keyevent','4')
tap('Pairing token (leave blank to keep)'); type_text((ui.root/'.local/token').read_text().strip()); run('shell','input','keyevent','4'); ui.tap_scrolling('Save connection')
run('shell','appops','set','dev.still.launcher','REQUEST_INSTALL_PACKAGES','allow')
ui.tap_scrolling('Check for update'); time.sleep(2); tap('Download')
for _ in range(12):
    texts=[n.get('text','').casefold() for n in tree().iter('node')]
    if 'update' in texts: tap('Update'); break
    time.sleep(1)
else: raise AssertionError('Android installer did not appear')
import json
expected=json.loads((ui.root/'.local/releases/latest.json').read_text())['versionCode']
for _ in range(20):
    if f'versionCode={expected} ' in run('shell','dumpsys','package','dev.still.launcher'): break
    time.sleep(1)
else: raise AssertionError('Installed version did not change')
print('PASS: authenticated HTTPS update download, verification, Android confirmation, and version upgrade.')
