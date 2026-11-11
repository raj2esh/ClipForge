#!/bin/bash
# ./tour.sh -> build, run VisualTourTest on the phone, pull tour_*.png into build-output/tour/
cd /home/raj/ClipForge; ADB=~/Android/platform-tools/adb
./dev.sh build 2>&1 | grep -E "^e:|FAILED"; ./dev.sh install >/dev/null; $ADB shell am force-stop app.clipforge.debug; $ADB shell input keyevent KEYCODE_WAKEUP
timeout 200 $ADB shell "am instrument -w -e class app.clipforge.VisualTourTest app.clipforge.debug.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | grep -vE "^\s+at (org|java|android|androidx\.(test|compose)|kotlin)|^$" | head -12 | cut -c1-300
mkdir -p build-output/tour; rm -f build-output/tour/*.png
for f in $($ADB shell "run-as app.clipforge.debug ls files/shots" | tr -d '\r' | grep tour_); do $ADB exec-out "run-as app.clipforge.debug cat files/shots/$f" > build-output/tour/$f; done
python3 - <<'PY'
from PIL import Image
import glob,os
d="/home/raj/ClipForge/build-output/tour/"
fs=sorted(glob.glob(d+"tour_*.png"))
def sheet(group,out):
    ims=[Image.open(f).resize((270,600)) for f in group]
    if not ims: return
    s=Image.new("RGB",(270*len(ims),600))
    for i,im in enumerate(ims): s.paste(im,(i*270,0))
    s.save(d+out)
for i in range(0,len(fs),5): sheet(fs[i:i+5],"sheet%d.png"%(i//5))
print(len(fs),"shots")
PY
