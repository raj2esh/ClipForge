#!/bin/bash
# ./runtests.sh <Class> -> runs every @Test of the class separately (90 s timeout each), prints PASS/FAIL lines
ADB=~/Android/platform-tools/adb
CLS=$1
SRC=/home/raj/ClipForge/app/src/androidTest/kotlin/app/clipforge/$CLS.kt
METHODS=$(grep -A1 "@Test" "$SRC" | grep -oE "fun [a-zA-Z0-9_]+" | sed 's/fun //')
for m in $METHODS; do
  out=$(timeout 90 $ADB shell "am instrument -w -e class app.clipforge.$CLS#$m app.clipforge.debug.test/androidx.test.runner.AndroidJUnitRunner" 2>&1)
  if echo "$out" | grep -q "^OK"; then echo "PASS $m"; else echo "FAIL $m :: $(echo "$out" | grep -vE '^\s+at |^$|Time:|FAILURES|Tests run' | head -3 | cut -c1-250 | tr '\n' ' ')"; $ADB shell am force-stop app.clipforge.debug; fi
done
echo DONE
