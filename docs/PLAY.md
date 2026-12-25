# Play on the Thor · 0.3.0

Choose the folder with your Path of Exile client. The app prepares it right where it is, starts the servers on the Thor and opens the game in Winlator.

**The real game has not run this way yet.** The whole path passed with stand-ins for the game and for Winlator, so your first start is the real test. Keep the [diagnostics](#if-something-goes-wrong) of it, whether it works or not.

You need:

- a client of version **3.29.3c** or 3.29.3d, standalone or Steam, on internal storage or on the memory card. It needs a folder of its own, because Android does not let apps choose Download itself or the top of a card
- **3 GB** free on internal storage, and **200 MB** beside the game

**Never start PathOfExile.exe from that folder.** It would update the game past the version that the server runs. The app then refuses the folder.

## Set it up once

1. **App.** Uninstall an older **Exile4Android test** app. Every test build has its own one-time signature, so Android refuses to install one over another. Then install the APK from the [0.3.0 test release](https://github.com/Russianranger/Exile4Android/releases/tag/test-0.3.0). The signed 0.1.2 app can stay.
2. **Local server.** Open **Setup** and download it, 335 MB. If you still have `exile-server-arm64.zip`, choose **Import ZIP** instead.
3. **Game folder.** Press **Choose folder**. Android first asks you to allow access to all files. Choose the folder that holds PathOfExile.exe, and the app names the version it found. Then press **Prepare**. It lists what it changes and asks for the name and password of a new local account. Reading the game data takes a few minutes on a PC, so expect longer here. Leave the memory card in until it is done. If **Prepare** or **Undo** ever gets cut off, just run it again.
4. **Winlator.** Install it from [its releases](https://github.com/StevenMXZ/Winlator-Ludashi/releases), open it once and let it finish. Under **Containers**, add one with these settings and leave the others alone:

   | Setting | Choose |
   | --- | --- |
   | Wine Version | `proton-9.0-arm64ec`. The other one, `x86_64`, is slower |
   | Screen Size | `1280x720` |
   | DX Wrapper | `DXVK+VKD3D`. Its gear opens the DXVK version: take one with `arm64ec` in its name |
   | Show FPS | Tick it |
   | Drives | Add one only if the app's Winlator card asks for it. **Copy path** on that card copies the path to paste |

   Names can differ a little between Winlator versions.

5. **Play.** The servers start, which took about 10 seconds on GitHub's ARM64 machine, and then the game opens on the top screen.

## Log in, play, stop

- **First login.** The game asks for an email. Type your account name there. Click into the password field, type the password and click **Log In**. Android's **Back** opens Winlator's menu, which has a **Keyboard**. With **Save Login Details** ticked you do this only once. The game still lists its usual servers, such as Frankfurt or Texas. They all lead to your Thor now, so any of them will do. If you forget the password, press **Prepare again** and type a new one.
- **Stop.** Quit in the game's own menu, or press Back and choose **Exit** in Winlator. Return to Exile4Android and press **Save and stop**. Wait for **Progress saved. Servers stopped**.
- **Your characters** are copied into the game folder after every session, under `LocalExile/saves`. The last five copies stay, even when you uninstall the app. **Backups** can go back to one of them, and a new installation picks up the newest by itself. Before you uninstall the app, look there: the newest copy should be from your last session. If it is not, press **Copy now**.

## Frame rate and power

The app gives every new Winlator container these game settings once: DirectX 11, low details, 1280 × 720 and at most 30 FPS. The limit saves the most power. What you change later in the game's own menu stays. **Play → Game settings → Apply again** brings the first settings back.

Change one thing at a time. Play the same area for five minutes each time, and note the frame rate, the temperature and the battery.

1. **Play → Game settings → Change** switches to Vulkan. That leaves out one translation step, so it may need less power. Each renderer keeps settings, keys and a saved login of its own, so you log in once more after the first switch.
2. If 30 FPS holds with room to spare, raise details in the game's menu, or set the container to `1920x1080`.

After each session **Diagnostics** shows what the servers cost: processor time, memory and how long they ran.

## If something goes wrong

Open **Diagnostics → Export diagnostics** before you try again. The ZIP holds the logs of the servers, of the game and of its graphics layer. It names your folders, account and characters, but no password. Read it before you post it publicly.

| You see | Try |
| --- | --- |
| Winlator closes at once | The container has another number. Change it under **Setup → Winlator** |
| Winlator opens, but not the game | The drive is missing or its path is wrong. The app's Winlator card shows both |
| A black picture, or the game closes again | **Play → Game settings → Change**, then start again |
| Neither renderer works | In Winlator's own **Settings** tick **Enable Wine debug**, start once more and export the diagnostics, which then include Winlator's log. Switch it off again afterwards, because it costs speed |
| **This is another version of the game** | The folder does not hold 3.29.3c or 3.29.3d |
| **Port … is in use** | Close the app that uses it, or restart the Thor |
| A test or the servers fail in fast mode | **Setup → Runtime speed → Compatibility** |

## What changes in your folder

- **Game.exe** and **Game.patched.exe**, two copies of the game program, 159 MB together
- the login list inside **Content.ggpk**, or **gateway_list.txt** in a Steam copy, points at the Thor. That is one place of a few kilobytes, and the original is kept
- if **Content.ggpk** has no checksum of its own, the server fills it in, 32 bytes. Without one the game would try to update itself
- a folder **LocalExile** with the original list, the start files for Winlator and the copies of your characters

**Setup → Game folder → Undo** puts the original list back, byte for byte, and deletes the two copies. Your characters stay. If this copy of the game was already prepared by LocalExile on another computer, its original list is not known here. Undo then says so and leaves the list as it came.
