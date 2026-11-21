#!/usr/bin/env python3
"""Emulator-only: the keyboard keeps coming up (report 36c604f6: it stopped showing anywhere in Still).

Runs the sequence that preceded the report: the shortcut sheet opened and put away many ways (Back, a swipe down and
Home in the middle of its motion), add mode, an app opened from the sheet and a swipe home, T on home. Then it checks
the keyboard really shows (`dumpsys input_method` mInputShown) on the sheet, in the composer and on the report page.
Last, it makes Still's next keyboard request get lost (debug hook `debugImeDrop`) and checks Keyboard's recovery
raises it anyway and logs ime_show_failed / ime_show_recovered.

Clears the debug app's data, makes it the home app, uses no companion and no ChatGPT quota. Set ANDROID_SERIAL to
your own emulator: python3 scripts/smoke-keyboard.py
"""
import importlib.util, pathlib, subprocess, time
root = pathlib.Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('ui', root/'scripts/smoke-android.py'); ui = importlib.util.module_from_spec(spec); spec.loader.exec_module(ui)
app = ui.app; main_activity = app+'/dev.still.launcher.MainActivity'

def sh(*args): return ui.run('shell', *args)
def hook(*extras): subprocess.check_output([ui.adb, '-s', ui.serial, 'shell', 'am', 'start', '-n', main_activity, *extras], stderr=subprocess.DEVNULL)  # Quiet: "delivered to the top-most instance" is expected.
def swipe_sheet(ms=160): hook('--es', 'debugSwipe', f'540,1500,1000,{ms}')  # A steady swipe up from home (motion-check.py's hook).
def keyboard():
    try: return 'mInputShown=true' in sh('dumpsys', 'input_method')
    except subprocess.CalledProcessError: return None  # A busy emulator's dumpsys sometimes fails; ask again.
def keyboard_up(what, seconds=6):
    for _ in range(seconds * 2):
        if keyboard(): return
        time.sleep(0.5)
    raise AssertionError('No keyboard: '+what)
def back(times=1):
    for _ in range(times): sh('input', 'keyevent', '4'); time.sleep(0.8)
def log(): return ui.run('logcat', '-d', '-s', 'Still:I')

ui.run('install', '-r', '-d', str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))
sh('pm', 'clear', app); ui.no_prompts(); sh('pm', 'grant', app, 'android.permission.RECORD_AUDIO')
sh('cmd', 'package', 'set-home-activity', main_activity)  # A swipe home lands on Still, as on Pedro's phone.
ui.start()

# The sheet, put away every way, several times over.
for _ in range(3):
    swipe_sheet(); time.sleep(0.15); back()                                    # Back mid-rise.
    swipe_sheet(60); time.sleep(0.3); sh('input', 'swipe', '540', '900', '540', '2000', '80'); time.sleep(1)  # Swiped down early.
    swipe_sheet(); time.sleep(0.2); sh('input', 'keyevent', '3'); time.sleep(1)  # Home mid-rise.
swipe_sheet(); keyboard_up('shortcut sheet'); print('sheet: keyboard up')
ui.tap('Add a shortcut'); time.sleep(1); keyboard_up('add mode'); print('add mode: keyboard up')
back(2)
swipe_sheet(); time.sleep(1); ui.type_text('sett'); time.sleep(1); sh('input', 'keyevent', '66'); time.sleep(2)  # Go: opens Settings.
assert 'com.android.settings' in ui.top(), 'Go did not open Settings'
sh('input', 'swipe', '540', '2415', '540', '1300', '150'); time.sleep(2)  # The home gesture.
swipe_sheet(); keyboard_up('sheet after an app and the home gesture'); print('sheet after an app: keyboard up'); back()

# T on home, then the composer.
ui.tap('Talk to the assistant'); time.sleep(1.5)
if 'Type instead' in [n.get('content-desc') for n in ui.tree().iter('node')]: ui.tap('Type instead'); time.sleep(1)
keyboard_up('composer'); print('composer: keyboard up'); back(2)

# The report page.
hook('--ez', 'debugReport', 'true'); time.sleep(2)
assert 'Report' in ui.texts(), 'Report page did not open'
keyboard_up('report page'); print('report: keyboard up'); back(2)

# A lost request: Keyboard notices within about a second and raises it another way.
ui.run('logcat', '-c'); hook('--ei', 'debugImeDrop', '1'); time.sleep(0.5)
swipe_sheet(); keyboard_up('sheet after a lost request', 5)
for _ in range(10):  # The recovery is logged as the keyboard's insets arrive, a moment after mInputShown.
    lines = log()
    if 'ime_show_recovered' in lines: break
    time.sleep(0.5)
assert 'ime_show_failed' in lines and 'ime_show_recovered' in lines, 'Recovery not logged:\n'+lines[-2000:]
print('lost request: recovered and logged'); back()
print('Keyboard smoke passed.')
