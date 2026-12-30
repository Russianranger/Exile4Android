"""The whole path on Android 13 with an ARM64 processor: this app, the real servers, and the real Winlator with a small
Windows program in the game's place. Only the game itself and the Thor's graphics card are missing."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import android_game as game
import android_servers as servers
import android_smoke as ui
from android_game import GAME, press_play, shell, shown

WINLATOR = 'com.winlator.vanilla'
LAYER = '2.4.1-arm64ec-gplasync'
app, winlator, client, taught, stand_in, frames, archive, logins, packed, archived = sys.argv[1:]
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
    servers.until(text, lambda: pattern.fullmatch(servers.pref('last')) and 'name="interrupted" value="false"' in servers.inside('cat shared_prefs/foundation.xml', False), limit)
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


def replace(program):
    """The program that setup has made cannot run here, so one that can takes its place, also in the app's note about it.
    Without that the app would see that it is another one, and not start it."""
    ui.adb('push', program, GAME + '/Game.patched.exe')
    data = Path(program).read_bytes()
    servers.inside('sed -i "s#^.* Game.patched.exe#%s %d 0 Game.patched.exe#" no_backup/localexile/prepared.txt' % (hashlib.sha256(data).hexdigest(), len(data)))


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


def page():
    """What the screen shows: names of texts and pictures, whether they can be pressed, and where they are."""
    for _ in range(10):
        try:
            ui.adb('shell', 'uiautomator', 'dump', '/sdcard/e4.xml')
            nodes = ET.fromstring(ui.adb('exec-out', 'cat', '/sdcard/e4.xml')).iter('node')
            return [(n.get('text') or n.get('content-desc'), n.get('enabled') == 'true', n.get('bounds')) for n in nodes if n.get('text') or n.get('content-desc')]
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(1)
    return []


def names():
    return [name for name, _, _ in page()]


def press(name, limit=40):
    """Winlator's buttons are often pictures, which have a name for blind people only."""
    end = time.monotonic() + limit
    while time.monotonic() < end:
        for found, enabled, bounds in page():
            if found == name and enabled:
                left, top, right, bottom = map(int, re.findall(r'\d+', bounds))
                shell('input tap %d %d' % ((left + right) // 2, (top + bottom) // 2))
                time.sleep(1.5)
                return
        time.sleep(.4)
    raise RuntimeError('Winlator does not show %s, but %s' % (name, names()))


def first_run():
    """Winlator's own questions, answered as the guide says."""
    shell('am start -W -n %s/com.winlator.cmod.MainActivity' % WINLATOR)
    end = time.monotonic() + 900   # It unpacks its Windows meanwhile. That takes half a minute on most machines, and ten on a few.
    while time.monotonic() < end:
        shown_now = page()
        if any(name == 'Container-1' for name, _, _ in shown_now):
            say('Winlator has container 1:', *[name for name, _, _ in shown_now if 'Proton' in name])
            ui.save('winlator-ready')
            return
        for answer in 'Grant permissions', 'Continue':
            if any(name == answer and enabled for name, enabled, _ in shown_now):
                press(answer)
                break
        time.sleep(1)
    raise RuntimeError('Winlator asks something else: %s' % names())


def native_layer():
    """The change that the guide recommends: a graphics layer that needs no translation. Winlator downloads it."""
    press('Edit')
    press('Compatibility')
    for _ in range(3):
        choose_layer()
        now = names()
        if LAYER in now:
            break
        # The list still grows while it loads, so a tap can hit the version beside it.
    say('DXVK Version:', now[now.index('DXVK Version') + 1])
    assert now[now.index('DXVK Version') + 1] == LAYER, now
    ui.save('layer')
    shell('input keyevent KEYCODE_BACK')
    time.sleep(2)
    assert 'Container settings' not in names() and 'Container-1' in names(), names()


def choose_layer():
    for _ in range(8):
        for _ in range(4):
            if 'DXVK Version' in names():
                break
            shell('input swipe 1200 450 1200 800 400')
            time.sleep(1)
        press('DXVK Version')
        time.sleep(3)
        now = names()
        if '1.10.3' in now and not any('arm64ec' in name for name in now):
            # Most of the list comes over the network, and not always at the first try.
            shell('input keyevent KEYCODE_BACK')
            time.sleep(5)
            continue
        # A slow machine can take a swipe for a choice, which closes the list. Then this opens it again.
        for _ in range(12):
            if LAYER in names():
                break
            shell('input swipe 1200 800 1200 450 400')
            time.sleep(1.5)
        if LAYER in names():
            break
    press(LAYER)
    time.sleep(12)
    shell('input keyevent KEYCODE_BACK')   # Closes the list.
    for _ in range(20):
        if LAYER in names():
            break
        time.sleep(2)


def counting():
    """The switch that the guide recommends. With it Winlator keeps what Wine says, and Wine tells the app the frame rate."""
    name = 'Enable Wine debug'
    press('Settings')
    for _ in range(12):
        if name in names():
            break
        shell('input swipe 1200 800 1200 400 400')
        time.sleep(1.5)

    def switch():
        ui.adb('shell', 'uiautomator', 'dump', '/sdcard/e4.xml')
        nodes = list(ET.fromstring(ui.adb('exec-out', 'cat', '/sdcard/e4.xml')).iter('node'))
        place = [list(map(int, re.findall(r'\d+', n.get('bounds')))) for n in nodes if n.get('text') == name][0]
        line = (place[1] + place[3]) // 2
        for n in nodes:
            left, top, right, bottom = map(int, re.findall(r'\d+', n.get('bounds')))
            if n.get('checkable') == 'true' and top <= line <= bottom:
                return n.get('checked') == 'true', (left + right) // 2, line
        raise RuntimeError('No switch beside ' + name)

    on, x, y = switch()
    assert not on, 'on from the start'
    shell('input tap %d %d' % (x, y))
    time.sleep(2)
    assert switch()[0], 'it stays off'
    ui.save('wine-debug')
    press('Containers')
    say('Winlator keeps what Wine says')


def whole():
    shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000; '
          'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0')
    for apk, name in (winlator, WINLATOR), (app, ui.id):
        ui.adb('install', '-g', apk)
        shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % name)
    say('Installed on Android', shell('getprop ro.build.version.release').strip(), shell('getprop ro.product.cpu.abi').strip())
    first_run()
    native_layer()
    counting()

    # The server from its release, over the network, and the test that the guide asks for.
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    ui.click('Open setup')
    pack = os.environ.get('E4_PACK')
    if pack:   # This one has no release yet, so it takes the way of an imported file.
        name = 'exile-server-arm64.zip'
        ui.adb('push', pack, '/sdcard/Download/' + name)
        shell('content call --uri content://media --method scan_file --arg /storage/emulated/0/Download/' + name)
        file = re.search(r'_id=(\d+)', shell("content query --uri content://media/external/file --projection _id --where \"_display_name='%s'\"" % name))[1]
        servers.inside('am start-foreground-service --user 0 -n %s/io.github.russianranger.exile4android.Session -a install-server -d content://media/external/file/%s' % (ui.id, file))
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
    ui.adb('push', archive, '/data/local/tmp/archive')
    ui.adb('push', logins, '/data/local/tmp/servers')
    say(shell("chmod 755 /data/local/tmp/archive && /data/local/tmp/archive '%s/Content.ggpk' < /data/local/tmp/servers && df -h /data | tail -1" % GAME).strip())
    # This player has his game in a ZIP file, as Windows packs it. LocalExile itself says that it is the right version.
    ui.adb('push', packed, '/sdcard/Download/game.zip')
    ui.reach('Unpack a ZIP')
    ui.click('Unpack a ZIP')
    game.open_file('game.zip')
    result(re.escape('The game is in this ZIP. Unpack it next.'))
    ui.reach('Unpack')
    ui.click('Unpack')
    shown('Unpack the game?')
    ui.click('Unpack')
    result(re.escape('The game is unpacked. Found Path of Exile 3.29.3c (stand-in for tests, build 0). Prepare the folder next.'), 600)
    done = servers.pref('history').split('\n\n')[0]
    say(done)
    assert shell("cat '/sdcard/Download/Path of Exile/Content.ggpk' | sha256sum").split()[0] == hashlib.sha256(Path(archived).read_bytes()).hexdigest(), 'other data than in the ZIP'
    shell("rm -r '/sdcard/Download/Path of Exile' /sdcard/Download/game.zip")
    # And then he takes the folder of the large one after all.
    ui.reach('Change folder')
    ui.click('Change folder')
    game.pick()
    result(re.escape('Found Path of Exile 3.29.3c (stand-in for tests, build 0)'), 300)

    # What the guide asks for next: the short test of Winlator without the game.
    ui.reach('Open Winlator')
    ui.click('Test')
    ui.click('Start')
    servers.until('Winlator', lambda: front() == WINLATOR, 20)
    servers.until('the result', lambda: 'stage=done' in shell("cat '%s/LocalExile/check.txt' 2>/dev/null || true" % GAME), 120)
    facts = dict(line.split('=', 1) for line in shell("cat '%s/LocalExile/check.txt'" % GAME).splitlines())
    print(facts)
    closed()
    shown('Last test: ')
    # How fast this machine is at the work of a game, with the translation that Winlator sets and with the fast one.
    say('Rounds of the speed test in ten seconds:', {name: facts.get(name) for name in ('ordered', 'one', 'swapped', 'four')})
    assert facts['ordered'] == '1' and int(facts['one']) > 1000 and int(facts['swapped']) > 1000 and int(facts['four']) > 1.5 * int(facts['one']), facts
    print(re.search('First estimate: [^"]*', shown('First estimate: One core does'))[0])
    ui.save('tested')
    # The library that the guide recommends, and not the translated one. Without an Adreno it cannot start here.
    assert facts['layer'] == 'native' and 'SwiftShader' in facts['vulkan'] and 'end' not in facts and facts['cores'] == '4', facts
    # A Windows program in Winlator has reached the app, and the app has cleaned up behind itself.
    assert facts['data'] == '0', 'an archive of this size cannot be opened: %s' % facts
    assert facts['net'] == '0' and 'check.port' not in shell("ls '%s/LocalExile'" % GAME).split(), facts
    said = shell("cd '%s/LocalExile' && cat watch_*.log" % GAME)
    print(*said.splitlines()[:40], sep='\n')
    assert re.search(r'DXVK: +v?2[.]4[.]1', said), 'another graphics layer'
    ui.reach('Prepare')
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
    # The servers' own database program has read what they have made, before the copy of it counted.
    say(servers.pref('history').split('\n\n')[0])
    assert 'Characters checked · sound' in servers.pref('history') and game.saves() == 1, game.copies()
    # From here on something has to run. This one shows its pictures the way the game does, and as many as it may. On its
    # own that would be a hundred in a second.
    replace(frames)

    # The player closes the game himself.
    play('rush 75', 'playing')
    first = started()
    print(first)
    assert first['graphics'] == '00000000', 'step %s of Vulkan failed' % first['graphics']
    servers.until('the frame rate', lambda: re.search(r'\b\d+ FPS', shell('dumpsys notification --noredact')), 60)
    rate = int(re.search(r'\b(\d+) FPS', shell('dumpsys notification --noredact'))[1])
    log = shell('ls /sdcard/Winlator/logs; tail -n 4 /sdcard/Winlator/logs/start_*.txt')
    print(log)
    say('The app says', rate, 'FPS, and Wine', re.findall(r'approx ([\d.]+)fps', log))
    assert 28 <= rate <= 32, 'the limit of 30 does not hold'
    assert re.search(r'(?m)^ *\d+[.]\d{3}:\w+:trace:fps:', log), 'Wine does not print the time'
    assert first['command'].endswith('--patching-server 127.0.0.1:12995') and first['folder'] == r'D:\My Games\PoE', first
    assert first['front'] == '1' and first['settings'] == 'yes' and first['device_type'] == 'DirectX11' and first['dxvk log'] == 'LocalExile', first
    # It can talk to the real servers, and the patch server answers it as it answers the game.
    assert first['servers'].split() == ['12995:0', '18080:0', '20493:0', '6112:0'], first
    servers.until('the load of the game', lambda: re.search(r'game \d[.]\d cores', shell('dumpsys notification --noredact')), 60)
    programs = children()
    say(len(programs), 'child processes:', programs)
    assert len(programs) <= 26, 'too near to the limit of Android'
    result(r'The game closed after \d+ s[.] Progress saved[.] Servers stopped')
    closed()
    ui.save('closed')
    assert '[DISPLAY]' in shell("cat '%s/LocalExile/game.settings'" % GAME), 'the settings of the game did not come out'
    # The others have a plain window with words in it.
    replace(stand_in)
    # The graphics layer has written its log where the app looks for it.
    assert 'DXVK: ' in shell("cd '%s/LocalExile' && cat Game.patched_*.log" % GAME), 'no log of the graphics layer'

    # The fast translation is one switch in this app. Winlator has to pass it on.
    assert first['ordered'] == '1', first
    ui.click('Setup')
    ui.reach('Careful translation  ·  Change')
    ui.click('Careful translation  ·  Change')

    # The lid closes. Winlator freezes the game, the app waits for one more save, and then everything may sleep. Nobody is
    # in the world here, so there is nothing to save, and it finds that out. When the lid opens, the game goes on.
    play('')
    servers.until('some time in the game', lambda: seconds() >= 20, 60)
    assert started()['ordered'] == '0' and started()['sound'] == '0', started()
    assert any('Audio' in lock for lock in servers.kept_awake()), 'no sound: %s' % servers.kept_awake()
    # Without a phone's device for shared memory, Winlator can end the game now, see ashmem_shim.c.
    held = subprocess.run(['docker', 'exec', 'android13', 'sh', '-c', 'ls -l /proc/$(pidof %s)/fd' % WINLATOR], capture_output=True, text=True).stdout
    assert 'memfd:ashmem' in held and 'sysvshm' not in held, held
    shell('input keyevent KEYCODE_SLEEP')
    servers.until('the time for a last save', lambda: servers.awake('save'), 10)
    servers.until('the end of that', lambda: not servers.awake('save'), 60)
    still = seconds()
    # The sound of the frozen game does not count either, at least not where Android mixes it in the ordinary way.
    assert not servers.kept_awake(), servers.kept_awake()
    time.sleep(15)
    say('The lid is closed, and the game stands at', still, 's, and later at', seconds(), 's')
    assert seconds() == still, 'the game runs with a closed lid'
    shell('input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard')
    servers.until('the game', lambda: seconds() > still, 40)
    say('The lid is open, and the game goes on:', seconds(), 's')
    assert front() == WINLATOR and re.search(r'game \d[.]\d cores', shell('dumpsys notification --noredact')), front()

    # The player looks at this app and stops there. Winlator freezes a covered game, so it has to come to the front first.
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
    assert 'Lid closed · nothing new to save' in servers.pref('history') and 'lid closed 1×' in servers.pref('sessionResult'), servers.pref('history')
    ui.click('Setup')
    ui.reach('Fast translation  ·  Change')
    ui.click('Fast translation  ·  Change')

    # He leaves through Winlator's own menu. That ends the helper too, so nobody says how the game ended. He can open the
    # game again right away, and the servers wait for it.
    play('')
    for again in True, False:
        servers.until('some time in the game', lambda: seconds() >= 10, 60)
        shell('input keyevent KEYCODE_BACK')
        time.sleep(2)
        ui.save('menu')
        press('Exit')
        if again:
            servers.until('this app', lambda: front() == ui.id, 20)
            shell("rm '%s/started.txt'" % GAME)
            ui.click('Open the game')
            servers.until('the game', lambda: 'started.txt' in shell("ls '%s'" % GAME).split(), 60)
            say('Opened again')
    result(r'The game was closed after \d+ s[.] Progress saved[.] Servers stopped[.] Try the other renderer on the Play page[.]')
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
    # The screen has to stay until then. Without it this app comes to the front and freezes a Winlator that is just closing.
    servers.until('the end of Winlator', lambda: not windows(), 30)
    shell('settings delete global overlay_display_devices')
    time.sleep(4)
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)

    # Too hot. The game closes, although nobody touches anything.
    play('')
    shell('dumpsys battery unplug; dumpsys battery set temp 480')
    result('The device got too hot, battery 48 °C[.] Let it cool down[.] Progress saved[.] Servers stopped')
    shell('dumpsys battery reset')
    closed()
    table = shell("cat '%s/LocalExile/sessions.csv'" % GAME)
    print(table, shell("ls -la '%s' '%s/LocalExile'" % (GAME, GAME)))
    rows = [line.split(',') for line in table.splitlines()]
    first, second = (dict(zip(rows[0], row)) for row in rows[1:3])
    assert first['limit'] == first['game_limit'] == '30' and first['resolution'] == '1280x720', 'both limits: %s' % first
    assert second['screen_off'] == '1', 'the time with a closed lid: %s' % second
    print('This app, the real servers and Winlator', shell('dumpsys package %s | grep versionName' % WINLATOR).strip(), 'worked together')


if __name__ == '__main__':
    try:
        whole()
    finally:
        print('Open Windows programs:', *windows(), sep='\n')
        # Why something has ended, and what the player's side did meanwhile.
        print(shell('logcat -d | grep -E " E AndroidRuntime|Killing|Phantom|lmkd|Fatal signal|Abort message|restartIfDisabled|GuestProgram|Exile4" | grep -v CompositionEngine | tail -50 | cut -c1-240'))
        print(shell('logcat -b crash -d | tail -60 | cut -c1-240'))
        ui.evidence()
