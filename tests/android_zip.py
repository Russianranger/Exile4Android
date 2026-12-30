"""The same Android 13 emulator, but the game is still in a ZIP file on a memory card. It is chosen with the system's file
picker and unpacked into Download, on a device that is too warm at first, and it is cut off in the middle. Runs after
android_game.py."""
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time

import android_servers as servers
import android_smoke as ui
from android_game import as_root, make_client, open_file, result, scroll_to, shell, shown, task

NAME = 'PoE 3.29.3c.zip'
DOWNLOAD = '/sdcard/Download'
PLACE = DOWNLOAD + '/Path of Exile'
HALF = PLACE + ' (unpacking)'
KINDS = '/sys/devices/system/cpu/cpufreq'


def waits(what, look, limit=60):
    """Like servers.until, and gives what was found."""
    deadline = time.monotonic() + limit
    while time.monotonic() < deadline:
        found = look()
        if found:
            return found
        time.sleep(.5)
    raise RuntimeError('No sign of ' + what)


def insert_card():
    """Android can make a memory card of 512 MB itself, for tests like this one."""
    shell('sm set-virtual-disk true')
    disk = waits('the memory card', lambda: re.findall(r'^disk:\S+', shell('sm list-disks'), re.M))[0]
    shell('sm partition %s public' % disk)
    volume, name = waits('its storage', lambda: re.findall(r'^(public:\S+) mounted (\S+)', shell('sm list-volumes public'), re.M))[0]
    return volume, '/storage/' + name


def pack(folder, version, size):
    """A game as Windows packs it: in its own folder, and as Deflate64."""
    game = folder / version / 'Path of Exile'
    (game / 'Redist').mkdir(parents=True)
    (game / 'PathOfExile.exe').write_bytes(b'stand-in %s\n' % version.encode() + bytes(17 << 20))
    g = make_client.Ggpk()
    root = g.folder('', [g.folder('Bundles2', [g.file('_.index.bin', b'index' * 99)]), g.file('gateway_list.txt', make_client.gateway_list()),
                         g.file('art.bin', os.urandom(size)), g.file('text.bin', b'some text ' * (size // 50))])
    (game / 'Content.ggpk').write_bytes(g.finish(root))
    for i in range(300):
        (game / 'Redist' / ('%03d.txt' % i)).write_bytes(b'%d ' % i * 700)
    seven = next(name for name in ('7z', '7zz', '7za') if shutil.which(name))
    subprocess.run([seven, 'a', '-bd', '-tzip', '-mm=Deflate64', '-mx=1', str(folder / (version + '.zip')), '.'], cwd=folder / version, check=True, stdout=subprocess.DEVNULL)
    return folder / (version + '.zip'), {str(file.relative_to(game)): hashlib.sha256(file.read_bytes()).hexdigest() for file in game.rglob('*') if file.is_file()}


def in_folder(folder):
    """The checksums of all files there."""
    rows = shell("cd '%s' && find . -type f | sort | tr '\\n' '\\0' | xargs -0 sha256sum" % folder).splitlines()
    return {row.split(None, 1)[1].removeprefix('./'): row.split()[0] for row in rows}


def choose(name):
    """In the system's file picker, which begins on the memory card."""
    ui.reach('Unpack a ZIP')
    ui.click('Unpack a ZIP')
    open_file(name)


def other_place(number):
    """One of the storages in the list, by its place there. Gives its name."""
    ui.click('Other place')
    page = shown('Where should the game go?')
    rows = re.findall(r'text="([^"]*?)   ·   [\d.]+ GB free"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', page)
    assert len(rows) == 2 and 'text="Another folder"' in page, page
    name, left, top, right, bottom = rows[number]
    shell('input tap %d %d' % ((int(left) + int(right)) // 2, (int(top) + int(bottom)) // 2))
    time.sleep(1)
    return name


def begin():
    """The button on the page, and then the one in the dialog."""
    ui.reach('Unpack')
    ui.click('Unpack')
    shown('Unpack the game?')
    ui.click('Unpack')


def cut_off(least, folder=HALF):
    """Ends the app without a word as soon as so much of the archive is there."""
    before = shell('pidof ' + ui.id).strip()
    print(shell("i=0; while [ $i -lt 6000 ] && [ $(stat -c %%s '%s/Content.ggpk' 2>/dev/null || echo 0) -lt %d ]; do i=$((i+1)); done; "
                "run-as %s kill -TERM $(pidof %s); stat -c '%%s bytes' '%s/Content.ggpk'" % (folder, least, ui.id, ui.id, folder)).strip())
    # The app does nothing about this signal, so it is as sudden as the one of the low memory killer, which this shell may not
    # send. Android may start the app again at once, because its page was on the screen.
    time.sleep(2)
    assert shell('pidof %s || true' % ui.id).strip() != before, 'the app still runs'


def small_core():
    """All cores of an emulator are alike. From now on its system says that the first one is small. A device tells that of two or
    more, so there is one that does not exist."""
    last = int(shell('nproc')) - 1
    for name, cores, clock in (('policy0', '0 8', 1800000), ('policy1', ' '.join(map(str, range(1, last + 1))), 2800000)):
        shell('d=/data/local/tmp/kinds/%s; mkdir -p $d; echo %s >$d/related_cpus; echo %d >$d/cpuinfo_max_freq' % (name, cores, clock))
    print(as_root('mount --bind /data/local/tmp/kinds %s; ls %s' % (KINDS, KINDS)).split())


def on_small_core():
    """The threads of the app that may only use the first core."""
    rows = shell('for one in /proc/$(pidof %s)/task/*; do echo "$(cat $one/comm) is on $(grep Cpus_allowed: $one/status)"; done 2>/dev/null' % ui.id).splitlines()
    assert len(rows) > 9, rows
    names = [row.split(' is on ')[0] for row in rows if row.split()[-1].lstrip('0') == '1']
    # Java has a thread that waits for the end of a program and does nothing else. It is where its maker was at that moment.
    return [name for name in names if name != 'process reaper']


def start():
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')


def unpack():
    volume, card = insert_card()
    folder = Path(tempfile.mkdtemp())
    packed, files = pack(folder, '3.29.3c', 150 << 20)
    print(packed.stat().st_size, 'bytes in the ZIP,', sum(1 for _ in files), 'files')
    ui.adb('push', str(packed), card + '/' + NAME)
    # For this player it is the first step of all, so Android asks for the permission here, and then the picker opens.
    # Android's settings have given it to the app's user, if android_game.py ran before.
    ui.adb('shell', 'am', 'force-stop', ui.id)
    shell('appops set --uid %s MANAGE_EXTERNAL_STORAGE default' % ui.id)
    start()
    ui.click('Setup')
    ui.reach('Unpack a ZIP')
    ui.click('Unpack a ZIP')
    shown('leaves the ZIP as it is')
    ui.save('zip-permission')
    ui.click('Continue')
    ui.click('Allow access to manage all files')
    ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    shown('documentsui')
    ui.save('zip-picker')
    open_file(NAME)
    result('The game is in this ZIP. Unpack it next.')
    page = shown('Still in a ZIP')
    assert re.search(r'/ PoE 3[.]29[.]3c[.]zip&#10;Unpacked it has 0[.]2 GB and goes to [^"]* / Download / Path of Exile, where [\d.]+ GB are free', page), page
    ui.save('zip')

    # On the card there is not enough room beside the ZIP. Any folder of the player's will do as well.
    row = other_place(1)
    ui.save('zip-places')
    shown(row + ' / Path of Exile, where')
    begin()
    result(re.compile(r'There is not enough room[.] It needs [\d.]+ GB more[.] Free some, or choose another place[.]'))
    assert 'Path of Exile' not in shell("ls '%s'" % card), 'something was left on the card'
    ui.click('Other place')
    ui.click('Another folder')
    shown('My Games')
    ui.click('My Games')
    ui.click('Use this folder')
    ui.click('Allow')
    shown('/ Download / My Games / Path of Exile, where')
    other_place(0)
    shown('/ Download / Path of Exile, where')

    # The device is too warm. Nothing starts before it has cooled down, and then it does by itself.
    small_core()
    shell('dumpsys battery unplug; dumpsys battery set temp 450')
    begin()
    shown('Waiting until the device has cooled down: battery 45 °C. Then it goes on by itself.')
    ui.save('zip-warm')
    assert 'Path of Exile' not in shell('ls ' + DOWNLOAD) and servers.awake(), 'it did not wait'
    # Cool mode is on, so the thread that does the work stays on the small core. It leaves it when it is done.
    threads = on_small_core()
    assert len(threads) == 1 and re.fullmatch(r'pool-\d+-thread-1', threads[0]), threads
    ui.click('Cancel')
    result('Unpacking has stopped at 0 %. It can go on from there.')
    assert not on_small_core(), on_small_core()
    begin()
    shown('Waiting until the device has cooled down')
    shell('dumpsys battery set temp 390')

    # Android ends the app in the middle of the archive. Half a game never looks like a whole one.
    cut_off(70 << 20)
    shell('dumpsys battery reset')
    assert [name for name in shell('ls -1 ' + DOWNLOAD).splitlines() if name.startswith('Path')] == ['Path of Exile (unpacking)'], shell('ls ' + DOWNLOAD)
    start()
    shown('Unpacking was interrupted. It can go on where it was, under Setup.')
    ui.click('Setup')
    ui.reach('Go on')
    ui.save('zip-interrupted')
    # It notes twice a second how far it is. The program alone, which comes first, is 9 % of this small game.
    percent = int(re.search(r'Game folder   ·   Unpacked to (\d+) %', shown('Unpacked to '))[1])
    assert 5 < percent < 95, 'it says %d %%' % percent

    # The card is out, and in again.
    shell('sm unmount ' + volume)
    ui.click('Play')
    ui.click('Setup')
    ui.reach('Go on')
    shown(NAME + ' is not there. Insert its memory card.')
    ui.click('Go on')
    result('The ZIP is not there. Insert its memory card, then go on.')
    ui.save('zip-card-out')
    shell('sm mount ' + volume)
    waits('the memory card again', lambda: ' mounted ' in shell('sm list-volumes public'))
    ui.click('Go on')
    result('The game is unpacked. Found Path of Exile 3.29.3c (stand-in for tests, build 0). Prepare the folder next.')
    ui.save('zip-unpacked')
    history = servers.pref('history').split('\n\n')[0]
    print(history)
    assert 'Going on with Content.ggpk at 0.1 GB' in history, 'it began anew'
    assert 'On the small cores' in history and not on_small_core(), on_small_core()
    as_root('umount -l ' + KINDS)
    assert in_folder(PLACE) == files, 'other files than in the ZIP'
    assert 'unpacking' not in shell('ls %s; ls \'%s\'' % (DOWNLOAD, PLACE)) and NAME in shell("ls '%s'" % card)

    # Like any other folder it can be prepared now, and Winlator reaches it without any more settings.
    ui.reach('Prepare')
    shown(' / Download / Path of Exile')
    ui.click('Prepare')
    ui.click('Prepare')
    result('Ready to play')
    assert 'Under Storage' not in scroll_to('3   Winlator')
    ui.save('zip-prepared')
    ui.click('Play')
    ui.click('Setup')

    def only_first():
        assert [name for name in shell('ls -1 ' + DOWNLOAD).splitlines() if name.startswith('Path')] == ['Path of Exile'], shell('ls ' + DOWNLOAD)
        shown('2   Game folder   ·   Ready')

    # Another version stops after its program, long before the archive, and leaves nothing. The first game stays.
    packed, _ = pack(folder, '3.30.0b', 1 << 20)
    ui.adb('push', str(packed), card + '/newer.zip')
    choose('newer.zip')
    result('The game is in this ZIP. Unpack it next.')
    shown(' / Download / Path of Exile (new), where')
    begin()
    result('This is another version of the game. The server runs 3.29.3c and 3.29.3d only. Nothing of it was kept, and the ZIP is still there.')
    ui.save('zip-other-version')
    only_first()

    # The right one once more, and then he does not want it after all.
    choose(NAME)
    result('The game is in this ZIP. Unpack it next.')
    begin()
    cut_off(20 << 20, PLACE + ' (new) (unpacking)')
    start()
    ui.click('Setup')
    ui.reach('Delete what is there')
    ui.click('Delete what is there')
    ui.click('Delete')
    result('What was unpacked is deleted. The ZIP is still there.')
    only_first()

    # A file that is no ZIP, and the way back to the folder that is there.
    ui.adb('push', 'app/build.gradle', card + '/a7z.zip')
    choose('a7z.zip')
    result('This is not a ZIP file.')
    shown('2   Game folder   ·   Ready')
    # From the picker's list of downloads. That names no place, so the app has to find it out.
    ui.adb('push', str(packed), DOWNLOAD + '/newer.zip')
    shell('content call --uri content://media --method scan_file --arg /storage/emulated/0/Download/newer.zip')
    ui.reach('Unpack a ZIP')
    ui.click('Unpack a ZIP')
    x, y = waits('the menu of the picker', lambda: re.findall(r'content-desc="Show roots"[^>]*bounds="\[(\d+),(\d+)\]', shown('documentsui')))[0]
    ui.adb('shell', 'input', 'tap', str(int(x) + 30), str(int(y) + 30))
    ui.click('Downloads')
    time.sleep(2)
    ui.save('zip-downloads')
    open_file('newer.zip')
    result('The game is in this ZIP. Unpack it next.')
    shown(' / Download / newer.zip')
    ui.reach('Not now')
    ui.click('Not now')
    shown('2   Game folder   ·   Ready')

    # The button for the server's package is the first one that names a ZIP. A game there gets an explanation.
    shell("truncate -s 400M %s/large.zip" % DOWNLOAD)
    shell('content call --uri content://media --method scan_file --arg /storage/emulated/0/Download/large.zip')
    file = re.search(r'_id=(\d+)', shell("content query --uri content://media/external/file --projection _id --where \"_display_name='large.zip'\""))[1]
    task('install-server', 'content://media/external/file/' + file)
    result('This file is not the package of the local server. If your game is in it, press Unpack a ZIP on the card of the game folder.')
    ui.find('1   Local server   ·   Test passed')
    shell('rm %s/large.zip; sm set-virtual-disk false' % DOWNLOAD)
    print('A game was unpacked from a memory card')


if __name__ == '__main__':
    try:
        unpack()
    finally:
        ui.evidence()
