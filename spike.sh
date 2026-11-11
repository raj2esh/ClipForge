#!/bin/bash
# ./spike.sh <TestName> -> builds, installs, runs the instrumentation test method, prints SPIKE logs
cd /home/raj/ClipForge && ./dev.sh build && ./dev.sh install >/dev/null && ~/Android/platform-tools/adb logcat -c && ~/Android/platform-tools/adb shell "am instrument -w -e class app.clipforge.SpikeExportTest#$1 app.clipforge.debug.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | grep -E "OK|FAIL|Error|Exception" | head -5; ~/Android/platform-tools/adb logcat -d -s SPIKE | cut -c1-300
