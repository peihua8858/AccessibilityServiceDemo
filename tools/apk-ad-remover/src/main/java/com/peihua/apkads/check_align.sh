#!/bin/bash
DIR=/mnt/d/WorkSpace/Android/AccessibilityServiceDemo/tools/apk-ad-remover/build/dnurse/lib/arm64-v8a
for f in "$DIR"/libapp.so "$DIR"/libflutter.so; do
  echo "=== $(basename $f) ==="
  readelf -lW "$f" | grep -E '^  LOAD'
done
