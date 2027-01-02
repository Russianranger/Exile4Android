# Exile4Android 0.1.2 · Windows startup

> This page covers the signed 0.1.2 and its Windows runtime, which later versions do not use any more. For the current build, see [Play on the Thor](PLAY.md).

**Install Exile4Android-0.1.2-arm64.apk over 0.1.1. Keep app storage and both installed runtimes.** No game files are required. This is a foundation test for the AYN Thor Max. Gameplay is unavailable.

## Repeat the Windows test

1. Leave at least **2.5 GB free internally**. Open **Setup → Windows runtime → Run test**. You can do this offline. A passed server check can stay as it is.
2. The first start prepares Wine from the existing runtime. Watch the percentage, then the timers for Wine services and x64 translation. Keep the app visible. Allow up to seven minutes overall.
3. If a moving bar appears, move the left stick, press **A** and listen for a click. Repeat once offline to check reuse. If a test stops, choose **Diagnostics → Export diagnostics** before retrying. The ZIP contains stage names, elapsed times and selected error categories. It excludes raw process logs and save contents.

## What changed

On the Thor, 0.1.1 reached `DISPLAY` and then hit the 150-second limit for a forced Wine update. The graphics check had yet to start. This build uses a checked, offline Wine template in its own directory, waits for a response from the local display, runs the Wine command processor and checks x64 execution before opening the renderer. It leaves the earlier test environment and the profile alone.

[ARM64 tests](https://github.com/Russianranger/Exile4Android/actions/runs/50730403147) passed the server, Wine and x64 stages with the pinned packages on both a fresh and reused Wine environment. The hosted runner lacks the Thor's GPU. Turnip rendering, visible motion, input and sound still need a handheld test. The test bar does not measure game FPS.

## Release details

- Application ID `io.github.russianranger.exile4android`, version code **3**, [permanent certificate](https://github.com/Russianranger/Exile4Android/blob/main/signing/release.json).
- APK SHA-256 `af9fda70c14d2bba83197d66643be5f6cf4126e10f10f063932ce568c0572e3d`.
- [Android build](https://github.com/Russianranger/Exile4Android/actions/runs/50730403152) · [source revision](https://github.com/Russianranger/Exile4Android/tree/05c995a82689585f10175bebacaafa2f132064ac) · [release checksums and signature](https://github.com/Russianranger/Exile4Android/blob/main/delivery/wine-startup.json).
- [Setup and recovery guide](https://github.com/Russianranger/Exile4Android/blob/main/docs/FOUNDATION.md) · [Windows runtime and corresponding sources](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1) · [server runtime and sources](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-server-50624279589-1).
