#!/usr/bin/env bash
# Everything that has to happen on the device, in one real script.
# The emulator action runs its "script" input line by line; putting the work in a file
# means one bash invocation and normal multi-line logic, which is what kept breaking.
set -x
set +e

APK=app/build/outputs/apk/debug/app-debug.apk
PKG=com.trustframe.app

adb wait-for-device
adb shell getprop ro.product.model > device-model.txt
adb shell getprop ro.build.version.release >> device-model.txt
adb shell getprop ro.build.version.sdk >> device-model.txt
adb shell wm size 1080x2400
adb shell wm density 420
sleep 2

echo "=== install the previous release (0.1.5) ===" | tee install-old.txt
adb install -r previous.apk >> install-old.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > version-old.txt
cat version-old.txt

echo "=== install the new build over it, no uninstall ===" | tee install-new.txt
adb install -r "$APK" >> install-new.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > version-new.txt
cat version-new.txt

adb logcat -c
adb shell am start -n "$PKG"/.MainActivity --ez auto_sample true
for i in $(seq 1 90); do adb logcat -d -s TrustFrame:* | grep -q REPORT_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > analyze.png

adb shell am force-stop "$PKG"
sleep 1
adb shell am start -n "$PKG"/.MainActivity --ez auto_tab sanitize --es auto_sanitize roundtrip
for i in $(seq 1 150); do adb logcat -d -s TrustFrame:* | grep -q SANITIZE_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > sanitize-tab.png
adb shell input swipe 540 1900 540 600 300
sleep 2
adb exec-out screencap -p > sanitize-download.png

adb shell am force-stop "$PKG"
sleep 1
adb shell am start -n "$PKG"/.MainActivity --ez auto_tab sanitize --ez auto_drawer true
sleep 5
adb exec-out screencap -p > drawer.png

echo "=== switching the device to Arabic (ar-EG) ==="
adb root
sleep 3
adb shell setprop persist.sys.locale ar-EG
adb shell setprop persist.sys.language ar
adb shell setprop persist.sys.country EG
adb shell stop
adb shell start
sleep 40
adb wait-for-device

adb shell am force-stop "$PKG"
sleep 1
adb shell am start -n "$PKG"/.MainActivity --ez auto_tab sanitize --ez auto_drawer true
sleep 6
adb exec-out screencap -p > drawer-rtl.png
adb shell input tap 950 1200
sleep 3
adb exec-out screencap -p > sanitize-rtl.png

adb shell am force-stop "$PKG"
sleep 1
adb shell am start -n "$PKG"/.MainActivity --ez auto_sample true
for i in $(seq 1 90); do adb logcat -d -s TrustFrame:* | grep -q REPORT_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > analyze-rtl.png

adb logcat -d > full-logcat.txt
adb logcat -d -s TrustFrameTest:* > device-report.txt
ls -la *.png *.txt
exit 0
