# Exile4Android handoff

**December 26, 2026 · 0.5.1 prepares the owner's own game folder, starts the game through Winlator, measures its frame rate and looks after heat, power, the lid and the end of a session. The first run with a real client is pending, because the fan of his Thor does not work at the moment.** Work on [main](https://github.com/Russianranger/Exile4Android/tree/main) and leave the donor snapshots and submodule revisions intact unless the owner asks for a move. The server's sits on what was the original project's newest commit on December 26. His fork has older ones.

## Current delivery

Start with [Play on the Thor](docs/PLAY.md) and the [roadmap](ROADMAP.md). The target is the AYN Thor Max, Android 13, Snapdragon 8 Gen 2 and Adreno 740. The owner plays and tests on the Thor alone, without a PC. He has the 3.29.3c client and asked for his folder to be used in place. The [feasibility report](docs/LocalExile-Thor-Feasibility.pdf) keeps the original scope.

| Component | Evidence | Remaining device checks |
| --- | --- | --- |
| App 0.5.1 | Not signed. The [Android workflow](.github/workflows/foundation.yml) builds the unsigned release and a test APK with its own ID, `….debug`, and publishes that one as release `test-<version>` when a new version reaches main and all its jobs have passed. Its job `winlator` takes this test APK, the pinned server package and the real Winlator 5.1 through the whole path on Android 13 with an ARM64 processor, see [below](#the-whole-path-without-a-thor). Only the game is a stand-in there. The job `emulator` has more stand-ins, so it reaches more corners: permission, cancel, undo, a session that Android cuts off, a game that has updated itself. | Everything that needs the real client or the Adreno. Follow [Play on the Thor](docs/PLAY.md). |
| Server | [Build 51899364910](https://github.com/Russianranger/Exile4Android/actions/runs/51899364910) from LocalExile `cb654960`. The [rehearsal](.github/workflows/rehearsal.yml) runs the app's own code against this exact package on ARM64 Linux: the server test, and with `game` the whole path from choosing a folder to undo. The game there is a stand-in with a real archive structure, which a build of the same LocalExile source knows. [Record](delivery/server.json). | Setup and start times, idle cost and memory on the Thor. |
| Windows | [Component](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1), unchanged. Play does not use it. It runs in PRoot's fast mode. Command, x64 and reuse stages passed on ARM64 Linux in both modes. | KGSL, Turnip, the moving bar, controller, sound and both display modes. |
| Restore | Unchanged. Paired, closed SQLite files with a shared ID, role and checkpoint. | External export and import. Never use a real save here. |

### What 0.5.1 changed

- **A newer server.** LocalExile moved from `dea1ac23` of December 23 to `cb654960` of December 25, 418 commits later. That includes the project's release 0.10.0 of December 24 and 254 commits after it. Most are corrections in fights, skills, leagues and the campaign. What this app relies on is the same: the launcher, the lines in the logs, the accepted versions of the game, and the tables that hold the characters. The list of what gets read from the game is the same as well, and data in `LocalExile/extracted` stays valid. With the project's own benchmark the load is the same as before.

### What 0.5.0 changed

- **Frame rate.** Wine itself counts the pictures that a program shows through Vulkan, as the game does with both renderers, and prints the rate every one and a half seconds if `WINEDEBUG` has `+fps`. The shortcut asks for that. Winlator keeps what Wine prints only with **Enable Wine debug** in its settings, in `Winlator/logs/start_<date>.txt` on the shared storage. [FrameRate](app/src/main/java/io/github/russianranger/exile4android/FrameRate.java) follows that file. Rates count while a character is in the world. `sessions.csv` has the usual rate, that of the worst twentieth, and how much of a core the game's busiest thread has used, which [watch.c](native/watch.c) measures. From these [SessionList](app/src/main/java/io/github/russianranger/exile4android/SessionList.java) says whether the processor or the graphics chip held the game back, and what to try.
- **The lid.** When the screen goes off, Winlator freezes the game, and the app holds the device awake for 20 seconds, so that the next checkpoint of the game server is written. Then everything may sleep. The server pauses fields and maps by itself one second after a lone player's game has stopped, but a town goes on, and a game that comes back has to catch up with all of it. So after 30 minutes of standing still, counted without sleep, the session ends. [Vitals](app/src/main/java/io/github/russianranger/exile4android/Vitals.java) also counts how long the screen was off and how much of that the device slept, for the columns `screen_off` and `asleep`.
- **Sound with a closed lid.** Winlator freezes the game, but the game's open sound stream stays. Where Android mixes it in the ordinary way, it gives up after a few seconds without data, and then nothing keeps the device awake any more. The test shows that. But Winlator asks for low latency, and a device that has the faster path for it (MMAP) may go on playing silence and stay awake. Whether the Thor does that is open. If `asleep` stays far below `screen_off`, the shortcut can carry `alsaAudioApi=opensles`, which always takes the ordinary way.
- **The Winlator test** also calls the app through the device's own network, as the game calls the servers (`net` in `check.txt`), and opens the whole `Content.ggpk` at once (`data`). Android gives a program an address space of 512 GB, and the archive has about 70.
- **The game's own settings.** `networking_type=lockstep` is set now. On `auto` the game can change to its predictive mode when connecting takes long, and that is less tried with LocalExile. `renderer_type` is the older name of `device_type`, so both are set. The helper copies picture, sound and network settings out of Winlator after a session, into `game.settings` and so into the diagnostics. The rest of that file stays there, because it holds the saved login.
- **The player's own variables** in Winlator's settings for the game stay. The app adds its own only if he has no `WINEDEBUG` there.
- **A game folder of full size.** [make_full_client.cpp](tests/make_full_client.cpp) makes an archive of 66.5 GB with 1.2 million files in 40,000 bundles, almost all of it holes. Preparing it took 28 seconds and 1.1 GB of memory on one core of GitHub's ARM64 machine, and undo brought back the same bytes. On Android 13 there it took 36 seconds with four cores. Its bundles are not compressed, so this does not say how long unpacking the real ones takes.
- **Server load, measured and left alone.** With LocalExile's own benchmark on an x86-64 server core, a second of standing in town cost 16 to 26 ms of processor time and a second of fighting 120 to 196 ms. The longest step was 26 ms, where 100 would be late. A patch could save next to nothing beside the game.

### What 0.4.0 changed

- **A session ends by itself.** [watch.c](native/watch.c) is a small Windows program that [start.cmd](app/src/main/assets/start.cmd) starts after the game. It writes one line into `LocalExile/game.status` every ten seconds: runs, crashed or ended, with processor time and memory. The app cannot look into Winlator, but both see the game folder. It asks the game to close when the app creates `game.close`. [SessionWatch](app/src/main/java/io/github/russianranger/exile4android/SessionWatch.java) decides: the servers save and stop after the game has ended or crashed, when the player wants it, when it gets too hot, and after 15 minutes without a player. Winlator freezes every Windows program while another app lies over it, so a helper that stops counting is no sign of an end. It holds a lock on `game.lock` for as long as it lives, and that tells a frozen game from one that is gone, for example after Winlator's own Exit. [WorldLog](app/src/main/java/io/github/russianranger/exile4android/WorldLog.java) reads from the game server's log whether the game is still connected.
- **Closing the game.** A game that this app covers is frozen and cannot close. So **Save and stop** brings Winlator to the front first. On the lower screen the app covers nothing. Everything that takes the sticks away from the game there, a dialog for example, gives them back by bringing the game to the front again.
- **Heat guard.** [Vitals](app/src/main/java/io/github/russianranger/exile4android/Vitals.java) judges battery temperature, Android's thermal status and, where apps may read them, the processor's sensors. Whether the Thor allows that is not known. Three readings in a row count. It ends a session, stops the preparation and refuses to start a game on a device that is still too hot.
- **Cool mode.** [Cores](app/src/main/java/io/github/russianranger/exile4android/Cores.java) reads the kinds of cores from the system. The script starts the servers on all cores, then keeps them and PRoot on the small ones. When the game server keeps one of these busy for 60 % of the time, it gets the middle ones for a minute, later for longer. Preparing stays on the small cores throughout. The game gets the middle cores through Winlator's `cpuList`, and Winlator's own request for higher clocks is switched off.
- **The extracted game data** stays in `LocalExile/extracted` too, see [GameData](app/src/main/java/io/github/russianranger/exile4android/GameData.java). Every test build has to be installed anew, and reading the game again would take the longest and heat the most.
- **A test without the game.** **Setup → Winlator → Test** starts the same helper as `watch.exe check` in the same way, with the same settings. [check.c](native/check.c) looks for the chip through Vulkan, draws through DirectX 11 with shaders of its own, reads two dots of the picture back every second, plays a tone and asks for a controller. It writes `LocalExile/check.txt` after every step, so the step of a crash is known. A driver can crash there or never come back, so a second process does the work, and the first one ends it after 45 seconds. It also tells whether the DirectX library is native or has to be translated. Winlator can pretend that there is a controller, so only `used=1` says that a button arrived. [WinlatorCheck](app/src/main/java/io/github/russianranger/exile4android/WinlatorCheck.java) puts that into words. The shaders come from [shaders.hlsl](native/shaders.hlsl).
- **Table of sessions.** `LocalExile/sessions.csv`, see [SessionList](app/src/main/java/io/github/russianranger/exile4android/SessionList.java). It is also in the diagnostics.
- **Winlator Ludashi 5.1.** The shortcut now carries the frame limit, the overlay, the cores and, if chosen, FEX's faster preset. Winlator writes the player's own choices into the same file, so the app keeps every key that is not its own. See [below](#client-and-presentation).
- **Lower screen.** The app can move there and then leaves the sticks and buttons to the game by a window that takes no focus.

### What 0.3.0 changed

- **The folder is used where it is.** [FolderAccess](app/src/main/java/io/github/russianranger/exile4android/FolderAccess.java) asks for access to all files, opens the system's folder picker and turns its answer into a real path, as AzeRRoth Multi does. PRoot binds the folder at `/opt/exile/Client`, where LocalExile uses it without a copy. Checking it only reads.
- **Setup** runs LocalExile's own `check` and `setup`, then starts and stops the servers once. LocalExile's setup falls back to an old `Game.exe` without saying so when it does not know the original program, so the check comes first and refuses a game that has updated itself.
- **The login list** is changed by the app itself, see [LoginList](app/src/main/java/io/github/russianranger/exile4android/LoginList.java). LocalExile's library needs several writes in different places of `Content.ggpk`, the player's only copy of the game, and a cut between them can leave it broken. The app writes only where the archive already has the list, and exactly as many bytes as are there: spaces behind the names make up for the shorter addresses. So the structure of the archive never changes, not even when the write is cut off. LocalExile leaves a list alone that leads to it already, and the rehearsal checks that nothing else in the archive changes. The original stays in `LocalExile/login-list.original`. A list that is whole by its checksum and leads to no local server is the game's own, everything else in the same place and size is ours.
- **One more write** into the archive is LocalExile's own: `root-hash --repair` puts 32 bytes into the root folder if there are only zeros. Without them the game would try to patch itself.
- **Undo** needs no server. It deletes the patched copy, puts the original list back and deletes `Game.exe` where the game's own program is beside it. If another program has changed the list, before this app or since, the list stays, and the app says so.
- **Play** starts the servers and opens the game in Winlator by a shortcut file. The rules for that file are strict, see [Winlator](app/src/main/java/io/github/russianranger/exile4android/Winlator.java). [start.cmd](app/src/main/assets/start.cmd) runs inside Winlator and puts [the first settings](app/src/main/assets/settings.ini) in place once per container. Without them the game starts with DirectX 12, which a Winlator container lacks by default.
- **Characters** are copied into the game folder after every session, also after one that failed or was cut off. Five copies stay there and outlive the app. A new installation picks up the newest that can be read.
- **Cost.** A session reports the processor time of the servers and of PRoot, their memory and the cores that Android gave them. The wake lock is released while the game runs.

### What 0.2.0 changed

- **PRoot** ran with `PROOT_NO_SECCOMP=1`, which stops the guest on every system call. [RuntimeTest](app/src/main/java/io/github/russianranger/exile4android/RuntimeTest.java) now checks the fast mode first and uses it when PRoot itself reports it. On ARM64 Linux the [first server start](https://github.com/Russianranger/Exile4Android/actions/runs/51652664852) took 26 s instead of 43 s and a repeat start 9 s instead of 12 s.
- **Stopping.** PRoot ignores SIGTERM, and SIGKILL leaves its guests running. [Guest](app/src/main/java/io/github/russianranger/exile4android/Guest.java) asks a listening script to stop, then sends PRoot SIGABRT, then checks that every traced process is gone.
- **Logs** of the last six runs are kept and exported. 0.1.x deleted them, which is why the 0.1.1 Wine time-out was never explained.
- **Awake.** A wake lock covers downloads and tests. Limits no longer count time asleep.
- **Server package.** A release now publishes the bytes that were tested. Build with [server.yml](.github/workflows/server.yml) on any branch, then record the run in [delivery/server.json](delivery/server.json) and pin it in RuntimePack. [publish-server.yml](.github/workflows/publish-server.yml) releases it when that record reaches main. Build artifacts expire after 30 days.

### 0.1.2 Windows retest

The Thor installed both pinned ZIPs successfully. On 0.1.1 the server finished in 1.824 s. Windows printed `DISPLAY` at 2.116 s, then returned 124 at 152.959 s. That interval matches the 150 s `wineboot -u` limit in [the original entry point](packaging/windows/probe.sh). The device run produced no x64 or D3D11 evidence. The underlying cause inside Wine remains unknown.

The APK now runs [windows_probe.py](app/src/main/assets/windows_probe.py) with the existing package's Python. [ARM64 rehearsal](https://github.com/Russianranger/Exile4Android/actions/runs/50730403147) used the actual installer, checked for preservation of a legacy test prefix and passed a Wine command and the x64 fixture twice. First run took 14.95 s, reuse took 4.97 s, including the expected exit 11 and cleanup on a hosted runner without KGSL. These times are specific to that runner. Use [the Windows retest](docs/WINDOWS-STARTUP.md) on the Thor. Confirm `CMD_OK`, `X64`, `D3D11`, the Adreno marker, a moving bar, sound and controller response. Save a report after the first failure.

[The clean ARM64 build](https://github.com/Russianranger/Exile4Android/actions/runs/50729472989) generated a disposable Wine installation from the pinned Windows package. [Normalization](tools/normalize_wine_template.py) strips serial mappings, substitutes a generic host and leaves a placeholder for a new local machine GUID. The [template job](.github/workflows/template.yml) covers generation and normalization. Verify the package digest, all files and the template SHA in [WineProgress](app/src/main/java/io/github/russianranger/exile4android/WineProgress.java) together when changing Wine. The APK holds 551,427 bytes of compressed metadata and supplemental files. The rest copies from the installed runtime. Never generate this asset from player storage. Wine and its sources accompany the [Windows package](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1).

Staging and activation only touch `/e4a-foundation` inside the Windows test root. Keep this directory disposable and keep real profiles elsewhere. The earlier `/prefix` remains untouched. An interrupted unverified startup will cause a fresh staged copy next time. Before reuse, verify the template ID, registry headers, system DLL presence and drive mappings. Startup diagnostics store fixed labels and bounded numbers. The 420 s outer watchdog still applies.

The [signed upgrade](https://github.com/Russianranger/Exile4Android/actions/runs/50730806490) verified SDK alignment, package, ABI, version and the sole signing certificate. On API 30 with ARM translation it installed the original published 0.1.1 by digest, created a disposable snapshot, advanced a checkpoint and installed the signed 0.1.2 update. Retention, restore, rollback and system-picker diagnostics export passed. The separate [API 33 debug job](https://github.com/Russianranger/Exile4Android/actions/runs/50730403152) also passed recovery. Only the Linux ARM64 job ran the Windows workload. A physical Android test remains necessary.

### Original 0.1.0 and 0.1.1 evidence

[Original app build](https://github.com/Russianranger/Exile4Android/actions/runs/50627180752) · [Original release record](delivery/foundation.json)

[Installed package tests](https://github.com/Russianranger/Exile4Android/actions/runs/50626823068) downloaded both release ZIPs using the exact app pins, verified their sizes and SHA-256, reconstructed the roots and ran the entry points with native Linux ARM64 PRoot. Server reached `SERVER_OK`. Windows produced the expected x64 exit code 37 and reached `NO_KGSL` on the runner without an Adreno. The separate software Vulkan test drew 24 frames with a synthetic controller packet. Neither runner qualifies Android graphics.

The [signed release job](https://github.com/Russianranger/Exile4Android/actions/runs/50628211143) verified the version codes, alignment and permanent certificate with Android SDK tools. On a Google APIs Android 11 / API 30 x86_64 emulator with ARM translation it installed **both actual ARM64 APKs in sequence**, restored and rolled back, saved a diagnostic ZIP using the system picker, and checked its contents, stage results and absence of common private paths. This exercises the signed launcher and Android SQLite. Neither ARM64 workload ran inside that emulator.

The [Android 13 emulator check](https://github.com/Russianranger/Exile4Android/actions/runs/50627456374) on x86_64 used the same launcher sources with a separate debug ID and no native libraries. It created a profile, wrote checkpoint 0, took a snapshot, advanced to 1, force-stopped the process and installed the update. The profile reopened at 1. Restore returned to 0 and rollback returned to 1. [Initial screen](docs/screens/home.png) · [Restore result](docs/screens/restored.png)

The hosted API 33 image advertised only x86_64. Installing the signed ARM64 APK on that image fails the ABI check. Several repeat debug jobs lost the emulator connection at activity startup. [Run 50629994735](https://github.com/Russianranger/Exile4Android/actions/runs/50629994735) passed both the ARM64 build and the API 33 upgrade, restore and rollback after isolating the x86 UI job with a [software-rendered debug overlay](tests/emulator-manifest.xml). Only that job copies the overlay into its temporary checkout. Both signed releases retain normal hardware acceleration. The cause of the disconnects remains unconfirmed. Use the Thor to qualify startup, graphics and audio.

The original release job stopped when its source run included a failed emulator repeat. [Publication run 50628736710](https://github.com/Russianranger/Exile4Android/actions/runs/50628736710) compared the Android and native inputs across the successful build, UI, signature and signed upgrade jobs. It checked the APK and source hashes and published the exact tested artifacts. The [release tag](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.1-foundation) points to that publishing revision. The APK source revision is recorded separately above.

## Release checksums

| File | GitHub release | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| Server, 0.1.x | `foundation-server-50624279589-1` | 328,784,187 | `0fb7964b77a079b74488dda7fb3cb7db3b4e4c2b6ac33cac7ab7b1f0f36c5181` |
| Server, 0.2.0 to 0.5.0 | `foundation-server-51650186871-1` | 334,726,772 | `1384507f6c410e889435e7099d2147350224ee415d934d8a015eee0bc2d644e6` |
| Server, 0.5.1 | `foundation-server-51899364910-1` | 335,279,879 | `a8adf1c22b8839c1169eb414cc15b84c998be7732da97b0c4e9a7fb0aa4e9ee8` |
| Windows | `foundation-windows-50625656289-1` | 1,029,870,962 | `2acfe9a4cb4c9afaea84db5392ee71a57b4cf13b6a3776c7a53502ed750e987c` |
| APK 0.1.0 | `v0.1.1-foundation` | 205,689 | `ae2b28e9165b482a85d81b05c0eb8f2d304c1903dfc14c56954f672cf2db5d57` |
| APK 0.1.1 | `v0.1.1-foundation` | 205,689 | `c51954b400bc25fb26b57191d763759c085885a2338cbf3a3b70f4ba7004ff09` |
| APK 0.1.2 | `v0.1.2-foundation` | 760,372 | `af9fda70c14d2bba83197d66643be5f6cf4126e10f10f063932ce568c0572e3d` |

## Build and reproduce

Use Git, Python 3.11+ and a JDK 17 for the host checks.

```sh
python3 -B tools/check_baseline.py
python3 -B -m unittest discover -s tests -v
bash tests/profile.sh
```

The [Android workflow](.github/workflows/foundation.yml) uses Linux x86-64, Gradle 8.11.1, AGP 8.9.1, SDK 35, Build Tools 35.0.0 and NDK 27.2.12479018. With the SDK configured in `ANDROID_HOME`, run the following from a clean checkout. The build requires network access for pinned inputs. The two components are downloaded separately or imported from local ZIPs.

```sh
bash tools/build_native.sh
bash tools/build_helper.sh   # needs gcc-mingw-w64-x86-64
./gradlew --no-daemon :app:assembleFirstRelease :app:assembleUpdateRelease
```

- Use [server](.github/workflows/server.yml) and [Windows](.github/workflows/windows.yml) jobs on native ARM64 runners. Keep the release ZIPs and source archives available. A new build can have different bytes. Verify the new assets and update [RuntimePack](app/src/main/java/io/github/russianranger/exile4android/RuntimePack.java) deliberately. A release tag alone cannot change an app's accepted bytes.
- The app checks available space and checksum, stages files and relative links, verifies the ELF machine, then activates one directory. Reinstall replaces the private Wine prefix with the runtime. The test profile lives separately. A stopped download starts over. A successful activation discards older runtime directories. Runtime rollback and resume remain open.
- Only the original x64 fixture understands the custom frame, click and gamepad files. The hardware-buffer option still copies the D3D11 readback to Android. General Windows audio, game input and zero-copy presentation require separate implementation. The app records launch stages, a sample of launcher PSS at report time, adapter tokens and Android draw counts. These are insufficient to determine client FPS, sustained heat or combined process memory.
- [Signing](docs/SIGNING.md) stays offline. Preserve the owner's separate recovery and password archives. 0.5.1 is versionCode 8 and unsigned. Never commit keystores, passphrases, private logs, player files or game assets.

## Next development decision

1. Read the report of the first real start. If the owner has pressed **Test** on the Winlator card before, `game/check.txt` and `game/watch_d3d11.log` show what works without the game: chip, driver, layer, picture, frame rate, sound, controller, the way to the servers and the whole archive. `device.json` says under `game` how far it came: version, prepared, settings in place, sizes of the files. Under `power` it says what the Thor tells about its cores and its battery. Check there that cool mode found the small cores 0 to 2, that `current` is in microamperes and whether `processor` is readable. The raw logs are under `logs/`: setup in `…-game/setup.log`, a session in `…-game/session.log` and `gateway-1.log`, the game's own in `game/Client.txt` and DXVK's in `game/Game.patched_*.log`. Winlator's log, with the frame rate, is there only if **Enable Wine debug** is on in its settings. If fast mode failed its check, look at `check-fast.log` first.
2. Get the game to a stable start with whatever that shows. Otherwise ask for a picture of Winlator's screen.
3. Measure as in the [device tests](docs/DEVICE-TESTS.md): 1280 × 720, a fixed route, one change at a time. `sessions.csv` has a line for each session. The columns `fps`, `fps_low` and `game_thread` come by themselves. `slow_steps` counts how often the game server took 100 ms or longer for a step of the world, which should be 0 in cool mode as well. `session.log` says when the servers changed their cores.
4. Do not promise 30 FPS. The only [report](https://www.emuready.com/listings/01c7d223-8b01-4689-a2aa-b758fe43a366) of this game on Android that we found, from December 2025, names 15 to 45 FPS at 800 × 600 on a Snapdragon 8 Elite, with GameHub Lite, FEX and an asynchronous DXVK. The Thor's chip is slower.
5. Only then decide whether a runner inside this app is worth building. It would replace Winlator, not add to it.
6. Test builds have a throwaway signature, so every new one costs the owner an uninstall, the download and setup. A permanent key for the test ID in this repository's secrets would end that. He uses that arrangement in his AzeRRoth Multi project. It is his decision, and the key is his to create and to add.

## Integration notes for M5–M8

### Server

The pinned [LocalExile revision](https://github.com/Russianranger/localexile/tree/cb65496051c9b65a331479d50f30d3af6b6ff95a) accepts client builds 327984 and 328126 (3.29.3c) and 328228 (3.29.3d). [Our packaging script](packaging/server/build.sh) adapts a disposable copy of its release script to Linux ARM64 with .NET SDK 10.0.405 and Node 24.19.0. The [Debian base](packaging/server/Dockerfile) is pinned by digest and snapshot date.

- **Raise the version for every app change that should reach the owner.** The release workflow skips a version that is out already.
- **Do not use `LocalExile run` on Android.** It reads the system's list of listening ports, which [Android blocks](https://developer.android.com/about/versions/10/privacy/changes), and it kills the game server on every way out. `setup`, `check`, `builds` and `account` are fine.
- **Start the three servers directly.** [server_session.sh](app/src/main/assets/server_session.sh) holds the commands, settings and ready lines. An open port proves nothing: login listens before it can answer.
- **Login before game server.** Both build missing databases. Started together on a new profile, one of them now and then stopped with "database schema has changed".
- **Only SIGINT saves**, sent to the game server's own process. SIGTERM ends it unsaved. Its exit code is 0 even after a failed save, so require the line `unsaved progress saved (the Gateway stopped)` and no failure lines.
- **What `read -t` leaves in its variable counts.** When its time runs out just as a line arrives, bash has already taken a part of that line, or all of it, and still reports a timeout. The script of 0.2.0 and 0.3.0 ignored that, so about one session in 350 did not hear "stop", ran into the app's limit and was ended without its last save. Only the runs on Android 13 showed it. The script now keeps the pieces, the app also closes its end, and if there is no answer for 20 seconds, the app sends SIGINT to the game server itself and waits for its line in `gateway-1.log`.
- **Never use the game server's stop pipe from the app.** Under PRoot it refuses the caller, and the next SIGINT then crashes without saving.
- `Game_GATEWAY_ENTER=1` is required, or a client never enters its area. The patch server's web port moved from 8080 to 18080.
- .NET reserves address space for its heap. Android gives a process 39 bits, so `DOTNET_GCRegionRange` sets a size that fits. Do not cap the heap itself.

### Client and presentation

The current Windows candidate combines Wine ARM64EC, FEX, DXVK 2.7.1 and Mesa Turnip 25.2.8. Verify the [x64 fixture](packaging/windows/probe.c) and [Android frame reader](app/src/main/java/io/github/russianranger/exile4android/FramePanel.java) on the actual Thor. For the full game, investigate DRI3 buffer import and measure what Android displays. A glibc driver from a Linux runtime cannot simply replace an Android Bionic driver.

Use the upstream client build checks, a dedicated account and a private profile. The owner decided against a working copy, so every change to his folder has to be listed before it is made, small, and covered by undo. Never start the original program there: it updates the game past the supported build. Do not share the retail installation, credentials or generated game data.

What the app hands to Winlator follows the source of [Winlator Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) at the tags v4.1, v5.0, v5.1-h and 5.1. The first three were only read. 5.1 runs in the job `winlator`.

- **Container.** The first run creates container 1 with Proton 11 for ARM64EC. Its DXVK versions 2.3.1 and 1.10.3 are x64 and run translated. Winlator's own list offers ARM64EC builds, among them `2.4.1-arm64ec-gplasync`. Never name a version in the shortcut: Winlator does not say when it is missing.
- **Drives.** `D:` is Download and `F:` the internal storage, both in every container since 4.1. A memory card needs one more.
- **Shortcut.** Keys that are missing come from the container. `cpuList`, `nativeFpsLimit`, `hudMode`, `fexcorePreset`, `execArgs` and `envVars` work in all four versions, except that 4.1 and 5.0 read `hudMode` from the container only. `dxwrapperConfig` and `graphicsDriverConfig` replace the container's whole text, so leave them out. 5.1 has `performanceBoost`, which asks Android for clocks that would reach 60 FPS, whatever the limit is. It is on by default. Tried in 5.1 with the stand-in: limits of 20, 30 and 60 hold to the frame, `cpuList` binds every thread of the game, and the faster preset switches FEX's ordered memory off.
- **Screen class.** It is exported under the same name in all variants, whatever the package is called. It closes without a word when the container number does not exist, and with a message when the container is busy. An open game is only brought to the front, with whatever it was started with.
- **End.** Winlator closes three seconds after the last Windows program that began after its own starter, `winhandler.exe`. Two of Wine's services count as well and never end by themselves, `rpcss.exe` and `tabtip.exe`, which would leave a black desktop. In a new container others can begin that late too. So the helper ends them last, if nothing else runs. It gives other programs ten seconds, and `watch_left.log` in the diagnostics names those that are still open then. 5.1 then returns to the app that started the game, older versions to their own main screen.
- **Shaders.** The recommended DXVK build compiles pipelines in the background by default, as its patch does since 2.3.1-1. That patch goes back to one made for this game. What is not ready yet is left out of the picture for a moment.
- **Processes.** Android 12 and later allow 32 child processes, all apps together, and end those of the least important app first. During a game there are 18: 13 of Winlator and 5 of ours.

### The whole path without a Thor

[real_winlator.sh](tests/real_winlator.sh) starts Android 13 in a container on one of GitHub's ARM64 machines and installs Winlator 5.1 from its release. It knows the file by its checksum. The author has replaced it once without a new version, on December 26, so the test then goes on if the new one has his signature, and says so. [android_winlator.py](tests/android_winlator.py) then does what the guide says, with taps on the screen: Winlator's first questions and its DXVK version, the download of the server, its test, the choice of the folder, the test of Winlator and setup. [A small Windows program](tests/stand_in_game.c) takes the place of the patched game after setup. It notes how it was started and ends in the way the test asks for. One build of it shows pictures through Vulkan as fast as it may. On its own that is a hundred in a second, with the app's limit it is thirty, and the app has to say so too. The archive in the game folder is as large as the real one. The test looks for the settings, the working folder, the arguments, the log of DXVK, the way to all four server ports, the freeze of a covered game, a closed lid, the fast translation, the keys on two screens, and Winlator closing by itself after every kind of end.

LocalExile takes a game only by its checksum, so the test replaces two files of the server package by a [build that knows the stand-in](tests/build-test-server.sh). What it cannot show: the real client, Turnip, how fast the game runs, power, and whether AYN's own Android differs. There is no graphics chip, and the software in its place cannot do DirectX 11. It also cannot share fences and semaphores with Winlator's layer, so the stand-in goes without them. [helper_in_wine.sh](tests/helper_in_wine.sh) runs the start script and the helper in a plain Wine on x86-64, for the ends that are hard to reach in Winlator.

### Data safety

Player state lives in `data/auth.db` and `data/characters.db`. The servers write below their own folder, which the next runtime install deletes. `Runner.profile` binds `data`, `Config`, `logs` and `Mods` from elsewhere and refuses a folder inside the runtime. Use it for every real session.

Active progress can be buffered. [Checkpoints](resources/localexile/src/GameServer.Gateway/Connection/Program.cs) default to 45 seconds and we ask for 15. A hard kill can lose that much. There is no command that saves and confirms while the game goes on. A small server mod could add one.

After a confirmed stop, [SaveCopies](app/src/main/java/io/github/russianranger/exile4android/SaveCopies.java) copies both databases with their unmerged parts into one ZIP file in the game folder and reads it back. Going back to a copy first copies what it replaces. Copies during a session and exports elsewhere remain open.

Separate clean exit, last committed checkpoint and last exported backup in the UI. A forced Android process death can lose uncommitted changes. Map portals, ground loot and monsters belong to memory. Never claim that a backup resumes an active instance.

## At the end of each milestone

Update this handoff with the exact commit tested, build and runtime IDs, the last successful step, failures, the next reproduction and any restoration instructions. Record the evidence against the relevant [roadmap](ROADMAP.md) milestone. Keep donor source snapshots pristine and put Android adaptations in their own modules.
