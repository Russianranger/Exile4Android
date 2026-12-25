"""A player's path on an Android 13 emulator: the permission, the system's folder picker, setup in the chosen folder, Play
through Winlator's shortcut, and a confirmed save. LocalExile, the servers, the game and Winlator are stand-ins; the real
programs take the same path in GameRehearsal."""
import json
import re
import struct
import subprocess
import time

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


def result(text):
    servers.until(text, lambda: servers.pref('last') == text and 'name="interrupted" value="false"' in servers.inside('cat shared_prefs/foundation.xml'))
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


def saves():
    return len(shell("ls '%s/LocalExile/saves'" % GAME).split())


def kill_app():
    """What Android's low memory killer does: it ends the app's own process, without a word to anyone."""
    pid = shell('pidof ' + ui.id).strip()
    for command in (['root'], ['wait-for-device'], ['shell', 'kill -9 ' + pid], ['unroot'], ['wait-for-device']):
        ui.adb(*command)
    assert shell('pidof %s || true' % ui.id).strip() != pid, 'the app still runs'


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
    shown('My Games')
    ui.click('My Games')
    ui.click('PoE')
    ui.click('Use this folder')
    ui.click('Allow')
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
    assert files[:4] == ['./Content.ggpk', './Game.exe', './Game.patched.exe', './LocalExile/login-list.original'], files
    assert re.fullmatch(r'\./LocalExile/saves/saves-\d{8}-\d{6}\.zip', files[4]) and files[5:] == ['./PathOfExile.exe'], files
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
    assert 'container 1, name LocalExile, path ' + path in log, log
    assert r'| Exec=wine D:\\\\My Games\\\\PoE\\\\LocalExile\\\\start.cmd' in log and '| container_id:1' in log, log
    assert not servers.awake(), 'the app keeps the processor awake during the game'
    assert len(servers.guests()) >= 4, servers.guests()
    assert 'device_type=DirectX11' in shell("cat '%s/LocalExile/settings.ini'" % GAME)

    # Back in the app, which now knows from the script that the settings are in place.
    shell("cp '%s/LocalExile/settings.id' '%s/LocalExile/settings.applied'" % (GAME, GAME))
    time.sleep(6)   # Coming back at once would mean that the game did not start.
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The servers run on this device')
    ui.save('playing')
    ui.reach('Game settings   ·   DirectX 11, in place')
    ui.save('settings')
    ui.click('Apply again')
    ui.click('Start over')
    ui.reach('Game settings   ·   DirectX 11, with the next start')
    shell("rm '%s/LocalExile/settings.again'" % GAME)   # What the script does inside Winlator.
    ui.click('Play')   # The tab, which goes back to the top.
    ui.click('Open the game')
    assert r'| Exec=wine D:\\\\My Games\\\\PoE\\\\LocalExile\\\\start.cmd' in handed_over()
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('The game did not start?')
    ui.save('hint')
    ui.click('Cancel')
    shown('The servers run on this device')
    ui.click('Save and stop')
    result('Progress saved. Servers stopped')
    newest = servers.inside('ls files/logs | tail -1').strip()
    assert 'unsaved progress saved' in servers.inside('cat files/logs/' + newest + '/gateway-1.log')
    assert saves() == 2, saves()
    print(servers.pref('sessionResult'))

    # The report gathers what can explain a start: the game's own log, the graphics layer's and Winlator's newest of ours.
    shell("mkdir -p '%s/logs' && echo own > '%s/logs/Client.txt' && echo layer > '%s/LocalExile/Game.patched_dxgi.log'" % (GAME, GAME, GAME))
    shell('mkdir -p /sdcard/Winlator/logs && cd /sdcard/Winlator/logs && for name in start_2026-12-24_10-00-00 start_2026-12-25_10-00-00 other_2026-12-25_11-00-00; do echo $name > $name.txt; sleep 1; done')
    ui.click('Diagnostics')
    ui.find('Last game session')
    ui.save('report')
    with ui.exported() as report:
        names = report.namelist()
        assert [n for n in names if n.startswith('logs/game/')] == ['logs/game/Client.txt', 'logs/game/Game.patched_dxgi.log', 'logs/game/start_2026-12-25_10-00-00.txt'], names
        game = json.loads(report.read('device.json'))['game']
        print(game)
        assert game['prepared'] and game['settingsApplied'] and game['version'].startswith('3.29.3c') and game['copies'] == 2, game
        assert game['loginList'].endswith(', 14 servers, 14 lead here, original kept'), game
        assert not any(b'secret99' in report.read(n) for n in names), 'the report holds the password'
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
    shell("rm '%s/slow'" % GAME)

    # Ready again. Undo gives the folder back, and it can be prepared anew.
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    result('Ready to play')
    ui.reach('Undo')
    ui.save('folder-ready')
    ui.click('Undo')
    shown('Take the changes out again?')
    ui.save('undo')
    ui.click('Undo')
    result('Changes taken out of the game folder')
    assert in_folder() == original, 'not the original archive'
    left = shell("cd '%s' && find . -type f -not -path './LocalExile/*' | sort" % GAME).split()
    assert left == ['./Content.ggpk', './PathOfExile.exe'], left
    ui.reach('Prepare')
    assert 'text="Undo"' not in shown('Not prepared')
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
    shown('My Games')
    ui.click('My Games')
    ui.click('PoE')
    ui.click('Use this folder')
    ui.click('Allow')
    servers.until('the second look', lambda: servers.pref('version') == '')
    result(refusal)
    ui.reach('Check version')
    assert 'text="Prepare"' not in shown('Not checked yet')

    # A folder outside Download needs a drive in Winlator. The card names its path, and copies it.
    ui.adb('shell', 'am', 'force-stop', ui.id)
    shell('mkdir -p /sdcard/Games/PoE')
    servers.inside('sed -i "s#/Download/My Games/PoE#/Games/PoE#" shared_prefs/foundation.xml')
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')
    ui.click('Setup')
    ui.reach('Copy path')
    shown('Under Drives add E: with the path /storage/emulated/0/Games')
    ui.click('Copy path')
    ui.save('drive')
    print('Setup and Play worked in the chosen folder on Android', shell('getprop ro.build.version.release').strip())


if __name__ == '__main__':
    try:
        play()
    finally:
        ui.evidence()
