#!/bin/bash
# Runs the tests on the real app at one screen size: name widthxheight density.
set -u
name=$1
adb install -r app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
# The emulator is slow and Android sometimes reports its own launcher as not responding: the dialog would cover the app.
adb shell settings put global hide_error_dialogs 1
adb shell wm size "$2"; adb shell wm density "$3"; sleep 10
mkdir -p "shots/$name"
# Cold starts, before the tests: the first one also prepares the data of a new installation.
for i in 1 2 3 4 5 6; do
  adb shell am force-stop app.radiolab.edu; sleep 2
  adb shell am start -W -n app.radiolab.edu/app.radiolab.MainActivity | grep TotalTime
done | tee "shots/$name/start.txt"
sleep 5
adb shell dumpsys meminfo app.radiolab.edu > "shots/$name/memory-start.txt"
adb shell am force-stop app.radiolab.edu
only=(-e package app.radiolab)
[ -n "${TESTS:-}" ] && only=(-e class "$TESTS")
timeout 2100 adb shell am instrument -w "${only[@]}" \
  app.radiolab.edu.test/androidx.test.runner.AndroidJUnitRunner | tee "shots/$name/result.txt"
adb pull /sdcard/Android/data/app.radiolab.edu/files/shots/. "shots/$name" || true
echo "Milliseconds of each cold start:"; cat "shots/$name/start.txt"
grep -H "TOTAL PSS" "shots/$name"/memory-*.txt || true
adb logcat -d -b main "*:E" | tail -400 > "shots/$name/errors.txt"
adb logcat -d -b crash > "shots/$name/crash.txt"
# The runner only reports that its shell ended with an error: these lines put the names of the failed tests at the top of the page.
awk -v at="$name" '/^[0-9]+\) /{test=$2; getline why; gsub("%", "%25", why); print "::error title=Failed on " at "::" test ": " why}' "shots/$name/result.txt"
grep -q '^OK' "shots/$name/result.txt"
