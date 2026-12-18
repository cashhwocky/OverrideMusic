#!/usr/bin/env bash
set -euo pipefail
mkdir -p captures
adb install app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w dev.overridemusic.test/androidx.test.runner.AndroidJUnitRunner | tee captures/first-run.txt
adb logcat -d -s OverrideProbe:I AndroidRuntime:E
adb pull /sdcard/Android/data/dev.overridemusic/files/. captures/ || true
grep -Fq 'OK (1 test)' captures/first-run.txt
