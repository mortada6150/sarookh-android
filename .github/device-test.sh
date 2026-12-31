#!/bin/bash
mkdir -p report
adb install -r -g app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w com.sarookh.app.test/androidx.test.runner.AndroidJUnitRunner | tee report/result.txt
adb logcat -d > /tmp/log.txt
grep -E 'SRKTEST|AndroidRuntime|FATAL' /tmp/log.txt | tail -200 > report/log.txt
adb pull /sdcard/Android/data/com.sarookh.app/files/shots report/ || true
grep -q '^OK (' report/result.txt
