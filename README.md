# Exile4Android

An Android launcher project for running LocalExile and a matching Path of Exile 1 client on one handheld. The primary target is the AYN Thor Max with Android 13, Snapdragon 8 Gen 2, Adreno 740 and 16 GB of RAM.

**Foundation 0.1.2 · December 20, 2026.** Install the [signed ARM64 update](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.2-foundation) over 0.1.1 and keep both runtime packages. The Thor passed the server check. This update addresses the Windows startup timeout. Follow the [Thor walkthrough](docs/FOUNDATION.md) to check the renderer, input, audio and test-profile recovery. This preview cannot run Path of Exile. All gameplay performance targets remain open.

[![Launcher showing both runtime prerequisites on Android 13](docs/screens/home.png)](docs/FOUNDATION.md)

The [Android 13 emulator test](https://github.com/Russianranger/Exile4Android/actions/runs/50627456374) captured this initial screen and the [restored test checkpoint](docs/screens/restored.png) using the isolated debug variants.

| Start here | What it covers |
| --- | --- |
| [Feasibility report](docs/LocalExile-Thor-Feasibility.pdf) | Original three-page assessment, device evidence and limitations |
| [Roadmap](ROADMAP.md) | Milestones, dependencies and acceptance tests through stable releases |
| [Handoff](HANDOFF.md) | Current state, known blockers and next implementation steps |
| [Source inventory](resources/README.md) | Six exact upstream revisions, selected code, licenses and runtime checksums |
| [Release signing](docs/SIGNING.md) | Permanent certificate, local verification, signing and recovery |
| [Thor test plan](docs/DEVICE-TESTS.md) | Offline launch, frame delivery, shutdown and recovery tests |

## Intended experience

Import a compatible client once, create a local account and choose a backup folder. After setup, **Play** should start Patch, Gateway and Auth on loopback, open the game on the top screen and return to the launcher after a confirmed save. No PC, streaming, external launcher or network connection should be required during play. A lower-screen panel is optional.

The first performance target is a stable **30 FPS at 1920 × 1080** during the campaign. Dense endgame maps and 60 FPS need separate device measurements. The intended client builds are 3.29.3c (327984 or 328126) and 3.29.3d (328228). The [pinned upstream allowlist](resources/localexile/src/GameServer.Core/Protocol/ClientBuilds.cs) defines the exact files.

## Verify the checkout

Use Python 3.11 or newer and Git. The default checks work offline and need no signing secrets, game files, Android SDK or submodule downloads.

```sh
python3 -B tools/check_baseline.py
python3 -B -m unittest discover -s tests -v
# With JDK 17+ installed, also run the Android profile transaction logic
bash tests/profile.sh
```

The checks cover the report, source pins, public signing identity, runtime archives, Wine staging and diagnostics, APK reconstruction and SQLite recovery cases. See [the engineering handoff](HANDOFF.md) for Android SDK and runtime build instructions. The [source inventory](resources/README.md) explains how to fetch the full repositories when development needs them.

## Scope and distribution

Exile4Android is independent of Grinding Gear Games. No retail client, extracted game data, login credentials, player database or private signing key is included. The linked projects retain their own terms. LocalExile modifies a copy of the client. Review [section 7 of the game terms](https://www.pathofexile.com/legal/terms-of-use-and-privacy-policy) and obtain the applicable permission before client modification. Synthetic runtime and save tests can run independently.
