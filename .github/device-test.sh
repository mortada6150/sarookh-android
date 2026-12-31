#!/bin/bash
mkdir -p report
adb install -r -g app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# A busy test device must not cover the screenshots with its own warnings.
adb shell settings put global hide_error_dialogs 1
sleep 20
adb logcat -c
adb shell am instrument -w com.sarookh.app.test/androidx.test.runner.AndroidJUnitRunner | tee report/result.txt
adb logcat -d > /tmp/log.txt
grep -E 'Sarookh|sarookh|E AndroidRuntime|FATAL|F DEBUG|F libc|lowmemorykiller' /tmp/log.txt | tail -400 > report/log.txt
adb pull /sdcard/Android/data/com.sarookh.app/files/shots report/ || true
grep -q '^OK (' report/result.txt
