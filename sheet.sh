#!/bin/bash
# ./sheet.sh <name-in-/sdcard/Movies/ClipForge without .mp4> t1 t2 ...  -> build-output/spike/sheet_<name>.png (contact sheet)
source /home/raj/ClipForge/.tools/ff.env
N=$1; shift; D=/home/raj/ClipForge/build-output/spike; mkdir -p $D
~/Android/platform-tools/adb pull /sdcard/Movies/ClipForge/$N.mp4 $D/ >/dev/null 2>&1
$FF -hide_banner -i $D/$N.mp4 2>&1 | grep -E "Duration|Video:|Audio:" | cut -c1-120
$FF -hide_banner -i $D/$N.mp4 -map 0:v -f null - 2>&1 | grep -E "^frame=" | tail -1 | cut -c1-60
rm -f $D/fr_*.png; i=0
for t in "$@"; do $FF -loglevel error -y -ss $t -i $D/$N.mp4 -frames:v 1 -vf "scale=360:-1,drawtext=text='$t s':x=4:y=4:fontsize=18:fontcolor=white:box=1:boxcolor=black@0.6" $D/fr_$(printf %02d $i).png 2>/dev/null; i=$((i+1)); done
python3 - "$D" "$N" <<'PY'
import sys,glob
from PIL import Image
d,n=sys.argv[1:3]
fs=sorted(glob.glob(d+"/fr_*.png")); ims=[Image.open(f) for f in fs]
if ims:
    w,h=ims[0].size; cols=min(3,len(ims)); rows=(len(ims)+cols-1)//cols
    s=Image.new("RGB",(w*cols,h*rows))
    for i,im in enumerate(ims): s.paste(im,((i%cols)*w,(i//cols)*h))
    s.save(f"{d}/sheet_{n}.png"); print("sheet",len(ims))
PY
