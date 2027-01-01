## New in 0.20

- **Android Auto while you navigate.** SBA Cam now puts a card in Android Auto's notifications with **REC** or **STOP**, and **GOOD BIT** during a ride, so Maps can stay open. A camera warning also comes up over the map. Open SBA Cam first. You can switch this off under **Settings → New, still being tested**. It hasn't been tried on a real screen yet.
- **Shorter texts on the Android Auto screen**, so they fit, for example "2/2 ready".
- **Read the X3's battery and status is now on by default.** If you switched it off yourself, it stays off.

## New in 0.19

The app now goes by what the X3 says it's doing. For this, **Settings → Read the X3's battery and status** has to be on. With it off, the X3 works as before.

- **Pressing record on the X3 itself starts the other cameras too**, usually within about two seconds. It also starts the GPS log.
- **You hear whether the X3 really started or stopped**: "X3 is recording" instead of "Start sent to X3". If it doesn't start, or stops by itself, you get the same warning as for a GoPro.
- **After a dropout or a new battery** the app asks the X3 whether it's filming, so you don't have to check its screen. If it isn't and the others are, the app starts it. An X3 that you stopped in the app stays off.
- **GPS comes back by itself.** Android could drop the app's GPS without saying so, for example when you open the app right after an update. The app now asks for it again when it hears nothing for 20 seconds.

The X3 part hasn't been tried on a real X3 yet, so test it at home first.

## New in 0.18

The app now uses the battery and card space the X3 reports. For this, **Settings → Read the X3's battery and status** has to be on.

- **Spoken battery warnings for the X3** at 20% and 10%, and at 30% or less when you press **REC**, the same as for the GoPros. The reminder after 45 minutes of filming is only used when the X3 doesn't report.
- **Pre-ride check** gives the X3's battery and free card space. It says "Not ready yet" at 30% or less, or with less than 30 GB free.
- The X3's battery also shows in Android Auto and in the spoken camera status.
- The warning "The X3 doesn't report back" is gone from the X3's card while the camera reports its battery and status. It comes back when **Read the X3's battery and status** is off, or when the X3 stops answering.

## New in 0.17

- **Read the X3's battery and status** should now work. The X3 did answer in 0.16, but every answer was cut off after 20 bytes. The app now asks for bigger Bluetooth packets, also when you switch the option on while the X3 is already connected.
- **Send the phone's GPS to the X3** now uses the same bigger packets.
- The camera log no longer repeats the same connection line every few seconds.

Reading the battery, card and status works on a real X3 (31 December 2026).

## New in 0.16

Five new functions, all under **Settings → New, still being tested**. Each has its own switch and is off until you switch it on.

- **Switch the GoPros off when I end a ride.** A GoPro that is still recording stays on. Tapping **START** afterwards wakes them up again. The X3 and DJI cameras have to be switched off by hand.
- **Beep button to find a GoPro.** Adds **Beep** to each connected GoPro under Settings. It beeps for 20 seconds, and not while it's recording.
- **Wake button for the X3.** Adds **Wake** to the X3's card when it isn't connected. Waking by Bluetooth has to be switched on in the camera.
- **Read the X3's battery and status.** Shows its battery, card space and whether it's filming, and writes the answers in the camera log. The app doesn't act on them yet.
- **Send the phone's GPS to the X3.** While the X3 films, the app sends it your position once a second, so Insta360 Studio may be able to show your speed and route. Switch it on before you connect the X3. If it works, your video files also hold where you rode, including your home.

The X3 functions use commands that Insta360 hasn't published. None of this has been tried on real cameras yet, so test it at home first, not on an important ride.

Test version. Needs Android 10 or newer. Installs over 0.4 or newer: end your ride first, then download and open the file. Coming from 0.3 or older, uninstall that one first, just this once.
