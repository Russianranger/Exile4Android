# Foundation test on the AYN Thor Max

Use the [0.1.1 foundation release](https://github.com/Russianranger/Exile4Android/releases/tag/v0.1.1-foundation) to test an in-place Android update, paired save recovery and two offline runtime checks. The launcher uses disposable data. **No Path of Exile installation, account or game files are needed. Gameplay is unavailable.**

## Install and check recovery

Use the two ARM64 APKs in order to test updating. For a single installation, go straight to **0.1.1**. The first version has the same features.

1. Install **Exile4Android-0.1.0-arm64.apk**. Open **Backups → Create profile**. Wait for **Test checkpoint 0**.
2. Choose **Snapshot**, wait for verification, then **Advance**. Confirm checkpoint **1**. Choose **Export ZIP** and save the snapshot to a folder outside the app. This ZIP contains checkpoint **0**.
3. Install **Exile4Android-0.1.1-arm64.apk** over the first APK. Keep the existing installation and its data. If Android refuses the update, stop and record the exact error. Avoid uninstalling or clearing app storage.
4. Reopen **Backups**. Confirm checkpoint **1**. **Restore → Continue** should return to **0**. **Roll back → Continue** should return to **1**. Use **Import ZIP** on the exported snapshot to exercise external recovery.
5. For a repeat test, note the checkpoint before and after **Advance**. The app keeps up to seven internal snapshots and restores the latest. Export before uninstalling. These unencrypted ZIPs are exclusively for the disposable two-database format.

## Check the runtimes

Allow at least **7 GB free on internal storage** before setup, with more room if you are keeping local ZIPs, creating a Wine prefix or reinstalling. Use **Setup → Download** once per component. If direct download fails, save the ZIP separately and choose **Import ZIP** on its card. The app checks SHA-256 before extracting it. Leave the ZIP intact.

| Component | Offline installer | Installed files before first run |
| --- | --- | --- |
| Local server | [exile-server-arm64.zip](https://github.com/Russianranger/Exile4Android/releases/download/foundation-server-50624279589-1/exile-server-arm64.zip) · 329 MB | 1.12 GB |
| Windows runtime | [exile-windows-arm64.zip](https://github.com/Russianranger/Exile4Android/releases/download/foundation-windows-50625656289-1/exile-windows-arm64.zip) · 1.03 GB | 3.67 GB |

1. Grant notifications if you want progress outside the app. Once both packages are installed, turn on airplane mode, turn Wi-Fi off and reopen the app. Keep the upper display awake for these tests.
2. Select **Run test** under **Local server**. It checks the ARM64 launcher, three known client builds, missing-client handling, Node and SQLite. It uses disposable databases and opens no game session.
3. Select **Run test** under **Windows runtime**. First startup creates a private Wine prefix. Allow up to seven minutes. Keep the app visible. When a moving bar appears, move the left stick and press A. The stick should steer the bar and a button should change its color. Listen for a short click. Note whether the display reads **AHB**, **CPU fallback** or **CPU**.
4. Scroll to **Frame display** in Setup, change the mode and repeat the Windows check. Compare input, sound and visible motion. The fixture copies 320 × 180 frames and includes an intentional delay. Its draw rate cannot predict game FPS.
5. For offline repair, reimport a saved runtime ZIP. Verify the checkpoint in **Backups** stays unchanged and repeat **Run test**.

## Report a failure

Choose **Diagnostics → Export diagnostics** after a test, preferably before retrying. The ZIP contains device and app information, available space, stage names and timings, and the last frame summary. It omits database contents, selected paths, credentials and raw runtime logs. Include the last visible step, controller mode and whether motion and sound actually reached the handheld. A completed renderer test alone cannot confirm a visible picture or audible click.

- **Checksum mismatch** means the file differs from this build’s pinned package. Use the corresponding ZIP above.
- **Insufficient space** means the app cannot safely stage a new package. Keep the existing data and free space elsewhere.
- **NO_KGSL** or **Probe exit 11** after the x64 check means the expected GPU device was unavailable. Save a report. Switching the display mode changes Android presentation only.
- **Previous task interrupted** means Android stopped a task before it recorded completion. Recheck the active checkpoint and runtime status before retrying. A cancelled package install starts over on retry.

## Release identity

The application ID is `io.github.russianranger.exile4android`. Versions 0.1.0 and 0.1.1 have version codes 1 and 2. Both use the [permanent release certificate](https://github.com/Russianranger/Exile4Android/blob/main/signing/release.json). The [build record](https://github.com/Russianranger/Exile4Android/blob/main/delivery/foundation.json) lists the source revision, build run and APK digests. The [server](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-server-50624279589-1) and [Windows](https://github.com/Russianranger/Exile4Android/releases/tag/foundation-windows-50625656289-1) releases include checksums and source archives. Hardware qualification is still pending.
