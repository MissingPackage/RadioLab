#!/bin/bash
# Runs the tests on the real app at one screen size: name widthxheight density.
set -u
name=$1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# The emulator is slow and Android sometimes reports its own launcher as not responding: the dialog would cover the app.
adb shell settings put global hide_error_dialogs 1
adb shell wm size "$2"; adb shell wm density "$3"; sleep 10
mkdir -p "shots/$name"
only=(-e package app.radiolab)
[ -n "${TESTS:-}" ] && only=(-e class "$TESTS")
timeout 2100 adb shell am instrument -w "${only[@]}" \
  app.radiolab.edu.test/androidx.test.runner.AndroidJUnitRunner | tee "shots/$name/result.txt"
adb pull /sdcard/Android/data/app.radiolab.edu/files/shots/. "shots/$name" || true
adb logcat -d -b main "*:E" | tail -400 > "shots/$name/errors.txt"
adb logcat -d -b crash > "shots/$name/crash.txt"
grep -q '^OK' "shots/$name/result.txt"
