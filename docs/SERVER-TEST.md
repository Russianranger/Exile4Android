# Server test on the Thor

This test is optional. It starts the real login, patch and game servers on the Thor, measures them at rest, stops them and checks that the game server confirms its save. It needs no game files. To play, go straight to [Play on the Thor](PLAY.md).

## Run it

1. Install the test app as described in [Play on the Thor](PLAY.md). It appears as **Exile4Android test** beside the signed app and leaves that app alone.
2. Keep **2 GB free**. Open **Setup → Local server → Download** (335 MB), or import `exile-server-arm64.zip` from the [server release](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-server-51899364910-1).
3. Choose **Run test** and keep the app open. The first start builds the game databases, so allow a few minutes.
4. Open **Diagnostics → Export diagnostics** and keep the ZIP, whether the test passed or not.

A pass reads **Servers started, saved and stopped**. Diagnostics then shows one line like this one from GitHub's ARM64 machine:

> Fast mode · check took 358 ms, 596 ms in compatibility mode · First start 26.4 s · Repeat start 8.7 s · Idle, nobody connected: servers 0.13%, PRoot 0.00% of one core, 727 MB

The Thor's own numbers are the point of this test. Expect slower starts.

## If it fails

- **Port … is in use**: another app holds a port that the servers need. Close it, or restart the Thor.
- **… stopped early** or **not ready**: export the diagnostics before you try again. The ZIP now holds the raw logs of the last six runs.
- **Compatibility mode · fast mode failed its check**: the test still ran, only in the slower mode. Export the diagnostics.
- If a test fails in fast mode, switch **Setup → Runtime speed** to **Compatibility** and run it once more.

The logs name folders on your device. Read them before you post them publicly.
