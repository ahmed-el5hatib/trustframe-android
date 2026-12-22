#!/usr/bin/env bash
# Everything that has to happen on the device, in one real script.
# The emulator action runs its "script" input line by line; putting the work in a file
# means one bash invocation and normal multi-line logic, which is what kept breaking.
set -x
set +e

APK=app/build/outputs/apk/debug/app-debug.apk
PKG=com.trustframe.app
APK6=/tmp/tf-016.apk
APK7=/tmp/tf-017.apk

cp "$APK" "$APK6"

wake() {
  adb shell input keyevent 224
  adb shell wm dismiss-keyguard
  sleep 1
}

# Launch the app and refuse to go on unless it is really the resumed activity.
launch() {
  adb shell am force-stop "$PKG"
  sleep 1
  adb shell am start -W -n "$PKG"/.MainActivity "$@" >> launch.txt 2>&1
  for i in $(seq 1 30); do
    if adb shell dumpsys activity activities | grep -q "mResumedActivity.*$PKG"; then
      echo "foreground after ${i}s: $*" >> launch.txt
      return 0
    fi
    sleep 1
  done
  echo "NOT IN FOREGROUND: $*" >> launch.txt
  adb shell dumpsys activity activities | grep -i "mResumedActivity\|topResumedActivity" >> launch.txt
  adb logcat -d | grep -iE "trustframe|AndroidRuntime|FATAL" | tail -120 >> launch.txt
  return 1
}

adb wait-for-device
adb shell getprop ro.product.model > device-model.txt
adb shell getprop ro.build.version.release >> device-model.txt
adb shell getprop ro.build.version.sdk >> device-model.txt
adb shell wm size 1080x2400
adb shell wm density 420
wake
sleep 2

echo "=== install the previous release (0.1.5) ===" | tee install-old.txt
adb install -r previous.apk >> install-old.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > version-old.txt
cat version-old.txt

echo "=== the new build over 0.1.5 without uninstalling (expected to fail: 0.1.5 was signed by a throwaway key) ===" | tee install-new.txt
adb install -r "$APK6" >> install-new.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > version-new.txt
cat version-new.txt

echo "=== one uninstall, then the new build ===" | tee uninstall-new.txt
adb uninstall "$PKG" >> uninstall-new.txt 2>&1
adb install "$APK6" >> uninstall-new.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" >> uninstall-new.txt
cat uninstall-new.txt

echo "=== prove the stable key updates in place: build 0.1.7 (versionCode 7) with the same key, install over 0.1.6 ===" | tee update-install.txt
if [ -n "$TF_KEYSTORE_PASSWORD" ]; then
  sed -i 's/versionCode 6/versionCode 7/; s/versionName "0.1.6"/versionName "0.1.7"/' app/build.gradle
  grep -n "versionCode\|versionName" app/build.gradle >> update-install.txt
  gradle --no-daemon :app:assembleDebug >> update-install.txt 2>&1
  cp "$APK" "$APK7"
  adb install -r "$APK7" >> update-install.txt 2>&1
  adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > update-version.txt
  cat update-version.txt
  cat update-install.txt | tail -5
else
  echo "no signing password in this step: the in-place update proof is skipped" | tee update-install.txt
fi

echo "=== back to 0.1.6 for the screenshots ==="
adb uninstall "$PKG"
adb install "$APK6"
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode"

wake
adb logcat -c
launch --ez auto_sample true || exit 1
for i in $(seq 1 90); do adb logcat -d -s TrustFrame:* | grep -q REPORT_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > analyze.png

launch --ez auto_tab sanitize --es auto_sanitize roundtrip || exit 1
for i in $(seq 1 150); do adb logcat -d -s TrustFrame:* | grep -q SANITIZE_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > sanitize-tab.png
adb shell input swipe 540 1900 540 600 300
sleep 2
adb exec-out screencap -p > sanitize-download.png

launch --ez auto_tab sanitize --ez auto_drawer true || exit 1
sleep 4
adb exec-out screencap -p > drawer.png
adb shell input tap 120 1200
sleep 2
adb shell dumpsys activity activities | grep -q "mResumedActivity.*$PKG" || { echo "drawer did not dismiss to the app" >> launch.txt; exit 1; }

echo "=== switching the device to Arabic (ar-EG) ==="
adb root
sleep 3
adb shell setprop persist.sys.locale ar-EG
adb shell setprop persist.sys.language ar
adb shell setprop persist.sys.country EG
adb shell stop
adb shell start
sleep 45
adb wait-for-device
wake
sleep 3
adb shell getprop persist.sys.locale >> device-model.txt

launch --ez auto_tab sanitize --ez auto_drawer true || exit 1
sleep 5
adb exec-out screencap -p > drawer-rtl.png
adb shell input tap 120 1200
sleep 3
adb exec-out screencap -p > sanitize-rtl.png
adb shell dumpsys activity activities | grep -q "mResumedActivity.*$PKG" || { echo "RTL drawer did not dismiss to the app" >> launch.txt; exit 1; }

launch --ez auto_sample true || exit 1
for i in $(seq 1 90); do adb logcat -d -s TrustFrame:* | grep -q REPORT_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > analyze-rtl.png

adb logcat -d > full-logcat.txt
adb logcat -d -s TrustFrame:* TrustFrameTest:* > device-report.txt
ls -la *.png *.txt
echo ok > device-pass-ok.txt
exit 0
