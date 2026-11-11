#!/usr/bin/env python3
"""Exercise the debug launcher on an emulator against a running local companion."""
import os, pathlib, re, subprocess, time, xml.etree.ElementTree as ET
root=pathlib.Path(__file__).resolve().parent.parent
adb=os.environ.get('ADB',str(pathlib.Path.home()/'Library/Android/sdk/platform-tools/adb'))
serial=os.environ.get('ANDROID_SERIAL','emulator-5554')
def run(*args): return subprocess.check_output([adb,'-s',serial,*args],text=True)
def tree():
    for attempt in range(4):
        run('shell','rm','-f','/sdcard/still-ui.xml')
        run('shell','uiautomator','dump','/sdcard/still-ui.xml')
        try:
            result=ET.fromstring(run('shell','cat','/sdcard/still-ui.xml'))
            if list(result): return result
        except (subprocess.CalledProcessError, ET.ParseError): pass
        time.sleep(1)
    raise AssertionError('No UI tree')
def tap(label):
    for item in tree().iter('node'):
        if item.get('text','').casefold()==label.casefold() or item.get('content-desc')==label:
            x1,y1,x2,y2=map(int,re.findall(r'\d+',item.get('bounds')))
            run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2)); return
    raise AssertionError('Missing UI element: '+label)
def type_text(value): run('shell','input','text',value.replace(' ','%s'))
def main():
    run('install','-r',str(root/'android/app/build/outputs/apk/debug/app-debug.apk'))
    run('shell','pm','clear','dev.still.launcher.debug')
    run('shell','am','start','-n','dev.still.launcher.debug/dev.still.launcher.MainActivity')
    time.sleep(3)
    tap('Apps'); assert any(n.get('text')=='Find an app' for n in tree().iter('node'))
    tap('Back'); tap('Settings'); tap('https://your-mac.ts.net:8444'); type_text('http://10.0.2.2:9137')
    run('shell','input','keyevent','4')
    tap('Pairing token (leave blank to keep)'); type_text((root/'.local/token').read_text().strip())
    run('shell','input','keyevent','4'); tap('Save connection'); tap('Back'); tap('Open assistant')
    tap('Ask anything'); type_text('Reply exactly: Connected from Android.'); tap('Send'); run('shell','input','keyevent','4')
    for attempt in range(30):
        ui=tree()
        if any(n.get('text')=='Connected from Android.' for n in ui.iter('node')): break
        time.sleep(1)
    else: raise AssertionError('Assistant did not reply on device')
    run('shell','am','force-stop','dev.still.launcher.debug')
    run('shell','am','start','-n','dev.still.launcher.debug/dev.still.launcher.MainActivity'); time.sleep(1); tap('Open assistant')
    assert any(n.get('text')=='Connected from Android.' for n in tree().iter('node'))
    print('PASS: app list, pairing, real Codex reply, and conversation persistence after process restart.')

if __name__ == '__main__': main()
