"""An update on Android 13 with an ARM64 processor, as a player gets it: the last published test app sets everything up and
plays with the real servers, then the new one comes over it. Nothing may have to be done again, and nothing may be lost."""
from pathlib import Path
import os
import re
import sys
import time

import android_game as game
import android_servers as servers
import android_smoke as ui
from android_game import GAME, shell, shown

old, new, client, taught_before, taught, archive, logins = sys.argv[1:]
began = time.monotonic()
OLD = '2acfe9a4cb4c9afaea84db5392ee71a57b4cf13b6a3776c7a53502ed750e987c-00000000-0000-4000-8000-000000000000'


def say(*text):
    print('%5.0f s ' % (time.monotonic() - began), *text, flush=True)


def result(text, limit=300):
    pattern = re.compile(text)
    servers.until(text, lambda: pattern.fullmatch(servers.pref('last')) and 'name="interrupted" value="false"' in servers.inside('cat shared_prefs/foundation.xml', False), limit)
    say(servers.pref('last'))


def ask(task, data=None):
    """Starts one of the app's tasks without its screen. The words on the screen change with the versions, the tasks do not."""
    servers.inside('am start-foreground-service --user 0 -n %s/io.github.russianranger.exile4android.Session -a %s%s' % (ui.id, task, ' -d "%s"' % data if data else ''))


def home():
    shell('am start -n %s/io.github.russianranger.exile4android.Home' % ui.id)
    # Android starts a task of an app only while the player can see the app.
    servers.until('the page of the app', lambda: game.front() == 'Home', 60)


def install(apk):
    said = ui.adb('install', '-r', '-g', apk).decode()
    assert 'Success' in said, said
    shell('appops set %s MANAGE_EXTERNAL_STORAGE allow' % ui.id)
    about = shell('dumpsys package ' + ui.id)
    version = re.search(r'versionName=(\S+)', about)[1]
    say('Version', version, 'with code', re.search(r'versionCode=(\d+)', about)[1])
    home()
    return version


def server(taught, pack=None):
    """The package that this version of the app wants: from its release, or from its build when that one is still to come."""
    ask('install-server', servers.offered(pack) if pack else None)
    result('Package verified and installed', 900)
    # LocalExile takes a game only by its checksum. This one has been told that of the stand-in.
    place = 'no_backup/packs/server/' + active() + '/opt/exile/'
    for name in 'LocalExile', 'app/GameServer.Core.dll':
        ui.adb('push', taught + '/opt/exile/' + name, '/data/local/tmp/taught')
        servers.inside('cat /data/local/tmp/taught > ' + place + name)


def active():
    return servers.inside('cat no_backup/packs/server/active').strip()


def play():
    """The servers of a session, without a game."""
    ask('play')
    servers.until('the servers', lambda: 'Servers ready' in shell('dumpsys notification --noredact') or servers.pref('ok') == 'false', 300)
    time.sleep(3)
    ask('cancel')
    result('Progress saved[.] Servers stopped')


def kept():
    """What the player would have to do again, and what he cannot."""
    return {name: servers.pref(name) for name in ('client', 'version', 'prepared', 'account')}, active(), game.copies(), servers.inside('sha256sum no_backup/localexile/data/login-keys.json')


def update():
    shell('settings put secure immersive_mode_confirmations confirmed; settings put system screen_off_timeout 1800000')
    first = install(old)
    server(taught_before)
    shell("mkdir -p '%s'" % Path(GAME).parent)
    ui.adb('push', client, GAME)
    ui.adb('push', archive, '/data/local/tmp/archive')
    ui.adb('push', logins, '/data/local/tmp/servers')
    shell("chmod 755 /data/local/tmp/archive && /data/local/tmp/archive '%s/Content.ggpk' < /data/local/tmp/servers" % GAME)
    ask('client-check', 'content://com.android.externalstorage.documents/tree/primary%3A' + GAME.split('/sdcard/')[1].replace('/', '%2F').replace(' ', '%20'))
    result(re.escape('Found Path of Exile 3.29.3c (stand-in for tests, build 0)'))
    # Only the screen can ask for a password.
    home()
    ui.click('Setup')
    ui.reach('Prepare')
    ui.click('Prepare')
    ui.click('Prepare')
    ui.click('Password')
    ui.adb('shell', 'input', 'text', 'secret99')
    if 'mInputShown=true' in shell('dumpsys input_method'):
        ui.adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    ui.click('Prepare')
    result('Ready to play', 1800)
    play()
    # The older app has a Windows runtime of its own kind, if the player ever wanted one.
    servers.inside('mkdir -p no_backup/packs/windows/%s/opt && printf %%s %s > no_backup/packs/windows/active' % (OLD, OLD))
    before = kept()
    say(before)
    assert all(before[0].values()) and before[2], before

    second = install(new)
    if second == first:
        say('The version has the number of the published one, so it cannot be published yet')
    home()
    ui.find('Version  ' + second)
    ui.save('updated')
    assert kept() == before, 'the update has changed %s' % (kept(),)
    if not before[1].startswith(servers.pack):
        # The new version has newer servers. The app asks for them, and then to prepare the folder with them. It still knows
        # the account, and none of the old servers stay behind.
        shown('Step 1 of 3: this version of the app has newer servers')
        server(taught, os.environ.get('E4_SERVER'))
        assert set(servers.inside('ls no_backup/packs/server').split()) == {active(), 'active'} and active().startswith(servers.pack), servers.inside('ls -l no_backup/packs/server')
        home()
        shown('Step 2 of 3: prepare your game folder again')
        ui.save('newer-servers')
        ui.click('Setup')
        ui.reach('Prepare')
        ui.click('Prepare')
        shown('Account: exile. Only if you want another password, type a new one')
        ui.click('Prepare')
        result('Ready to play.*', 1800)
        now = kept()
        say(now)
        assert (now[0]['account'], now[3]) == (before[0]['account'], before[3]) and before[2][-1] in now[2], now
        home()
        ui.click('Play')
    shown('Step 3 of 3: this version of the app has a newer Windows runtime' if first != second else 'Account: exile')
    ask('install-windows', servers.offered(os.environ['E4_WINDOWS']) if 'E4_WINDOWS' in os.environ else None)
    result('Package verified and installed', 900)
    assert OLD not in servers.inside('ls no_backup/packs/windows'), 'the old runtime is still there'
    home()
    shown('Account: exile')
    play()
    assert len(game.copies()) >= len(before[2]) and 'Characters checked · sound' in servers.pref('history'), (game.copies(), servers.pref('history'))
    # A copy that the old version has made is as good as one of the new version.
    ask('saves-restore', 'copy:' + before[2][0])
    result('Your characters are those of .* again')
    play()
    print('An update from', first, 'to', second, 'kept the servers, the prepared game, the keys, the account and the copies')


if __name__ == '__main__':
    try:
        update()
    finally:
        print(servers.inside('cat shared_prefs/foundation.xml', False)[:6000])
        print(shell('logcat -b crash -d | tail -60 | cut -c1-240'))
        ui.evidence()
