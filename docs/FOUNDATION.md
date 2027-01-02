# Foundation test on the AYN Thor Max

> This guide covers the signed 0.1.2. For the current build, see [Play on the Thor](PLAY.md). Its Windows runtime and its frame display are gone since 0.10.0.

Use the [0.1.2 foundation release](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.2-foundation) to test an in-place Android update, paired save recovery and two offline runtime checks. **No Path of Exile installation, account or game files are needed. Gameplay is unavailable.**

## If Windows stopped at DISPLAY in 0.1.1

Install **Exile4Android-0.1.2-arm64.apk** over your current installation. Preserve the app data. Both installed packages remain valid and a passed server test can stay as it is. Allow **2.5 GB free internally** for the separate Wine test environment. Skip to **Setup → Windows runtime → Run test**. The [short retest guide](WINDOWS-STARTUP.md) explains the new stages and what to report.

## Install and check recovery

For a new installation use **0.1.2**. The following optional upgrade test starts on [0.1.1](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.1-foundation). Skip the older install if already on 0.1.2.

1. Start on **Exile4Android-0.1.1-arm64.apk**. Open **Backups → Create profile**. Wait for **Test checkpoint 0**.
2. Choose **Snapshot**, wait for verification, then **Advance**. Confirm checkpoint **1**. Choose **Export ZIP** and save the snapshot to a folder outside the app. This ZIP contains checkpoint **0**.
3. Install **Exile4Android-0.1.2-arm64.apk** over the first APK. Keep the existing installation and its data. If Android refuses the update, stop and record the exact error. Avoid uninstalling or clearing app storage.
4. Reopen **Backups**. Confirm checkpoint **1**. **Restore → Continue** should return to **0**. **Roll back → Continue** should return to **1**. Use **Import ZIP** on the exported snapshot to exercise external recovery.
5. For a repeat test, note the checkpoint before and after **Advance**. The app keeps up to seven internal snapshots and restores the latest. Export before uninstalling. These unencrypted ZIPs are exclusively for the disposable two-database format.

## Check the runtimes

For fresh setup, allow **9 GB free on internal storage** to install both packages and prepare Wine. Leave extra room for saved ZIPs or reinstalling. Use **Setup → Download** once per component. If direct download fails, save the ZIP separately and choose **Import server ZIP** or **Import runtime ZIP** on its card. The app checks SHA-256 before extracting it. Leave the ZIP intact.

| Component | Offline installer | Installed files before first run |
| --- | --- | --- |
| Local server | [exile-server-arm64.zip](https://github.com/Russianranger/Exile4Android/releases/download/foundation-server-50624279589-1/exile-server-arm64.zip) · 329 MB | 1.12 GB |
| Windows runtime | [exile-windows-arm64.zip](https://github.com/Russianranger/Exile4Android/releases/download/foundation-windows-50625656289-1/exile-windows-arm64.zip) · 1.03 GB | 3.67 GB |

1. Grant notifications if you want progress outside the app. Once both packages are installed, turn on airplane mode, turn Wi-Fi off and reopen the app. Keep the upper display awake for these tests.
2. Select **Run test** under **Local server**. It checks the ARM64 launcher, three known client builds, missing-client handling, Node and SQLite. It uses disposable databases and opens no game session.
3. Select **Run test** under **Windows runtime**. Watch the preparation percentage, Wine service timer, x64 translation timer and D3D11 stage. A cleanly closed, verified environment can be reused on the next start. Allow up to seven minutes. Keep the app visible. When a moving bar appears, move the left stick and press A. The stick should steer the bar and a button should change its color. Listen for a short click. Note whether the display reads **AHB**, **CPU fallback** or **CPU**.
4. Run once more without changing settings to check reuse. Then scroll to **Frame display** in Setup, change the mode and repeat the Windows check. Compare input, sound and visible motion. The fixture copies 320 × 180 frames and includes an intentional delay. Its draw rate cannot predict game FPS.
5. For offline repair, reimport a saved runtime ZIP. Verify the checkpoint in **Backups** stays unchanged and repeat **Run test**.

## Report a failure

Choose **Diagnostics → Export diagnostics** after a test, preferably before retrying. The ZIP contains device and app information, available space, stage names and timings, and the last frame summary. It omits database contents, selected paths, credentials and raw runtime logs. Include the last visible step, controller mode and whether motion and sound actually reached the handheld. A completed renderer test alone cannot confirm a visible picture or audible click.

- **Checksum mismatch** means the file differs from this build’s pinned package. Use the corresponding ZIP above.
- **Insufficient space** means the app cannot safely stage a new package. Keep the existing data and free space elsewhere.
- **Starting Wine services** and **Testing x64 translation** have separate limits of 120 and 75 seconds. If either fails, leave the frame display setting alone and export the diagnostic ZIP.
- **Adreno device unavailable** or **NO_KGSL** after the x64 check means the expected GPU device was unavailable. Save a report. Switching the display mode changes Android presentation only.
- **Previous task interrupted** means Android stopped a task before it recorded completion. Recheck the active checkpoint and runtime status before retrying. A cancelled package install starts over on retry.

## Release identity

The application ID is `io.github.russianranger.exile4android`. Versions 0.1.0, 0.1.1 and 0.1.2 have version codes 1, 2 and 3. All use the [permanent release certificate](https://github.com/Russianranger/Exile4Android/blob/main/signing/release.json). The [build record](https://github.com/Russianranger/Exile4Android/blob/main/delivery/wine-startup.json) lists the source revision, build run and APK digests. The [server](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-server-50624279589-1) and [Windows](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1) releases include checksums and source archives. Hardware qualification is still pending.
