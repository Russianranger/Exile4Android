"""Host checks of the script that starts and stops the servers. Stubs print the real servers' lines."""
import os
from pathlib import Path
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
            program.write_text('#!/bin/sh\nexec perl %s %s\n' % (ROOT / 'tests/stub_server.pl', name.lower()))
            program.chmod(0o700)

    def start(self, **stubs):
        env = dict(os.environ, E4A_SESSION=str(self.logs), E4A_EXILE=str(self.base / 'exile'), HOME=str(self.base),
                   E4A_START_LIMIT='6', E4A_SAVE_LIMIT='2', E4A_SETTLE='0.1', E4A_SAMPLE='0.5',
                   **{'STUB_' + k: v for k, v in stubs.items()})
        child = subprocess.Popen(['bash', SCRIPT, 'test'], env=env, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                 stderr=subprocess.DEVNULL, text=True, start_new_session=True)
        self.addCleanup(child.stdout.close)
        self.addCleanup(self.none_left, child.pid)
        return child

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
        self.assertRegex('\n'.join(lines), r'E4A:IDLE:\d+:\d+:\d+\n')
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


if __name__ == '__main__':
    unittest.main()
