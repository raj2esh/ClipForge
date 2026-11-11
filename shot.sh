#!/bin/bash
# ./shot.sh name -> build-output/shots/name.png (downscaled copy for viewing)
mkdir -p /home/raj/ClipForge/build-output/shots
~/Android/platform-tools/adb exec-out screencap -p > /home/raj/ClipForge/build-output/shots/$1.png
python3 -c "
from PIL import Image
im=Image.open('/home/raj/ClipForge/build-output/shots/$1.png'); im.thumbnail((540,1200)); im.save('/home/raj/ClipForge/build-output/shots/$1_s.png')"
