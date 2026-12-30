# Thor acceptance tests

Start with [Play on the Thor](PLAY.md). Whether the real game starts that way is the current open check.

## Next session with 0.8.0

The Thor's fan does not work at the moment. The first four steps hardly warm it up. Each one ends with something to look at, and **Diagnostics → Export diagnostics** after any of them already helps. Begin with a character that may get lost, and keep a copy of the client if there is space for it.

| Step | Do | Look at |
| --- | --- | --- |
| 1. No load | Install the app and the server, choose the game folder. Nothing in the folder changes. 0.8.0 goes over 0.6.0 and everything after it. A test app of version 0.5.1 or older has to be uninstalled first, this one last time, and [its copies checked before that](PLAY.md#set-it-up-once). | The version it found. The report says whether the login list of the real archive was recognized, which cores cool mode would use, and whether the battery's and the processor's gauges can be read. |
| 2. Little load | Only for a game that is still in a ZIP file: **Unpack a ZIP** in cool mode, with the Thor on a table. Cancel once in the middle of it, then **Go on**. | How many MB in a second, how long in all, and how warm it gets. It goes on where it was. The report names the kind of ZIP and the times. |
| 3. No load | Install Winlator 5.1, answer its questions, pick the DXVK version and switch on **Enable Wine debug**, as in [Play on the Thor](PLAY.md#set-it-up-once). Then press **Test** on the app's Winlator card, once with the stick and a button. | A bar that moves without jumps, a tone, the way back to the app. The card should name the Adreno 740 and 30 pictures a second, say that the controller works and that the app measures the frame rate, and nothing about translation. It would also say if the game could not reach the servers or not open its archive, or if one of the two was not tested. Below that stands a first estimate: how much of a Steam Deck core's work one core does in cool mode and at full speed. About 60 to 75 % and nearly 100 % are expected. |
| 4. Little load | **Prepare** in cool mode, with the Thor on a table. It runs on the three small cores. | How long it takes, and how warm it gets. The heat guard ends it at 47 °C battery temperature. |
| 5. First start | **Play**, two or three minutes at most without a fan. Log in, make a character. | Does the game open, with a picture, sound and controls? Frame rate, watts and temperature in Winlator's overlay, and the frame rate in this app's notification. |
| 6. Lid | Close the lid for some minutes while the character stands in town, then open it. | The game goes on where it was, and so does its sound. The line of the session says how long the screen was off and how long the Thor slept, unless it was charging. The details below it say **lid closed 1×, saved each time**. If the game ends a second or two after the lid has opened, the report says whether the Thor lacks the kind of memory that Winlator needs for this. |
| 7. End | Quit in the game's own menu. | Winlator closes and the app comes back. Its result, and the line under **Diagnostics → Game sessions**. |
| 8. Progress | Note the level, put a rare thing into the stash and finish a quest. Quit, switch on airplane mode, restart the Thor and play again. Quit, go back to the copy from before the quest under **Backups**, and look. Then go forward again to the newest copy of the later state. | Level, stash and quest are there after the restart, each thing once. After going back they are as they were then, and after going forward as they were last. Both times the newest copy under **Backups** is the state that came back, and the one after it the state that was replaced. |
| 9. Elsewhere | **Backups → Save elsewhere**, on the memory card or a cloud drive. | The app says that the copy can be read there. |
| 10. Offline | Five starts in airplane mode, one of them after a restart. | Five times to the character's place without a download. The times from **Play** to the login screen and to the world. |
| 11. With a fan | Five minutes for each setting in the order of [Play on the Thor](PLAY.md#find-the-best-settings), always in the same area. | The table compares frame rate, stalls, watts and load. The **Play** page says what held the game back. |
| 12. Fight | 30 minutes of fighting with the best settings, at 1280 × 720. Then ten minutes of the same at 1920 × 1080. | No warning, no late server, memory that stops growing. The usual rate, the slowest 5 % and the stalls, at both sizes. Note whether dynamic resolution was on, and both frame limits. |
| 13. 60 FPS | Only if 30 FPS holds with room to spare: both limits at 60, ten minutes in the same area. | The same, and what it costs in watts. This counts for itself. |

Start with the [foundation walkthrough](FOUNDATION.md). The first Thor session on 0.1.1 verified both downloads, passed the local server probe and stopped at Wine initialization. Use 0.1.2 to retest Windows. The initial preview covers updates, runtime probes and disposable profiles. The campaign and real-save checks below require later builds. All performance thresholds are targets.

## Immediate Windows retest

Keep the existing installation. In airplane mode with Wi-Fi off, run **Setup → Windows runtime → Run test** and export a report. On success, repeat once in the same frame mode to isolate Wine reuse. The report should include `REUSE` or “Reusing verified Wine environment” on the second start. Check the moving bar, stick, A button and click on each start. Then compare the other presentation mode. Save the first failure report before further changes.

## Session record

Capture the APK versionCode, signing fingerprint, app and LocalExile revisions, runtime hashes, client build, save schema, Android version, SoC, RAM, renderer, driver, FEX version, fan mode, display refresh, starting temperature and battery. Redact credentials, names, personal paths and database contents before sharing logs.

Keep the initial comparison at **1280 × 720, 60 Hz, 30 FPS cap**, which is how the app starts the game. Repeat it at 1920 × 1080 once that holds. Disable dynamic resolution for the comparison and verify actual render size. Keep all other video settings, character, route, skill loadout and fan profile fixed. Record first-use shader warmup separately.

| Check | Exercise | Proposed pass condition |
| --- | --- | --- |
| Update | Install two previews with increasing versionCode and a seeded profile. | Android accepts the second as an update. The profile and settings survive. |
| Runtime | Install the ARM64 package, restart, run a translated x64 fixture and present changing pixels. | The expected result, active GPU, on-screen frames, sound and controller input are recorded. |
| Import | Check known standalone and Steam builds, an unsupported version and mismatched files. Cancel a copy midstream. | Only a matching complete copy becomes active. The original is unchanged. A retry resumes safely. |
| Offline start | Enable airplane mode, disable Wi-Fi and perform five complete launches, including a reboot. | Five successes with no helper app or download. Record separate times to services ready, login, first input and first zone. |
| Campaign | Create a character, enter Twilight Strand, defeat Hillock, speak to a town NPC, stash a known item and activate a waypoint. Continue on the Coast. | All actions work by controller. Record audio, touch fallback, lag and loading issues. |
| Sustained play | Play for 30 minutes after startup. Repeat the route on DX11/DXVK and Vulkan where supported. | No crash, forced process death or uncontrolled memory growth. Aim for at least 95% of unique gameplay frames displayed within 35 ms. |
| Heavy combat | Repeat an endgame route with dense packs and a high-effect skill. Test 60 FPS separately. | Report each workload on its own. Do not extrapolate from menus, town or campaign averages. |
| Lifecycle | Switch apps, close the lid, sleep, wake and reconnect controls. End the client unexpectedly. | No duplicate server stack. Return to play or recover to the launcher with the correct last save time. |
| Recovery | Follow the sequence below, then verify a fresh profile restored from external storage. | Character, stash, items and progress match the committed checkpoint without duplication. |

## Frame measurements

Log client frame times, unique frames actually presented by Android and server simulation timings independently. Report median, 95th and 99th percentile times, longest hitch and count of frames over 50 and 100 ms. Count repeated display refreshes separately. Label loading screens and report their durations. Record peak memory by process, thermal state, clock changes and battery drain. Compare the first and last five minutes. Retain timings when a test fails.

## Recovery sequence

1. Record a character level, a waypoint, a quest and a uniquely identifiable stash item. Confirm an acknowledged checkpoint.
2. Perform **Save & Exit**, reopen and check that the item appears exactly once. Verify both SQLite files and their backup manifest.
3. Force-stop during a subsequent change. Distinguish the last confirmed save from the change in flight. Confirm the last committed state survives.
4. Simulate insufficient space and an unavailable SD card. A failed external export must leave the local save and previous verified backups intact.
5. Try a truncated archive, a database from another snapshot, an unsupported schema, an invalid path and an incorrect recovery password. The active generation must remain intact.
6. Interrupt a restore between staging and activation. Reopen and verify that the profile has a complete matching database pair.
7. Restore the encrypted export on a fresh test installation using a portable recovery credential. Verify all recorded data without access to the old Android Keystore.
8. Report live instances separately. An expired map, its portals and ground drops are outside the current persistent save model.

## Results to attach to a milestone

Record the date, conditions, exact steps, pass or fail for each applicable check, redacted diagnostic archive reference, open issues and next controlled comparison. Mark skipped checks as untested. Keep real saves and reusable credentials private.
