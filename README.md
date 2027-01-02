# Exile4Android

An Android app that runs LocalExile and a matching Path of Exile 1 client on one handheld, both inside this one app. The primary target is the AYN Thor Max with Android 13, Snapdragon 8 Gen 2, Adreno 740 and 16 GB of RAM.

**0.10.0 · January 2, 2027.** Choose the folder with your own client, or the ZIP file that it is in. The app prepares it right there, starts the login, patch and game servers on the device and opens the game on a screen of its own, without any other app. It measures frame rate, heat and power while you play, and saves and stops when you close the game or when the device gets too hot. A short test estimates beforehand how fast the game will run. Every copy of your characters is checked by the servers' own database program, and one can go to a place of your choice. [Play on the Thor](docs/PLAY.md) has the steps. The servers have passed on the Thor. The whole path passed on Android 13 with an ARM64 processor, with the real servers, the real Windows runtime and a stand-in for the game. **It has not run with the real game yet**, so all performance targets stay open. New versions of the test app install over the old one, and all of them beside the [signed 0.1.2](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.2-foundation).

[![The Play page with a prepared game folder](docs/screens/play.jpg)](docs/PLAY.md)

This picture is from the Android 13 emulator test, which uses a stand-in for the game.

| Start here | What it covers |
| --- | --- |
| [Play on the Thor](docs/PLAY.md) | Set up your own client folder, play, and what to do when something fails |
| [Server test](docs/SERVER-TEST.md) | Optional. Checks and measures the servers without any game files |
| [The display server](third_party/winlator/README.md) | Where the code comes from that shows the game, and what is different here |
| [Feasibility report](docs/LocalExile-Thor-Feasibility.pdf) | Original three-page assessment, device evidence and limitations |
| [Roadmap](ROADMAP.md) | Milestones, dependencies and acceptance tests through stable releases |
| [Handoff](HANDOFF.md) | Current state, known blockers and next implementation steps |
| [Source inventory](resources/README.md) | Six exact upstream revisions, selected code, licenses and runtime checksums |
| [Release signing](docs/SIGNING.md) | Permanent certificates of the app and of the test app, local verification, signing and recovery |
| [Thor test plan](docs/DEVICE-TESTS.md) | Offline launch, frame delivery, shutdown and recovery tests |

## Intended experience

Choose the folder with a compatible client once and create a local account. After that, **Play** starts Patch, Gateway and Auth on loopback, opens the game on the top screen and confirms the save at the end. Playing needs no PC, no streaming, no network connection and no other app. The app's own page can move to the lower screen.

The first performance target is a stable **30 FPS** during the campaign at the lowest power. An [estimate](docs/PLAY.md#will-it-reach-30-fps) says that this is possible. The app starts at 1280 × 720, and 1920 × 1080 follows from measurements on the device. Dense endgame maps and 60 FPS need measurements of their own. The intended client builds are 3.29.3c (327984 or 328126) and 3.29.3d (328228). The [pinned upstream allowlist](resources/localexile/src/GameServer.Core/Protocol/ClientBuilds.cs) defines the exact files.

## Verify the checkout

Use Python 3.11 or newer and Git. The default checks work offline and need sqlite3, but no signing secrets, game files, Android SDK or submodule downloads.

```sh
python3 -B tools/check_baseline.py
python3 -B -m unittest discover -s tests -v
# With JDK 17+, sqlite3, strace and 7-Zip installed, also test the app classes that need no Android
bash tests/profile.sh
```

The checks cover the report, source pins, public signing identity, runtime archives, server start and stop with stand-in servers, setup and undo in a game folder, unpacking a game from ZIP files of every kind, the folder that Windows runs in, both packages, kept logs, APK reconstruction and SQLite recovery cases. See [the engineering handoff](HANDOFF.md) for Android SDK and runtime build instructions. The [source inventory](resources/README.md) explains how to fetch the full repositories when development needs them.

## Scope and distribution

Exile4Android is independent of Grinding Gear Games, and of the makers of Wine, Winlator and the other programs in it. Their licenses are in the app under **Diagnostics → Licenses**, and the sources lie beside the releases. No retail client, extracted game data, login credentials, player database or private signing key is included. The linked projects retain their own terms. Setup changes the client folder that you choose: it adds two copies of the game program and a folder of its own, and edits the login list. Undo takes that out again, except the copies of your characters and the table of your sessions, and brings back files of the same names that were there before. Review [section 7 of the game terms](https://www.pathofexile.com/legal/terms-of-use-and-privacy-policy) and obtain the applicable permission before client modification. Synthetic runtime and save tests can run independently.
