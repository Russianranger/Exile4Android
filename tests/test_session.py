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
        (self.base / 'bin').mkdir()   # For stand-ins of the system's own programs.

    def start(self, *mode, cores=('', ''), **stubs):
        env = dict(os.environ, E4A_CORES=cores[0], E4A_MORE_CORES=cores[1], E4A_HOLD='1', E4A_SESSION=str(self.logs), E4A_EXILE=str(self.base / 'exile'), HOME=str(self.base),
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
        (folder / 'Content.ggpk').write_text('other data\nTexas;Texas (US);127.0.0.1:20493;speed.example.com;false\n')
        client = self.base / 'exile/Client'
        client.unlink(missing_ok=True)
        client.symlink_to(folder)
        return folder

    def setup_game(self, account='exile', password='some secret', **stubs):
        child = self.start('setup', account, **stubs)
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

    def test_setup_works_in_the_folder(self):
        folder = self.game()
        data = self.base / 'exile/data'
        data.mkdir()
        (data / 'game-files.zip.99.tmp').write_text('interrupted')
        (folder / 'Game.patched.exe').write_text('of an older version, from a clock that ran ahead')
        os.utime(folder / 'Game.patched.exe', (time.time() + 9999,) * 2)
        archive = (folder / 'Content.ggpk').read_text()
        for account, password in ('exile', 'some secret'), ('', ''):
            code, lines = self.setup_game(account, password)
            self.assertEqual((code, lines[-1]), (0, 'E4A:SETUP_OK'), lines)
            self.assertEqual(sorted(p.name for p in folder.iterdir()), ['Content.ggpk', 'Game.exe', 'Game.patched.exe', 'PathOfExile.exe'])
            self.assertEqual((folder / 'Game.patched.exe').read_text(), 'stand-in 3.29.3c\npatched\n')
            self.assertEqual((folder / 'Content.ggpk').read_text(), archive)
            self.assertEqual(list(data.glob('*.tmp')), [])
            self.assertNotIn('some secret', '\n'.join(lines))

        # What does not get onto the memory card is not ready to play.
        sync = self.base / 'bin/sync'
        sync.write_text('#!/bin/sh\nexit 1\n')
        sync.chmod(0o755)
        self.assertEqual(self.setup_game('', '')[1][-1], 'E4A:FAIL:CARD:EXIT:1')

    def test_the_account_is_named_even_if_setup_fails(self):
        self.game()
        code, lines = self.setup_game(GATEWAY='crash')
        self.assertEqual((code, 'E4A:ACCOUNT:exile' in lines), (1, True), lines)
        password = self.base / 'exile/data/password'
        self.assertFalse(password.exists(), 'LocalExile has just set it')
        # With an account that exists, a password is a new one. Its name stays, whatever the app has asked for.
        self.assertEqual(self.setup_game('', '')[0], 0)
        self.assertFalse(password.exists(), 'changed without a wish')
        self.assertEqual(self.setup_game('other', 'another secret')[0], 0)
        self.assertEqual(password.read_text(), 'exile another secret\n')
        code, lines = self.setup_game('', 'x')
        self.assertEqual((code, lines[-1]), (1, 'E4A:FAIL:ACCOUNT:EXIT:1'))

    def test_setup_passes_on_what_goes_wrong(self):
        self.game()
        code, lines = self.setup_game('', '')
        self.assertEqual(code, 1)
        self.assertIn('"NeedsInput"', lines[-1])
        code, lines = self.setup_game(password='x')
        self.assertIn('WeakPassword', lines[-1])
        code, lines = self.setup_game(GATEWAY='crash')
        self.assertEqual(code, 1)
        self.assertIn('E4A:FAIL:GATEWAY:EXIT:42', lines)
        self.assertNotIn('E4A:SETUP_OK', lines)

    def test_a_game_session_lasts_until_it_is_stopped(self):
        self.game()
        self.assertEqual(self.result(self.start('serve'))[1], ['E4A:FAIL:CLIENT:MISSING:0'])
        self.assertEqual(self.setup_game()[0], 0)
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
        # What a player says with /bug stays here. Without this the server would send it to its makers after a second word.
        report = self.base / 'exile/logs/bug-reports/br-20261231-120000-a4f9.json'
        self.assertEqual(report.read_text(), 'relay off, confirm 0\n')

    def test_the_word_to_stop_arrives_while_a_wait_runs_out(self):
        """bash has then taken a part of it, or all of it, and calls that a timeout. One session in 350 did not save for this."""
        self.game()
        self.assertEqual(self.setup_game()[0], 0)
        for pieces in ('s', 'top\n'), ('sto', 'p\n'), ('stop', '\n'), ('stop', ''), ('other\nst', 'op\n'):
            with self.subTest(pieces):
                child = self.start('serve', cores=('0', '0'))   # Waits two seconds each time.
                while not child.stdout.readline().startswith('E4A:READY:1:'):
                    self.assertIsNone(child.poll())
                child.stdin.write(pieces[0])
                child.stdin.flush()
                time.sleep(2.5)
                try:
                    child.stdin.write(pieces[1])
                    child.stdin.flush()
                except BrokenPipeError:
                    pass
                lines = child.stdout.read().splitlines()
                self.assertEqual(child.wait(20), 0, lines)
                self.assertRegex(lines[-1], r'^E4A:SAVED:1:\d+$')
                try:
                    child.stdin.close()
                except BrokenPipeError:
                    pass

    def test_cool_mode_uses_more_cores_only_when_it_has_to(self):
        if len(os.sched_getaffinity(0)) < 2:
            self.skipTest('needs two cores')
        first, second = [str(c) for c in sorted(os.sched_getaffinity(0))[:2]]
        both = first + ',' + second
        self.game()
        # Preparing is not in a hurry, so all of it stays there.
        child = self.start('setup', 'exile', cores=(first, both))
        child.stdin.write('some secret\n')
        child.stdin.flush()
        code, lines = self.result(child)
        self.assertEqual((code, lines[0], lines[-1]), (0, 'E4A:CORES:' + first, 'E4A:SETUP_OK'), lines)

        child = self.start('serve', cores=(first, both), GATEWAY='busy')
        lines, where = [], []
        while len(where) < 3:
            self.assertIsNone(child.poll(), lines)
            lines.append(child.stdout.readline().strip())
            if lines[-1].startswith('E4A:CORES:'):
                gateway = subprocess.run(['pgrep', '-g', str(child.pid), '-f', 'stub_server.pl gateway'], capture_output=True, text=True, check=True).stdout
                where.append((lines[-1], sorted(os.sched_getaffinity(int(gateway)))))
        small, wide = [int(first)], [int(first), int(second)]
        self.assertEqual(where, [('E4A:CORES:' + first, small), ('E4A:CORES:' + both, wide), ('E4A:CORES:' + first, small)])
        self.assertTrue(any(x.startswith('E4A:READY:1:') for x in lines[:lines.index('E4A:CORES:' + first)]), 'slow start: %s' % lines)
        child.stdin.write('stop\n')
        child.stdin.flush()
        lines = child.stdout.read().splitlines()
        self.assertEqual(child.wait(20), 0, lines)
        child.stdin.close()

        # Android can refuse. Then it goes on with all cores.
        child = self.start('serve', cores=('4000', '4001'), GATEWAY='busy')
        lines = []
        while 'E4A:CORES:ALL' not in lines:
            self.assertIsNone(child.poll(), lines)
            lines.append(child.stdout.readline().strip())
        time.sleep(5)
        child.stdin.write('stop\n')
        child.stdin.flush()
        lines = child.stdout.read().splitlines()
        self.assertEqual((child.wait(20), [x for x in lines if 'CORES' in x]), (0, []), lines)
        child.stdin.close()

    def test_a_session_ends_when_a_server_does(self):
        self.game()
        self.assertEqual(self.setup_game()[0], 0)
        child = self.start('serve')
        while not child.stdout.readline().startswith('E4A:READY:1:'):
            self.assertIsNone(child.poll())
        subprocess.run(['pkill', '-KILL', '-g', str(child.pid), '-f', 'stub_server.pl auth'], check=True)
        code, lines = self.result(child)
        self.assertEqual(code, 1, lines)
        self.assertEqual(lines[0], 'E4A:FAIL:AUTH:EXIT:137')
        self.assertRegex(lines[1], r'^E4A:SAVED:1:\d+$')

    def test_troubles_during_a_session_do_not_spoil_its_save(self):
        self.game()
        self.assertEqual(self.setup_game()[0], 0)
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
        self.game()
        self.assertEqual(self.setup_game()[0], 0)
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
