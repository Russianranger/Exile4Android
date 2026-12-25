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
    tap('Edit'); time.sleep(2); tap('Compatibility')
    tap('DXVK Version'); names=look('dxvk')
    for i in range(6):
        if any('2.4.1-arm64ec-gplasync' in n for n in names): break
        shell('input swipe 1200 800 1200 400 300'); names=look('dxvk-more-%d' % i)
    if tap('2.4.1-arm64ec-gplasync'):
        for i in range(5): time.sleep(4); names=look('dxvk-after-%d' % i)
        if any(n=='Download' or n=='Install' for n in names): tap('Download') or tap('Install'); time.sleep(15); look('dxvk-download')
    tap('Storage'); look('storage')
    tap('Add drive', part=True); look('add-drive')
    shell('input keyevent KEYCODE_BACK'); look('back-1')
    if 'Containers' not in look('back-2')[:1]: shell('input keyevent KEYCODE_BACK'); look('back-3')
    print(shell('ls -R /data/data/%s/files/contents 2>/dev/null | head -40' % w.WINLATOR))
    tap('Run'); time.sleep(20); look('desktop')
    shell('input keyevent KEYCODE_BACK'); time.sleep(2); names=look('menu')
    for i in range(3):
        if any('exit' in n.casefold() for n in names): break
        shell('input swipe 300 900 300 300 300'); names=look('menu-more-%d' % i)
    tap('Exit'); time.sleep(3); look('after-exit')
    if tap('Exit') or tap('OK') or tap('Yes'): time.sleep(5); look('after-exit-2')
finally:
    print(shell('dumpsys activity activities | grep -i resumed'))
