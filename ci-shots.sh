#!/usr/bin/env bash
# MiTao Verify: install the freshly built APK on the emulator, walk the
# main screens and capture screenshots into shots/. Run by mitao-verify.yml
# inside the android-emulator-runner script step. Never fails the job:
# whatever was captured gets published for review.
set -x
mkdir -p shots
PKG=com.mitao.player

APK="$(find app/build/outputs/apk -name '*.apk' | head -1)"
echo "APK: $APK"
# -g auto-grants runtime permissions (no notification-permission dialog
# blocking the first screen) and the per-app locale makes the app render
# Chinese (zh-CN) strings like a real user's device.
adb install -r -g "$APK" || exit 0
adb shell cmd locale set-app-locales "$PKG" --locales zh-CN 2>/dev/null || true

tap_id() {
  local id="$1"
  for attempt in 1 2 3; do
    adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
    local point
    point="$(python3 - "$id" <<'PYEOF'
import re, sys
target = sys.argv[1]
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
for m in re.finditer(r'resource-id="[^"]*:id/' + target + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    x1, y1, x2, y2 = map(int, m.groups())
    print((x1 + x2) // 2, (y1 + y2) // 2)
    break
PYEOF
)"
    if [ -n "$point" ]; then
      adb shell input tap $point
      return 0
    fi
    sleep 2
  done
  echo "tap_id: $id not found"
  return 1
}

shot() {
  adb exec-out screencap -p > "shots/$1" 2>/dev/null
  ls -lh "shots/$1"
}

adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1
# Cold start is faster than the first runs (round 3 showed the home at +7s,
# round 4 already at +5s): the app draws around +2s and the splash
# animation runs ~2.7s, so shoot it at +3s to catch a frame of the badge
# animation; the home follows at ~+9s.
sleep 3
shot 01-splash.png
sleep 6
shot 02-home.png

tap_id navTabDrama
sleep 3
shot 03-drama.png

tap_id navTabLive
sleep 3
shot 04-live.png
# Live player controls auto-hide after 5s, so the ··· button is invisible
# in 04. Tap the video area to show them, capture the top bar (with the
# ··· button and the keep star), then open the ··· menu for a shot of it.
# The outside tap afterwards dismisses the menu if it opened; the single
# BACK then exits LiveActivity as before. All steps are best-effort.
adb shell input tap 540 500
sleep 1
shot 04b-live-controls.png
tap_id mitaoMore
sleep 1
shot 04c-live-more.png
adb shell input tap 540 300
sleep 1
adb shell input keyevent BACK
sleep 2

tap_id navTabSetting
sleep 3
shot 05-my.png

tap_id navTabVod
sleep 2
shot 06-home-again.png

adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > shots/home-dump.xml 2>/dev/null
adb logcat -d 2>/dev/null | grep -i -A 8 "FATAL EXCEPTION" | head -60 > shots/crashes.txt
echo "done"
