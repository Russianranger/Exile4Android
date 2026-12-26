"""Does the sound of a frozen program keep the device awake?"""
import base64, io, re, subprocess, sys, time
sys.path.insert(0, 'tests')
sys.argv = ['x'] + ['x'] * 8
import android_winlator as w
import android_smoke as ui
from android_game import shell

HERE = '/sdcard/Download/My Games/T'
SCREEN = 'com.winlator.cmod.XServerDisplayActivity'


def locks(when):
    power = shell('dumpsys power')
    held = power[power.index('Wake Locks:'):].split('\n\n')[0]
    print('---', when)
    print(held)
    sound = shell('dumpsys media.audio_flinger')
    print(*[l for l in sound.splitlines() if re.search(r'Output thread|Mmap|MMAP|Standby|Active tracks|[Tt]racks|FastMixer|Thread name|Flags', l)][:40], sep='\n')
    print(*[l for l in shell('dumpsys media.aaudio 2>/dev/null || true').splitlines() if l.strip()][:40], sep='\n')
    print('policy', shell('getprop aaudio.mmap_policy; getprop aaudio.mmap_exclusive_policy').split())


def attempt(name, extra):
    program = 'tone.exe'
    print('=====', name, extra.strip(), flush=True)
    shell("rm -rf '%s'; mkdir -p '%s'; rm -f /sdcard/Winlator/logs/*; logcat -c" % (HERE, HERE))
    ui.adb('push', '/tmp/' + program, HERE + '/' + program)
    text = ('[Desktop Entry]\nName=T\nExec=wine ' + ('D:\\My Games\\T\\' + program).replace('\\', '\\\\\\\\') +
            '\nType=Application\nStartupNotify=True\ncontainer_id:1\n\n[Extra Data]\nenvVars=WINEDEBUG=fixme-all\nhudMode=2\n' + extra)
    open('/tmp/T.desktop', 'w').write(text)
    ui.adb('push', '/tmp/T.desktop', HERE + '/T.desktop')
    print(shell("am start -n %s/%s --es shortcut_path '%s/T.desktop' --es shortcut_name T --ei container_id 1" % (w.WINLATOR, SCREEN, HERE.replace('/sdcard', '/storage/emulated/0'))))
    time.sleep(30)
    locks('it plays')
    shell('input keyevent KEYCODE_SLEEP')
    time.sleep(6)
    locks('dark for 6 s')
    time.sleep(30)
    locks('dark for 36 s')
    print(shell("tail -n 2 '%s/tone.txt'" % HERE))
    shell('input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard')
    time.sleep(12)
    locks('light again')
    print('played:', shell("cat '%s/tone.txt' | tail -n 60" % HERE))
    print(shell("logcat -d | grep -iE 'BUFFER TIMEOUT|aaudio|opensl|oboe|alsa|AudioTrack|AudioStream' | tail -40 | cut -c1-220 || true"))
    shell('am force-stop ' + w.WINLATOR)
    time.sleep(3)


shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000')
ui.adb('install', '-g', '/tmp/winlator.apk')
shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % w.WINLATOR)
w.first_run()
shell('am force-stop ' + w.WINLATOR)
attempt('aaudio', '')
attempt('opensles', 'alsaAudioApi=opensles\n')
