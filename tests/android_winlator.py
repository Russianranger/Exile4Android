"""The whole path on Android 13 with an ARM64 processor: this app, the real servers, and the real Winlator with a small
Windows program in the game's place. Only the game itself and the Thor's graphics card are missing."""
import os
from pathlib import Path
import re
import subprocess
import sys
import time

import android_game as game
import android_servers as servers
import android_smoke as ui
from android_game import GAME, press_play, shell, shown

WINLATOR = 'com.winlator.vanilla'
app, winlator, client, taught, stand_in = sys.argv[1:]
began = time.monotonic()


def say(*text):
    print('%5.0f s ' % (time.monotonic() - began), *text, flush=True)


def front():
    """The app that has the main screen."""
    found = re.search(r'topResumedActivity=\S+ \S+ ([\w.]+)/', shell('dumpsys activity activities'))
    return found and found[1]


def result(text, limit=150):
    """The app has ended its task with these words, and nothing of it is left running."""
    pattern = re.compile(text)
    servers.until(text, lambda: pattern.fullmatch(servers.pref('last')) and 'name="interrupted" value="false"' in servers.inside('cat shared_prefs/foundation.xml'), limit)
    rows = [row.split(None, 2) for row in shell('ps -A -o USER,PID,ARGS').splitlines()]
    user, = [row[0] for row in rows if row[-1] == ui.id]
    assert [row[-1] for row in rows if row[0] == user] == [ui.id], [row for row in rows if row[0] == user]
    assert not servers.awake(), 'wake lock kept'
    say(servers.pref('last'))


def windows():
    """What Winlator still runs."""
    return [row for row in shell('ps -A -o ARGS').splitlines() if re.search(r'(?i)[.]exe|wineserver', row)]


def children():
    """Android 12 and later allow 32 child processes, all apps together, and end those of the least important app first."""
    rows = [row.split(None, 1) for row in shell('ps -A -o USER,ARGS').splitlines()]
    users = {user for user, line in rows if line in (ui.id, WINLATOR)}
    return [line[:50] for user, line in rows if user in users and line not in (ui.id, WINLATOR)]


def closed():
    """Winlator has gone by itself, and the player is back in this app."""
    servers.until('the end of Winlator', lambda: front() == ui.id and not windows(), 30)
    say('Winlator has closed, and this app is in front')


def seconds():
    """How long the game has been running, as the helper beside it says."""
    line = shell("cat '%s/LocalExile/game.status' 2>/dev/null || true" % GAME).split()
    return int(line[1]) if line[:1] == ['run'] else -1


def started():
    return dict(line.split('=', 1) for line in shell("cat '%s/started.txt'" % GAME).lstrip('\ufeff').splitlines() if '=' in line)


def play(how, picture=None):
    """Presses Play, with the stand-in told what to do, and waits for its window."""
    shell("echo '%s' > '%s/how.txt'; rm -f '%s/started.txt'" % (how, GAME, GAME))
    press_play()
    say('Play')
    servers.until('the game', lambda: 'started.txt' in shell("ls '%s'" % GAME).split(), 180)
    say('The game runs')
    if picture:
        time.sleep(3)
        ui.save(picture)


def back():
    """The player looks at this app, and so covers the game."""
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    shown('The servers run on this device')


def first_run():
    """Winlator's own questions, answered as the guide says."""
    shell('am start -W -n %s/com.winlator.cmod.MainActivity' % WINLATOR)
    for _ in range(100):
        try:
            ui.adb('shell', 'uiautomator', 'dump', '/sdcard/e4.xml')
            page = ui.adb('exec-out', 'cat', '/sdcard/e4.xml').decode()
        except subprocess.CalledProcessError:
            continue
        if 'text="Container-1"' in page:
            say('Winlator has container 1:', *re.findall(r'text="([^"]*Proton[^"]*)"', page))
            ui.save('winlator-ready')
            return
        for answer in 'Grant permissions', 'Continue':
            node = re.search(r'<node [^>]*text="%s"[^>]*>' % answer, page)
            if node and 'enabled="true"' in node[0]:
                left, top, right, bottom = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node[0]).groups())
                ui.adb('shell', 'input', 'tap', str((left + right) // 2), str((top + bottom) // 2))
                break
        time.sleep(2)
    raise RuntimeError('Winlator asks something else')


def whole():
    shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000; '
          'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0')
    for apk, name in (winlator, WINLATOR), (app, ui.id):
        ui.adb('install', '-g', apk)
        shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % name)
    say('Installed on Android', shell('getprop ro.build.version.release').strip(), shell('getprop ro.product.cpu.abi').strip())
    first_run()

    # The server from its release, over the network, and the test that the guide asks for.
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    ui.click('Open setup')
    pack = os.environ.get('E4_PACK')
    if pack:   # This one has no release yet, so it takes the way of an imported file.
        ui.adb('push', pack, '/data/local/tmp/pack.zip')
        servers.inside('am start-foreground-service -n %s/io.github.russianranger.exile4android.Session -a install-server -d file:///data/local/tmp/pack.zip' % ui.id)
    else:
        ui.click('Download')
        ui.click('Continue')
    result('Package verified and installed', 900)
    ui.click('Run test')
    result('Servers started, saved and stopped', 300)
    say(servers.pref('serverResult'))

    # LocalExile takes a game only by its checksum. This one has been told that of the stand-in.
    place = 'no_backup/packs/server/' + servers.inside('cat no_backup/packs/server/active').strip() + '/opt/exile/'
    for name in 'LocalExile', 'app/GameServer.Core.dll':
        ui.adb('push', taught + '/opt/exile/' + name, '/data/local/tmp/taught')
        servers.inside('cat /data/local/tmp/taught > ' + place + name)
    shell("mkdir -p '%s'" % Path(GAME).parent)
    ui.adb('push', client, GAME)
    ui.reach('Choose folder')
    ui.click('Choose folder')
    game.pick()
    result(re.escape('Found Path of Exile 3.29.3c (stand-in for tests, build 0)'), 300)
    ui.click('Prepare')
    ui.click('Prepare')   # The fields are further down. Without a password this leads there.
    ui.click('Password')
    ui.adb('shell', 'input', 'text', 'secret99')
    if 'mInputShown=true' in shell('dumpsys input_method'):
        ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    ui.click('Prepare')
    say('Prepare')
    time.sleep(30)
    ui.save('preparing')
    result('Ready to play', 1800)
    # From here on something has to run, so the program that setup has made gives way to one that can.
    ui.adb('push', stand_in, GAME + '/Game.patched.exe')

    # The player closes the game himself.
    play('for 60', 'playing')
    first = started()
    print(first)
    assert first['command'].endswith('--patching-server 127.0.0.1:12995') and first['folder'] == r'D:\My Games\PoE', first
    assert first['front'] == '1' and first['settings'] == 'yes' and first['device_type'] == 'DirectX11' and first['dxvk log'] == 'LocalExile', first
    servers.until('the load of the game', lambda: re.search(r'game \d[.]\d cores', shell('dumpsys notification --noredact')), 60)
    programs = children()
    say(len(programs), 'child processes:', programs)
    assert len(programs) <= 26, 'too near to the limit of Android'
    result(r'The game closed after \d+ s[.] Progress saved[.] Servers stopped')
    closed()
    ui.save('closed')

    # The player looks at this app and stops there. Winlator freezes a covered game, so it has to come to the front first.
    play('')
    servers.until('some time in the game', lambda: seconds() >= 20, 60)
    back()
    time.sleep(12)
    still = seconds()
    time.sleep(12)
    say('Covered, the game stands at', still, 's, and later at', seconds(), 's')
    assert seconds() == still, 'a covered game is not frozen'
    ui.save('covered')
    ui.click('Save and stop')
    result('Progress saved[.] Servers stopped')
    closed()

    # It crashes. Wine shows a window for that, which nobody has to close.
    play('crash 6')
    result(r'The game (crashed|closed) after \d+ s.*Progress saved[.] Servers stopped[.] Try the other renderer on the Play page[.]')
    closed()
    ui.save('crashed')

    # Two screens, as on the Thor: this app below, and the sticks and buttons stay with the game.
    shell('settings put global overlay_display_devices 930x810/315')
    time.sleep(4)
    ui.adb('shell', 'input', 'swipe', '200', '200', '1800', '1000', '700')
    ui.click('Setup')
    ui.click('Play')
    play('')
    servers.until('the helper', lambda: seconds() >= 0, 30)
    back()
    ui.click('Lower screen')
    time.sleep(4)
    ui.save('two-screens')
    assert front() == WINLATOR, 'the game does not have the main screen'
    before = seconds()
    for count, touch in enumerate((None, 'Diagnostics', 'Play'), 1):
        if touch:
            game.tap_below(touch)
        shell('input keyevent KEYCODE_W')
        servers.until('key %d in the game' % count, lambda: started()['keys'] == str(count), 15)
    time.sleep(10)
    assert seconds() > before, 'the game stands still'
    say('The game goes on, and gets the keys')
    game.tap_below('Save and stop')
    result('Progress saved[.] Servers stopped')
    shell('settings delete global overlay_display_devices')
    servers.until('the end of Winlator', lambda: not windows(), 30)
    time.sleep(4)
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)

    # Too hot. The game closes, although nobody touches anything.
    play('')
    shell('dumpsys battery unplug; dumpsys battery set temp 480')
    result('The device got too hot, battery 48 °C[.] Let it cool down[.] Progress saved[.] Servers stopped')
    shell('dumpsys battery reset')
    closed()
    print(shell("cat '%s/LocalExile/sessions.csv'; ls -la '%s' '%s/LocalExile'" % (GAME, GAME, GAME)))
    print('This app, the real servers and Winlator', shell('dumpsys package %s | grep versionName' % WINLATOR).strip(), 'worked together')


if __name__ == '__main__':
    try:
        whole()
    finally:
        print(shell('logcat -d | grep -E " E AndroidRuntime|XServerDisplay|GuestProgram|winhandler|Exile4" | tail -40'))
        ui.evidence()
