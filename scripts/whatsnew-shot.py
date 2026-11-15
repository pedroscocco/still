#!/usr/bin/env python3
"""Screenshot the emulator for a What's new entry: crop a band of the screen and save it as a small JPEG.

    python3 scripts/whatsnew-shot.py NAME TOP BOTTOM [LEFT RIGHT]

TOP/BOTTOM (and optional LEFT/RIGHT) are pixel rows/columns of the device screenshot; the app frames the crop
itself, so a wide band (about 2:1 or wider) of just the change reads best. Writes
android/app/src/main/assets/whatsnew/NAME.jpg (720 px wide) and keeps the full PNG in /tmp for checking.
macOS only (uses sips). Use an emulator, never a personal phone: Still's screens show private data.
"""
import os, pathlib, subprocess, sys
root = pathlib.Path(__file__).resolve().parent.parent
adb = os.environ.get('ADB', str(pathlib.Path.home()/'Library/Android/sdk/platform-tools/adb'))
serial = os.environ.get('ANDROID_SERIAL', 'emulator-5554')
if not serial.startswith('emulator-'): sys.exit('Use an emulator (ANDROID_SERIAL=emulator-…).')
name, top, bottom = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
full = pathlib.Path(f'/tmp/still-whatsnew-{name}.png')
full.write_bytes(subprocess.check_output([adb, '-s', serial, 'exec-out', 'screencap', '-p']))
width = int(subprocess.check_output(['sips', '-g', 'pixelWidth', str(full)], text=True).split()[-1])
left, right = (int(sys.argv[4]), int(sys.argv[5])) if len(sys.argv) > 5 else (0, width)
out = root/'android/app/src/main/assets/whatsnew'/f'{name}.jpg'
crop = pathlib.Path(f'/tmp/still-whatsnew-{name}-crop.png')
subprocess.check_call(['sips', '-c', str(bottom - top), str(right - left), '--cropOffset', str(top), str(left), str(full), '--out', str(crop)], stdout=subprocess.DEVNULL)
subprocess.check_call(['sips', '--resampleWidth', '720', '-s', 'format', 'jpeg', '-s', 'formatOptions', '82', str(crop), '--out', str(out)], stdout=subprocess.DEVNULL)
print(f'{out.relative_to(root)} ({out.stat().st_size // 1024} KB); full screen in {full}')
