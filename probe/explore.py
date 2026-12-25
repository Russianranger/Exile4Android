import re, subprocess, sys, time
import xml.etree.ElementTree as ET
import android_smoke as ui
import android_winlator as w
from android_game import shell

def nodes():
    for _ in range(10):
        try:
            ui.adb('shell', 'uiautomator', 'dump', '/sdcard/e4.xml')
            return list(ET.fromstring(ui.adb('exec-out', 'cat', '/sdcard/e4.xml')).iter('node'))
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(1)
    return []

def label(n): return n.get('text') or n.get('content-desc') or ''

def look(name):
    time.sleep(1.5)
    seen = [label(n) for n in nodes() if label(n)]
    ui.save(name); w.say(name + ':', ' | '.join(seen))
    return seen

def tap(text, part=False, last=False):
    for _ in range(12):
        hits = [n for n in nodes() if (text.casefold() in label(n).casefold() if part else label(n).casefold() == text.casefold())]
        if hits:
            l, t, r, b = map(int, re.findall(r'\d+', hits[-1 if last else 0].get('bounds')))
            shell('input tap %d %d' % ((l + r) // 2, (t + b) // 2)); w.say('tapped', text); return True
        time.sleep(.5)
    w.say('NOT FOUND', text); return False

def down(): shell('input swipe 1200 850 1200 350 300')

shell('settings put secure immersive_mode_confirmations confirmed; svc bluetooth disable')
ui.adb('install', '-g', 'winlator.apk'); shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % w.WINLATOR)
w.first_run()
try:
    look('containers')
    tap('Edit'); look('edit')
    if tap('Compatibility'):
        look('compatibility'); down(); look('compatibility-2')
    if tap('DXVK Version', part=True) or tap('DXVK', part=True):
        look('dxvk'); down(); look('dxvk-2'); down(); look('dxvk-3')
        if tap('2.4.1-arm64ec-gplasync', part=True):
            for i in range(6): time.sleep(5); look('dxvk-after-%d' % i)
    shell('input keyevent KEYCODE_BACK'); look('back')
    if tap('Storage', part=False): look('storage')
    if tap('Add drive', part=True): look('add-drive')
finally:
    print(shell('dumpsys activity activities | grep -i resumed'))
