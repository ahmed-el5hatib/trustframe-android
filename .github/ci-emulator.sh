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

echo "=== install the previous release ===" | tee install-old.txt
adb install -r previous.apk >> install-old.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > version-old.txt
cat version-old.txt

echo "=== the new build over it, no uninstall ===" | tee install-new.txt
adb install -r "$APK6" >> install-new.txt 2>&1
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > version-new.txt
cat version-new.txt

echo "=== a versionCode+1 build signed with the same key, over this one, no uninstall ===" | tee update-install.txt
if [ -n "$TF_KEYSTORE_PASSWORD" ]; then
  CUR=$(grep -m1 'versionCode' app/build.gradle | tr -dc '0-9')
  NEXT=$((CUR+1))
  sed -i "s/versionCode $CUR/versionCode $NEXT/; s/versionName \"[0-9.]*\"/versionName \"0.1.$NEXT\"/" app/build.gradle
  grep -n "versionCode\|versionName" app/build.gradle >> update-install.txt
  gradle --no-daemon :app:assembleDebug >> update-install.txt 2>&1
  cp "$APK" "$APK7"
  adb install -r "$APK7" >> update-install.txt 2>&1
  adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" > update-version.txt
  cat update-version.txt
  tail -3 update-install.txt
else
  echo "no signing password in this step: the in-place update proof is skipped" | tee update-install.txt
fi

echo "=== back to this release for the screenshots ==="
adb uninstall "$PKG"
adb install "$APK6"
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode"

wake
adb logcat -c
launch --ez auto_sample true || exit 1
for i in $(seq 1 90); do adb logcat -d -s TrustFrame:* | grep -q REPORT_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > analyze.png

echo "=== write the PDF report on the device ==="
launch --ez auto_sample true --ez auto_export true || exit 1
for i in $(seq 1 120); do adb logcat -d -s TrustFrame:* | grep -q PDF_READY && break; sleep 1; done
sleep 3
adb exec-out screencap -p > report-top.png
for i in $(seq 1 10); do adb shell input swipe 540 1600 540 600 200; sleep 1; done
sleep 2
adb exec-out screencap -p > report-buttons.png
adb exec-out run-as com.trustframe.app cat cache/trustframe-report.pdf > report.pdf
{
  echo "pdf bytes: $(stat -c%s report.pdf)"
  echo "header: $(head -c 8 report.pdf)"
  echo "pages: $(grep -a -c '/Type /Page' report.pdf)"
  echo "app log: $(adb logcat -d -s TrustFrame:* | grep PDF_READY | tail -1)"
} > pdf-check.txt
cat pdf-check.txt
if [ "$(head -c 4 report.pdf)" != "%PDF" ]; then
  echo "the exported file is not a PDF"
  exit 1
fi
if [ "$(stat -c%s report.pdf)" -lt 4000 ]; then
  echo "the exported PDF is too small to be a report"
  exit 1
fi

launch --es auto_tab sanitize --es auto_sanitize roundtrip || exit 1
for i in $(seq 1 150); do adb logcat -d -s TrustFrame:* | grep -q SANITIZE_READY && break; sleep 1; done
sleep 2
adb exec-out screencap -p > sanitize-tab.png
adb shell input swipe 540 1900 540 600 300
sleep 2
adb exec-out screencap -p > sanitize-download.png

launch --es auto_tab sanitize --ez auto_drawer true || exit 1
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

launch --es auto_tab sanitize --ez auto_drawer true || exit 1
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

echo "=== batch: two different images in one pass ==="
python3 .github/make-batch-image.py
adb push batch-b.png /data/local/tmp/batch-b.png > /dev/null
adb shell run-as com.trustframe.app cp /data/local/tmp/batch-b.png cache/batch-b.png
adb shell run-as com.trustframe.app cp cache/sample-photo.jpg cache/batch-a.jpg
launch --es auto_batch_paths "batch-a.jpg,batch-b.png" --ez auto_export true || exit 1
for i in $(seq 1 200); do adb logcat -d -s TrustFrame:* | grep -q "BATCH_READY" && break; sleep 1; done
sleep 4
adb exec-out screencap -p > batch-top.png
for i in $(seq 1 10); do adb shell input swipe 540 1600 540 600 200; sleep 1; done
sleep 2
adb exec-out screencap -p > batch-buttons.png
adb exec-out run-as com.trustframe.app cat cache/trustframe-batch-report.pdf > batch-report.pdf
{
  echo "batch pdf bytes: $(stat -c%s batch-report.pdf)"
  echo "header: $(head -c 8 batch-report.pdf)"
  echo "log: $(adb logcat -d -s TrustFrame:* | grep -E 'BATCH_READY|PDF_READY batch' | tail -2)"
} > batch-check.txt
cat batch-check.txt
if [ "$(head -c 4 batch-report.pdf)" != "%PDF" ]; then
  echo "the batch export is not a PDF"
  exit 1
fi

echo "=== compare two images ==="
launch --es auto_compare_paths "batch-a.jpg,batch-b.png" --ez auto_export true || exit 1
for i in $(seq 1 200); do adb logcat -d -s TrustFrame:* | grep -q COMPARE_READY && break; sleep 1; done
sleep 4
adb exec-out screencap -p > compare-top.png
for i in $(seq 1 10); do adb shell input swipe 540 1600 540 600 200; sleep 1; done
sleep 2
adb exec-out screencap -p > compare-buttons.png
adb exec-out run-as com.trustframe.app cat cache/trustframe-comparison.pdf > compare-report.pdf
{
  echo "compare pdf bytes: $(stat -c%s compare-report.pdf)"
  echo "header: $(head -c 8 compare-report.pdf)"
  echo "log: $(adb logcat -d -s TrustFrame:* | grep -E 'COMPARE_READY|PDF_READY compare' | tail -2)"
} > compare-check.txt
cat compare-check.txt
if [ "$(head -c 4 compare-report.pdf)" != "%PDF" ]; then
  echo "the comparison export is not a PDF"
  exit 1
fi

echo "=== lab: one transform, measured ==="
launch --es auto_lab_mode roundtrip --ez auto_export true || exit 1
for i in $(seq 1 240); do adb logcat -d -s TrustFrame:* | grep -q LAB_READY && break; sleep 1; done
sleep 4
adb exec-out screencap -p > lab-top.png
for i in $(seq 1 12); do adb shell input swipe 540 1600 540 600 200; sleep 1; done
sleep 2
adb exec-out screencap -p > lab-buttons.png
adb exec-out run-as com.trustframe.app cat cache/trustframe-lab.pdf > lab-report.pdf
{
  echo "lab pdf bytes: $(stat -c%s lab-report.pdf)"
  echo "header: $(head -c 8 lab-report.pdf)"
  echo "log: $(adb logcat -d -s TrustFrame:* | grep -E 'LAB_READY|PDF_READY lab' | tail -2)"
} > lab-check.txt
cat lab-check.txt
if [ "$(head -c 4 lab-report.pdf)" != "%PDF" ]; then
  echo "the lab export is not a PDF"
  exit 1
fi

echo "=== rebuild chain ==="
launch --ez auto_rebuild true --ez auto_export true || exit 1
for i in $(seq 1 300); do adb logcat -d -s TrustFrame:* | grep -q REBUILD_READY && break; sleep 1; done
sleep 4
adb exec-out screencap -p > rebuild-top.png
for i in $(seq 1 14); do adb shell input swipe 540 1600 540 600 200; sleep 1; done
sleep 2
adb exec-out screencap -p > rebuild-buttons.png
adb exec-out run-as com.trustframe.app cat cache/trustframe-rebuild.pdf > rebuild-report.pdf
{
  echo "rebuild pdf bytes: $(stat -c%s rebuild-report.pdf)"
  echo "header: $(head -c 8 rebuild-report.pdf)"
  echo "log: $(adb logcat -d -s TrustFrame:* | grep -E 'REBUILD_READY|PDF_READY rebuild' | tail -2)"
} > rebuild-check.txt
cat rebuild-check.txt
if [ "$(head -c 4 rebuild-report.pdf)" != "%PDF" ]; then
  echo "the rebuild export is not a PDF"
  exit 1
fi

adb logcat -d > full-logcat.txt
adb logcat -d -s TrustFrame:* TrustFrameTest:* > device-report.txt
ls -la *.png *.txt
echo ok > device-pass-ok.txt
exit 0
