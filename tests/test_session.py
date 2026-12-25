"""Host checks of the script that starts and stops the servers. Stubs print the real servers' lines."""
import os
from pathlib import Path
import shutil
import signal
import socket
import subprocess
import tempfile
import time
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / 'app/src/main/assets/server_session.sh'


class SessionTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name)
        self.logs = self.base / 'session'
        self.logs.mkdir()
        app = self.base / 'exile/app'
        app.mkdir(parents=True)
        for name in ('Auth', 'Patch', 'Gateway'):
            program = app / ('GameServer.' + name)
            program.write_text('#!/bin/sh\nexec perl %s %s "$@"\n' % (ROOT / 'tests/stub_server.pl', name.lower()))
            program.chmod(0o700)
        shutil.copy(ROOT / 'tests/stub_localexile.sh', self.base / 'exile/LocalExile')
        (self.base / 'bin').mkdir()
        shutil.copy(ROOT / 'tests/stub_sqlite3.sh', self.base / 'bin/sqlite3')

    def start(self, *mode, **stubs):
        env = dict(os.environ, E4A_SESSION=str(self.logs), E4A_EXILE=str(self.base / 'exile'), HOME=str(self.base),
                   PATH='%s:%s' % (self.base / 'bin', os.environ['PATH']),
                   E4A_START_LIMIT='6', E4A_SAVE_LIMIT='2', E4A_SETTLE='0.1', E4A_SAMPLE='0.5',
                   **{'STUB_' + k: v for k, v in stubs.items()})
        child = subprocess.Popen(['bash', SCRIPT, *(mode or ['test'])], env=env, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                 stderr=subprocess.DEVNULL, text=True, start_new_session=True)
        self.addCleanup(self.sweep, child)
        self.addCleanup(child.stdout.close)
        self.addCleanup(self.none_left, child.pid)
        return child

    def sweep(self, child):
        # Only a failed test leaves anything here. It must not keep the ports from the next one.
        try:
            os.killpg(child.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        child.stdin.close()
        child.wait()

    def none_left(self, group):
        # Every server belongs to the script's process group, so the group must be empty after it ends.
        with self.assertRaises(ProcessLookupError):
            os.killpg(group, 0)

    def result(self, child):
        # Leave its input open: closing it is the signal to stop.
        lines = child.stdout.read().splitlines()
        child.stdin.close()
        return child.wait(20), lines

    def expect(self, code, failure, **stubs):
        exit_code, lines = self.result(self.start(**stubs))
        self.assertEqual(exit_code, code, lines)
        self.assertEqual([x for x in lines if ':FAIL:' in x][:1], [failure], lines)
        self.assertNotIn('E4A:SERVERS_OK', lines)
        return lines

    def test_two_starts_with_confirmed_saves(self):
        code, lines = self.result(self.start())
        self.assertEqual(code, 0, lines)
        labels = [':'.join(x.split(':')[1:3]) for x in lines]
        for label in ('START:1', 'READY:1', 'SAVED:1', 'START:2', 'READY:2', 'SAVED:2', 'UP:LINK'):
            self.assertIn(label, labels)
        self.assertRegex('\n'.join(lines), r'E4A:IDLE:\d+:\d+:\d+:\d+\n')
        self.assertEqual(lines[-1], 'E4A:SERVERS_OK')
        self.assertTrue((self.base / 'exile/data/login-keys.json').is_file())

    def test_the_game_server_waits_for_the_login_server(self):
        # Both build missing databases. Doing so at the same time can fail.
        code, lines = self.result(self.start(AUTH='late'))
        self.assertEqual(code, 0, lines)
        up = [x.split(':')[2] for x in lines if x.startswith('E4A:UP:')]
        self.assertEqual(up[:4], ['AUTH', 'PATCH', 'GATEWAY', 'LINK'])
        started = int(next(x for x in lines if x.startswith('E4A:UP:GATEWAY')).split(':')[3])
        self.assertGreater(started, 2000)

    def test_a_server_that_stops_early_is_named(self):
        self.expect(1, 'E4A:FAIL:AUTH:EXIT:42', AUTH='crash')
        self.expect(1, 'E4A:FAIL:GATEWAY:EXIT:42', GATEWAY='crash')

    def test_silence_is_not_readiness(self):
        self.expect(1, 'E4A:FAIL:GATEWAY:TIMEOUT:0', GATEWAY='mute')
        self.expect(1, 'E4A:FAIL:PATCH:WEB:0', PATCH='noweb')

    def test_a_save_must_be_confirmed(self):
        for how in ('unsaved', 'silent', 'partly'):
            self.expect(1, 'E4A:FAIL:SAVE:MISSING:0', GATEWAY=how)
        self.expect(1, 'E4A:FAIL:SAVE:TIMEOUT:0', GATEWAY='deaf')

    def test_port_in_use(self):
        with socket.socket() as other:
            other.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            other.bind(('127.0.0.1', 6112))
            other.listen()
            self.expect(1, 'E4A:FAIL:PORTS:BUSY:6112')
        self.assertEqual(list(self.logs.iterdir()), [])

    def test_every_way_to_stop_early_saves(self):
        ways = {'word': lambda c: (c.stdin.write('stop\n'), c.stdin.flush()),
                'closed input': lambda c: c.stdin.close(),
                'signal': lambda c: c.send_signal(signal.SIGTERM)}
        for way, stop in ways.items():
            with self.subTest(way):
                child = self.start()
                while not child.stdout.readline().startswith('E4A:READY:1'):
                    self.assertIsNone(child.poll())
                # The script now saves and starts again. Stop it once that second start is up.
                while not child.stdout.readline().startswith('E4A:UP:GATEWAY'):
                    self.assertIsNone(child.poll())
                time.sleep(.2)
                stop(child)
                lines = child.stdout.read().splitlines()
                self.assertEqual(child.wait(20), 3, lines)
                self.assertEqual(lines[-1], 'E4A:CANCELLED')
                self.assertNotIn('E4A:SERVERS_OK', lines)
                self.assertIn('unsaved progress saved', (self.logs / 'gateway-2.log').read_text())
                if not child.stdin.closed:
                    child.stdin.close()

    def game(self, name='client', version='3.29.3c'):
        """A player's folder, bound at Client the way PRoot does it."""
        folder = self.base / name
        folder.mkdir()
        (folder / 'PathOfExile.exe').write_text('stand-in %s\n' % version)
        (folder / 'Content.ggpk').write_text('other data\nTexas (US);Texas (US);203.0.113.7:20481;Realm\n')
        client = self.base / 'exile/Client'
        client.unlink(missing_ok=True)
        client.symlink_to(folder)
        return folder

    def setup_game(self, folder, account='exile', password='some secret', **stubs):
        child = self.start('setup', account, str(folder), **stubs)
        child.stdin.write(password + '\n')
        child.stdin.flush()
        return self.result(child)

    def test_check_only_reads(self):
        folder = self.game()
        before = {p.name: p.read_text() for p in folder.iterdir()}
        code, lines = self.result(self.start('check'))
        self.assertEqual(code, 0, lines)
        self.assertIn('is the 3.29.3c client', lines[0])
        self.assertEqual({p.name: p.read_text() for p in folder.iterdir()}, before)
        self.game('newer', '3.30.0b')
        self.assertEqual(self.result(self.start('check'))[0], 3)

    def test_setup_works_in_the_folder_and_keeps_its_original_list(self):
        folder = self.game()
        data = self.base / 'exile/data'
        data.mkdir()
        (data / 'game-files.zip.99.tmp').write_text('interrupted')
        (folder / 'Game.patched.exe').write_text('of an older version, from a clock that ran ahead')
        os.utime(folder / 'Game.patched.exe', (time.time() + 9999,) * 2)
        code, lines = self.setup_game(folder)
        self.assertEqual(code, 0, lines)
        self.assertEqual(lines[-1], 'E4A:SETUP_OK')
        self.assertEqual(sorted(p.name for p in folder.iterdir()), ['Content.ggpk', 'Game.exe', 'Game.patched.exe', 'LocalExile', 'PathOfExile.exe'])
        self.assertIn('127.0.0.1:20493', (folder / 'Content.ggpk').read_text())
        self.assertEqual((folder / 'Game.patched.exe').read_text(), 'stand-in 3.29.3c\npatched\n')
        kept = folder / 'LocalExile/gateway_list.original.txt'
        self.assertIn('203.0.113.7:20481', kept.read_text())
        self.assertEqual(list(data.glob('*.tmp')), [])
        self.assertNotIn('some secret', '\n'.join(lines))

        # Again, without an account, after a reinstall of the app that took the profile's own copy of the list.
        original = kept.read_text()
        (data / 'gateway_list.original.txt').unlink()
        code, lines = self.setup_game(folder, '', '')
        self.assertEqual((code, lines[-1]), (0, 'E4A:SETUP_OK'))
        self.assertEqual(kept.read_text(), original)
        self.assertEqual((data / 'gateway_list.original.txt').read_text(), original)

        # Another folder has a list of its own. The first folder's list must not end up there.
        other = self.game('other')
        (other / 'Content.ggpk').write_text('Amsterdam (EU);Amsterdam (EU);203.0.113.7:20481;Other\n')
        self.assertEqual(self.setup_game(other, '', '')[0], 0)
        self.assertIn('Amsterdam', (other / 'LocalExile/gateway_list.original.txt').read_text())
        self.assertEqual(kept.read_text(), original)

        # An update of the game brings a new list. That one is the original from then on.
        (other / 'Content.ggpk').write_text('Frankfurt (EU);Frankfurt (EU);203.0.113.7:20481;Newer\n')
        self.assertEqual(self.setup_game(other, '', '')[0], 0)
        self.assertIn('Frankfurt', (other / 'LocalExile/gateway_list.original.txt').read_text())

        # If the list cannot be read, the copy is all there is, and it stays.
        code, lines = self.setup_game(other, '', '', LIST='unreadable')
        self.assertEqual((code, lines), (1, ['E4A:FAIL:LIST:EXIT:1']))
        self.assertIn('Frankfurt', (other / 'LocalExile/gateway_list.original.txt').read_text())

    def test_a_list_that_was_cut_off_comes_back(self):
        # The power went while the list was written: it has no rows any more. Or the copy was not on the card yet.
        folder = self.game()
        self.assertEqual(self.setup_game(folder)[0], 0)
        archive, kept, own = folder / 'Content.ggpk', folder / 'LocalExile/gateway_list.original.txt', self.base / 'exile/data/gateway_list.original.txt'
        original = kept.read_text()
        for mode in ('setup', 'undo'):
            for lost in ('list', 'list and own copy', 'kept copy'):
                with self.subTest(mode + ' without ' + lost):
                    if 'list' in lost:
                        archive.write_text('other data\n')
                    if 'own' in lost:
                        own.unlink()
                    if 'kept' in lost:
                        kept.write_text('')
                    if mode == 'setup':
                        self.assertEqual(self.setup_game(folder, '', '')[0], 0)
                        self.assertIn('127.0.0.1:20493', archive.read_text())
                        self.assertEqual((kept.read_text(), own.read_text()), (original, original))
                    else:
                        self.assertEqual(self.result(self.start('undo', str(folder)))[0], 0)
                        self.assertIn(original, archive.read_text())
                        self.assertEqual(self.setup_game(folder, '', '')[0], 0)

    def test_the_account_is_named_even_if_setup_fails(self):
        folder = self.game()
        code, lines = self.setup_game(folder, GATEWAY='crash')
        self.assertEqual((code, 'E4A:ACCOUNT:exile' in lines), (1, True), lines)
        password = self.base / 'exile/data/password'
        self.assertFalse(password.exists(), 'LocalExile has just set it')
        # With an account that exists, a password is a new one. Its name stays, whatever the app has asked for.
        self.assertEqual(self.setup_game(folder, '', '')[0], 0)
        self.assertFalse(password.exists(), 'changed without a wish')
        self.assertEqual(self.setup_game(folder, 'other', 'another secret')[0], 0)
        self.assertEqual(password.read_text(), 'exile another secret\n')
        code, lines = self.setup_game(folder, '', 'x')
        self.assertEqual((code, lines[-1]), (1, 'E4A:FAIL:ACCOUNT:EXIT:1'))

    def test_undo_puts_the_folder_back(self):
        folder = self.game()
        before = {p.name: p.read_text() for p in folder.iterdir()}
        self.assertEqual(self.setup_game(folder)[0], 0)
        (folder / 'LocalExile/saves').mkdir()
        for trouble in ('unreadable', 'fixed'):
            self.assertEqual(self.result(self.start('undo', str(folder), LIST=trouble))[0], 1)
            self.assertTrue((folder / 'LocalExile/gateway_list.original.txt').exists(), 'cannot be repeated')
        self.assertEqual(self.result(self.start('serve'))[1], ['E4A:FAIL:CLIENT:MISSING:0'])
        code, lines = self.result(self.start('undo', str(folder)))
        self.assertEqual((code, lines[-1]), (0, 'E4A:UNDONE'), lines)
        self.assertEqual({p.name: p.read_text() for p in folder.iterdir() if p.is_file()}, before)
        self.assertEqual([p.name for p in (folder / 'LocalExile').iterdir()], ['saves'])

        # A list that an update of the game has brought meanwhile is newer than the copy, and stays.
        self.assertEqual(self.setup_game(folder, '', '')[0], 0)
        (folder / 'Content.ggpk').write_text('Frankfurt (EU);Frankfurt (EU);203.0.113.7:20481;Newer\n')
        self.assertEqual(self.result(self.start('undo', str(folder)))[0], 0)
        self.assertIn('Newer', (folder / 'Content.ggpk').read_text())

        # The game has updated itself. The copy of its older program goes too. Here a file of 16 MB passes for a program.
        self.assertEqual(self.setup_game(folder, '', '')[0], 0)
        with open(folder / 'PathOfExile.exe', 'w') as program:
            program.truncate(16 << 20)
        self.assertEqual(self.result(self.start('undo', str(folder)))[0], 0)
        self.assertFalse((folder / 'Game.exe').exists())
        (folder / 'PathOfExile.exe').write_text('stand-in 3.29.3c\n')

        # And from the start again. A program that is the only one there is not a copy.
        self.assertEqual(self.setup_game(folder, '', '')[0], 0)
        (folder / 'PathOfExile.exe').unlink()
        self.assertEqual(self.result(self.start('undo', str(folder)))[0], 0)
        self.assertTrue((folder / 'Game.exe').exists())

    def test_undo_without_the_original_list(self):
        # The profile still has the list of the first folder. The second was prepared elsewhere and came without its own.
        self.assertEqual(self.setup_game(self.game())[0], 0)
        other = self.game('other')
        changed = 'Amsterdam (EU);Amsterdam (EU);127.0.0.1:20493;Other\n'
        (other / 'Content.ggpk').write_text(changed)
        for name in ('Game.exe', 'Game.patched.exe'):
            shutil.copy(other / 'PathOfExile.exe', other / name)
        code, lines = self.result(self.start('undo', str(other)))
        self.assertEqual((code, lines), (0, ['E4A:UNDONE:LIST_LOST']))
        self.assertEqual((other / 'Content.ggpk').read_text(), changed)
        self.assertEqual(sorted(p.name for p in other.iterdir() if p.is_file()), ['Content.ggpk', 'PathOfExile.exe'])

    def test_an_interrupted_setup_keeps_the_original_list(self):
        # The list was changed, and then everything stopped before the copy in the folder was made.
        folder = self.game()
        self.assertEqual(self.setup_game(folder)[0], 0)
        kept = folder / 'LocalExile/gateway_list.original.txt'
        original = kept.read_text()
        kept.unlink()
        self.assertEqual(self.setup_game(folder, '', '')[0], 0)
        self.assertEqual(kept.read_text(), original)

    def test_setup_passes_on_what_goes_wrong(self):
        folder = self.game()
        code, lines = self.setup_game(folder, '', '')
        self.assertEqual(code, 1)
        self.assertIn('"NeedsInput"', lines[-1])
        code, lines = self.setup_game(folder, password='x')
        self.assertIn('WeakPassword', lines[-1])
        code, lines = self.setup_game(folder, GATEWAY='crash')
        self.assertEqual(code, 1)
        self.assertIn('E4A:FAIL:GATEWAY:EXIT:42', lines)
        self.assertNotIn('E4A:SETUP_OK', lines)

    def test_a_game_session_lasts_until_it_is_stopped(self):
        folder = self.game()
        self.assertEqual(self.result(self.start('serve'))[1], ['E4A:FAIL:CLIENT:MISSING:0'])
        self.assertEqual(self.setup_game(folder)[0], 0)
        for way, stop in {'word': lambda c: (c.stdin.write('stop\n'), c.stdin.flush()), 'signal': lambda c: c.send_signal(signal.SIGTERM)}.items():
            with self.subTest(way):
                child = self.start('serve', HASH='1')
                early = []
                while not early or not early[-1].startswith('E4A:READY:1:'):
                    self.assertIsNone(child.poll())
                    early.append(child.stdout.readline().strip())
                self.assertIn('E4A:CHECKSUM', early, 'nobody asked for the checksum')
                time.sleep(.3)
                self.assertIsNone(child.poll())
                stop(child)
                lines = child.stdout.read().splitlines()
                self.assertEqual(child.wait(20), 0, lines)
                self.assertRegex(lines[-2], r'^E4A:LOAD:\d+:\d+:\d+:\d+$')
                self.assertRegex(lines[-1], r'^E4A:SAVED:1:\d+$')
                self.assertIn('Cpus_allowed_list', (self.logs / 'cores.log').read_text())
                child.stdin.close()

    def test_a_session_ends_when_a_server_does(self):
        self.assertEqual(self.setup_game(self.game())[0], 0)
        child = self.start('serve')
        while not child.stdout.readline().startswith('E4A:READY:1:'):
            self.assertIsNone(child.poll())
        subprocess.run(['pkill', '-KILL', '-g', str(child.pid), '-f', 'stub_server.pl auth'], check=True)
        code, lines = self.result(child)
        self.assertEqual(code, 1, lines)
        self.assertEqual(lines[0], 'E4A:FAIL:AUTH:EXIT:137')
        self.assertRegex(lines[1], r'^E4A:SAVED:1:\d+$')

    def test_troubles_during_a_session_do_not_spoil_its_save(self):
        self.assertEqual(self.setup_game(self.game())[0], 0)
        child = self.start('serve', GATEWAY='chatty')
        while not child.stdout.readline().startswith('E4A:READY:1:'):
            self.assertIsNone(child.poll())
        child.stdin.write('stop\n')
        child.stdin.flush()
        lines = child.stdout.read().splitlines()
        self.assertEqual(child.wait(20), 0, lines)
        self.assertRegex(lines[-1], r'^E4A:SAVED:1:\d+$')
        child.stdin.close()

    def test_a_session_without_its_save_is_a_failure(self):
        self.assertEqual(self.setup_game(self.game())[0], 0)
        child = self.start('serve', GATEWAY='unsaved')
        while not child.stdout.readline().startswith('E4A:READY:1:'):
            self.assertIsNone(child.poll())
        child.stdin.write('stop\n')
        child.stdin.flush()
        lines = child.stdout.read().splitlines()
        self.assertEqual((child.wait(20), lines[-1]), (1, 'E4A:FAIL:SAVE:MISSING:0'))
        child.stdin.close()


if __name__ == '__main__':
    unittest.main()
