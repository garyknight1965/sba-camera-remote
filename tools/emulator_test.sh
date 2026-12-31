#!/bin/bash
# Installs the app on an emulator, records a pretend ride with the screen OFF and checks the saved GPX.
set -e
P=nl.sba.cam
mkdir -p shots
adb shell settings put global hide_error_dialogs 1   # the emulator's own "isn't responding" pop-ups; our crashes are checked in the log
tap() { # colour, name: finds the button by its colour on a screenshot
  for n in 1 2 3 4 5 6; do   # a slow emulator needs a moment
    adb exec-out screencap -p > shots/now.png
    XY=$(python3 tools/find_colour.py shots/now.png "$1") && break || XY=""
    sleep 5
  done
  [ -n "$XY" ] || { adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" || true; echo "button not found: $2"; cp shots/now.png shots/fail.png; adb logcat -d | grep -E "nl.sba|FATAL" | tail -40; exit 1; }
  echo "tap $2 at $XY"; adb shell input tap $XY
}
# a new version must install over an old one: fails if the signing key ever changes
curl -fsSL -o old.apk https://github.com/garyknight1965/sba-camera-remote/releases/download/android-v0.15/SBA-Cam-GPS-0.15.apk
adb install -g old.apk
adb install -r -g app.apk
echo "update over 0.15 works: $(adb shell dumpsys package $P | grep versionName)"
adb emu geo fix 5.9100 51.9800
adb shell am start -W -n $P/.MainActivity
sleep 6; adb emu geo fix 5.9101 51.9800; sleep 3
adb exec-out screencap -p > shots/1-ready.png
tap e5383b REC
sleep 3; adb exec-out screencap -p > shots/2-recording.png
adb shell input keyevent KEYCODE_SLEEP; sleep 2
adb shell dumpsys power | grep -E "mWakefulness=" | head -1
adb shell dumpsys battery unplug
for i in $(seq 1 60); do adb emu geo fix $(awk "BEGIN{printf \"%.5f\", 5.91+$i*0.0005}") 51.9800 >/dev/null; sleep 1; done
adb shell dumpsys activity services $P | grep -E "isForeground|types=" | head -3
adb shell dumpsys power | grep -E "mWakefulness=" | head -1
echo "--- location while the screen is off"; adb shell dumpsys location | grep -iE "nl.sba|power|gps provider|last location|enabled|started|battery|throttl" | head -40 || true
adb logcat -d -v time | grep -iE "gnss|LocationManager|DeviceIdle|BatterySaver|nl.sba|PowerManagerService" | tail -40 || true
echo "---"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 3
adb exec-out screencap -p > shots/3-after-screen-off.png
tap f2c14e "End ride and save"; sleep 2; adb exec-out screencap -p > shots/3b-dialog.png; tap f2c14e:right "End ride"
sleep 4; adb exec-out screencap -p > shots/4-saved.png
adb shell ls -l '"/sdcard/Download/SBA Cam/"'
adb pull "/sdcard/Download/SBA Cam/." shots/
# the Settings screen opens, and Back closes it
adb shell uiautomator dump /sdcard/ui.xml >/dev/null
XY=$(adb shell cat /sdcard/ui.xml | python3 -c 'import re,sys; m=re.search(r"text=\"Settings\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", sys.stdin.read()); a=list(map(int,m.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2)')
adb shell input tap $XY; sleep 2; adb exec-out screencap -p > shots/5-settings.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml | grep -q "Spoken warnings"
adb shell dumpsys package $P | grep -q "androidx.car.app.CarAppService" || { echo "Android Auto service missing"; exit 1; }
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml | grep -q 'text="START"'
# an older ride can be shared without its start and finish
taptext() { # finds a button by (part of) its text, in any case
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  XY=$(adb shell cat /sdcard/ui.xml | T="$1" python3 -c 'import os,re,sys; m=re.search(r"text=\"[^\"]*"+re.escape(os.environ["T"])+r"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", sys.stdin.read(), re.I); assert m, "not on screen: "+os.environ["T"]; a=list(map(int,m.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2)')
  echo "tap $1 at $XY"; adb shell input tap $XY; sleep 2
}
taptext "Settings"
taptext "Set GoPro clocks by itself"; adb exec-out screencap -p > shots/13-autoclock.png
adb shell run-as $P cat shared_prefs/settings.xml | grep -q 'name="autoClock" value="true"' || { echo "auto clock was not switched on"; exit 1; }
scrollto() { # scrolls down in small steps until a button is well on the screen
  for n in $(seq 1 12); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null
    adb shell cat /sdcard/ui.xml | T="$1" python3 -c 'import os,re,sys; m=re.search(r"text=\"[^\"]*"+re.escape(os.environ["T"])+r"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", sys.stdin.read(), re.I); sys.exit(0 if m and int(m.group(4))<2150 else 1)' && return 0
    adb shell input swipe 500 1500 500 1000 500; sleep 1
  done
  echo "could not scroll to: $1"; cp shots/now.png shots/fail.png; exit 1
}
scrollto "Start by itself"
taptext "Start by itself"; adb exec-out screencap -p > shots/10-autostart.png; taptext "Start by itself\""; adb exec-out screencap -p > shots/10b-autostart-on.png; taptext "Done"
scrollto "Handlebar button"; taptext "Handlebar button"; adb exec-out screencap -p > shots/11-button.png; taptext "Close"
for T in "Switch the GoPros off" "Beep button" "Wake button" "Read the X3" "GPS to the X3"; do
  scrollto "$T"
  taptext "$T"
done
adb exec-out screencap -p > shots/14-new.png
for K in switchOff beep wake x3read x3gps; do adb shell run-as $P cat shared_prefs/settings.xml | grep -q "name=\"$K\" value=\"true\"" || { echo "$K was not switched on"; exit 1; }; done
adb shell input swipe 500 500 500 2200 200; sleep 1
for n in 1 2 3 4; do adb shell input swipe 500 500 500 2100 200; sleep 1; done
taptext "Share an older ride"; adb exec-out screencap -p > shots/6-rides.png
taptext "SBA ride"; adb exec-out screencap -p > shots/7-share.png; taptext "Trim and share"; sleep 3
adb exec-out screencap -p > shots/8-trimmed.png
mkdir -p trimmed; adb pull "/sdcard/Download/SBA Cam/." trimmed/
# after End ride everything is off, and stays off when the app is opened again; START switches it on, Close app off
running() { adb shell dumpsys activity services $P | grep -c "ServiceRecord.*RideService" || true; }
want() { sleep 3; N=$(running); echo "$1: services running $N"; [ "$N" = "$2" ] || [ "$2" = 1 -a "$N" -gt 0 ] || { echo "WRONG: $1"; exit 1; }; }
adb shell am force-stop com.android.intentresolver || true
want "after End ride" 0
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null
want "opened again after a ride" 0
adb exec-out screencap -p > shots/9-off.png
taptext "Done"; taptext 'START'; want "after START" 1
taptext "Close app"; want "after Close app" 0
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null
want "opened again after Close app" 1
# shut down in the middle of a ride: the app has to say so
tap e5383b REC; sleep 12; adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell run-as $P ls files | grep -q ride.csv || { echo "no ride was running"; exit 1; }
adb shell run-as $P kill -9 $(adb shell pidof $P)
want "after being shut down" 0
for n in $(seq 1 45); do adb shell dumpsys notification --noredact | grep -q "SBA Cam was shut down" && break; sleep 10; done
adb shell dumpsys notification --noredact | grep "SBA Cam was shut down" | head -1 || { echo "nobody was told"; exit 1; }
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.MainActivity >/dev/null; sleep 4
adb exec-out screencap -p > shots/12-after-shutdown.png
adb shell run-as $P ls files | grep -q ride.csv && { echo "the ride was not saved"; exit 1; } || true
rm -f shots/now.png
adb logcat -d | grep -A15 "FATAL EXCEPTION\|ANR in nl.sba.cam" && exit 1 || true
python3 - <<'PY'
import glob, xml.etree.ElementTree as E, datetime as D
f = glob.glob("shots/*.gpx"); assert len(f) == 1, f
r = E.parse(f[0]).getroot(); n = {"g": "http://www.topografix.com/GPX/1/1"}
t = [D.datetime.fromisoformat(x.text.replace("Z", "+00:00")) for x in r.findall(".//g:trkpt/g:time", n)]
gaps = [(b - a).total_seconds() for a, b in zip(t, t[1:])]
lon = [float(x.get("lon")) for x in r.findall(".//g:trkpt", n)]
print("points", len(t), "span", (t[-1] - t[0]).total_seconds(), "longest gap", max(gaps), "lon", min(lon), max(lon))
print("events", [x.text for x in r.findall(".//g:wpt/g:name", n)])
c = glob.glob("trimmed/* trimmed.gpx"); assert len(c) == 1, c
q = [float(x.get("lon")) for x in E.parse(c[0]).getroot().findall(".//g:trkpt", n)]
print("trimmed to", len(q), "points, lon", min(q), max(q))
assert 2 <= len(q) < len(t) and min(q) > min(lon) + 0.0072 and max(q) < max(lon) - 0.0072
assert len(t) >= 45 and max(gaps) < 10 and max(lon) > 5.927
PY
