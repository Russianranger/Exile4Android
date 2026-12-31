"""A player's path on an Android 13 emulator: the permission, the system's folder picker, setup in the chosen folder, Play
through Winlator's shortcut, and a confirmed save. LocalExile, the servers, the game and Winlator are stand-ins; the real
programs take the same path in GameRehearsal."""
import io
import json
from pathlib import Path
import re
import sqlite3
import struct
import subprocess
import tempfile
import time
import zipfile

import android_servers as servers
import android_smoke as ui
import make_client

GAME = '/sdcard/Download/My Games/PoE'


def shell(script):
    return ui.adb('shell', script).decode()


def shown(text, limit=40):
    """Waits for a text that contains this one."""
    deadline = time.monotonic() + limit
    while time.monotonic() < deadline:
        xml = ''
        try:
            ui.adb('shell', 'uiautomator', 'dump', '/sdcard/e4.xml')
            xml = ui.adb('exec-out', 'cat', '/sdcard/e4.xml').decode()
        except subprocess.CalledProcessError:
            pass
        if text in xml:
            return xml
        time.sleep(.4)
    (ui.out / 'screen.xml').write_text(xml)
    raise RuntimeError('The screen does not show ' + text)


def scroll_to(text):
    """Scrolls the page down until a text that contains this one is on the screen."""
    for _ in range(8):
        try:
            return shown(text, 3)
        except RuntimeError:
            shell('input swipe 1300 800 1300 400 400')
            time.sleep(.5)
    raise RuntimeError('Scrolling did not reveal ' + text)


def result(text):
    """The app has ended its task with these words, or with some that this pattern describes."""
    fits = text.fullmatch if isinstance(text, re.Pattern) else text.__eq__
    servers.until(str(text), lambda: fits(servers.pref('last')) and 'name="interrupted" value="false"' in servers.inside('cat shared_prefs/foundation.xml', False))
    assert not servers.guests(), servers.guests()
    assert not servers.awake(), 'wake lock kept'


def handed_over():
    """The request that reached Winlator, and the shortcut file as Winlator read it."""
    servers.until('Winlator', lambda: 'container' in shell('logcat -d -s StandIn:I'), 60)
    time.sleep(1)
    log = shell('logcat -d -s StandIn:I')
    ui.adb('logcat', '-c')
    return log


def archive():
    """A small Content.ggpk with the structure of the real one."""
    g = make_client.Ggpk()
    bundles = g.folder('Bundles2', [g.file('_.index.bin', b'index' * 99)])
    root = g.folder('', [bundles, g.file('gateway_list.txt', make_client.gateway_list()), g.file('other.txt', b'keep me')])
    return g.finish(root)


def in_folder():
    """The archive as it is on the device now."""
    return ui.adb('exec-out', "cat '%s/Content.ggpk'" % GAME)


def servers_in(data):
    """Where the login list of an archive leads, found the way the game finds it."""
    root, = struct.unpack_from('<Q', data, 12)
    names, count = struct.unpack_from('<II', data, root + 8)
    for i in range(count):
        at, = struct.unpack_from('<Q', data, root + 48 + 2 * names + 12 * i + 4)
        length, kind, name = struct.unpack_from('<I4sI', data, at)
        if kind == b'FILE' and data[at + 44:at + 42 + 2 * name].decode('utf-16-le') == 'gateway_list.txt':
            return [row.split(';')[2] for row in data[at + 44 + 2 * name:at + length].decode('utf-16-le').splitlines()]


def status(line):
    """What the helper writes in the game folder. It runs inside Winlator, beside the real game."""
    shell("cd '%s/LocalExile' && echo '%s' > game.status.new && mv game.status.new game.status" % (GAME, line))


# The app on a second screen of 930 x 810 with 315 dpi. Android's test tools do not see its texts, so these are places.
SECOND = {'Play': (150, 152), 'Setup': (150, 239), 'Backups': (150, 326), 'Diagnostics': (150, 413), 'Save and stop': (645, 393)}


def windows_of_app():
    """The app's windows on each screen. A dialog is a window of its own."""
    found = [part for part in shell('dumpsys window windows').split('  Window #') if 'exile4android.Home' in part.split('\n')[0]]
    return [(int(re.search(r'mDisplayId=(\d+)', part)[1]), 'NOT_FOCUSABLE' in part) for part in found]


def tap_below(name):
    """Touches a button of the app on the second screen, or a place there."""
    x, y = SECOND.get(name, name)
    shell('input -d %d tap %d %d' % (windows_of_app()[0][0], x, y))
    time.sleep(1)


def reaches_game(key):
    """A key without a named screen goes where the sticks and buttons go."""
    shell('input keyevent %d' % key)
    servers.until('key %d in the game' % key, lambda: 'key %d\n' % key in shell('logcat -d -s StandIn:I').replace('\r', '') + '\n', 10)
    assert 'ANR in' not in shell('logcat -d -b system -s ActivityManager:E'), 'an app does not respond'


def in_own(name):
    return name in shell("ls '%s/LocalExile'" % GAME).split()


def copies(kind='saves'):
    """The copies of the characters in the game folder, oldest first."""
    return [name for name in sorted(shell("ls '%s/LocalExile/saves'" % GAME).split()) if name.startswith(kind + '-')]


def saves():
    return len(copies())


DATA = 'no_backup/localexile/data'


def progress(files=None):
    """What the sessions have left in the characters' database: of the app's own profile, or of the files of a copy."""
    if files is None:
        there = servers.inside('ls ' + DATA).split()
        assert not {'check', 'restore', 'restore.ready'} & set(there), there
        files = {name: ui.adb('exec-out', 'run-as', ui.id, 'cat', DATA + '/' + name) for name in ('auth.db', 'auth.db-wal', 'characters.db', 'characters.db-wal') if name in there}
    with tempfile.TemporaryDirectory() as folder:
        for name, content in files.items():
            Path(folder, name).write_bytes(content)
        db = sqlite3.connect(folder + '/characters.db')
        db.execute('ATTACH ? AS auth', (folder + '/auth.db',))
        assert db.execute('PRAGMA integrity_check').fetchall() == [('ok',)]
        assert db.execute('SELECT a.name FROM auth.accounts a JOIN account_characters c ON c.account_id = a.id').fetchall() == [('exile',)]
        rows = [row[0] for row in db.execute('SELECT what FROM sessions ORDER BY rowid')]
        db.close()
    return rows


def content(name):
    """The files in a copy of the characters."""
    with zipfile.ZipFile(io.BytesIO(ui.adb('exec-out', "cat '%s/LocalExile/saves/%s'" % (GAME, name)))) as copy:
        return {name: copy.read(name) for name in copy.namelist()}


def task(name, data):
    """Starts one of the app's tasks with the app's own rights, without its screen."""
    servers.inside('am start-foreground-service --user 0 -n %s/io.github.russianranger.exile4android.Session -a %s -d "%s"' % (ui.id, name, data))


def choose_copy(which):
    """Goes back to one of the copies in the list, which has the newest first."""
    ui.click('Backups')
    ui.click('Go back to a copy')
    places = re.findall(r'resource-id="android:id/text1"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', shown('Go back to which copy?'))
    left, top, right, bottom = map(int, places[which])
    ui.save('copies')
    ui.adb('shell', 'input', 'tap', str((left + right) // 2), str((top + bottom) // 2))
    ui.click('Continue')
    return len(places)


def as_root(command):
    """On an emulator adb can do this. The device's side of it restarts for that, and an answer can get lost on the way."""
    def user(mode, number):
        for _ in range(8):
            subprocess.run(['adb', mode], capture_output=True, timeout=80)
            ui.adb('wait-for-device')
            if subprocess.run(['adb', 'shell', 'id', '-u'], capture_output=True, text=True, timeout=80).stdout.strip() == number:
                return
            time.sleep(1)
        raise RuntimeError('adb ' + mode + ' had no effect')

    user('root', '0')
    try:
        return shell(command)
    finally:
        user('unroot', '2000')


def kill_app():
    """What Android's low memory killer does: it ends the app's own process, without a word to anyone."""
    pid = shell('pidof ' + ui.id).strip()
    as_root('kill -9 ' + pid)
    assert shell('pidof %s || true' % ui.id).strip() != pid, 'the app still runs'


def pick():
    """In the system's folder picker, which begins in Download."""
    shown('My Games')
    ui.click('My Games')
    ui.click('PoE')
    ui.click('Use this folder')
    ui.click('Allow')


def open_file(name):
    """In the system's file picker. All folders come first there, so it may have to scroll."""
    for _ in range(12):
        found = re.findall(r'text="%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % re.escape(name), shown('documentsui'))
        if found:
            left, top, right, bottom = map(int, found[0])
            shell('input tap %d %d' % ((left + right) // 2, (top + bottom) // 2))
            time.sleep(1)
            return
        shell('input swipe 500 800 500 350 500')
        time.sleep(1)
    raise RuntimeError('The file picker does not show ' + name)


def press_play():
    """The button, not the tab of the same name."""
    ui.click('Play')
    buttons = re.findall(r'text="Play"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', shown('First login'))
    left, top, right, bottom = map(int, buttons[-1])
    ui.adb('shell', 'input', 'tap', str((left + right) // 2), str((top + bottom) // 2))


def play():
    # A game folder with a space in its path, as games have.
    # The program is larger than any launcher, so that Undo knows whose copy Game.exe is.
    shell("mkdir -p '%s' && cd '%s' && echo 'stand-in 3.29.3c' > PathOfExile.exe && truncate -s 17M PathOfExile.exe" % (GAME, GAME))
    original = archive()
    (ui.out / 'archive.bin').write_bytes(original)
    ui.adb('push', str(ui.out / 'archive.bin'), GAME + '/Content.ggpk')
    assert in_folder() == original and len(set(servers_in(original))) == 14
    ui.adb('install', '-r', '-g', 'winlator.apk')
    ui.adb('logcat', '-c')
    ui.adb('shell', 'am', 'force-stop', ui.id)
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')
    shown('Step 2 of 3: choose the folder')
    ui.save('play-step-2')
    ui.click('Open setup')
    ui.reach('Choose folder')

    # The permission comes first, with a reason, and the picker opens by itself afterwards.
    ui.click('Choose folder')
    shown('The game stays where it is')
    ui.save('permission')
    ui.click('Continue')
    ui.click('Allow access to manage all files')
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    pick()
    result('Found Path of Exile 3.29.3c (stand-in for tests, build 0)')
    assert shell("ls '%s'" % GAME).split() == ['Content.ggpk', 'PathOfExile.exe'], 'the check changed the folder'
    shown('Download / My Games / PoE')
    ui.save('folder-chosen')

    # Setup says what it changes, and asks for an account.
    ui.click('Prepare')
    shown('adds Game.exe and Game.patched.exe')
    ui.save('prepare')
    ui.click('Prepare')   # Without a password this has to say what is missing.
    shown('Password')
    ui.save('no-password')
    ui.click('Password')
    ui.adb('shell', 'input', 'text', 'secret99')
    if 'mInputShown=true' in shell('dumpsys input_method'):
        ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    ui.save('account')
    ui.click('Prepare')
    result('Ready to play')
    files = shell("cd '%s' && find . -type f | sort" % GAME).splitlines()
    print(files)
    kept = ['./LocalExile/extracted/' + name for name in ('client-constants.json', 'contents.txt', 'extract-stamps.json', 'game-files.zip')]
    assert files[:9] == ['./Content.ggpk', './Game.exe', './Game.patched.exe', *kept, './LocalExile/login-list.original', './LocalExile/made.txt'], files
    assert re.fullmatch(r'\./LocalExile/saves/saves-\d{8}-\d{6}\.zip', files[9]) and files[10:] == ['./PathOfExile.exe'], files
    # The servers' own database program has read that copy before it counted.
    assert 'Characters checked · sound' in servers.pref('history'), servers.pref('history')
    assert progress() == ['played', 'saved'] == progress(content(copies()[0])), progress()
    changed = in_folder()
    different = [i for i, (a, b) in enumerate(zip(original, changed)) if a != b]
    assert len(changed) == len(original) and servers_in(changed) == ['127.0.0.1:20493'] * 14, servers_in(changed)
    print('The archive differs in', different[-1] - different[0] + 1, 'of', len(original), 'bytes')
    assert different[-1] - different[0] < len(make_client.gateway_list()) + 80, 'more than the list has changed'
    assert 'secret99' not in servers.inside('cat shared_prefs/foundation.xml; cat files/logs/*/*.log')

    # Play starts the servers and hands over to Winlator by itself. A script there puts the settings in place.
    ui.click('Play')
    shown('Account: exile')
    ui.save('play-ready')
    press_play()
    log = handed_over()
    print(log)
    path = '/storage/emulated/0/Download/My Games/PoE/LocalExile/LocalExile.desktop'
    assert 'container 1, name Path of Exile, path ' + path in log, log
    assert r'| Exec=wine D:\\\\My Games\\\\PoE\\\\LocalExile\\\\start.cmd' in log and '| container_id:1' in log, log
    assert '| nativeFpsLimit=30' in log and '| hudMode=2' in log, log
    assert shell("head -c 2 '%s/LocalExile/watch.exe'" % GAME) == 'MZ', 'no helper beside the game'
    assert not servers.awake(), 'the app keeps the processor awake during the game'
    assert len(servers.guests()) >= 4, servers.guests()
    assert 'device_type=DirectX11' in shell("cat '%s/LocalExile/settings.ini'" % GAME)

    # Back in the app, which now knows from the script that the settings are in place.
    shell("cp '%s/LocalExile/settings.id' '%s/LocalExile/settings.applied'" % (GAME, GAME))
    time.sleep(6)   # Coming back at once would mean that the game did not start.
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The servers run on this device')
    # What the helper beside the game writes. The app shows it together with power and heat.
    status('run 600 1200000 2048')
    shown('game 2.0 cores, 2.0 GB', 20)
    ui.save('playing')
    ui.reach('Game settings   ·   DirectX 11, in place')
    ui.save('settings')
    ui.click('Apply again')
    ui.click('Start over')
    ui.reach('Game settings   ·   DirectX 11, with the next start')
    shell("rm '%s/LocalExile/dx11.again'" % GAME)   # What the script does inside Winlator.
    ui.click('Play')   # The tab, which goes back to the top.
    # Winlator closes at once, and nothing says that the game runs.
    shell("rm '%s/LocalExile/game.status'" % GAME)
    ui.click('Open the game')
    assert r'| Exec=wine D:\\\\My Games\\\\PoE\\\\LocalExile\\\\start.cmd' in handed_over()
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The game did not start?')
    ui.save('hint')
    ui.click('Cancel')
    shown('The servers run on this device')
    # Winlator has frozen the game, because this app lies over it. It has to come to the front, or it could not close.
    status('run 640 1280000 2048')
    ui.click('Save and stop')
    servers.until('the wish to close the game', lambda: in_own('game.close'), 20)
    assert 'container 1' in shell('logcat -d -s StandIn:I'), 'the game stays covered'
    assert len(servers.guests()) >= 4, 'the servers did not wait for the game'
    ui.adb('logcat', '-c')
    status('end 650 1300000 2048 00000000')
    result('Progress saved. Servers stopped')
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    newest = servers.inside('ls files/logs | tail -1').strip()
    assert 'unsaved progress saved' in servers.inside('cat files/logs/' + newest + '/gateway-1.log')
    assert saves() == 2, saves()
    print(servers.pref('sessionResult'))
    assert 'game 2.0 cores, 2.0 GB' in servers.pref('sessionResult'), servers.pref('sessionResult')

    # The report gathers what can explain a start: the game's own log, the graphics layer's and Winlator's newest of ours.
    shell("mkdir -p '%s/logs' && echo own > '%s/logs/Client.txt' && echo layer > '%s/LocalExile/Game.patched_dxgi.log'" % (GAME, GAME, GAME))
    shell('mkdir -p /sdcard/Winlator/logs && cd /sdcard/Winlator/logs && for name in start_2026-12-24_10-00-00 start_2026-12-25_10-00-00 other_2026-12-25_11-00-00; do echo $name > $name.txt; sleep 1; done')
    ui.click('Diagnostics')
    ui.find('Game sessions')
    ui.click('Note about the last one')
    shown('What did you see?')
    ui.adb('shell', 'input', 'text', '30FPS')
    if 'mInputShown=true' in shell('dumpsys input_method'):
        ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    ui.save('note')
    ui.click('Save')
    shown('30FPS')
    ui.save('report')
    table = shell("cat '%s/LocalExile/sessions.csv'" % GAME).splitlines()
    print(*table, sep='\n')
    assert len(table) == 2 and table[1].endswith(',30FPS') and ',dx11,' in table[1] and ',2.0,2048,' in table[1], table
    with ui.exported() as report:
        names = report.namelist()
        assert [n for n in names if n.startswith('logs/game/')] == ['logs/game/Client.txt', 'logs/game/Game.patched_dxgi.log', 'logs/game/sessions.csv', 'logs/game/start_2026-12-25_10-00-00.txt'], names
        game = json.loads(report.read('device.json'))['game']
        print(game)
        assert game['prepared'] and game['settingsApplied'] and game['version'].startswith('3.29.3c') and game['copies'] == 2, game
        assert re.search(', 14 servers, 14 lead here, original kept, checksum of the archive [0-9a-f]{8}$', game['loginList']), game
        assert not any(b'secret99' in report.read(n) for n in names), 'the report holds the password'
        # What a player says with /bug stays on the device, and goes with the report.
        assert [report.read(n) for n in names if n.startswith('bugs/')] == [b'relay off, confirm 0\n'], names
    shell("rm -rf '%s/logs' '%s'/Exile4Android-diagnostics-*" % (GAME, GAME))

    # Android may end the app in the middle of a session. The servers must go with it, and the next session must start.
    press_play()
    handed_over()
    assert len(servers.guests()) >= 4, servers.guests()
    kill_app()
    servers.until('the end of the servers', lambda: not servers.guests(), 20)
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')   # Closes the game. Winlator would only bring an open one to the front.
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')
    # Its progress is copied into the game folder at once, because an uninstall would take the app's own along.
    result('The last session was cut off. The server saves every 15 seconds, so little can be missing. Your characters are copied into the game folder.')
    assert saves() == 3, saves()
    ui.save('cut-off')
    press_play()
    handed_over()
    time.sleep(6)
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The servers run on this device')
    ui.click('Save and stop')
    result('Progress saved. Servers stopped')
    assert saves() == 4, saves()
    ui.click('Backups')
    ui.save('backups')
    ui.click('Copy now')
    result('Your characters are copied into the game folder.')
    assert saves() == 4, 'a second copy of the same'
    characters()

    # The player closes the game in its own menu. The servers save and stop by themselves.
    press_play()
    handed_over()
    assert not in_own('game.close') and not in_own('game.status'), 'leftovers of the last game'
    status('run 1200 3000000 2048')
    time.sleep(6)
    assert len(servers.guests()) >= 4, servers.guests()
    # His character is in the world. The game is slow, Wine says so in Winlator's log, and one thread fills its core.
    player = subprocess.Popen(['adb', 'shell', 'sleep 600 | nc 127.0.0.1 6112'])
    time.sleep(6)
    status('run 1210 3000000 2048 96')
    said = False
    for turn in range(14):   # The notification follows every half minute.
        lines = ['%7.3f:0118:trace:fps:win32u_vkQueuePresentKHR 0x1 @ approx 21.97fps, total 22.10fps' % (3000 + (4 * turn + i) * 1.51) for i in range(4)]
        shell("printf '%s\\n' '{}' >> /sdcard/Winlator/logs/start_2026-12-26_12-00-00.txt".format("' '".join(lines)))
        time.sleep(3)
        said = said or '22 FPS' in shell('dumpsys notification --noredact')
    assert said, 'no word about the frame rate'
    assert 'ticket' in servers.inside('cat no_backup/game/gateway-1.log'), 'no player'
    # The lid closes. The device stays awake until the server has written into the characters' database once more.
    shell('input keyevent KEYCODE_SLEEP')
    servers.until('the time for a last save', lambda: servers.awake('save'), 10)
    time.sleep(12)
    assert servers.awake('save'), 'the device may sleep before anything was saved'
    servers.inside('touch %s/characters.db-wal' % DATA)
    servers.until('the end of that', lambda: not servers.awake('save'), 12)
    shell('input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard')
    player.kill()
    shell('pkill -x nc')
    status('end 1230 3000000 2048 00000000')
    result('The game closed after 21 min. Progress saved. Servers stopped')
    assert 'The game closed after 21 min' in shell('dumpsys notification --noredact')
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The game closed after 21 min')
    assert 'lid closed 1×, saved each time' in servers.pref('sessionResult') and 'Lid closed · saved after 1' in servers.pref('history'), servers.pref('history')
    ui.reach('Last session   ·   22 FPS, slowest 5 %: 22')
    ui.save('closed')
    scroll_to('Try full speed, under Setup.')
    ui.click('Setup')
    scroll_to('The app measures the frame rate of the game.')
    ui.click('Play')

    # It gets hot: first a warning over the game, then the end. The game is asked to close before the servers stop.
    press_play()
    handed_over()
    shell('dumpsys battery unplug; dumpsys battery set temp 440')
    for second in range(10, 60, 10):
        status('run %d 60000 2048' % second)
        if 'It is getting hot' in shell('dumpsys notification --noredact'):
            break
        time.sleep(5)
    ui.save('hot')
    assert 'It is getting hot' in shell('dumpsys notification --noredact') and not in_own('game.close')
    shell('dumpsys battery set temp 480')
    servers.until('the wish to close the game', lambda: in_own('game.close'), 40)
    ui.save('too-hot')
    status('end 90 60000 2048 00000000')
    result('The device got too hot, battery 48 °C. Let it cool down. Progress saved. Servers stopped')
    # As hot as that it does not start again.
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    press_play()
    result('The device is too hot to play, battery 48 °C. Let it cool down first.')
    shell('dumpsys battery reset')

    # The game crashes at once. The player has to see that as a failure.
    press_play()
    handed_over()
    status('end 9 4000 300 c0000005')
    result('The game closed after 9 s, code c0000005. Progress saved. Servers stopped. Try the other renderer on the Play page.')
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('code c0000005')
    ui.save('crashed')
    table = shell("cat '%s/LocalExile/sessions.csv'" % GAME).splitlines()
    print(*table, sep='\n')
    assert len(table) == 6, table
    head = table[0].split(',')
    slow = dict(zip(head, table[3].split(',')))
    assert (slow['fps'], slow['fps_low'], slow['game_thread'], slow['minutes'] != '') == ('22', '22', '96', True), slow

    # With a second screen the app can move there. Then it no longer covers the game, so the game can close itself.
    shell('settings put global overlay_display_devices 930x810/315')
    time.sleep(4)
    # It is a window on the first screen, in the upper left corner. There it would catch what is meant for our buttons.
    ui.adb('shell', 'input', 'swipe', '200', '200', '1800', '1000', '700')
    ui.click('Setup')
    ui.click('Play')
    press_play()
    handed_over()
    status('run 600 1200000 2048')
    time.sleep(6)
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    ui.click('Lower screen')
    time.sleep(3)
    ui.save('two-screens')
    panel, = windows_of_app()
    assert panel[0] != 0 and panel[1], 'the panel is not on the other screen, or it takes the buttons away from the game'
    # The sticks and buttons belong to the game: after the move, after a touch down there, and after a dialog there.
    reaches_game(51)
    tap_below('Diagnostics')
    reaches_game(52)
    # The note about a session is a dialog. Its button comes after the lines of the last sessions, so this feels its way down.
    for step in range(40):
        if step % 5 == 0:
            shell('input -d %d swipe 700 650 700 400 900' % panel[0])
        tap_below((430, 300 + step % 5 * 60))
        if len(windows_of_app()) > 1:
            break
        # Above it is the button for the diagnostics. That opens the system's file picker.
        if 'documentsui' in shell('dumpsys window windows'):
            shell('input -d %d keyevent KEYCODE_BACK' % panel[0])
            time.sleep(2)
    ui.save('two-screens-note')
    assert len(windows_of_app()) == 2, 'no dialog, but %s' % re.findall(r'Window #\d+ Window\{(.*?)\}', shell('dumpsys window windows'))
    for _ in range(3):   # The first one may only close the keyboard.
        shell('input -d %d keyevent KEYCODE_BACK' % panel[0])
        time.sleep(1)
        if len(windows_of_app()) == 1:
            break
    reaches_game(53)
    tap_below('Play')
    reaches_game(54)
    ui.save('two-screens-play')
    tap_below('Save and stop')
    servers.until('the wish to close the game', lambda: in_own('game.close'), 20)
    status('end 640 1200000 2048 00000000')
    result('Progress saved. Servers stopped')
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')   # The real Winlator closes with its last program.
    shell('settings delete global overlay_display_devices')
    time.sleep(4)
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')

    # Cancel while the game data is read. Nothing may be left running.
    servers.inside('rm no_backup/localexile/data/game-files.zip')
    shell("touch '%s/slow'" % GAME)
    ui.click('Setup')
    ui.reach('Prepare again')
    ui.click('Prepare again')
    shown('Only if you want another password')
    ui.save('prepare-again')
    ui.click('Prepare')
    servers.until('the slow setup', lambda: any('sleep 7777' in row for row in servers.guests()))
    ui.save('preparing')
    ui.click('Cancel')
    result('Cancelled')

    # The same work is the longest of all, and nobody may be near it. So the heat ends it too.
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    servers.until('the slow setup', lambda: any('sleep 7777' in row for row in servers.guests()))
    shell('dumpsys battery unplug; dumpsys battery set temp 480')
    result('The device got too hot, battery 48 °C. Let it cool down, then prepare the folder again.')
    shell('dumpsys battery reset')
    shell("rm '%s/slow'" % GAME)

    # Ready again.
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    result('Ready to play')

    # A new version of this app comes over the old one, as Android does it. Nothing has to be set up again.
    def anew():
        ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')

    def kept():
        return [servers.pref(name) for name in ('client', 'version', 'prepared', 'account', 'settings', 'winlator')], saves(), in_folder()

    before = kept()
    assert all(before[0][:4]), before[0]
    ui.adb('install', '-r', str(next(Path('app/build/outputs/apk/update/debug').glob('*.apk'))))
    anew()
    shown('Account: exile')
    assert kept() == before, 'the update has changed %s' % kept()[0]
    # It can need newer servers. Here their old package only gets another name, and the folder was prepared for that one.
    old = '0' * 64
    ui.adb('shell', 'am', 'force-stop', ui.id)
    move = 'cd no_backup/packs/server && mv %s %s && printf %%s %s > active'
    servers.inside(move % (servers.key, servers.key.replace(servers.pack, old), servers.key.replace(servers.pack, old)))
    servers.inside('sed -i "s#%s|#%s|#" shared_prefs/foundation.xml' % (servers.pack, old))
    anew()
    shown('Step 1 of 3: this version of the app has newer servers')
    ui.save('newer-servers')
    ui.click('Open setup')
    shown('New version to download')
    ui.adb('shell', 'am', 'force-stop', ui.id)
    servers.inside(move % (servers.key.replace(servers.pack, old), servers.key, servers.key))
    anew()
    shown('Step 2 of 3: prepare your game folder again')
    ui.click('Open setup')
    ui.reach('Prepare')
    ui.click('Prepare')
    shown('Only if you want another password')
    ui.click('Prepare')
    result('Ready to play')

    # Undo gives the folder back, and it can be prepared anew.
    ui.reach('Undo')
    ui.save('folder-ready')
    ui.reach('Open Winlator')
    ui.save('winlator')

    # The short test of Winlator without the game. First it leaves no result, then one that is wrong, and then a good one.
    ui.adb('logcat', '-c')
    ui.click('Test')
    ui.save('winlator-test')
    ui.click('Start')
    log = handed_over()
    assert '/LocalExile/Check.desktop' in log and r'\\\\check.cmd' in log and '| nativeFpsLimit=30' in log, log
    assert 'watch.exe check' in shell("cat '%s/LocalExile/check.cmd'" % GAME) and not servers.guests(), servers.guests()
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The test left no result')
    ui.save('winlator-no-result')
    ui.click('Cancel')
    works = 'stage=done device=0 layer=native chip=Adreno picture=right frames=330 ms=11000 sound=1 pad=1 used=1 flops=1500 texels=40000 ordered=1 one=5950 swapped=6160 full=8800'
    for facts, answer in (('stage=done device=80070057 vulkan=none', 'DirectX 11 does not start, error 80070057'),
                          (works + ' net=0', 'The graphics work, but the test did not find out whether the game can open its archive Content.ggpk.'),
                          (works + ' net=0 data=0', 'Adreno draws 30 pictures a second. The controller works.')):
        ui.reach('Open Winlator')
        ui.click('Test')
        ui.click('Start')
        handed_over()
        shell("cd '%s/LocalExile' && for fact in %s; do echo $fact; done > check.txt" % (GAME, facts))
        ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
        shown('Last test: ' + answer)
    ui.reach('Open Winlator')
    shown('First estimate: One core does 66 % of a Steam Deck')
    ui.save('winlator-tested')
    ui.reach('Use full speed')
    ui.save('heat')
    ui.click('Setup')
    ui.reach('Undo')
    ui.click('Undo')
    shown('Take the changes out again?')
    ui.save('undo')
    ui.click('Undo')
    result('Changes taken out of the game folder')
    assert sorted(shell("ls '%s/LocalExile'" % GAME).split()) == ['made.txt', 'saves', 'sessions.csv'], shell("ls '%s/LocalExile'" % GAME)
    assert in_folder() == original, 'not the original archive'
    left = shell("cd '%s' && find . -type f -not -path './LocalExile/*' | sort" % GAME).split()
    assert left == ['./Content.ggpk', './PathOfExile.exe'], left

    # LocalExile on a PC has used this folder. Its files have the same names, and they are his. Nobody offers to undo them.
    shell("cd '%s' && echo 'of a PC' > Game.exe && truncate -s 17M Game.exe && echo 'with the keys of a PC' > Game.patched.exe" % GAME)
    ui.click('Play')
    ui.click('Setup')
    ui.reach('Prepare')
    assert 'text="Undo"' not in shown('Not prepared')
    ui.click('Prepare')
    shown('They go to the folder LocalExile/kept, and Undo puts them back.')
    ui.save('prepare-occupied')
    ui.click('Prepare')
    result('Ready to play')
    assert shell("cat '%s/LocalExile/kept/Game.patched.exe'" % GAME).strip() == 'with the keys of a PC'
    ui.reach('Undo')
    ui.click('Undo')
    ui.click('Undo')
    result('Changes taken out of the game folder')
    assert shell("cat '%s/Game.patched.exe'; head -c 7 '%s/Game.exe'" % (GAME, GAME)) == 'with the keys of a PC\nof a PC' and not in_own('kept')
    shell("cd '%s' && rm Game.exe Game.patched.exe" % GAME)
    ui.click('Play')
    ui.click('Setup')
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    result('Ready to play')

    # Somebody has changed the game without changing its size. Version 0.6.1 did not notice that.
    ui.click('Play')
    shell("printf x | dd of='%s/PathOfExile.exe' bs=1 seek=9000000 conv=notrunc" % GAME)
    press_play()
    result('PathOfExile.exe is not the same as when the folder was prepared. Prepare the folder again, under Setup.')
    shown('Step 2 of 3: prepare your game folder again')
    ui.save('changed')
    ui.click('Open setup')
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    result('Ready to play')

    # Then the game updates itself: it cannot be played any more, and its folder stays as it is.
    shell("cd '%s' && echo 'stand-in 3.30.0b' > PathOfExile.exe && truncate -s 18M PathOfExile.exe" % GAME)
    refusal = 'This is another version of the game. The server runs 3.29.3c and 3.29.3d only.'
    ui.click('Play')
    shown('Step 2 of 3: prepare your game folder')
    ui.click('Open setup')
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    result(refusal)
    assert in_folder() == changed

    # Chosen again it is refused as well, and then there is nothing to prepare.
    ui.reach('Change folder')
    ui.click('Change folder')
    pick()
    servers.until('the second look', lambda: servers.pref('version') == '')
    result(refusal)
    ui.reach('Check version')
    assert 'text="Prepare"' not in shown('Not checked yet')

    # A folder outside Download is on Winlator's drive F:. Any other letter needs a drive. The card names its path, and copies it.
    ui.adb('shell', 'am', 'force-stop', ui.id)
    shell('mkdir -p /sdcard/Games/PoE')
    servers.inside('sed -i "s#/Download/My Games/PoE#/Games/PoE#" shared_prefs/foundation.xml')
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')
    ui.click('Setup')
    ui.reach('Copy path')
    # Two lines of one text, so ask for what both hold.
    shown("Your game is on Winlator's drive F:")
    shown('with the path /storage/emulated/0"')
    ui.save('drive')
    ui.click('Drive F:  ·  Change')
    shown('Under Storage add G: with the path /storage/emulated/0/Games')
    ui.click('Copy path')
    print('Setup and Play worked in the chosen folder on Android', shell('getprop ro.build.version.release').strip())


def characters():
    """Back to a copy, with one that is damaged, with one from another place, and after the power went out in the middle."""
    now, first = progress(), progress(content(copies()[0]))
    assert len(now) > len(first) and first == now[:len(first)], (now, first)
    assert choose_copy(-1) == 4
    result(re.compile('Your characters are those of .* again'))
    ui.save('went-back')
    # The newest copy is always of the present state, and the replaced one keeps its own. The same state takes no two places.
    assert progress() == first and [progress(content(name)) for name in copies()[-2:]] == [now, first] and saves() == 4, copies()
    assert 'Characters checked · sound' in servers.pref('history'), servers.pref('history')

    # The newest one has been damaged on the card. It loses its place in the list, and nothing else happens.
    before, damaged = copies(), copies()[-1]
    place = '%s/LocalExile/saves/%s' % (GAME, damaged)
    shell("printf '\\377\\377' | dd of='%s' bs=1 seek=%d conv=notrunc" % (place, int(shell("stat -c %%s '%s'" % place)) // 2))
    choose_copy(0)
    result('This copy cannot be used. It cannot be read. Nothing has changed. Choose an older one.')
    ui.save('damaged')
    assert progress() == first and copies() == before[:-1] and copies('damaged') == [damaged.replace('saves', 'damaged')], shell("ls '%s/LocalExile/saves'" % GAME)
    # This one is sound as a file, but its database is not.
    broken = {name: data[:300] if name == 'characters.db' else data for name, data in content(copies()[-1]).items()}
    with zipfile.ZipFile(ui.out / 'broken.zip', 'w') as copy:
        for name, data in broken.items():
            copy.writestr(name, data)
    ui.adb('push', str(ui.out / 'broken.zip'), place)
    choose_copy(0)
    result('This copy cannot be used. The database is damaged. Nothing has changed. Choose an older one.')
    assert progress() == first and copies() == before[:-1], copies()
    shell("rm '%s'/LocalExile/saves/damaged-*" % GAME)

    # A copy in a place of the player's choice, outside the game folder, and back from there.
    ui.click('Save elsewhere')
    ui.click('Save')
    result(re.compile('The copy of .* is there too, and it can be read[.] But that is on the same storage as the game[.] Another one would be safer[.]'))
    ui.save('elsewhere')
    name, = [line for line in shell('ls /sdcard/Documents').splitlines() if line.startswith('Exile4Android-characters-')]
    place = 'content://com.android.externalstorage.documents/document/primary%3A' + (GAME.split('/sdcard/')[1] + '/copy.zip').replace('/', '%2F').replace(' ', '%20')
    task('saves-export', place)
    result('This is the game folder, which has these copies already. Choose a place outside of it.')
    assert progress(content(copies()[-1])) == first
    choose_copy(1)
    result(re.compile('Your characters are those of .* again'))
    assert progress() == now, progress()
    ui.click('Use a saved file')
    shown(name)
    ui.save('saved-file')
    ui.click(name)
    shown('Go back to the characters in this file?')
    ui.click('Continue')
    result('Your characters are those of the file now')
    assert progress() == first and progress(content(copies()[-1])) == first, progress()
    # The report is no copy of characters, and neither is anything else.
    task('saves-import', 'file:///system/etc/hosts')
    result('This copy cannot be used. It cannot be read. Nothing has changed.')

    # The battery was empty just when the databases were being exchanged. One was in its place already, the other was not.
    ui.adb('shell', 'am', 'force-stop', ui.id)
    fresh = content(copies()[-2])
    want = progress(fresh)
    assert want != first
    servers.inside('mkdir %s/restore.ready && rm %s/characters.db*' % (DATA, DATA))
    fresh['files.txt'] = '\n'.join(name for name in fresh if name != 'account.txt').encode()
    for name, data in fresh.items():
        (ui.out / 'part').write_bytes(data)
        ui.adb('push', str(ui.out / 'part'), '/data/local/tmp/part')
        servers.inside('cat /data/local/tmp/part > %s/%s' % (DATA, name if name == 'auth.db' else 'restore.ready/' + name))
    servers.inside('sed -i -e "s#name=.interrupted. value=.false.#name=\\"interrupted\\" value=\\"true\\"#" -e "s#name=.lastOp.>[^<]*#name=\\"lastOp\\">saves-restore#" shared_prefs/foundation.xml')
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')
    result('Going back to a copy was interrupted. It is complete now. Your characters are copied into the game folder.')
    ui.save('completed')
    assert progress() == want and progress(content(copies()[-1])) == want, progress()
    ui.click('Play')


if __name__ == '__main__':
    try:
        play()
    finally:
        ui.evidence()
