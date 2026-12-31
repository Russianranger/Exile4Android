# Play on the Thor · 0.9.0

Choose the folder with your Path of Exile client, or the ZIP file that it is still in. The app prepares it right where it is, starts the servers on the Thor and opens the game in Winlator. When you close the game, the servers save and stop by themselves.

**The real game has not run this way yet.** Everything around it has: this app, the real servers and the real Winlator 5.1 went through the steps of this page on Android 13 with an ARM64 processor. A small program stood in for the game, and there was no Adreno graphics chip. So your first start is the real test. Begin with a character that you can lose, and with a copy of your client if you have the space for one. Keep the [diagnostics](#if-something-goes-wrong) of it, whether it works or not. Whether the Thor reaches 30 FPS is open too, but there is a [first estimate](#will-it-reach-30-fps).

You need:

- a client of version **3.29.3c** or 3.29.3d, standalone or Steam, on internal storage or on the memory card. It needs a folder of its own, because Android does not let apps choose Download itself or the top of a card. A ZIP file with the client in it will do as well
- **3 GB** free on internal storage, and **500 MB** beside the game. A game from a ZIP file also needs the room to unpack it. The app says how much that is

**Never start PathOfExile.exe from that folder.** It would update the game past the version that the server runs. The app then refuses the folder.

## Set it up once

1. **App.** Install the APK from the [0.9.0 test release](https://github.com/Russianranger/Exile4Android/releases/tag/test-0.9.0). From 0.6.0 on every version [installs over the one before](#update-the-app). The signed 0.1.2 app can stay.

   An **Exile4Android test** app of version 0.5.1 or older has another signature and has to be uninstalled, this one last time. If you have played with it, save your characters **before** that: open **Backups**, press **Copy now** and look whether the newest copy is from today. Then copy the folder `LocalExile/saves` from your game folder to another place too, with a file manager. Uninstalling deletes everything that the app itself holds.
2. **Local server.** Open **Setup** and download it, 338 MB. It is new in 0.9.0, so an `exile-server-arm64.zip` from an older version does not fit any more.
3. **Game folder.** Press **Choose folder**. Android first asks you to allow access to all files. Choose the folder that holds PathOfExile.exe, and the app names the version it found. This only reads. Then press **Prepare**. It lists what it changes and asks for the name and password of a new local account.

   **Is your game still in a ZIP file?** Then press **Unpack a ZIP** instead, and choose the file in the system's file picker, which begins on the memory card. The app finds the game in it, wherever it is in there, and says how much room it needs. It suggests **Download** on the internal storage: the game loads faster from there than from a card, and Winlator finds it without any more settings. **Other place** offers the card and any other folder. Then press **Unpack**.

   The program of the game comes first, and its version is checked before the rest follows. So the wrong ZIP costs you seconds, and not an hour. You can cancel at any time. **Go on** continues where it was, also in the middle of the large archive and after a restart. Until everything is there the folder is called **Path of Exile (unpacking)**. When the Thor gets too warm, the app waits until it has cooled down. The ZIP stays as it is. After that comes **Prepare**, as for any folder.

   If LocalExile on a PC has used this folder before, there are two files with the same names as ours, **Game.exe** and **Game.patched.exe**. The app puts them aside and brings them back with **Undo**.

   Reading the game data is the longest part. LocalExile's own guide says a few minutes on a PC. [Cool mode](#heat-and-power) is on at first and does it on the small processor cores, so expect longer here. Nobody has timed it on the Thor yet. The screen may go dark. Leave the memory card in until it is done. If the Thor gets too hot, the app stops and says so. The data has to be read only once: a copy stays in your game folder, and later versions of the app use it. If **Prepare** or **Undo** ever gets cut off, just run it again.
4. **Winlator.** Install [Winlator Ludashi 5.1](https://github.com/StevenMXZ/Winlator-Ludashi/releases/tag/5.1) from the file **bionic-vanilla.apk**, 603 MB. The file **bionic-ludashi.apk** calls itself a benchmark, for which some devices switch to full power. Other variants from version 4.1 on should work too, but only this one is tested.

   If Android refuses to install it because of a conflict, you have an older one with another signature. It has to be uninstalled first, and its containers go with it.

   Open it, press **Continue** on each page, which keeps **Proton 11**, and then **Grant permissions**. Allow it to access all files, or it cannot see your game. When it lists **Container-1**, it is ready.

   One change there saves power: tap the pencil of **Container-1**, then **Compatibility → DXVK Version**, scroll down and tap **2.4.1-arm64ec-gplasync**. Winlator downloads it and uses it from then on. If the list only has 2.3.1 and 1.10.3, close it and open it again, because the rest comes over the network. This is the layer for DirectX 11, which the app uses at first. The versions that come with Winlator have to be translated, like the game itself.

   And one that lets this app measure the frame rate: open Winlator's **Settings**, go to **Logs** and switch on **Enable Wine debug**. The app asks Wine for little else, so its games lose no speed by that. If you ever start another game from Winlator itself, switch it off for that one.

   If the app's Winlator card asks for a drive, for example for a memory card, you find that behind the same pencil under **Storage → Add drive**. **Copy path** on the card copies the path to paste there.

   Then press **Test** on the app's Winlator card. Winlator opens for less than a minute with a golden bar that moves and a short tone. Use the left stick and press a button: that moves the bar and changes its color. Meanwhile it opens the whole archive of the game and calls this app over the network, as the game will do with the servers. After twelve seconds the bar goes on in steps, while the test measures how fast the Thor does the kind of work that a game has. Then the app comes back by itself. The card names your graphics chip, the pictures per second and what else it found, or what to try if something failed or was not tested, and gives a first estimate for the game. If it does not come back within two minutes, press Android's **Back** and then the red button. The game does not run, so the Thor hardly warms up.

5. **Play.** The servers start, which took about 10 seconds on GitHub's ARM64 machine, and then the game opens on the top screen.

## Log in, play, stop

- **First login.** The game asks for an email. Type your account name there. Click into the password field, type the password and click **Log In**. Android's **Back** opens Winlator's menu. There the mouse symbol leads to **Show Keyboard**, further down. With **Save Login Details** ticked you do this only once. The game still lists its usual servers, such as Frankfurt or Texas. They all lead to your Thor now, so any of them will do. If you forget the password, press **Prepare again** and type a new one.
- **Stop.** Quit in the game's own menu. Winlator closes, this app comes back, and a few seconds later the servers have saved and stopped. A notification says so too. You can also pull down the notifications during the game and press **Save and stop**, which closes the game first. The red button in Winlator's menu ends the game at once, and the servers save then as well.
- **Close the lid** for a short break. The game pauses, and the app keeps the Thor awake until it sees that the server has saved once more. That usually takes less than 20 seconds. If saving fails, the server tries again, and after 90 seconds the Thor may sleep all the same. So this is no promise. The session's line under **Diagnostics** says whether it has worked. Open the lid and play on.
- **Before a longer break** press **Save and stop**, or quit the game. Only then the server confirms that everything is saved. Nobody has seen yet how well the Thor sleeps with the game open. The app measures it, and says so after the session if the Thor stayed awake. If the game stands still for half an hour while the Thor is awake, the app saves and ends the session.

## Your characters

After every session a copy of your account and your characters goes into the game folder, under `LocalExile/saves`. The last five stay there, even when you uninstall the app, and a new installation picks up the newest one that works.

- **Only a good copy counts.** The servers' own database program reads every new copy. If your characters' database is ever damaged, its copy gets another name, `damaged-…`, and pushes out none of the good ones. The app then tells you to go back to a copy instead of starting the game.
- **Go back to a copy** is under **Backups**. The copy is checked first, and the present state gets a copy as well. If the power goes out in the middle, you have either the old state or the new one, and the app completes the rest at its next start.
- **Save elsewhere** puts the newest copy wherever Android's file picker leads: a memory card, a USB stick, a cloud drive. The app reads it again from there, and says if that is the same storage as the game's. Do this now and then, because the five copies are gone when the storage with your game is. **Use a saved file** goes back to such a copy, also in a new installation.
- **Before you uninstall the app,** look there: the newest copy should be from your last session. If it is not, press **Copy now**.

## Heat and power

The app starts the game with low details, 1280 × 720 and at most 30 FPS. The limit saves the most power. **Setup → Heat and power** has the rest:

- **Heat guard.** At 43 °C battery temperature a warning appears over the game. At 47 °C, or when Android itself calls the heat critical, the app closes the game and saves. While the Thor is that hot, **Play** refuses to start. Some devices also let apps read the processor's own sensors. There 95 and 105 °C count as well, and the **Play** page shows the processor. If it shows only the battery, be careful without a working fan: the battery warms up slowly, and the processor gets hot much sooner.
- **Cool mode** keeps the servers on the three small cores and gives them more only while they need it. Unpacking and preparing the game stay on them all the time. The game itself stays off the single fastest core, which needs the most power of all. If the game stutters, try full speed.
- **Fast translation** leaves out some of the care with which the game's Windows program is translated. The game may crash with it, and it saves little: up to 4 % in a test on a processor with the same kind of cores. The Winlator test shows what it brings on yours.

The Thor has settings of its own. The button below the lower screen opens them: choose the lowest performance mode that holds 30 FPS, and 60 Hz for the top screen. Holding that button turns the lower screen off.

Winlator's overlay shows frame rate, load, power and temperature during the game. Its menu switches it off. On this app's **Play** page the button **Lower screen** moves the app down there, where it shows frame rate, power and heat while you play. Watts are only right while the Thor is not charging.

### Find the best settings

Change one thing at a time, and play the same area for five minutes each time. **Diagnostics → Game sessions** then compares frame rate, watts, temperatures and load. The frame rate counts only while a character is in the world. "30 FPS, slowest 5 %: 22" means that half of the time it was 30 or more, and that for a twentieth of the time it was 22 or less. That is no worst case. When a picture stands still for a second or more, it counts apart, and loading another area counts there as well. With **Note about the last one** you can add what you saw. The table is `LocalExile/sessions.csv` in your game folder. It also has the resolution, both frame limits and how each session ended.

1. The settings as they come: DirectX 11, cool mode, 30 FPS
2. **Play → Game settings → Change** switches to Vulkan. That leaves out one translation step, so it may need less power. Each renderer keeps settings, keys and a saved login of its own, so you log in once more
3. Full speed instead of cool mode, if the game stutters or the table says that the server was late
4. Fast translation
5. If 30 FPS holds with room to spare: more details in the game's menu, `1920x1080` in the container, or a higher frame limit

There are two limits, and the lower one counts: the one on the **Play** page, which Winlator keeps, and the one in the game's own menu under **Graphics**. The game starts with the one from the **Play** page. If you raise that later, raise the game's own too. The **Play** page says when that one is lower.

What you change in the game's own menu stays. **Play → Game settings → Apply again** brings the first settings back.

### Will it reach 30 FPS?

In the campaign it looks possible, in the endgame's big fights it does not. That is an estimate, because nobody has run the game on the Thor yet:

- GitHub has ARM64 machines with processor cores of the same family as the Thor's middle ones. There the Winlator test ran in the real Winlator. One core did 80 to 93 % of what we expect from a core of the Steam Deck, depending on the machine.
- The Thor's middle cores run at four fifths of that clock, with less memory of their own. So expect **about 60 to 75 % of a Steam Deck core in cool mode**. The single fastest core, which full speed adds, should come close to a whole one.
- On the Steam Deck [one player](https://protondb.com/users/141796731) had 45 to 60 FPS outside the high endgame, with the lowest details as here. That would be 27 to 45 on the Thor in cool mode.
- In maps the Steam Deck struggles too. [Another player](https://www.pathofexile.com/forum/view-thread/3527840) saw it fall to almost single digits there when many monsters came at once.
- The only [report](https://www.emuready.com/listings/01c7d223-8b01-4689-a2aa-b758fe43a366) of this game on Android that we know is from a phone with a Snapdragon 8 Elite, which is clearly faster than the Thor: 15 to 45 FPS at 800 × 600, called playable, with other software around it.

Your own Winlator test replaces the first two points with numbers of your Thor, and it says whether the graphics chip is strong enough. The game itself has the last word.

### If it stays below 30 FPS

After such a session the **Play** page says what held the game back, as far as the numbers show it. Most likely that is the processor, because every step of the game has to be translated for it:

1. **Setup → Heat and power → Use full speed**
2. Vulkan instead of DirectX 11. That may take some work off the processor
3. **Fast translation**, on the card of the first one. It brings little

If it is the graphics chip, try the other renderer or a lower resolution in the game's menu.

## Update the app

Install the APK of a newer test release over the old one. Everything stays: the servers, your game folder, your account and your characters. Before a version comes out, a test installs it over the last one and plays with what was there. Close the game before you do it.

Some versions bring newer servers. Then the **Play** page says so. Download them under **Setup** and press **Prepare** once more. That usually goes faster than the first time, because the data of the game has been read already.

If Android says that the app conflicts with another package, the installed one is 0.5.1 or older, or not from this project's release page. Save your characters first, as in [step 1](#set-it-up-once), and only then uninstall it. A new installation picks up the newest copy by itself.

## If something goes wrong

Open **Diagnostics → Export diagnostics** before you try again. The ZIP holds the logs of the servers, of the game and of its graphics layer. It names your folders, account and characters, but no password. Read it before you post it publicly.

If something in the world of the game is wrong, for example a gate that stays shut, stand next to it and type `/bug` and a few words into the chat, such as `/bug the gate stays shut`. **Enter** opens the chat, and the keyboard is in Winlator's menu, as for the login. The game server then writes down where you are, what your character looks like and what it has sent last. This stays on the Thor. **Export diagnostics** includes it. Without this app the server would offer to send it to the makers of LocalExile over the internet, and here that is switched off.

| You see | Try |
| --- | --- |
| The Winlator test fails | The card says at which step, and what to try. The game would fail there too |
| Winlator closes at once | The container has another number. Change it under **Setup → Winlator**. If Winlator says that the container is busy, close Winlator completely and start again |
| Winlator opens, but not the game | The drive is missing or its path is wrong. The app's Winlator card shows both |
| A black picture, or the game closes again | **Play → Game settings → Change**, then start again |
| Neither renderer works | Check that **Enable Wine debug** is on in Winlator's **Settings**, start once more and export the diagnostics, which then include Winlator's log |
| Winlator stays open after the game, with nothing but a desktop | Press Android's **Back** and the red button. The servers have saved already. The diagnostics name the program that kept it open |
| The app says that the Thor stayed awake with a closed lid | Quit the game before longer breaks. Or try the other way for sound in Winlator: the pencil of **Container-1**, the gear beside **Audio Driver**, then **OpenSL ES** |
| No frame rate on the **Play** page after a session | **Enable Wine debug** is off in Winlator's **Settings**, or your character was in the world for less than half a minute |
| The world runs in slow motion or jumps | **Setup → Heat and power → Use full speed** |
| **This is another version of the game** | The folder or the ZIP file does not hold 3.29.3c or 3.29.3d |
| **This is a RAR archive**, **… packed with …** or **… has a password** | The app opens ZIP files as Windows, 7-Zip, WinRAR and others usually make them, and no other kind. Unpack it with a file manager, and use **Choose folder** |
| **The end of this ZIP is missing** | The file is not complete, or only one part of several. Copy or download it again |
| **… does not have the checksum that the ZIP gives** | Press **Go on** once more, because a memory card can be read wrongly. If it stops at the same file again, the ZIP is damaged |
| **This game is not completely unpacked** | You chose the unfinished folder. Let the app finish it, under **Setup** |
| **… is not the same as when the folder was prepared**, or **The login list … does not lead to this device any more** | Something has changed the game since. The app looks before every start. Press **Prepare** once more. If the game has updated itself, the app says so then |
| **The database of your characters is damaged** | **Backups → Go back to a copy**. The damaged state is kept as `damaged-…` in `LocalExile/saves`. If none of them works, **Play** starts with what is left. To begin anew, delete the app's storage in Android's settings and set it up again |
| **The copy could not be checked** | The local server is missing, or does not run. Look under **Setup**, and run its test |
| **Port … is in use** | Close the app that uses it, or restart the Thor |
| A test or the servers fail in fast mode | **Setup → Runtime speed → Compatibility** |

## What changes in your folder

- **Game.exe** and **Game.patched.exe**, two copies of the game program, 159 MB together
- the login list inside **Content.ggpk**, or **gateway_list.txt** in a Steam copy, points at the Thor. That is one place of a few kilobytes, and the original is kept
- if **Content.ggpk** has no checksum of its own, the server fills it in, 32 bytes. Without one the game would try to update itself
- a folder **LocalExile** with the original list, the start files for Winlator, the copies of your characters, the table of your sessions, and in **extracted** the data read from the game, about 120 MB. **made.txt** there lists the two copies with their checksums. If files with the names of the two copies were there before, they are in **kept**

One of the start files is **watch.exe**, a small program of this project. It runs beside the game inside Winlator and tells the app that the game runs, what it costs and how it ended. The game does not need it.

**Setup → Game folder → Undo** puts the original list back, byte for byte, and deletes the two copies, the game data and the start files. It deletes only what this app has made and nobody has changed since, and says what stays. Files that it had put aside come back. The copies of your characters and the table of your sessions stay. If this copy of the game was already prepared by LocalExile on another computer, its original list is not known here. Undo then says so and leaves the list as it came.
