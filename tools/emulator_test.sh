#!/bin/bash
# Installs the app on an emulator, records a pretend ride with the screen OFF and checks the saved GPX.
set -e
P=nl.sba.cam
mkdir -p shots
tap() { # colour, name: finds the button by its colour on a screenshot
  adb exec-out screencap -p > shots/now.png
  XY=$(python3 tools/find_colour.py shots/now.png "$1") || { echo "button not found: $2"; cp shots/now.png shots/fail.png; adb logcat -d | grep -E "nl.sba|FATAL" | tail -40; exit 1; }
  echo "tap $2 at $XY"; adb shell input tap $XY
}
# a new version must install over an old one: fails if the signing key ever changes
curl -fsSL -o old.apk https://github.com/garyknight1965/sba-camera-remote/releases/download/android-v0.4/SBA-Cam-GPS-0.4.apk
adb install -g old.apk
adb install -r -g app.apk
echo "update over 0.4 works: $(adb shell dumpsys package $P | grep versionName)"
adb emu geo fix 5.9100 51.9800
adb shell am start -W -n $P/.MainActivity
sleep 6; adb emu geo fix 5.9101 51.9800; sleep 3
adb exec-out screencap -p > shots/1-ready.png
tap e5383b REC
sleep 3; adb exec-out screencap -p > shots/2-recording.png
adb shell input keyevent KEYCODE_SLEEP; sleep 2
adb shell dumpsys power | grep -E "mWakefulness=" | head -1
adb shell dumpsys battery unplug
for i in $(seq 1 60); do adb emu geo fix $(awk "BEGIN{printf \"%.5f\", 5.91+$i*0.0003}") 51.9800 >/dev/null; sleep 1; done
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
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb shell cat /sdcard/ui.xml | grep -q 'text="REC"'
rm -f shots/now.png
adb logcat -d | grep -A15 "FATAL EXCEPTION" && exit 1 || true
python3 - <<'PY'
import glob, xml.etree.ElementTree as E, datetime as D
f = glob.glob("shots/*.gpx"); assert len(f) == 1, f
r = E.parse(f[0]).getroot(); n = {"g": "http://www.topografix.com/GPX/1/1"}
t = [D.datetime.fromisoformat(x.text.replace("Z", "+00:00")) for x in r.findall(".//g:trkpt/g:time", n)]
gaps = [(b - a).total_seconds() for a, b in zip(t, t[1:])]
lon = [float(x.get("lon")) for x in r.findall(".//g:trkpt", n)]
print("points", len(t), "span", (t[-1] - t[0]).total_seconds(), "longest gap", max(gaps), "lon", min(lon), max(lon))
print("events", [x.text for x in r.findall(".//g:wpt/g:name", n)])
assert len(t) >= 45 and max(gaps) < 10 and max(lon) > 5.927
PY
