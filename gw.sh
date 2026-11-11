#!/bin/bash
# ./gw.sh <gradle args> -> builds on himtenduh
ssh himtenduh "source ~/RJ/ClipForge/env.sh; mkdir -p ~/RJ/ClipForge/logs; cd ~/RJ/ClipForge && gradle --console=plain $* > ~/RJ/ClipForge/logs/gw.log 2>&1; echo exit=\$?; grep -E '^(e|w): |FAILED|BUILD|tests completed|error:' ~/RJ/ClipForge/logs/gw.log | grep -v '^w:' | head -60"
