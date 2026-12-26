"""How far does a program in the real Winlator get with its pictures, on an Android without a graphics chip?"""
import base64, io, re, subprocess, sys, time
sys.path.insert(0, 'tests')
sys.argv = ['x'] + ['x'] * 8
import android_winlator as w
import android_smoke as ui
from android_game import shell

HERE = '/sdcard/Download/My Games/T'
SCREEN = 'com.winlator.cmod.XServerDisplayActivity'


def show(name):
    from PIL import Image
    try:
        image = Image.open(io.BytesIO(ui.adb('exec-out', 'screencap', '-p'))).convert('RGB')
    except Exception as error:
        print('no picture:', error)
        return
    image.thumbnail((900, 900))
    out = io.BytesIO()
    image.save(out, 'JPEG', quality=75)
    data = base64.b64encode(out.getvalue()).decode()
    print('@@@', name)
    for i in range(0, len(data), 900):
        print('@@', data[i:i + 900])


def attempt(name, program, env, seconds=30, more=''):
    print('=====', name, program, env, flush=True)
    shell("rm -rf '%s'; mkdir -p '%s'; rm -f /sdcard/Winlator/logs/*; logcat -c" % (HERE, HERE))
    ui.adb('push', '/tmp/' + program, HERE + '/' + program)
    shell("echo 'rush 100' > '%s/how.txt'" % HERE)
    text = ('[Desktop Entry]\nName=T\nExec=wine ' + ('D:\\My Games\\T\\' + program).replace('\\', '\\\\\\\\') +
            '\nType=Application\nStartupNotify=True\ncontainer_id:1\n\n[Extra Data]\nenvVars=' + env + '\nhudMode=2\n' + more)
    open('/tmp/T.desktop', 'w').write(text)
    ui.adb('push', '/tmp/T.desktop', HERE + '/T.desktop')
    print(shell("am start -n %s/%s --es shortcut_path '%s/T.desktop' --es shortcut_name T --ei container_id 1" % (w.WINLATOR, SCREEN, HERE.replace('/sdcard', '/storage/emulated/0'))))
    time.sleep(seconds)
    show(name)
    print('steps:', shell("cat '%s/steps.txt' 2>&1 || true" % HERE))
    print('note:', shell("cat '%s/started.txt' 2>&1 || true" % HERE))
    print(shell('ls -la /sdcard/Winlator/logs'))
    said = shell('cat /sdcard/Winlator/logs/* 2>/dev/null || true').splitlines()
    fps = [line for line in said if 'fps' in line]
    rest = [line for line in said if 'fps' not in line]
    print(len(said), 'lines, about the rate:', *fps[:3], *fps[-3:], sep='\n')
    print('--- the rest')
    print(*[line[:300] for line in rest[:60]], '...', *[line[:300] for line in rest[-80:]], sep='\n')
    print('--- Android')
    print(shell("logcat -d | grep -iE 'wrapper|vulkan|gralloc|DEBUG|libc +:|fatal|swiftshader|displayx' | grep -v CompositionEngine | tail -40 | cut -c1-260 || true"))
    print(shell("for p in $(pgrep -f 'frames[.]exe'); do echo \"process $p $(cat /proc/$p/comm)\"; for t in /proc/$p/task/*; do echo \"$(cat $t/comm) $(grep Cpus_allowed_list $t/status)\"; done; done; logcat -d | grep -i 'PerfBoost\\|affinity' | tail -8 || true"))
    shell('am force-stop ' + w.WINLATOR)
    time.sleep(3)


shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000')
ui.adb('install', '-g', '/tmp/winlator.apk')
shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % w.WINLATOR)
w.first_run()
w.counting()
shell('am force-stop ' + w.WINLATOR)
attempt('cores', 'frames.exe', 'WINEDEBUG=+fps', 25, 'nativeFpsLimit=30\ncpuList=1,2\nperformanceBoost=0\nfexcorePreset=PERFORMANCE\n')
attempt('plain', 'frames.exe', 'WINEDEBUG=+fps', 25, 'nativeFpsLimit=30\n')
