# Exile4Android handoff

**Updated December 20, 2026 · M0 baseline.** Work in [Russianranger/Exile4Android](https://github.com/Russianranger/Exile4Android) on `main`. Treat the upstream repositories as pinned inputs. No upstream projects were changed for this baseline.

## Start here

1. Read the [feasibility report](docs/LocalExile-Thor-Feasibility.pdf) and [roadmap](ROADMAP.md).
2. Run the commands below from the root. Python 3.11+ and Git are sufficient.
3. Begin **M1** on the Thor Max. Preserve the pinned signing identity. Keep runtime and controller experiments independent until the graphics and save tests are repeatable.

```sh
python3 -B tools/check_baseline.py
python3 -B -m unittest discover -s tests -v
```

## What is ready

- [64 upstream files](resources/README.md) match their original Git blob IDs at six exact commits. Full source trees are pinned as submodules. The report and all selected files have SHA-256 checksums in [the lockfile](resources/sources.lock.json).
- The published Wine/FEX release metadata matched the four expected SHA-256 values. The runtime binaries were not downloaded, executed or bundled during baseline setup.
- Seven host tests passed. Waypoint’s Python backup code preserved committed SQLite WAL changes, excluded an unfinished write, refused an existing destination and failed on a missing database. Additional tests rejected changed source, missing runtime files, inappropriate package metadata and unexpected signer sets.
- The project owner has a private encrypted PKCS12 recovery archive and a separate password archive. The recovered private key signed a challenge and matched the pinned public certificate. The [signing procedure](docs/SIGNING.md) uses only files outside the checkout. CI has no private signing material.

No Gradle application, signed APK, ARM64 LocalExile build, game login or physical device measurement exists at M0. No automated test here establishes in-game performance or a crash-proof save.

## First implementation task

Create an Android application using `io.github.russianranger.exile4android`. Use the arm64-v8a ABI and target the Thor Max’s Android 13 environment. Pin the Gradle wrapper, Android Gradle Plugin, JDK, SDK and NDK versions once tested. Reserve versionCode 1 for the first signed install and increment for every upgrade.

Build a minimal landscape shell with **Play**, **Setup**, **Backups** and **Diagnostics**. Display the real prerequisites before enabling Play. Keep the game on the upper screen. Use a native foreground service for the session and a UI that reconnects after recreation. Record stage durations, app memory and failure causes without recording credentials. Use a small synthetic profile for the first upgrade and restore checks.

The first delivery should prove two installs with the same key, preserve the profile and provide a diagnostic export. Keep the UI small until the server and graphics prototypes pass. See [device tests](docs/DEVICE-TESTS.md).

## Engineering handoff

### Server

The reviewed [LocalExile revision](https://github.com/Russianranger/localexile/tree/0d4099c5d8cec65916fdf7f8a4d8ab0b792b0250) has a native Linux server model and a separate Windows client runner. The release script chooses x64. `Directory.Build.targets` picks the build host for ReadyToRun precompilation. Use an ARM64 Linux builder or explicitly target all modules and shared dependencies. Check actual native binaries, especially SQLite, Node and the .NET host. Keep data writable outside the versioned runtime.

LocalExile exposes `builds`, `check`, `setup` and `run` with JSON progress. For a server-only test use `run --no-client --json --no-update-check` after setup. The current launcher still checks its client and extraction on that route. A synthetic executable probe cannot substitute for an authorized full client when running the real stack.

The order is Patch, Gateway, Auth. Default loopback ports are 12995 and 8080 for patch services, 6112 for Gateway and 20493/20495 for login and control. Keep optional Chat disabled unless explicitly loopback-bound. Replace `GetActiveTcpListeners()` with service-specific startup signals and bounded application checks. [Android restricts /proc/net](https://developer.android.com/about/versions/10/privacy/changes). A sleeping process or occupied port is insufficient evidence of readiness.

### Client and presentation

Start with the pinned Wine ARM64EC/FEX candidate. Verify the x64 execution fixture and D3D11 probe before trying the game. The EVE implementation has a software presentation step. Exercise the Winlator DRI3 and hardware-buffer path separately and measure what Android displays. A glibc driver from a Linux runtime cannot simply replace an Android Bionic driver.

Use the upstream client build checks, dedicated account, private profile, separate working copy and normal LocalExile launch contract. A direct client start can update the copy. Extract only from a compatible, authorized installation. Do not share the retail installation, credentials or generated game data. Account for roughly 70 GB of client files plus working space and caches. Check the actual selected files and free space before copying.

### Data safety

Player state lives in `data/auth.db` and `data/characters.db`. Legacy `saves.db` needs a protected migration. Active progress can be buffered. The [Gateway](resources/localexile/src/GameServer.Gateway/Connection/Program.cs) defaults to 45-second dirty checkpoints. A shorter 10 to 15 second interval is an experiment.

The [desktop launcher](resources/localexile/src/LocalExile/Servers.cs) can terminate servers abruptly. The [Gateway save routine](https://github.com/Russianranger/localexile/blob/0d4099c5d8cec65916fdf7f8a4d8ab0b792b0250/src/GameServer.Gateway/Connection/Program.Connection.cs#L34-L81) catches write errors. Add a positive acknowledgement after writes succeed and before the process exits. Retain the running session for retry on failure. Wait for writers to settle, then use the [Waypoint paired backup](resources/waypoint/src/Launcher.Core/SqliteSaveBackup.cs), verify both staged databases and switch profile generations atomically. Keep prior snapshots if verification fails.

Separate clean exit, last committed checkpoint and last exported backup in the UI. A forced Android process death can lose uncommitted changes. Map portals, ground loot and monsters belong to memory. Never claim that a backup resumes an active instance.

## At the end of each milestone

Update this handoff with the exact commit tested, build and runtime IDs, the last successful step, failures, the next reproduction and any restoration instructions. Record the evidence against the relevant [roadmap](ROADMAP.md) milestone. Keep donor source snapshots pristine and put Android adaptations in their own modules.
