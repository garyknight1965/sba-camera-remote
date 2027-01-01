#!/bin/bash
# Films the store version on an emulator for Google's foreground service form: location notice, REC, background, end ride.
set -e
P=nl.sba.cam; mkdir -p demo; T0=0
mark() { echo "MARK $(awk "BEGIN{printf \"%.1f\", $(date +%s.%N)-$T0}") $1" | tee -a demo/marks.txt; }
ui() { adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true; adb shell cat /sdcard/ui.xml 2>/dev/null || true; }
find_ui() { ui | R="$1" python3 -c 'import os,re,sys; m=re.search(r"<node[^>]*(?:"+os.environ["R"]+r")[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", sys.stdin.read(), re.I)
if not m: sys.exit(1)
a=list(map(int,m.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2)'; }
tapui() { for n in 1 2 3 4 5 6 7 8; do XY=$(find_ui "$1") && { echo "tap $1 $XY"; adb shell input tap $XY; return 0; }; sleep 1; done; echo "not found: $1"; adb exec-out screencap -p > demo/fail.png; return 1; }
tapcol() { for n in 1 2 3 4 5 6; do adb exec-out screencap -p > demo/now.png; XY=$(python3 tools/find_colour.py demo/now.png "$1") && { echo "tap $1 $XY"; adb shell input tap $XY; return 0; }; sleep 2; done; adb exec-out screencap -p > demo/fail.png; return 1; }
adb shell settings put global hide_error_dialogs 1
adb shell settings put system show_touches 1
adb install demo.apk
adb emu geo fix 5.9100 51.9800
adb shell input keyevent KEYCODE_HOME; sleep 20
( for i in $(seq 1 400); do adb emu geo fix $(awk "BEGIN{printf \"%.5f\", 5.91+$i*0.0003}") 51.9800 >/dev/null 2>&1; sleep 1; done ) & GEO=$!
adb shell screenrecord --bit-rate 6000000 --time-limit 175 /sdcard/demo.mp4 & REC=$!
T0=$(date +%s.%N); sleep 2
mark open; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 5
mark notice; sleep 5; tapui 'text="Continue"'; sleep 3
mark permission
for n in 1 2 3 4; do XY=$(find_ui 'resource-id="[^"]*permission_allow_(?:foreground_only_)?button"') || break; adb shell input tap $XY; sleep 3; done
mark ready; sleep 5
tapcol e5383b; mark recording; sleep 9
adb shell input keyevent KEYCODE_HOME; mark background; sleep 4
adb shell cmd statusbar expand-notifications; mark notification; sleep 8
adb shell cmd statusbar collapse; sleep 2
adb shell am start -n $P/.MainActivity >/dev/null; mark back; sleep 6
tapcol f2c14e; mark end; sleep 3; tapcol f2c14e:right; sleep 1; mark saved; sleep 6
mark stop; adb shell pkill -2 screenrecord || true; wait $REC || true; kill $GEO 2>/dev/null || true; sleep 2
adb pull /sdcard/demo.mp4 demo/demo.mp4; adb shell ls -l '"/sdcard/Download/SBA Cam/"'
adb exec-out screencap -p > demo/last.png
