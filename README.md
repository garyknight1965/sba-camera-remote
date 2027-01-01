# SBA Camera Remote

A phone app that starts and stops several action cameras at once over Bluetooth (GoPro, DJI Osmo Action and Insta360), built for filming motorcycle trips for the **Scottish Biker Abroad** YouTube channel.

One big, glove-friendly record button starts every connected camera together. Each camera's card shows its battery, free SD space and recording time. The app can also sync the cameras' clocks, so footage from different cameras lines up in the edit.

There are two versions:

| | Web app | Android app (test version) |
|---|---|---|
| **Get it** | [Open it in Chrome](https://garyknight1965.github.io/sba-camera-remote/) | [Download the APK](https://github.com/garyknight1965/sba-camera-remote/releases/download/android-v0.19/SBA-Cam-GPS-0.19.apk) |
| **Cameras** | GoPro, DJI Osmo Action, Insta360 X3 | GoPro, Insta360 X3, DJI Osmo Action (untested) |
| **Phone screen** | Has to stay on | Can be off |
| **Records the phone's GPS** | No | Yes, as a GPX file |
| **Spoken warnings in your headset** | Yes, while the page is open on screen | Yes |

The [Android app](#android-app-sba-cam-gps) has its own section below. Everything else on this page is about the web app.

---

## Android app: SBA Cam GPS

This app starts and stops the cameras with one button and records the ride's GPS track on the phone. It keeps working with the screen off.

**This is a test version (0.19).** Start and stop have been used on a real ride with two GoPros and an Insta360 X3. Check that your cameras are recording before you rely on it.

### Install it

You need Android 10 or newer.

1. On your phone, download **[SBA-Cam-GPS-0.19.apk](https://github.com/garyknight1965/sba-camera-remote/releases/download/android-v0.19/SBA-Cam-GPS-0.19.apk)**. Look on the [Releases page](https://github.com/garyknight1965/sba-camera-remote/releases) for newer versions.
2. Tap the downloaded file. If Android blocks it, tap **Settings** and turn on **Allow from this source**. Play Protect may also warn you, because the app isn't from the Play Store.
3. Open the app and allow **precise location**, **nearby devices** (Bluetooth) and **notifications**.
4. Tap **Let it run with the screen off**, then choose **Battery → Unrestricted**.

**Updating:** the app looks for a new version when you open it, or tap **Settings → Check for updates**. End your ride first so the GPX is saved, then download and open the file. It installs over 0.4 or newer. Coming from 0.3 or older, uninstall that one first, just this once, and add your cameras again. GPX files already saved in Downloads stay on the phone.

### Use it

Close the web app, GoPro Quik, DJI Mimo and the Insta360 app first. Each camera only takes one Bluetooth controller at a time. **Settings → Close other camera apps** takes you to the right screen.

1. Tap **+ Add camera** and choose your camera. Once you have one, the button is under **Settings**. The first time with a GoPro, put it in pairing mode: **Preferences → Connections → Connect Device → GoPro Quik App**. With a DJI, switch on Wireless Connection and tap **Allow** on the camera.
2. Before you ride, tap **Settings → Set camera clocks to GPS time** so the GoPro footage lines up in the edit. If the phone has no GPS fix yet, it uses the phone's own time. Or let the app do it: see [Clocks that set themselves](#clocks-that-set-themselves).
3. Tap **Pre-ride check**. It says and shows each camera's battery, how much filming time is left on the card, which cameras aren't connected, and whether GPS is ready. It only gives the X3's battery and free card space when **Settings → Read the X3's battery and status** is on. Otherwise check those yourself.
4. Tap **REC**. Every connected camera starts, and so does the GPS track. You can now lock the phone. Tap **GOOD BIT** to tag a moment in the GoPros and in the GPX. **REC**, **GOOD BIT** and **End ride** are also in the notification.
5. When you're finished, stop the cameras and tap **End ride and save GPX**. Ending the ride doesn't stop the cameras.
6. Tap **Close app**. Ending the ride already switches off GPS and lets go of the cameras, and they stay off when you open the app to share your ride. Tap **START** to connect again.

Without a ride running, the app also closes when you swipe it away, or by itself 15 minutes after it leaves the screen. A running ride goes on until you end it.

With no cameras added, **REC** records GPS only.

The main screen only has what you need on a ride. Renaming, pairing and forgetting cameras, clocks, warnings and the camera log are under **Settings**.

### Handlebar button

A small Bluetooth button works the cameras with your gloves on and the phone's screen off. **One press** is REC or STOP, **two presses** is GOOD BIT, and a **long press** tells you what each camera is doing. You need a button that uses [BTHome](https://bthome.io), such as a Shelly BLU Button, with encryption switched off. Selfie and music remotes don't work. Tap **Settings → Handlebar button → Set up** and press the button. Not yet tried with a real button.

### Start by itself

**Settings → Start by itself when I ride off** starts the cameras once you're moving. It's off until you switch it on. You choose the speed, how long you have to ride that fast, and how long you have to stand still before it may start again after a STOP. Open the app before you set off. It never stops the cameras. Not yet tried on a real ride.

### Android Auto

The app has an Android Auto screen with **Record**, **Good bit** and up to four cameras. **You won't see it on your bike or in your car yet:** Android Auto only accepts this kind of app when it's installed from Google Play, and SBA Cam isn't there yet.

### Erase an SD card

**Settings → Erase SD card** formats the card in a GoPro HERO9 to HERO13. **It deletes everything on the card for good, so copy your footage first.** You have to confirm twice, and the button is hidden during a ride and while the camera records. The HERO (4K), X3 and DJI cameras have to be formatted on the camera itself. Not yet tried on a real camera, so try it first with a card that has nothing you need on it.

### What you hear in your headset

The app says these out loud, and your music goes quieter for a moment. You can switch them off under **Settings → Spoken warnings**.

- **It worked:** after **REC** and **STOP**, how many cameras really started or stopped. For the X3 that needs **Read the X3's battery and status** under Settings. With that off, you only hear that the command was sent.
- A camera stopped by itself, didn't start, or lost its connection.
- **Battery:** at 20% and 10%, and at 30% or less when you press **REC**.
- **Missing camera:** one of your cameras isn't connected when you press **REC**. Each is named once per ride.
- **Late camera:** a camera connected while the others were already recording, and isn't recording itself.
- **Missed STOP:** a camera had lost its connection when you pressed **STOP**. The app sends STOP again once the camera is back. Not yet tried on real cameras.
- The card is nearly full, a camera is running hot, or GPS is lost.
- You're riding and nothing is recording, or you've been stopped for 10 minutes with a camera still recording.
- **X3 battery:** the same battery warnings when **Read the X3's battery and status** is on. Otherwise a reminder after 45 minutes of filming. You can change the time.

### Clocks that set themselves

Switch on **Settings → Set GoPro clocks by itself when they connect**. When a GoPro connects and the phone has GPS, the app checks the camera's clock and sets it to GPS time if it's half a second or more off. It's off until you switch it on. It never starts setting a clock while a camera is filming, but waits until they have all stopped. The X3 and DJI cameras can't have their clocks set from the app. Not yet tried on a real camera.

### New in 0.19

With **Settings → Read the X3's battery and status** on, the app goes by what the X3 says it's doing:

- **Pressing record on the X3 itself starts the other cameras too**, usually within about two seconds. It also starts the GPS log.
- **You hear whether the X3 really started or stopped**, and get a warning if it doesn't start or stops by itself.
- **After a dropout or a new battery** the app asks the X3 whether it's filming. If it isn't and the others are, the app starts it. An X3 that you stopped in the app stays off.

With that setting off, the X3 works as before. These three haven't been tried on a real X3 yet.

In both cases, the app now asks Android for GPS again when it hears nothing for 20 seconds.

### New in 0.16 to 0.18, still being tested

These are under **Settings → New, still being tested**. Each has its own switch and is off until you switch it on.

- **Switch the GoPros off when I end a ride.** A GoPro that is still recording stays on. Tapping **START** afterwards wakes them up again. The X3 and DJI cameras have to be switched off by hand.
- **Beep button to find a GoPro.** Adds **Beep** to each connected GoPro under Settings. It beeps for 20 seconds, and not while it's recording.
- **Wake button for the X3.** Adds **Wake** to the X3's card when it isn't connected. Waking by Bluetooth has to be switched on in the camera.
- **Read the X3's battery and status.** Shows its battery, card space and whether it's filming. The app uses the battery and card space for the pre-ride check and the battery warnings. Reading them works on a real X3. The spoken warnings haven't been tried on one yet.
- **Send the phone's GPS to the X3.** While the X3 films, the app sends it your position once a second, so Insta360 Studio may be able to show your speed and route. Switch it on before you connect the X3. If it works, your video files also hold where you rode, including your home.

The X3 functions use commands that Insta360 hasn't published. In a short test at home, a real X3 confirmed that it was filming and accepted the phone's GPS. Whether that GPS ends up in the video hasn't been checked. The GoPro functions and the Wake button haven't been tried on real cameras yet, so test them at home first.

### New in 0.14

- **Start one camera and they all start.** Press record on a GoPro, or tap **Record** on any camera in the app, and the other connected cameras start too. The X3 follows too. Its own button only sets the others off when **Read the X3's battery and status** is on. It only starts cameras: when one stops, the others keep filming. You can switch it off in **Settings**.
- **A GoPro that connects while the others are filming starts by itself**, for example after a battery change. One that you stopped in the app stays off.
- **X3 after a battery change:** one tap on **Record** starts it again, and the app asks you to check its screen. With **Read the X3's battery and status** on, the app does this by itself.
- **An alert if Android shuts the app down during a ride**, spoken and as a notification. It took about five minutes in the emulator test. Opening the app saves the ride up to then.

These have been tested in an emulator and with simulated cameras, not yet with real ones.

### What works

| Camera | What works |
|---|---|
| GoPro HERO13 Black and HERO (4K) | Record/stop, battery, SD space, video time left, overheating warning, HiLight, clock check and set. Some readouts may be missing on the HERO |
| GoPro HERO9–HERO12 | Should work the same way. Untested |
| Insta360 X3 | Start/stop. Battery, card space and whether it's filming when you switch that on in Settings |
| DJI Osmo Action 4 / 5 Pro / 6 and Osmo 360 | Record/stop, battery, SD space, recording time left, overheating warning. Untested on a real DJI camera |
| GoPro HERO8 and older | Not supported |

### Your GPS files

- GPS is recorded about once a second, from the first **REC** until you end the ride.
- The GPX file is saved in **Downloads/SBA Cam** on the phone. It also marks when each camera started and stopped, and your GOOD BITs.
- The app only goes online to ask GitHub whether there's a new version. It doesn't upload your rides or cameras. **Share last GPX** sends the file only where you choose. For older rides, use **Settings → Share an older ride**.
- A GPX file shows where you started and finished. **Trim and share** makes a copy without everything within 500 m of those two places, and keeps your full ride on the phone. That makes your home harder to find, not impossible, especially if you publish many rides.
- [`tools/gps_check.py`](https://github.com/garyknight1965/sba-camera-remote/blob/android-app/tools/gps_check.py) is a small Python script that compares the phone's track with a camera's GPX file.

The code is on the [`android-app` branch](https://github.com/garyknight1965/sba-camera-remote/tree/android-app). GitHub builds the APK from it, and tests it with the screen off before each release.

**Contact:** Scottishbikerabroad@gmail.com

---

# Web app

**Open the app:** https://garyknight1965.github.io/sba-camera-remote/

---

## Cameras

| Camera | Status | What works |
|---|---|---|
| GoPro HERO13 Black | Supported | Record/stop, battery, SD space, video time left, overheating warning, HiLight, clock read and set |
| GoPro HERO (4K) | Works, not officially supported | Record/stop and clock sync tested. Some readouts or HiLight may be missing |
| GoPro HERO9–HERO12 | Should work (official Open GoPro support) | Same as HERO13. Untested |
| DJI Osmo Action 4 / 5 Pro | Supported via DJI's published protocol (untested) | Record/stop, battery, SD space, recording time left, overheating warning. No HiLight or clock sync |
| DJI Osmo Action 6 / Osmo 360 | Should work (same DJI protocol) | Same as Action 4 / 5 Pro. Untested |
| Insta360 X3 | Experimental | Start/stop only, no status. Untested here, use the [Android app](#android-app-sba-cam-gps) instead |
| GoPro HERO8 and older | Not supported | Not covered by the Open GoPro Bluetooth API |

---

## Requirements

- **Android phone with Chrome.** The app uses Web Bluetooth, which Chrome supports. On a laptop, Chrome or Edge also work.
- **iPhone:** Safari has no Web Bluetooth. The free *Bluefy* browser app may work, but this is untested.
- Bluetooth switched on. Internet is only needed the first time you open the app and when you update it.

---

## Install on your phone

1. Open **https://garyknight1965.github.io/sba-camera-remote/** in Chrome.
2. Tap **⋮ → Install app** (on some phones it's **Add to Home screen**).
3. Open it from the home-screen icon, a red record button in a gold ring. It runs full screen, like a normal app.

Once installed, the app opens without a mobile signal.

### Make the app remember your cameras (one-time Chrome setting)

Chrome on Android forgets Bluetooth devices between visits unless you switch this on:

1. In Chrome, go to **chrome://flags**.
2. Search **Web Bluetooth** and set **"Use the new permissions backend for Web Bluetooth"** to **Enabled**.
3. Search **Experimental Web Platform features** and set it to **Enabled**. This lets saved cameras connect as soon as you switch them on.
4. Tap **Relaunch**.

If the line under **+ Add camera** says the browser can't remember cameras, these settings aren't on yet.

---

## First-time camera setup

**Before you start:** close the **GoPro Quik**, **DJI Mimo** and **Insta360** apps completely. Each camera only takes one Bluetooth controller at a time.

### GoPro

1. Switch the camera on.
2. Put it in pairing mode: swipe down → **Preferences → Connections → Connect Device → GoPro Quik App**.
3. In the app, tap **+ Add camera**, choose the GoPro, and accept the Android pairing request.

### DJI Osmo Action 4 / 5 Pro

1. On the camera, pull down the menu → **Settings → Wireless Connection** and make sure it's switched on. If it won't connect, reset the connection there.
2. Tap **+ Add camera** and choose the Osmo.
3. **First time only:** the camera shows a pop-up asking to allow the connection. Tap **Allow** on the camera within 30 seconds. After that it connects without asking.

### Insta360 X3 (experimental)

1. Switch the X3 on and make sure its Bluetooth is on.
2. Tap **+ Add camera** and choose the entry starting with **X3**.

After the first time, cameras are remembered and reconnect by themselves when you open the app.

---

## Using it

### Recording
- **Big REC button:** starts every connected camera. Tap again to stop them all. The phone vibrates to confirm.
- **Timer:** shows how long the cameras have been recording.
- **Record / Stop** on a camera's card controls that camera alone.
- **HiLight** (GoPro, while recording) tags the moment in the file so it's easy to find in the edit.

### Start one camera, start them all
Press record on a GoPro or DJI, or tap **Record** on any camera in the app, and the other connected cameras start too. A GoPro or DJI that connects while the others are filming also starts by itself, unless you stopped it in the app.

- The X3 follows, but its own button can't set the others off, because it doesn't report back.
- It only starts cameras. When one stops, the others keep filming.
- A camera has to be connected when you press its button.
- Untick **Start one camera, start them all** to switch this off.

### Pre-ride check, GOOD BIT and spoken warnings
- **Pre-ride check** says and shows each camera's battery, room on the card and connection. Check the X3 yourself.
- **GOOD BIT** appears while a GoPro is filming, and adds a HiLight tag to every GoPro that is recording.
- **Say warnings out loud** (ticked by default) tells you when the cameras have started or stopped, and when one stops by itself, loses its connection, runs hot, or is low on battery or card space. The page has to stay open on the screen.

These are new and have only been tested with simulated cameras, so try them at home first.

### Camera cards
Each card shows the connection status and, for GoPros, **battery %, SD card free space, video time left**, and a warning if the camera is running hot.
- **Disconnect:** drops the camera until you tap **Reconnect**.
- **Forget:** removes the camera and Chrome's saved permission for it.

### Clocks
Appears once a GoPro is connected. Use it before a ride so footage from different cameras lines up in DaVinci Resolve.
- **Reference camera:** pick the camera whose time you trust, usually the HERO13.
- **Sync others to reference:** the app watches the reference camera's clock tick over to the next second, then sets the other cameras on that boundary. They should end up within a fraction of a second of each other, not just to the nearest second.
- **Set all to phone time:** the same, using the phone's clock.
- **Check clocks:** shows each camera's time and how far it is from the phone.

Clocks can't be changed while a camera is recording.

### Staying connected
- **Keep screen on while cameras are connected** (ticked by default): Chrome drops Bluetooth when the screen locks, so the app keeps the screen awake while cameras are connected. Untick it to save battery.
- If a link goes quiet, the app drops it and reconnects automatically. When you switch back to the app, any dropped cameras reconnect.

---

## Troubleshooting

| What you see | What to do |
|---|---|
| "failed while connecting" or "did not answer within 15 seconds" | Close Quik/Insta360 apps. Check the camera is on and close by. For a first connection, put the GoPro in pairing mode. |
| Osmo: "the camera did not confirm in time" | Tap **Allow** on the camera's pop-up within 30 seconds. If no pop-up appears, go to Settings → Wireless Connection on the camera, reset the connection and try again. |
| Osmo: "the connection was rejected on the camera" | You tapped Reject, or the camera refused. Reset Wireless Connection on the camera and add it again. |
| "failed while opening the control channels" | Pairing didn't finish. In Android Bluetooth settings, **Forget** the camera, put the camera back in pairing mode, and add it again. |
| Camera says *connected* but the app doesn't | Switch the camera off and on. The app will pick it up again. |
| Cameras aren't remembered | Switch on the Chrome settings above, then add each camera once from the installed app (not a Claude or Drive link). |
| "Bluetooth is blocked in this view" | You're opening the page inside another app. Open the GitHub address in Chrome instead. |
| Clock sync "Could not set" a camera | The message in brackets shows the camera's error code. Some models don't accept time commands, and the GoPro Quik app can set their clock instead. |
| X3 doesn't respond | X3 support is experimental in the web app. Use the [Android app](#android-app-sba-cam-gps) instead. |

The line at the bottom of the app shows the build number. Check it to make sure you're on the latest version.

---

## Updating

The app is a single `index.html` in this repository. When it changes on the `main` branch, GitHub Pages publishes it within a minute or two. The installed app loads the new version the next time it opens with an internet connection.

---

## How it works

- **GoPro:** uses GoPro's official [Open GoPro Bluetooth API](https://gopro.github.io/OpenGoPro/ble). Commands go to the camera's control service (`0xFEA6`), and the camera sends live status updates back. A keep-alive is sent every 3 seconds so the camera doesn't sleep, and it also tells the app when a link has died.
- **DJI Osmo:** uses the protocol DJI publishes for its Osmo Action GPS remote ([dji-sdk/Osmo-GPS-Controller-Demo](https://github.com/dji-sdk/Osmo-GPS-Controller-Demo)): service `0xFFF0`, the app writes to `0xFFF5` and listens on `0xFFF4`. The app pairs as a remote, then sends record start/stop and receives status twice a second. DJI's protocol has no clock-setting command, so Osmos are left out of clock sync.
- **Insta360 X3:** Insta360 hasn't published a Bluetooth API. Start/stop uses commands that hobbyists worked out, so it may not work on every firmware.
- **Offline:** a small service worker (`sw.js`) keeps a copy of the app on the phone.

### Files

| File | Purpose |
|---|---|
| `index.html` | The whole web app: layout, styles and Bluetooth code |
| `manifest.webmanifest` | App name, colours and icons, for installing on the home screen |
| `sw.js` | Lets the installed app open without a signal |
| `icon-*.png` | App icons |

---

## Help test it

Some cameras in the table above haven't been tried on a real camera yet. In particular, **DJI Osmo Action 4 / 5 Pro** support is built from DJI's published protocol but untested.

If you have one of these cameras and an Android phone, you can test it in a couple of minutes. There's nothing to install:

1. Open **https://garyknight1965.github.io/sba-camera-remote/** in Chrome.
2. Follow the first-time setup for your camera above, then tap **+ Add camera**.
3. Try **Record** and **Stop**, and check that the battery and SD readouts look right.

Then let us know how it went, by [opening an issue](https://github.com/garyknight1965/sba-camera-remote/issues) on this repository by emailing Scottishbikerabroad@gmail.com, or by leaving a comment on the **Scottish Biker Abroad** YouTube channel. Please include:
- your camera model and phone model
- what worked, and what didn't
- if it failed, the full red message under **+ Add camera** (it starts with "… failed while"), or a screenshot

---

## Known limitations

- Android + Chrome only, because of Web Bluetooth.
- The Insta360 X3 is experimental. A web app can't act as the X3's own Bluetooth remote, which is the one method confirmed to work with it. The [Android app](#android-app-sba-cam-gps) can start and stop the X3.
- No live preview or footage download. Those need Wi-Fi, which web apps can't control.
- The HERO8 isn't supported by GoPro's Bluetooth API.
