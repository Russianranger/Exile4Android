# Exile4Android handoff

**December 24, 2026 · 0.2.0 starts, saves and stops the real servers. Thor run pending.** Work on [main](https://github.com/Russianranger/Exile4Android/tree/main) and leave the donor snapshots and submodule revisions intact unless the owner asks for a move. He asked for the server's, which now sits on his fork's newest commit.

## Current delivery

Start with the [server test](docs/SERVER-TEST.md) and [roadmap](ROADMAP.md). The target is the AYN Thor Max, Android 13, Snapdragon 8 Gen 2 and Adreno 740. The [feasibility report](docs/LocalExile-Thor-Feasibility.pdf) keeps the original scope. The app cannot set up a client or start the game yet.

| Component | Evidence | Remaining device checks |
| --- | --- | --- |
| App 0.2.0 | Not signed yet. The [Android workflow](.github/workflows/foundation.yml) builds the unsigned release and a test APK with its own ID, `….debug`. On an Android 13 emulator the app's own PRoot ran both modes, SIGINT saved, cancel ended every guest and the wake lock was released. The servers there were stand-ins. | Run the [server test](docs/SERVER-TEST.md). |
| Server | [Build 51650186871](https://github.com/Russianranger/Exile4Android/actions/runs/51650186871) from LocalExile `dea1ac23`. The [rehearsal](.github/workflows/rehearsal.yml) ran the app's own code against this exact package on ARM64 Linux: two starts, two confirmed saves, a cancelled start, both PRoot modes. [Record](delivery/server.json). | Start times, idle cost and memory on the Thor. |
| Windows | [Component](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1), unchanged. It now runs in PRoot's fast mode. Command, x64 and reuse stages passed on ARM64 Linux in both modes. | KGSL, Turnip, the moving bar, controller, sound and both display modes. |
| Restore | Unchanged. Paired, closed SQLite files with a shared ID, role and checkpoint. | External export and import. Never use a real save here. |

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
| Server, 0.2.0 | `foundation-server-51650186871-1` | 334,726,772 | `1384507f6c410e889435e7099d2147350224ee415d934d8a015eee0bc2d644e6` |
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
./gradlew --no-daemon :app:assembleFirstRelease :app:assembleUpdateRelease
```

- Use [server](.github/workflows/server.yml) and [Windows](.github/workflows/windows.yml) jobs on native ARM64 runners. Keep the release ZIPs and source archives available. A new build can have different bytes. Verify the new assets and update [RuntimePack](app/src/main/java/io/github/russianranger/exile4android/RuntimePack.java) deliberately. A release tag alone cannot change an app's accepted bytes.
- The app checks available space and checksum, stages files and relative links, verifies the ELF machine, then activates one directory. Reinstall replaces the private Wine prefix with the runtime. The test profile lives separately. A stopped download starts over. A successful activation discards older runtime directories. Runtime rollback and resume remain open.
- Only the original x64 fixture understands the custom frame, click and gamepad files. The hardware-buffer option still copies the D3D11 readback to Android. General Windows audio, game input and zero-copy presentation require separate implementation. The app records launch stages, a sample of launcher PSS at report time, adapter tokens and Android draw counts. These are insufficient to determine client FPS, sustained heat or combined process memory.
- [Signing](docs/SIGNING.md) stays offline. Preserve the owner's separate recovery and password archives. 0.2.0 is versionCode 4 and still unsigned. Never commit keystores, passphrases, private logs, player files or game assets.

## Next development decision

1. Read the Thor's [server test](docs/SERVER-TEST.md) report. If fast mode failed its check, look at `check-fast.log` first.
2. Build setup from the client that is already on the device (M5). The owner has 3.29.3c. Bind that folder at `/opt/exile/Client` instead of copying about 70 GB. LocalExile's setup adds `Game.exe` and `Game.patched.exe` there and changes the login list inside `Content.ggpk`, so ask before the first write and keep the original list.
3. Add a `serve` mode to [server_session.sh](app/src/main/assets/server_session.sh) for real sessions, with the profile folder in the app's permanent files.
4. Start the game. The quickest route is the owner's Winlator fork: its `XServerDisplayActivity` is exported and accepts a shortcut, so Play can start the servers and then open it.

## Integration notes for M5–M8

### Server

The pinned [LocalExile revision](https://github.com/Russianranger/localexile/tree/dea1ac23dd3d491a23083b205c54808951382011) accepts client builds 327984 and 328126 (3.29.3c) and 328228 (3.29.3d). [Our packaging script](packaging/server/build.sh) adapts a disposable copy of its release script to Linux ARM64 with .NET SDK 10.0.405 and Node 24.19.0. The [Debian base](packaging/server/Dockerfile) is pinned by digest and snapshot date.

- **Do not use `LocalExile run` on Android.** It reads the system's list of listening ports, which [Android blocks](https://developer.android.com/about/versions/10/privacy/changes), and it kills the game server on every way out. `setup`, `check`, `builds` and `account` are fine.
- **Start the three servers directly.** [server_session.sh](app/src/main/assets/server_session.sh) holds the commands, settings and ready lines. An open port proves nothing: login listens before it can answer.
- **Login before game server.** Both build missing databases. Started together on a new profile, one of them now and then stopped with "database schema has changed".
- **Only SIGINT saves**, sent to the game server's own process. SIGTERM ends it unsaved. Its exit code is 0 even after a failed save, so require the line `unsaved progress saved (the Gateway stopped)` and no failure lines.
- **Never use the game server's stop pipe from the app.** Under PRoot it refuses the caller, and the next SIGINT then crashes without saving.
- `Game_GATEWAY_ENTER=1` is required, or a client never enters its area. The patch server's web port moved from 8080 to 18080.
- .NET reserves address space for its heap. Android gives a process 39 bits, so `DOTNET_GCRegionRange` sets a size that fits. Do not cap the heap itself.

### Client and presentation

The current Windows candidate combines Wine ARM64EC, FEX, DXVK 2.7.1 and Mesa Turnip 25.2.8. Verify the [x64 fixture](packaging/windows/probe.c) and [Android frame reader](app/src/main/java/io/github/russianranger/exile4android/FramePanel.java) on the actual Thor. For the full game, investigate DRI3 buffer import and measure what Android displays. A glibc driver from a Linux runtime cannot simply replace an Android Bionic driver.

Use the upstream client build checks, dedicated account, private profile, separate working copy and normal LocalExile launch contract. A direct client start can update the copy. Extract only from a compatible, authorized installation. Do not share the retail installation, credentials or generated game data. Account for roughly 70 GB of client files plus working space and caches. Check the actual selected files and free space before copying.

### Data safety

Player state lives in `data/auth.db` and `data/characters.db`. The servers write below their own folder, which the next runtime install deletes. `RuntimeTest.profile` binds `data`, `Config`, `logs` and `Mods` from elsewhere and refuses a folder inside the runtime. Use it for every real session.

Active progress can be buffered. [Checkpoints](resources/localexile/src/GameServer.Gateway/Connection/Program.cs) default to 45 seconds and we ask for 15. A hard kill can lose that much. There is no command that saves and confirms while the game goes on. A small server mod could add one.

After a confirmed stop, copy both databases, verify the copies and switch profile generations atomically. The server package includes `sqlite3`. Keep prior snapshots if verification fails.

Separate clean exit, last committed checkpoint and last exported backup in the UI. A forced Android process death can lose uncommitted changes. Map portals, ground loot and monsters belong to memory. Never claim that a backup resumes an active instance.

## At the end of each milestone

Update this handoff with the exact commit tested, build and runtime IDs, the last successful step, failures, the next reproduction and any restoration instructions. Record the evidence against the relevant [roadmap](ROADMAP.md) milestone. Keep donor source snapshots pristine and put Android adaptations in their own modules.
