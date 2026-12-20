# Source inventory

Each folder below contains byte-for-byte copies of selected upstream files. Their original relative paths are preserved. The Android native build copies the pinned TRASC PRoot recipe and patches into a temporary workspace. The Windows build uses selected UO and EVE recipes and notices. They include game-specific assumptions and depend on files in their source projects. Use the exact submodule checkout for a complete build.

| Local snapshot | Pinned source | Reuse focus | Source terms and notices |
| --- | --- | --- | --- |
| [localexile](localexile/) · 16 files | [Russianranger/localexile @ 0d4099c5](https://github.com/Russianranger/localexile/tree/0d4099c5d8cec65916fdf7f8a4d8ab0b792b0250) | Server startup, client validation, JSON events and shutdown | [GPL v2](localexile/LICENSE) and [dependencies](localexile/THIRD-PARTY-NOTICES.md) |
| [trasc](trasc/) · 10 files | [Russianranger/trasc-server-android @ c4d6063f](https://github.com/Russianranger/trasc-server-android/tree/c4d6063f2a587dfed979d4cd7aa0dfd207bcf82b) | ARM64 Linux environment, launcher controls and frame measurements | [Third-party notices](trasc/THIRD_PARTY_NOTICES.md). No top-level license in this revision. |
| [eve](eve/) · 11 files | [Russianranger/eve-android-launcher @ 834049fa](https://github.com/Russianranger/eve-android-launcher/tree/834049fa83c6251b82507ac5c7242d6083f07d8f) | Wine ARM64EC and FEX client supervision and a D3D11 probe | [AGPL v3](eve/LICENSE) and [dependencies](eve/THIRD_PARTY_NOTICES.md) |
| [winlator](winlator/) · 10 files | [Russianranger/Winlator-Ludashi @ 81e53214](https://github.com/Russianranger/Winlator-Ludashi/tree/81e532147ea7ea9203d10c34e732c04751c6a96b) | GPU buffer presentation, controller input and translation settings | [MIT](winlator/LICENSE). Check separate runtime components. |
| [uo](uo/) · 12 files | [Russianranger/uo-android-launcher @ 5ea5016f](https://github.com/Russianranger/uo-android-launcher/tree/5ea5016f520c248b8750862cb090dd98326e52b9) | Session archives, backup listing, shutdown order and Turnip presentation | [Component notices](uo/docs/TRASC-THIRD-PARTY-NOTICES.md) and [DXVK](uo/docs/DXVK-LICENSE). No top-level license in this revision. |
| [waypoint](waypoint/) · 5 files | [LocalExile/Waypoint @ 21fb2b3d](https://github.com/LocalExile/Waypoint/tree/21fb2b3dee6e84418e58be46ac00a6b095f66628) | Paired SQLite backups and backup catalog | [MIT](waypoint/LICENSE) and [dependencies](waypoint/THIRD-PARTY-NOTICES.md) |

The [lockfile](sources.lock.json) records each repository, commit, Git blob ID and SHA-256. The six Git submodules under `upstream/` point at the same commits. No submodule branch follows a moving head. The root project does not assign a new license to these sources. Confirm component terms, attribution and corresponding source requirements before distribution. Keep the server independently built and communicate over its published interfaces.

## Getting the full trees

Run from the repository root in a Git checkout. Fetch just the components you are working on. The Winlator tree includes large assets.

```sh
git submodule update --init --checkout -- upstream/localexile upstream/waypoint
git submodule update --init --checkout -- upstream/trasc upstream/eve upstream/winlator upstream/uo
python3 -B tools/check_baseline.py
```

The first two commands require network access unless the commits are already cached. The checker compares the Git index with the expected revisions and checks the selected files against each initialized submodule’s HEAD. A source ZIP contains the snapshots and skips Git checks.

## What to adapt

- **LocalExile** · [Launcher](localexile/src/LocalExile/Program.cs), [progress events](localexile/src/LocalExile/Output.cs), [service startup](localexile/src/LocalExile/Servers.cs), [client runner](localexile/src/LocalExile/ClientLaunch.cs) and [build targets](localexile/Directory.Build.targets). Keep launcher changes separate from gameplay rules.
- **TRASC** · [Runtime manager](trasc/app/src/main/java/io/github/russianranger/trasc/RuntimeManager.java), [controller handling](trasc/app/src/main/java/io/github/russianranger/trasc/LauncherController.java) and [PRoot build recipe](trasc/scripts/build-proot.sh). Replace EverQuest paths, IDs and database logic.
- **EVE** · [Foreground service](eve/app/src/main/java/io/github/russianranger/eve/RuntimeService.java), [standalone graphics probe](eve/native/eve-renderer-probe.c) and [renderer recipe](eve/renderer-runtime/Dockerfile). Do not inherit EVE account, certificate, client or server settings.
- **Winlator-Ludashi** · [DRI3 buffer import](winlator/app/src/main/java/com/winlator/cmod/xserver/extensions/DRI3Extension.java), [native image binding](winlator/app/src/main/cpp/winlator/gpu_image.c) and [gamepad transport](winlator/app/src/main/java/com/winlator/cmod/winhandler/WinHandler.java). Prove compatibility with the selected Wine, X server and Vulkan stack together.
- **UO Memento** · [Session archive](uo/app/src/main/java/io/github/russianranger/trasc/SessionArchive.java), [shutdown control](uo/app/src/main/java/io/github/russianranger/trasc/SessionShutdown.java) and [Wine/FEX recipe](uo/client-runtime/Dockerfile). Keep the archive staging pattern. Replace the UO-specific content list with a two-database profile.
- **Waypoint** · [C# SQLite snapshot](waypoint/src/Launcher.Core/SqliteSaveBackup.cs) and [Python reference](waypoint/scripts/SaveBackup.py). The host tests exercise the Python version with synthetic data. Quiesce writers before taking the pair and publish only after both pass verification.

## Large runtime inputs

The candidate [Wine 10.13 ARM64EC and FEX 2510 package](https://github.com/Russianranger/uo-android-launcher/releases/tag/v0.2.0) has four locked assets including the source archives. Their declared hashes match both the release metadata and the [upstream fetch recipe](uo/scripts/fetch-stable-fex.py). The binary files are external to this repository. They still need byte verification and a device test before adoption.

For an optional download, use the GitHub CLI with access to the public release and a fresh directory. These commands fetch only the runtime, manifest and two source archives.

```sh
mkdir -p artifacts/wine-fex
gh release download v0.2.0 --repo Russianranger/uo-android-launcher \
    --pattern client-runtime-arm64.tar.gz --pattern client-runtime-manifest.json \
    --pattern fex-2510-source-with-submodules.tar.gz --pattern wine-arm64ec-source.tar.gz \
    --dir artifacts/wine-fex
python3 -B tools/check_baseline.py --runtime-dir artifacts/wine-fex
```

The renderer recipe records Mesa Turnip 25.2.8 and DXVK 2.7.1. These are candidates for the first comparison. A glibc Linux runtime and Android’s Bionic runtime require matching library builds. Do not mix their Vulkan drivers. The Android prototype still needs its own service package, graphics integration and versioned runtime archive.

## Changing a revision

Review the upstream diff, including its license and runtime changes. Update the gitlink, copy only the relevant original files from that commit, and refresh both checksums in the lockfile. Preserve line endings. Run the checker with the updated submodule initialized. Keep the historical feasibility PDF intact. Record any change in compatibility or migration requirements in the handoff.
