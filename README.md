# SBA Camera Remote

A phone app that starts and stops several action cameras at once over Bluetooth (GoPro, DJI Osmo Action and Insta360), built for filming motorcycle trips for the **Scottish Biker Abroad** YouTube channel.

One big, glove-friendly record button starts every connected camera together. Each camera's card shows its battery, free SD space and recording time. The app can also sync the cameras' clocks, so footage from different cameras lines up in the edit.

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
| Insta360 X3 | Experimental | Start/stop only, no status. Untested |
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
| X3 doesn't respond | Expected for now. The X3 support is experimental (see below). |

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
| `index.html` | The whole app: layout, styles and Bluetooth code |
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

Then let us know how it went, either by [opening an issue](https://github.com/garyknight1965/sba-camera-remote/issues) on this repository or by leaving a comment on the **Scottish Biker Abroad** YouTube channel. Please include:
- your camera model and phone model
- what worked, and what didn't
- if it failed, the full red message under **+ Add camera** (it starts with "… failed while"), or a screenshot

---

## Known limitations

- Android + Chrome only, because of Web Bluetooth.
- The Insta360 X3 is experimental. A web app can't act as the X3's own Bluetooth remote, which is the one method confirmed to work with it. Reliable X3 control may need a native Android app or a small ESP32 handlebar button.
- No live preview or footage download. Those need Wi-Fi, which web apps can't control.
- The HERO8 isn't supported by GoPro's Bluetooth API.

---

## Android app: SBA Cam GPS (test version)

A separate Android app on the `android-app` branch. It works with the screen off and logs GPS. Get the APK from **Releases** (`android-v…`).

- **Cameras:** GoPro, DJI Osmo Action 4 / 5 Pro / 6 and Osmo 360 (untested on a real DJI camera), Insta360 X3 (start and stop only).
- **Spoken warnings:** a camera stopped or didn't start, lost connection, low battery, full card, heat, GPS lost, and forgetting to record or to stop.
- **X3 battery reminder:** counts filming time, because the X3 doesn't report its battery.
- **Settings screen:** the main screen only has what you need on a ride. Adding, renaming and pairing cameras, clocks, warnings and the log are under Settings.
- **Battery check at REC:** says which GoPro or DJI camera has 30% or less when you press REC.
- **Missed STOP:** if a camera has lost its connection when you press STOP, the app says so, and sends STOP again once the camera is back.
- **GOOD BIT:** tags the moment in the GoPros that are recording and in the GPX.
- **Close other camera apps:** opens the Force stop screen for Quik, Mimo or Insta360. Android doesn't let an app close another one by itself.
- **Updates:** from 0.4 on, all versions are signed with the same key, so they install over each other. The key is in a draft release called "Signing key - keep this". Don't publish or delete it.
- **Contact:** Scottishbikerabroad@gmail.com
