# Exile4Android handoff

**December 20, 2026 · Foundation (M1–M4) · Physical Thor checks pending.** Work on [main](https://github.com/Russianranger/Exile4Android/tree/main) and leave the six donor snapshots and submodule revisions intact.

## Current delivery

Start with the [foundation test guide](docs/FOUNDATION.md) and [roadmap](ROADMAP.md). The release targets the AYN Thor Max, Android 13, Snapdragon 8 Gen 2 and Adreno 740. Use the [feasibility report](docs/LocalExile-Thor-Feasibility.pdf) for the original scope. The launcher runs component checks and a disposable SQLite profile. It cannot import or start the game yet.

| Component | Evidence | Remaining device checks |
| --- | --- | --- |
| App | [Android build 50627180752](https://github.com/Russianranger/Exile4Android/actions/runs/50627180752) from [6365b261](https://github.com/Russianranger/Exile4Android/tree/6365b261f35ef61581bc98821528daadb4b10e8b). Install 0.1.0 then 0.1.1. [Release record](delivery/foundation.json) binds source, hashes and public signatures. | Repeat the signed update on the Thor. Check orientation, controller navigation, notification cancellation, activity recreation and external ZIP export. |
| Server | [Build 50624279589](https://github.com/Russianranger/Exile4Android/actions/runs/50624279589) at `3dbb4cd4` verified ARM64 executables and exercised the CLI, known builds, missing client, Node, ooz-wasm, both Auth schemas and SQLite. [Installer and sources](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-server-50624279589-1). | Run the installed component in airplane mode on Android. Reimport offline and check the test checkpoint. Real account setup and the three-service session are later work. |
| Windows | [Build 50625656289](https://github.com/Russianranger/Exile4Android/actions/runs/50625656289) at `f5d92e2e` passed its ARM64 qualification job. Its publication step failed. [Run 50626635849](https://github.com/Russianranger/Exile4Android/actions/runs/50626635849) checked and published the same ZIP and sources as the [Windows component](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1). | Check KGSL, Turnip, the moving bar, physical controller, sound and both frame display modes. Repeat offline and keep the reports. |
| Restore | Paired, closed SQLite files with a shared UUID, role and checkpoint. The host tests reject partial and mismatched input. A subprocess terminates just before pointer replacement to exercise recovery. | Try external export and import, cancel a task and relaunch on the Thor. Never use an actual player save here. |

[Installed package tests](https://github.com/Russianranger/Exile4Android/actions/runs/50626823068) downloaded both release ZIPs using the exact app pins, verified their sizes and SHA-256, reconstructed the roots and ran the entry points with native Linux ARM64 PRoot. Server reached `SERVER_OK`. Windows produced the expected x64 exit code 37 and reached `NO_KGSL` on the runner without an Adreno. The separate software Vulkan test drew 24 frames with a synthetic controller packet. Neither runner qualifies Android graphics.

The [signed release job](https://github.com/Russianranger/Exile4Android/actions/runs/50628211143) verified the version codes, alignment and permanent certificate with Android SDK tools. On a Google APIs Android 11 / API 30 x86_64 emulator with ARM translation it installed **both actual ARM64 APKs in sequence**, restored and rolled back, saved a diagnostic ZIP using the system picker, and checked its contents, stage results and absence of common private paths. This exercises the signed launcher and Android SQLite. Neither ARM64 workload ran inside that emulator.

The [Android 13 emulator check](https://github.com/Russianranger/Exile4Android/actions/runs/50627456374) on x86_64 used the same launcher sources with a separate debug ID and no native libraries. It created a profile, wrote checkpoint 0, took a snapshot, advanced to 1, force-stopped the process and installed the update. The profile reopened at 1. Restore returned to 0 and rollback returned to 1. [Initial screen](docs/screens/home.png) · [Restore result](docs/screens/restored.png)

The hosted API 33 image advertised only x86_64. Installing the signed ARM64 APK on that image fails the ABI check. Several repeat debug jobs lost the emulator connection at activity startup. [Run 50629994735](https://github.com/Russianranger/Exile4Android/actions/runs/50629994735) passed both the ARM64 build and the API 33 upgrade, restore and rollback after isolating the x86 UI job with a [software-rendered debug overlay](tests/emulator-manifest.xml). Only that job copies the overlay into its temporary checkout. Both signed releases retain normal hardware acceleration. The cause of the disconnects remains unconfirmed. Use the Thor to qualify startup, graphics and audio.

The original release job stopped when its source run included a failed emulator repeat. [Publication run 50628736710](https://github.com/Russianranger/Exile4Android/actions/runs/50628736710) compared the Android and native inputs across the successful build, UI, signature and signed upgrade jobs. It checked the APK and source hashes and published the exact tested artifacts. The [release tag](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.1-foundation) points to that publishing revision. The APK source revision is recorded separately above.

## Release checksums

| File | GitHub release | Bytes | SHA-256 |
| --- | --- | ---: | --- |
| Server | `foundation-server-50624279589-1` | 328,784,187 | `0fb7964b77a079b74488dda7fb3cb7db3b4e4c2b6ac33cac7ab7b1f0f36c5181` |
| Windows | `foundation-windows-50625656289-1` | 1,029,870,962 | `2acfe9a4cb4c9afaea84db5392ee71a57b4cf13b6a3776c7a53502ed750e987c` |
| APK 0.1.0 | `v0.1.1-foundation` | 205,689 | `ae2b28e9165b482a85d81b05c0eb8f2d304c1903dfc14c56954f672cf2db5d57` |
| APK 0.1.1 | `v0.1.1-foundation` | 205,689 | `c51954b400bc25fb26b57191d763759c085885a2338cbf3a3b70f4ba7004ff09` |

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
- [Signing](docs/SIGNING.md) stays offline. Preserve the owner's separate recovery and password archives. Use versionCode 3 or greater next. Never commit keystores, passphrases, private logs, player files or game assets.

## Next development decision

Run the [Thor checklist](docs/FOUNDATION.md) before advancing to M5. If Windows fails before `X64`, inspect the private prefix, PRoot execution and Wine startup. A failure after `D3D11` calls for the GPU and display evidence. If the bar is blank, compare CPU and hardware-buffer modes. Record which mode was actually used. If a restore fails, preserve the original generation and exported snapshot. Fix failures at the earliest reproducible stage before preparing a full client.

## Integration notes for M5–M8

### Server

The reviewed [LocalExile revision](https://github.com/Russianranger/localexile/tree/0d4099c5d8cec65916fdf7f8a4d8ab0b792b0250) has a native Linux server model and a separate Windows client runner. The original release script uses x64 and `Directory.Build.targets` picks the build host for ReadyToRun. [Our packaging script](packaging/server/build.sh) adapts a disposable copy and runs on Linux ARM64 with .NET SDK 10.0.405 and Node 24.19.0. The [Debian base](packaging/server/Dockerfile) is pinned by digest and snapshot date. Preserve the native architecture checks when changing the build. Keep data writable outside the versioned runtime.

LocalExile exposes `builds`, `check`, `setup` and `run` with JSON progress. For a server-only test use `run --no-client --json --no-update-check` after setup. The current launcher still checks its client and extraction on that route. A synthetic executable probe cannot substitute for an authorized full client when running the real stack.

The order is Patch, Gateway, Auth. Default loopback ports are 12995 and 8080 for patch services, 6112 for Gateway and 20493/20495 for login and control. Keep optional Chat disabled unless explicitly loopback-bound. Replace `GetActiveTcpListeners()` with service-specific startup signals and bounded application checks. [Android restricts /proc/net](https://developer.android.com/about/versions/10/privacy/changes). A sleeping process or occupied port is insufficient evidence of readiness.

### Client and presentation

The current Windows candidate combines Wine ARM64EC, FEX, DXVK 2.7.1 and Mesa Turnip 25.2.8. Verify the [x64 fixture](packaging/windows/probe.c) and [Android frame reader](app/src/main/java/io/github/russianranger/exile4android/FramePanel.java) on the actual Thor. For the full game, investigate DRI3 buffer import and measure what Android displays. A glibc driver from a Linux runtime cannot simply replace an Android Bionic driver.

Use the upstream client build checks, dedicated account, private profile, separate working copy and normal LocalExile launch contract. A direct client start can update the copy. Extract only from a compatible, authorized installation. Do not share the retail installation, credentials or generated game data. Account for roughly 70 GB of client files plus working space and caches. Check the actual selected files and free space before copying.

### Data safety

Player state lives in `data/auth.db` and `data/characters.db`. Legacy `saves.db` needs a protected migration. Active progress can be buffered. The [Gateway](resources/localexile/src/GameServer.Gateway/Connection/Program.cs) defaults to 45-second dirty checkpoints. A shorter 10 to 15 second interval is an experiment.

The [desktop launcher](resources/localexile/src/LocalExile/Servers.cs) can terminate servers abruptly. The [Gateway save routine](https://github.com/Russianranger/localexile/blob/0d4099c5d8cec65916fdf7f8a4d8ab0b792b0250/src/GameServer.Gateway/Connection/Program.Connection.cs#L34-L81) catches write errors. Add a positive acknowledgement after writes succeed and before the process exits. Retain the running session for retry on failure. Wait for writers to settle, then use the [Waypoint paired backup](resources/waypoint/src/Launcher.Core/SqliteSaveBackup.cs), verify both staged databases and switch profile generations atomically. Keep prior snapshots if verification fails.

Separate clean exit, last committed checkpoint and last exported backup in the UI. A forced Android process death can lose uncommitted changes. Map portals, ground loot and monsters belong to memory. Never claim that a backup resumes an active instance.

## At the end of each milestone

Update this handoff with the exact commit tested, build and runtime IDs, the last successful step, failures, the next reproduction and any restoration instructions. Record the evidence against the relevant [roadmap](ROADMAP.md) milestone. Keep donor source snapshots pristine and put Android adaptations in their own modules.
