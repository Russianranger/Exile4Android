"""Starts and stops the servers through the app's own service, again and again, and looks closely at one that does not stop."""
import random, re, subprocess, sys, time
import android_game as game
import android_servers as servers
import android_smoke as ui
import android_winlator as w
from android_game import GAME, shell, shown

def service(action):
    line = 'am start%s --user 0 -n %s/io.github.russianranger.exile4android.Session -a %s' % ('service' if action == 'cancel' else '-foreground-service', ui.id, action)
    try: servers.inside(line)
    except RuntimeError as refused:
        global told
        if not told: told = True; print('run-as:', str(refused)[-300:], flush=True)
        shell(line)
told = False

def newest():
    return servers.inside('ls files/logs | tail -1').strip()

def dump(why):
    print('#### ' + why, flush=True)
    print(shell('uptime; ps -A -o USER,PID,PPID,STAT,WCHAN,ARGS | grep -E "u0_a|libproot" | grep -v "com[.]android" | cut -c1-170'))
    print(servers.inside('d=files/logs/$(ls files/logs | tail -1); for f in $d/session.log no_backup/game/session.log; do echo "== $f"; tail -20 $f; done', False))
    print(shell("""for p in $(ps -A -o PID,ARGS | grep -E 'libproot|server_session|GameServer' | grep -v grep | awk '{print $1}'); do
        echo "-- $p $(tr '\\0' ' ' </proc/$p/cmdline | cut -c1-90)"; grep -E 'State|TracerPid|SigPnd|ShdPnd|SigBlk|SigIgn|SigCgt|Threads' /proc/$p/status | tr '\\n' ' '; echo; cat /proc/$p/wchan; echo " | $(cat /proc/$p/syscall)"; cat /proc/$p/stack 2>/dev/null | head -8
        ls -l /proc/$p/fd 2>/dev/null | head -8
        for t in /proc/$p/task/*; do echo "$(basename $t) $(cut -d' ' -f3 $t/stat) $(cat $t/wchan) $(cat $t/syscall | cut -c1-60)"; done | sort -k2 | head -60
    done"""))

ui.adb('root'); time.sleep(4); subprocess.run(['adb', 'connect', 'localhost:5600'], capture_output=True)
shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000; svc bluetooth disable')
ui.adb('install', '-g', w.app); shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % ui.id)
shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
ui.click('Open setup'); ui.click('Download'); ui.click('Continue')
w.result('Package verified and installed', 900)
place = 'no_backup/packs/server/' + servers.inside('cat no_backup/packs/server/active').strip() + '/opt/exile/'
for name in 'LocalExile', 'app/GameServer.Core.dll':
    ui.adb('push', w.taught + '/opt/exile/' + name, '/data/local/tmp/taught')
    servers.inside('cat /data/local/tmp/taught > ' + place + name)
shell("mkdir -p '/sdcard/Download/My Games'"); ui.adb('push', w.client, GAME)
ui.reach('Choose folder'); ui.click('Choose folder'); game.pick()
w.result(re.escape('Found Path of Exile 3.29.3c (stand-in for tests, build 0)'), 300)
ui.click('Prepare'); ui.click('Prepare'); ui.click('Password'); ui.adb('shell', 'input', 'text', 'secret99')
if 'mInputShown=true' in shell('dumpsys input_method'): ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
ui.click('Prepare'); w.result('Ready to play', 1800)

rnd = random.Random(time.time()); end = time.monotonic() + 60 * 25; rounds = bad = 0; times = []
while time.monotonic() < end:
    rounds += 1
    began = time.monotonic(); service('play')
    while 'READY' not in servers.inside('cat no_backup/game/session.log 2>/dev/null; cat files/logs/$(ls files/logs | tail -1)/session.log 2>/dev/null', False):
        if time.monotonic() - began > 60: dump('no start in round %d' % rounds); break
        time.sleep(.5)
    ready = time.monotonic(); time.sleep(rnd.choice([.2, 1, 3, 6, 11, 21]) * rnd.random())
    asked = time.monotonic(); service('cancel')
    looked = False
    while not re.search(r'name="interrupted" value="false"', servers.inside('cat shared_prefs/foundation.xml')):
        if time.monotonic() - asked > 20 and not looked: looked = True; bad += 1; dump('round %d does not stop, asked %.1f s after it was ready' % (rounds, asked - ready))
        if time.monotonic() - asked > 140: break
        time.sleep(.5)
    times.append(time.monotonic() - asked)
    if 'itself' in servers.pref('history').split('play')[0]: print('saved directly', flush=True)
    if looked or rounds % 10 == 0: w.say('round', rounds, 'bad', bad, 'stop took %.1f s, at most %.1f' % (times[-1], max(times)), servers.pref('last'))
    time.sleep(1)
print('RESULT rounds', rounds, 'bad', bad, 'slowest %.1f' % max(times))
