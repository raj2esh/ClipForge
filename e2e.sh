#!/bin/bash
# ./e2e.sh -> rebuild, install, run the end-to-end UI test, print the first failure
cd /home/raj/ClipForge && ./dev.sh build 2>&1 | grep -E "^e:|FAILED" ; ./dev.sh install >/dev/null; ADB=~/Android/platform-tools/adb; $ADB shell am force-stop app.clipforge.debug
$ADB shell input keyevent KEYCODE_WAKEUP
$ADB logcat -c; ($ADB logcat -v time CFPLAY:I CFPREVIEW:I CFEXP:I "*:S" > build-output/e2e.log 2>&1 &) ; LOGPID=$!
timeout 280 $ADB shell "am instrument -w -e class app.clipforge.EndToEndUiTest app.clipforge.debug.test/androidx.test.runner.AndroidJUnitRunner" > build-output/e2e.out 2>&1
grep -vE "^\s+at (org|java|android|androidx\.(test|compose)|kotlin)|^$" build-output/e2e.out | head -${1:-25} | cut -c1-400

pkill -x logcat 2>/dev/null; true
