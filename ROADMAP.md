# Exile4Android roadmap

**December 26, 2026 · M0 complete · 0.5.1 sets up the owner's game folder in place, plays through Winlator, measures the frame rate and looks after heat, power, the lid and the end of a session.** The first run with a real client on the Thor is next, see [Play on the Thor](docs/PLAY.md). It waits for a new fan, so the [device tests](docs/DEVICE-TESTS.md) begin with what needs none. The [handoff](HANDOFF.md) has the builds, evidence and open checks.

The first decision is whether the Thor Max can run both workloads locally at a stable 30 FPS and low power without losing progress. Prioritize client stability and recovery over extra launcher features. Follow the [handoff](HANDOFF.md) for the starting state and use the [device test plan](docs/DEVICE-TESTS.md) to record results.

## Phase 1 · Prove the components

| Milestone | Work | Evidence required to advance |
| --- | --- | --- |
| **M0 · Repository baseline** | Pin the six upstream revisions. Preserve the initial assessment, selected source files and signing identity. | Offline source verification, synthetic backup tests and a successful private key recovery drill. **Complete.** |
| **M1 · Android shell and updates** | Establish the ARM64 Gradle project, Android 13 target device profile, versioning, logs, import picker and foreground session ownership. Show an honest setup state before a runtime exists. | Build two consecutive signed test APKs with the pinned identity. Install the second over the first on the Thor. Keep a test profile and its settings. Export a redacted diagnostic bundle. |
| **M2 · ARM64 server package** | Build .NET 10, ASP.NET runtime dependencies, SQLite, Node extraction tools, Patch, Gateway, Auth and modules for Linux ARM64. Pin the build image and dependencies. Isolate replaceable runtime files from player data. | Verify CPU architecture, tool startup and SQLite writes on the Thor. Exercise the real launcher’s build list and fail cleanly when a client is missing. Demonstrate an offline runtime reinstall without wiping a profile. |
| **M3 · Windows client runtime** | Independently test Wine ARM64EC and FEX, the private prefix, audio and XInput. Use an original x64 probe, then the D3D11 graphics fixture. Compare hardware-buffer presentation with the existing fallback. | The x64 fixture returns its expected result. Android shows changing hardware-rendered frames with input and sound. Record the actual GPU, driver, frame rate and memory. Repeat twice offline. |
| **M4 · Save and recovery prototype** | Create a profile store with paired SQLite snapshots, checksums, staged restore and a separate rollback generation. Keep credentials out of diagnostics. | Exercise committed WAL changes, interrupted copy, damaged input, mismatched databases, low disk and process death using disposable profiles. Demonstrate that a failed restore leaves the active profile intact. |

### Foundation evidence

- **M1** · The [signed 0.1.1 to 0.1.2 update](https://github.com/Russianranger/Exile4Android/actions/runs/50730806490) retained a checkpoint and snapshot and exported a verified diagnostic bundle on Android 11 with ARM translation. The separate Android 13 debug test exercised the same profile transition. Repeat the in-place update, settings and export checks on the handheld.
- **M2** · Linux ARM64 built and tested the pinned server in a network-disabled container and repeated its checks using the published ZIP under PRoot. The Thor completed the 0.1.1 server probe in 1.824 seconds. In 0.2.0 the login, patch and game servers start twice, save and stop on ARM64 Linux, run by the app's own code. The Thor still has to repeat that.
- **M3** · An x64 diagnostic ran through Wine and FEX. DXVK produced 24 frames with software Vulkan on the ARM64 runner. The 0.1.1 Thor run reached `DISPLAY` and exited 124 during Wine setup. In 0.1.2, the [fresh and reused Wine environments](https://github.com/Russianranger/Exile4Android/actions/runs/50730403147) passed both the command and x64 stages on Linux ARM64. The Thor must still prove Turnip rendering, Android presentation, controller input and audible output. A failed graphics probe takes priority over a full client import.
- **M4** · The disposable database pair survived host fault tests including a killed restore process. The game server's own save line is now required after every stop. Real saves, migration and encrypted exports belong to M6 and M10.
- **M5 and M6** · With the pinned server package on ARM64 Linux, the app's own code checked a game folder, prepared it in place, played, saved, undid its changes and refused a game that had updated itself. The game was a stand-in with a real archive structure, in the standalone and the Steam layout, in both PRoot modes, and once with an archive as large as the real one. The same path passed through the screens of an Android 13 emulator with stand-in servers. A real client and the Thor are still missing.
- **M7** · The real Winlator Ludashi 5.1 ran a stand-in game on Android 13 with an ARM64 processor. The app started it there beside the real servers, put the settings in place, saw it run, closed it and got the screen back after every kind of end. The stand-in is a small x64 program that shows plain pictures through Vulkan. DXVK, Turnip, sound and the real client still need the Thor.
- **M8** · Every session leaves a line with the frame rate, watts, temperatures and the load of the game and of the servers, and says what held the game back. Heat, crashes and the end of a game were tried on the Android 13 emulator with simulated values. Nothing has been measured on the Thor.
- **M9** · Closing the game ends the session, and so do a crash and Winlator's own Exit. A closed lid freezes the game, lets the device sleep after one more save, and the game goes on afterwards. The app can sit on the lower screen while the keys go on reaching the game, tried with the real Winlator and a simulated second display.

The foundation release is a device test. Keep gameplay claims and full-resolution performance targets open until M7 and M8.

## Phase 2 · Prove the game loop

| Milestone | Work | Evidence required to advance |
| --- | --- | --- |
| **M5 · The owner's game folder** | Work in the folder that the owner chooses, without a copy. Support authorized standalone and Steam layouts. Validate executable and bundle identity, estimate free space, list every change before it is made, keep the original login list and offer undo. Create an isolated local account. | Refuse other and mixed versions before any change. Cancel and repeat setup. Reopen a prepared folder offline without repeating extraction. Undo restores the original list. Record storage and setup timings. |
| **M6 · Local server session** | Start the three services on loopback with explicit readiness and bounded timeouts. Adapt Android-incompatible listener discovery. Implement confirmed flush, shutdown and failure recovery. | Perform real setup with allowed client data. Confirm all local services are responsive. Inject a port conflict and a failed save. Identify the failed stage, retain unsaved state for retry and leave no orphan processes after success. |
| **M7 · The running game** | Start the game through Winlator, with settings that suit the Thor. Check focus, keyboard, XInput, audio, character selection by controller and the return to the launcher. Build a runner into this app only if measurements show that it pays. | Reach the Strand, defeat Hillock, enter Lioneye’s Watch, talk to an NPC, stash an item and cross into the Coast. Save, restart offline, verify progress and restore a previous snapshot. |
| **M8 · Thor feasibility decision** | Test the full stack at 1280 × 720 and then at 1920 × 1080, 60 Hz and a 30 FPS cap. Compare Vulkan and DX11 through DXVK where supported. Separate server latency from client rendering and Android presentation. | Five offline starts and a 30-minute campaign session with no crash or lost committed progress. Target at least 95% of displayed gameplay frames within 35 ms. Publish measured results and unresolved failures. |

**Decision after M8.** If gameplay is unstable, reproduce the failing scene and fix the failed component first. If client rendering is limiting, compare drivers and shader behavior. If the app displays fewer frames than the client produces, profile frame copies and synchronization. If the server falls behind, profile its ticks and allocations. Report each resolution separately. Report sustained results below target honestly and defer optional features until the result is understood.

## Phase 3 · Make the launcher dependable

| Milestone | Work | Evidence required to advance |
| --- | --- | --- |
| **M9 · Daily use** | One Play action, resumable first setup, visible stage progress, context help, actionable error messages, Android Back, lid sleep and wake, controller reconnect, Save & Exit. | Complete setup and a repeat session using only the handheld. Confirm wake, background recovery and a clean return after a client crash. Report cold and repeat startup times. |
| **M10 · Backup and disaster recovery** | Tune checkpoint frequency against frame times. Keep seven verified exit snapshots, independent pre-update backups, encrypted exports to a user-selected folder and optional offline runtime recovery. | Recover to a fresh install using an exported profile, its portable recovery credential and a matching client. Check character, stash, quests, filters, settings and bindings. Test unavailable SD card, interrupted export and wrong password. |
| **M11 · Performance and content coverage** | Profile long sessions, thermal throttling, shader compilation, repeated zones, boss encounters, large packs, endgame maps and delayed saves. Test 60 FPS separately. | Repeat the campaign test after heat soak. Publish per-scene frame times, server spikes, memory and battery use. Document the tested content range and any rollback, desync or unsupported situations. |
| **M12 · Updates and offline repair** | Stage new server, runtime and launcher revisions. Validate compatibility, snapshot saves before migrations, allow cancellation and retain prior versions. Cache pinned inputs and document local repair. | Simulate a failed migration, invalid archive and interrupted upgrade. Restore the previous runtime with its matching databases. Verify no connection is needed for normal play or archive-based repair. |

## Phase 4 · Qualify and maintain

| Milestone | Work | Evidence required to advance |
| --- | --- | --- |
| **M13 · Optional second screen** | Add a low-refresh status view with save time, temperatures when available, diagnostics and Save & Exit. Keep a single-screen fallback. | Toggle it during a session, sleep and wake, and disconnect a display. Compare frame times and power with it disabled. |
| **M14 · Odin 3 and portability** | Validate Android 15, Snapdragon 8 Elite, alternate GPU drivers, native library alignment, screen layouts and profile transfer. | Repeat the core launch, gameplay, backup and upgrade tests on an Odin 3. Keep results separate from Thor claims. |
| **M15 · Release candidate and 1.0** | Resolve critical defects, review the distribution terms of every shipped component, include corresponding sources where applicable and finish the user guide. | Verify clean install and in-place upgrades, release certificate, checksums, restore drill, offline play and reproducible build inputs. Publish a signed APK only with matching test evidence and known limitations. |
| **M16 · Ongoing maintenance** | Track LocalExile and runtime updates as reviewed changes. Add regression cases for device failures. Keep compatibility notes, source archives and key recovery current. | Re-run the affected tests on each update and periodically rehearse recovery. Explicitly qualify each new client build. |

M13 and M14 can ship separately. They do not block a qualified single-screen Thor release. Mods, extra leagues and expanded companion tools can be evaluated after the core workflow is stable. An exact suspended map or restoration of ground loot would require additional server work.

## Release records

Every preview should identify its application ID, versionCode, signing fingerprint, source commit, runtime checksums, supported clients, migration behavior and observed device results. Keep untested features separate from verified changes. Publish no retail files, credentials, personal logs, private signing data or player profiles. [Signing procedure](docs/SIGNING.md)
