"""Runs the app's server test on an Android 13 emulator: its own PRoot, signals, wake lock and kept logs, with stand-in
servers. The real servers run in the ARM64 jobs, but those have no Android around them."""
from pathlib import Path
import re
import subprocess
import time

import android_smoke as ui

pack = re.search(r'new RuntimePack\("server","[-\w]+",\s*"([a-f0-9]{64})"', next(Path('app/src/main/java').rglob('RuntimePack.java')).read_text())[1]
key = pack + '-00000000-0000-4000-8000-000000000000'
root = 'no_backup/packs/server/' + key


def inside(script, check=True):
    """Runs a shell script with the app's own user and files."""
    done = subprocess.run(['adb', 'shell', 'run-as', ui.id, 'sh', '-c', "'" + script + "'"], capture_output=True, text=True, timeout=180)
    if check and done.returncode:
        raise RuntimeError(script + '\n' + done.stdout + done.stderr)
    return done.stdout


def pref(name):
    # While Android writes the file, there is none for a moment.
    text = inside('for i in 1 2 3 4 5 6 7 8; do cat shared_prefs/foundation.xml 2>/dev/null && break; sleep 0.3; done', False)
    found = re.search(r'<string name="%s">([^<]*)</string>' % name, text)
    return found[1] if found else ''


def until(what, test, limit=150):
    deadline = time.monotonic() + limit
    while time.monotonic() < deadline:
        if test():
            return
        time.sleep(.5)
    raise RuntimeError('No sign of: ' + what + '\n' + pref('history') + '\n' + inside('for f in no_backup/probe-server/*.log no_backup/game/*.log; do echo "== $f"; cat $f; done', False))


def guests():
    shown = ui.adb('shell', 'ps', '-A', '-o', 'PID,PPID,STAT,ARGS').decode()
    return [row for row in shown.splitlines() if re.search(r'stub_server|libproot|server_session|LocalExile|sleep 7777', row) and ' Z ' not in row]


def awake(why='task'):
    # Only the list of locks held now. A log of earlier ones follows it.
    return re.search(r"PARTIAL_WAKE_LOCK\s+'Exile4Android:" + why + "'", ui.adb('shell', 'dumpsys', 'power').decode())


def kept_awake():
    """Whatever keeps the device awake, from any app."""
    power = ui.adb('shell', 'dumpsys', 'power').decode()
    return re.findall(r'PARTIAL_WAKE_LOCK.*', power[power.index('Wake Locks: size='):].split('\n\n')[0])


def stopped(result):
    until(result, lambda: pref('last') == result and 'name="interrupted" value="false"' in inside('cat shared_prefs/foundation.xml'))
    assert not guests(), guests()
    assert not awake(), 'wake lock kept'


def offered(pack):
    """A package without a release, as a file that Android's file picker would hand over."""
    name = 'exile-server-arm64.zip'
    ui.adb('push', pack, '/sdcard/Download/' + name)
    ui.adb('shell', 'content call --uri content://media --method scan_file --arg /storage/emulated/0/Download/' + name)
    known = ui.adb('shell', "content query --uri content://media/external/file --projection _id --where \"_display_name='%s'\"" % name).decode()
    return 'content://media/external/file/' + re.search(r'_id=(\d+)', known)[1]


def servers():
    ui.adb('push', 'guest.tar', '/data/local/tmp/guest.tar')
    inside('mkdir -p ' + root + ' && tar -x -o -f /data/local/tmp/guest.tar -C ' + root + ' && printf %s ' + key + ' > no_backup/packs/server/active')
    ui.adb('shell', 'am', 'force-stop', ui.id)
    ui.adb('shell', 'am', 'start', '-n', ui.id + '/io.github.russianranger.exile4android.Home')
    ui.click('Setup')
    ui.find('1   Local server   ·   Ready to test')

    # Both starts, both saves, in fast mode.
    ui.click('Run test')
    until('the wake lock', awake, 20)
    stopped('Servers started, saved and stopped')
    result = pref('serverResult')
    print(result)
    assert re.fullmatch(r'Fast mode · check took \d+ ms, \d+ ms in compatibility mode · First start [\d.]+ s · Repeat start [\d.]+ s · Idle, .* MB', result), result
    ui.find('1   Local server   ·   Test passed')
    ui.save('servers-passed')

    # Cancel while the servers run. They must save first.
    ui.click('Run test')
    until('the measurement', lambda: 'Measuring them at rest' in pref('serverStage'))
    ui.click('Cancel')
    stopped('Cancelled')
    newest = inside('ls files/logs | tail -1').strip()
    assert 'unsaved progress saved' in inside('cat files/logs/' + newest + '/gateway-2.log')
    assert 'E4A:CANCELLED' in inside('cat files/logs/' + newest + '/session.log')

    # Cancel something that does not listen. PRoot must take its guests with it, a daemon included.
    inside('touch ' + root + '/opt/hang')
    ui.click('Run test')
    until('the hanging test', lambda: sum('sleep 7777' in row for row in guests()) >= 2)
    ui.click('Cancel')
    stopped('Cancelled')
    inside('rm ' + root + '/opt/hang')

    # The slow mode stays available. Its switch is below the runtimes.
    ui.reach('Fast  ·  Change')
    ui.click('Fast  ·  Change')
    ui.find('Compatibility  ·  Change')
    ui.click('Setup')
    ui.click('Run test')
    stopped('Servers started, saved and stopped')
    assert pref('serverResult').startswith('Compatibility mode · First start'), pref('serverResult')
    assert int(inside('ls files/logs | wc -l')) == 4
    ui.reach('Compatibility  ·  Change')
    ui.click('Compatibility  ·  Change')
    ui.click('Diagnostics')
    ui.find('Export diagnostics')
    ui.save('servers-diagnostics')
    print('Android ran both PRoot modes, confirmed saves, stopped every guest and released the wake lock')


if __name__ == '__main__':
    try:
        servers()
    finally:
        ui.evidence()
