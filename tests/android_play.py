"""The whole path on Android 13 with an ARM64 processor: this app, the real servers, and the real Windows inside the app with a
small program in the game's place. Only the game itself and the Thor's graphics card are missing."""
import hashlib
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import time

import android_game as game
import android_servers as servers
import android_smoke as ui
from android_game import GAME, press_play, shell, shown

app, client, taught, stand_in, frames, archive, logins, packed, archived = sys.argv[1:]
began = time.monotonic()
BOX = 'no_backup/w/box/'


def say(*text):
    print('%5.0f s ' % (time.monotonic() - began), *text, flush=True)


def front():
    """The screen that the player has before him."""
    found = re.search(r'topResumedActivity=\S+ \S+ [\w.]+/[\w.]*[.](\w+)', shell('dumpsys activity activities'))
    return found and found[1]


def programs():
    """Everything that runs as this app, with its own two processes first."""
    rows = [row.split(None, 2) for row in shell('ps -A -o USER,PID,ARGS').splitlines()]
    user, = {row[0] for row in rows if row[-1] == ui.id}
    return sorted((row[-1] for row in rows if row[0] == user), key=lambda line: not line.startswith(ui.id))


def windows():
    """What is left of Windows and of the game's own process."""
    return [line for line in programs() if re.search(r'(?i)[.]exe|wineserver|:game', line)]


def result(text, limit=150):
    """The app has ended its task with these words, and nothing of it is left running."""
    pattern = re.compile(text)
    servers.until(text, lambda: pattern.fullmatch(servers.pref('last')) and 'name="interrupted" value="false"' in servers.inside('cat shared_prefs/foundation.xml', False), limit)
    servers.until('the end of everything else', lambda: programs() == [ui.id], 20)
    assert not servers.awake(), 'wake lock kept'
    say(servers.pref('last'))


def closed():
    """The game has gone by itself, and the player is back at the page where he began."""
    servers.until('the page of the app', lambda: front() == 'Home' and not windows(), 30)
    say('The game has closed, and the page of the app is in front')


def status():
    return servers.inside('cat %sgame.status 2>/dev/null' % BOX, False).split()


def seconds():
    """How long the game has been running, as the helper beside it says."""
    line = status()
    return int(line[1]) if line[:1] == ['run'] else -1


def replace(program):
    """The program that setup has made cannot run here, so one that can takes its place, also in the app's note about it.
    Without that the app would see that it is another one, and not start it."""
    ui.adb('push', program, GAME + '/Game.patched.exe')
    data = Path(program).read_bytes()
    servers.inside('sed -i "s#^.* Game.patched.exe#%s %d 0 Game.patched.exe#" no_backup/localexile/prepared.txt' % (hashlib.sha256(data).hexdigest(), len(data)))


def started():
    return dict(line.split('=', 1) for line in shell("cat '%s/started.txt'" % GAME).lstrip('\ufeff').splitlines() if '=' in line)


def noted(name, value, limit=15):
    """The stand-in notes every two seconds what has reached it."""
    pattern, until = re.compile(value), time.monotonic() + limit
    while not pattern.fullmatch(started().get(name, '')):
        assert time.monotonic() < until, 'the game knows of %s' % started()
        time.sleep(.5)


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
    """The player looks at the page of the app, and so covers the game."""
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    shown('The servers run on this device')


def menu(name):
    """The menu over the game."""
    shell('input keyevent KEYCODE_BACK')
    shown('Back to the game')
    ui.save('menu')
    ui.click(name)


def color(x, y):
    """Red, green and blue of one point on the screen."""
    picture = ui.adb('exec-out', 'screencap')
    width, = struct.unpack_from('<I', picture)
    return tuple(picture[16 + 4 * (y * width + x):][:3])


def press(*steps):
    """The controller: what changes, such as "BTN_A 1", and how long it stays like that."""
    with open(os.environ['E4_PAD'], 'w') as hands:
        for step in steps:
            if isinstance(step, str):
                hands.write(step + '\n')
                hands.flush()
            else:
                time.sleep(step)


def used(process):
    """Seconds of processor time that each of its threads has taken so far."""
    pid = [row.split(None, 1)[0] for row in shell('ps -A -o PID,ARGS').splitlines() if row.split(None, 1)[1].strip() == process][0]
    found = {}
    for row in shell('cat /proc/%s/task/*/stat' % pid).splitlines():
        (thread, name), fields = row.split(')')[0].split(' (', 1), row.rsplit(')', 1)[1].split()
        found[name + ' ' + thread] = (int(fields[11]) + int(fields[12])) / 100
    return found


def whole():
    shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000; '
          'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0')
    ui.adb('install', '-g', app)
    shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % ui.id)
    say('Installed on Android', shell('getprop ro.build.version.release').strip(), shell('getprop ro.product.cpu.abi').strip())

    # The server from its release, over the network, and the test that the guide asks for.
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    ui.click('Open setup')
    pack = os.environ.get('E4_SERVER')
    if pack:   # This one has no release yet, so it takes the way of an imported file.
        servers.inside('am start-foreground-service --user 0 -n %s/io.github.russianranger.exile4android.Session -a install-server -d %s' % (ui.id, servers.offered(pack)))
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

    # What the guide asks for next: Windows, and the short test without the game.
    ui.reach('Undo') if 'text="Undo"' in shown('Game folder') else None
    pack = os.environ.get('E4_WINDOWS')
    if pack:
        servers.inside('am start-foreground-service --user 0 -n %s/io.github.russianranger.exile4android.Session -a install-windows -d %s' % (ui.id, servers.offered(pack)))
    else:
        ui.reach('Download')
        ui.click('Download')
        ui.click('Continue')
    result('Package verified and installed', 900)
    ui.reach('Import runtime ZIP')
    ui.click('Test')
    ui.click('Start')
    servers.until('the screen of the game', lambda: front() == 'GameScreen', 20)
    servers.until('the result', lambda: 'stage=done' in servers.inside('cat %scheck.txt 2>/dev/null' % BOX, False), 120)
    facts = dict(line.split('=', 1) for line in servers.inside('cat %scheck.txt' % BOX).splitlines())
    print(facts)
    closed()
    shown('Last test: ')
    # How fast this machine is at the work of a game, with the careful translation and with the fast one.
    say('Rounds of the speed test in ten seconds:', {name: facts.get(name) for name in ('ordered', 'one', 'swapped', 'four')})
    assert facts['ordered'] == '1' and int(facts['one']) > 1000 and int(facts['swapped']) > 1000 and int(facts['four']) > 1.5 * int(facts['one']), facts
    print(re.search('First estimate: [^"]*', shown('First estimate: One core does'))[0])
    ui.save('tested')
    # Without an Adreno DirectX 11 cannot start here. Everything else has to work.
    assert facts['layer'] == 'native' and 'SwiftShader' in facts['vulkan'] and 'end' not in facts and facts['cores'] == '4' and facts['sound'] == '1', facts
    assert facts['data'] == '0', 'an archive of this size cannot be opened: %s' % facts
    # A Windows program has reached the app over the network, and the app has cleaned up behind itself.
    assert facts['net'] == '0' and 'check.port' not in servers.inside('ls ' + BOX).split(), facts
    said = servers.inside('cd %s && cat watch_*.log wine.log' % BOX)
    print(*said.splitlines()[:40], sep='\n')
    assert re.search(r'DXVK: +v?2[.]4[.]1', said), 'another graphics layer'
    # On the Thor this app uses the driver that it brings. That one finds no chip here. Then the device's own gets its turn by
    # itself, and the better one of the two stays.
    shell('am force-stop ' + ui.id)
    servers.inside('sed -i "s#</map>#<string name=\\"driver\\">turnip</string></map>#" shared_prefs/foundation.xml')
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    ui.click('Setup')
    ui.reach('Import runtime ZIP')
    ui.click('Test')
    ui.click('Start')
    servers.until('the end of the first driver', lambda: 'turnip_check.log' in servers.inside('ls ' + BOX).split(), 120)
    first = servers.inside('cat %sturnip_check.log' % BOX)
    print(first, servers.inside('cat %sturnip_wine.log | tail -25' % BOX))
    assert 'SwiftShader' not in first, 'Turnip was not loaded'
    servers.until('the result of the second', lambda: 'stage=done' in servers.inside('cat %scheck.txt 2>/dev/null' % BOX, False), 120)
    closed()
    shown("Last test, with the device's own graphics driver: ")
    shown('Before that, with Turnip: ')
    ui.save('other-driver')
    assert servers.pref('driver') == 'own', servers.pref('driver')
    ui.click('Setup')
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
    red, green, blue = color(960, 900)
    assert 20 < red < 32 and 45 < green < 57 <= blue + 12, 'other colors than the game has drawn: %s' % ((red, green, blue),)
    servers.until('the frame rate', lambda: re.search(r'\b\d+ FPS', shell('dumpsys notification --noredact')), 60)
    rate = int(re.search(r'\b(\d+) FPS', shell('dumpsys notification --noredact'))[1])
    say('The app says', rate, 'FPS')
    assert 29 <= rate <= 31, 'the limit of 30 does not hold'
    assert first['command'] == r'"D:\Path of Exile\Game.patched.exe" --patching-server 127.0.0.1:12995' and first['folder'] == r'D:\Path of Exile', first
    assert first['front'] == '1' and first['settings'] == 'yes' and first['device_type'] == 'DirectX11', first
    # It can talk to the real servers, and the patch server answers it as it answers the game.
    assert first['servers'].split() == ['12995:0', '18080:0', '20493:0', '6112:0'], first
    servers.until('the load of the game', lambda: re.search(r'game \d[.]\d cores', shell('dumpsys notification --noredact')), 60)
    # Android 12 and later allow 32 child processes, all apps together, and end those of the least important app first.
    children = [line[:50] for line in programs() if line not in (ui.id, ui.id + ':game')]
    say(len(children), 'child processes:', children)
    assert len(children) <= 24, 'too near to the limit of Android'
    before, then = used(ui.id + ':game'), time.monotonic()
    time.sleep(20)
    after, passed = used(ui.id + ':game'), time.monotonic() - then
    shares = {name: 100 * (taken - before.get(name, 0)) / passed for name, taken in after.items()}
    say('The screen of the game takes %.1f %% of a core:' % sum(shares.values()), ', '.join('%s %.1f' % row for row in sorted(shares.items(), key=lambda row: -row[1])[:7]))
    result(r'The game closed after \d+ s[.] Progress saved[.] Servers stopped')
    closed()
    ui.save('closed')
    # The graphics layer has written its log where the app looks for it.
    assert 'DXVK: ' in servers.inside('cd %s && cat Game.patched_*.log' % BOX), 'no log of the graphics layer'
    # The others have a plain window with words in it.
    replace(stand_in)

    # The fast translation is one switch in this app.
    assert first['ordered'] == '1', first
    ui.click('Setup')
    ui.reach('Careful translation  ·  Change')
    ui.click('Careful translation  ·  Change')

    # What the player does with his hands: a tap, letters, the buttons and the stick of the controller.
    play('', 'hands')
    shell('input tap 960 540')
    noted('clicks', '1 0 0')
    assert all(abs(a - int(b)) <= 1 for a, b in zip((640, 360), started()['at'].split())), started()
    shell('input swipe 400 400 900 700 600')   # Dragging is one press of the button.
    noted('clicks', '2 0 0')
    shell('input text Exile_12@home')
    noted('typed', 'Exile_12@home')
    # The controller: every button, the cross, both sticks and both triggers.
    for button in 'A B X Y TL TR SELECT START THUMBL THUMBR'.split():
        press('BTN_%s 1' % button, .1, 'BTN_%s 0' % button, .1)
    press('ABS_HAT0Y -1', .1, 'ABS_HAT0Y 0', .1, 'ABS_HAT0X 1', .1, 'ABS_HAT0X 0')
    away = 'ABS_X 24576', 'ABS_Y -16384', 'ABS_Z -20480', 'ABS_RZ 12288', 'ABS_BRAKE 255', 'ABS_GAS 128'
    # A finger pulls a trigger through all that lies before. One that jumped to its middle would be taken for a stick at rest.
    press('ABS_GAS 40', .1, *away, .5, *(step.split()[0] + ' 0' for step in away))
    noted('buttons', '1000 2000 4000 8000 100 200 20 10 40 80 1 8')
    noted('sticks', r'2457\d 1638\d -204[78]\d -1228\d')
    noted('triggers', '255 128')
    felt = Path(os.environ['E4_MOTOR']).read_text()
    print(felt)
    assert 'shakes' in felt and 'rests' in felt.split('shakes')[1], 'the controller did not shake'
    # It also leads through the menu over the game.
    shell('input keyevent KEYCODE_BACK')
    for _ in range(6):
        found = re.search(r'text="([^"]*)"[^>]*focused="true"', shown('Back to the game'))
        if found and found[1] == 'Keyboard':
            break
        press('ABS_HAT0Y 1', .1, 'ABS_HAT0Y 0', .5)
    ui.save('menu')
    press('BTN_A 1', .1, 'BTN_A 0')
    servers.until('the keyboard', lambda: 'mInputShown=true' in shell('dumpsys input_method'), 20)
    time.sleep(2)
    ui.save('keyboard')
    many = len(started()['typed'])
    shell('input tap 960 800')   # Whatever letter is there.
    servers.until('a letter from it', lambda: len(started()['typed']) > many, 15)
    # It covers half of the picture. So that has moved up, and a finger still hits what it touches.
    shell('input tap 960 300')
    noted('clicks', '3 0 0')
    lift = int(started()['at'].split()[1]) * 1.5 - 300
    say('Above the keyboard the picture is %d points higher' % lift)
    assert 100 < lift < 600, 'the picture has not moved'
    say('Mouse, letters, controller and keyboard reach the game:', {name: started()[name] for name in ('clicks', 'at', 'typed', 'buttons', 'sticks', 'triggers')})
    shell('input keyevent KEYCODE_BACK')
    servers.until('the keyboard to go', lambda: 'mInputShown=true' not in shell('dumpsys input_method'), 20)

    # The lid closes. The app freezes the game, waits for one more save, and then everything may sleep. Nobody is in the
    # world here, so there is nothing to save, and it finds that out. When the lid opens, the game goes on.
    servers.until('some time in the game', lambda: seconds() >= 20, 60)
    assert started()['ordered'] == '0' and started()['sound'] == '0', started()
    assert any('Audio' in lock for lock in servers.kept_awake()), 'no sound: %s' % servers.kept_awake()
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
    assert seconds() < still + 40, 'the time with a closed lid counts as play'
    assert front() == 'GameScreen' and re.search(r'game \d[.]\d cores', shell('dumpsys notification --noredact')), front()

    # The player looks at the page of the app and stops there. A covered game stands still, so it has to wake up first.
    back()
    time.sleep(12)
    still = seconds()
    time.sleep(12)
    say('Covered, the game stands at', still, 's, and later at', seconds(), 's')
    assert seconds() == still, 'a covered game is not frozen'
    ui.save('covered')
    ui.click('Save and stop')
    result('Progress saved[.] Servers stopped')
    assert status()[0] == 'end', 'the game did not get the time to close: %s' % status()
    closed()
    assert 'Lid closed · nothing new to save' in servers.pref('history') and 'lid closed 1×' in servers.pref('sessionResult'), servers.pref('history')
    ui.click('Setup')
    ui.reach('Fast translation  ·  Change')
    ui.click('Fast translation  ·  Change')

    # He ends it in the menu over the game.
    play('')
    servers.until('some time in the game', lambda: seconds() >= 10, 60)
    menu('Save and stop')
    result('Progress saved[.] Servers stopped')
    closed()

    # He swipes the game away among the open apps.
    play('')
    servers.until('some time in the game', lambda: seconds() >= 10, 60)
    task = re.search(r'topResumedActivity=.*GameScreen\S* t(\d+)', shell('dumpsys activity activities'))[1]
    shell('am stack remove ' + task)
    result('Progress saved[.] Servers stopped')

    # Android ends the process of the game. Nothing of Windows may stay, and the servers save.
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    play('')
    servers.until('some time in the game', lambda: seconds() >= 30, 60)
    servers.inside('kill -9 $(pidof %s:game)' % ui.id)
    result(r'The game was closed after \d+ s[.] Progress saved[.] Servers stopped([.] Try the other renderer on the Play page[.])?')
    closed()

    # It crashes. Wine shows a window for that, which nobody has to close.
    play('crash 6')
    result(r'The game (crashed|closed) after \d+ s.*Progress saved[.] Servers stopped[.] Try the other renderer on the Play page[.]')
    closed()
    ui.save('crashed')

    # The game is gone when Windows looks for it, a moment after the app has seen it. Then it is no use to wait for it.
    press_play()
    servers.until('the servers', lambda: 'GameServer.Gateway' in programs(), 30)
    shell("mv '%s/Game.patched.exe' '%s/away.exe'" % (GAME, GAME))
    result(r'The game did not start[.] Progress saved[.] Servers stopped[.] Try the other renderer on the Play page[.]')
    closed()
    shell("mv '%s/away.exe' '%s/Game.patched.exe'" % (GAME, GAME))

    # Two screens, as on the Thor: this page below, and the sticks and buttons stay with the game.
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
    assert front() == 'GameScreen', 'the game does not have the main screen'
    before = seconds()
    for count, touch in enumerate((None, 'Diagnostics', 'Play'), 1):
        if touch:
            game.tap_below(touch)
        shell('input keyevent KEYCODE_W')
        noted('keys', str(count))
    time.sleep(10)
    assert seconds() > before, 'the game stands still'
    say('The game goes on, and gets the keys')
    game.tap_below('Save and stop')
    result('Progress saved[.] Servers stopped')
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
    print('This app, the real servers and the real Windows worked together')


if __name__ == '__main__':
    try:
        whole()
    finally:
        print('Open Windows programs:', *windows(), sep='\n')
        print('What Wine said last:', servers.inside('tail -c 3000 %swine.log' % BOX, False), sep='\n')
        # Why something has ended, and what the player's side did meanwhile.
        print(shell('logcat -d | grep -E " E AndroidRuntime|Killing|Phantom|lmkd|Fatal signal|Abort message|restartIfDisabled|Exile4" | grep -v CompositionEngine | tail -50 | cut -c1-240'))
        print(shell('logcat -b crash -d | tail -60 | cut -c1-240'))
        ui.evidence()
