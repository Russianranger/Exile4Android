"""Does a program with sound survive being frozen again and again?"""
import re, subprocess, sys, time
sys.path.insert(0, 'tests')
sys.argv = ['x'] + ['x'] * 8
import android_winlator as w
import android_smoke as ui
from android_game import shell

HERE = '/sdcard/Download/My Games/T'
SCREEN = 'com.winlator.cmod.XServerDisplayActivity'


def running(program):
    return [r for r in shell('ps -A -o PID,STAT,ARGS').splitlines() if program in r and 'winhandler' not in r and 'explorer' not in r]


def attempt(name, program, extra, cycles=14, dark=12, light=7):
    print('=====', name, extra.strip(), flush=True)
    shell("rm -rf '%s'; mkdir -p '%s'; rm -f /sdcard/Winlator/logs/*; logcat -c; logcat -b crash -c" % (HERE, HERE))
    ui.adb('push', '/tmp/' + program, HERE + '/' + program)
    text = ('[Desktop Entry]\nName=T\nExec=wine ' + ('D:\\My Games\\T\\' + program).replace('\\', '\\\\\\\\') +
            '\nType=Application\nStartupNotify=True\ncontainer_id:1\n\n[Extra Data]\nenvVars=WINEDEBUG=fixme-all\nhudMode=2\n' + extra)
    open('/tmp/T.desktop', 'w').write(text)
    ui.adb('push', '/tmp/T.desktop', HERE + '/T.desktop')
    shell("am start -n %s/%s --es shortcut_path '%s/T.desktop' --es shortcut_name T --ei container_id 1" % (w.WINLATOR, SCREEN, HERE.replace('/sdcard', '/storage/emulated/0')))
    time.sleep(25)
    print('runs:', running(program))
    for i in range(cycles):
        shell('input keyevent KEYCODE_SLEEP')
        time.sleep(dark)
        frozen = running(program)
        shell('input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard')
        time.sleep(light)
        now = running(program)
        print(i, 'frozen:', [r.split()[1] for r in frozen], 'then:', [r.split()[1] for r in now], flush=True)
        if not now:
            print('IT IS GONE')
            break
    print(shell("logcat -d | grep -E 'Killing|phantom|Phantom|lowmemory|lmkd| died|signal [0-9]+ .SIG|Fatal signal|Abort message|AndroidALSA|OboeAudio|restartIfDisabled|AAudio  ' | grep -v CompositionEngine | tail -45 | cut -c1-240 || true"))
    print('--- crashes')
    print(shell("logcat -b crash -d | grep -vE '^-----' | tail -90 | cut -c1-230 || true"))
    print('--- what Wine said')
    print(shell('cat /sdcard/Winlator/logs/* 2>/dev/null | tail -30 | cut -c1-300 || true'))
    shell('am force-stop ' + w.WINLATOR)
    time.sleep(3)


shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000')
ui.adb('install', '-g', '/tmp/winlator.apk')
shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % w.WINLATOR)
w.first_run()
w.counting()
shell('am force-stop ' + w.WINLATOR)
import os
which = os.environ['WHICH'].split()
KINDS = {'fast': ('stand-in.exe', 'fexcorePreset=PERFORMANCE\n'), 'fast-silent': ('silent.exe', 'fexcorePreset=PERFORMANCE\n'),
         'long': ('stand-in.exe', 'fexcorePreset=PERFORMANCE\n', 7, 42), 'long-careful': ('stand-in.exe', '', 7, 42)}
for name in which:
    attempt(name, *KINDS[name])
