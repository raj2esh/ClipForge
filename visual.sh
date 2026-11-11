#!/bin/bash
# ./visual.sh -> walks the main screens/panels on the phone and saves screenshots to build-output/shots (cycle checks)
cd /home/raj/ClipForge; ADB=~/Android/platform-tools/adb; S=build-output/shots; mkdir -p $S
tl() { $ADB shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; $ADB exec-out cat /sdcard/ui.xml | python3 -c '
import sys,re
x=sys.stdin.read(); m=re.search(r"content-desc=\"Timeline\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",x)
print(m[1],m[2],m[3],m[4]) if m else print("0 0 0 0")'; }
$ADB shell am force-stop app.clipforge.debug; $ADB shell am start -n app.clipforge.debug/app.clipforge.MainActivity >/dev/null; sleep 3
./shot.sh v_home
./ui.sh tap "E2E Test" >/dev/null; sleep 5
read L T R B <<< "$(tl)"; echo "timeline $L $T $R $B"
# rows: ruler 26dp, text 34dp, gap, video 54dp -> centre of video row; density 2.625 (1080/411)
D=$(echo "scale=3; 1080/411" | bc); VY=$(python3 -c "print(int($T + (26+34+3+27)*$D))")
$ADB shell input tap $((L+120)) $VY; sleep 1; ./shot.sh v_selected
tool() { for i in 1 2 3; do if ./ui.sh tap "$1" >/dev/null 2>&1; then return 0; fi; $ADB shell input swipe 900 2290 200 2290 250; sleep 0.4; done; return 1; }
back_tools() { for i in 1 2 3; do $ADB shell input swipe 200 2290 900 2290 250; done; }
for panel in Effects Transform Speed Transition; do back_tools; tool "$panel" && sleep 1.2 && ./shot.sh v_$panel; ./ui.sh tap "Done" >/dev/null 2>&1; sleep 0.8; done
back_tools; tool "Audio" && sleep 1.2 && ./shot.sh v_Audio; ./ui.sh tap "Done" >/dev/null 2>&1; sleep 0.8
back_tools; tool "Ratio 16:9" && sleep 1.2 && ./shot.sh v_Aspect; ./ui.sh tap "Done" >/dev/null 2>&1; sleep 0.8
tool "Tracks" && sleep 1.2 && ./shot.sh v_Tracks; ./ui.sh tap "Done" >/dev/null 2>&1; sleep 0.8
tool "Media" && sleep 1.2 && ./shot.sh v_Media; ./ui.sh tap "Done" >/dev/null 2>&1; sleep 0.8
back_tools; ./ui.sh tap "Add" >/dev/null; sleep 1.2; ./shot.sh v_AddSheet; $ADB shell input keyevent KEYCODE_BACK; sleep 0.8
$ADB shell input keyevent KEYCODE_BACK; sleep 1.5
for t in Projects Assets Settings; do ./ui.sh tap "$t" >/dev/null; sleep 1.5; ./shot.sh v_$t; done
