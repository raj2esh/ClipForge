#!/bin/bash
# ./dev.sh build  -> build debug + androidTest APKs on himtenduh and pull them to build-output/
# ./dev.sh install -> install both on the phone
mkdir -p /home/raj/ClipForge/build-output
ADB=~/Android/platform-tools/adb
case "$1" in
  build) /home/raj/ClipForge/sync.sh && /home/raj/ClipForge/gw.sh :app:assembleDebug :app:assembleDebugAndroidTest &&
    scp -q himtenduh:RJ/ClipForge/app/build/outputs/apk/debug/app-debug.apk /home/raj/ClipForge/build-output/ &&
    scp -q himtenduh:RJ/ClipForge/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk /home/raj/ClipForge/build-output/ ;;
  install) $ADB install -r -t /home/raj/ClipForge/build-output/app-debug.apk && $ADB install -r -t /home/raj/ClipForge/build-output/app-debug-androidTest.apk ;;
esac
