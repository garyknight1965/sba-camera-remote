#!/bin/bash
# Installs the app on an emulator, records a pretend ride with the screen OFF and checks the saved GPX.
set -e
P=nl.sba.cam
mkdir -p shots
tap() { # tap the button with this text, scrolling is not needed for these
  for i in 1 2 3 4 5 6; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1 || true
    B=$(adb exec-out cat /sdcard/u.xml | grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '[0-9]+,[0-9]+' | tr '\n' ' ' || true)
    if [ -n "$B" ]; then set -- "$1" $(echo $B | tr ',' ' '); adb shell input tap $((($2+$4)/2)) $((($3+$5)/2)); return 0; fi
    sleep 2
  done
  echo "button not found: $1"; adb exec-out screencap -p > shots/fail.png; adb logcat -d | grep -iE "sba|AndroidRuntime" | tail -60; exit 1
}
adb install -g app.apk
adb emu geo fix 5.9100 51.9800
adb shell am start -W -n $P/.MainActivity
sleep 6; adb emu geo fix 5.9101 51.9800; sleep 3
adb exec-out screencap -p > shots/1-ready.png
tap REC
sleep 3; adb exec-out screencap -p > shots/2-recording.png
adb shell input keyevent KEYCODE_SLEEP; sleep 2
adb shell dumpsys power | grep -E "mWakefulness=" | head -1
adb shell dumpsys battery unplug
for i in $(seq 1 60); do adb emu geo fix $(awk "BEGIN{printf \"%.5f\", 5.91+$i*0.0003}") 51.9800 >/dev/null; sleep 1; done
adb shell dumpsys activity services $P | grep -E "isForeground|types=" | head -3
adb shell dumpsys power | grep -E "mWakefulness=" | head -1
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 3
adb exec-out screencap -p > shots/3-after-screen-off.png
tap "End ride and save GPX"; sleep 1; tap "(End ride|END RIDE)"
sleep 4; adb exec-out screencap -p > shots/4-saved.png
adb shell ls -l '"/sdcard/Download/SBA Cam/"'
adb pull "/sdcard/Download/SBA Cam/." shots/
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
