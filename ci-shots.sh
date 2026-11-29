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
# Disable the soft keyboard for the run: seeding types a URL into the add
# dialog with `adb shell input text`, and a popped-up keyboard can cover
# the confirm button. `input text` injects key events directly, so it
# still works with the IME disabled. The emulator is discarded after
# the run, so there is nothing to re-enable.
adb shell ime disable com.android.inputmethod.latin/.LatinIME 2>/dev/null || true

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

# Like tap_id, but the live player controls auto-hide after 5s and a slow
# uiautomator dump can outlast that window (round 5 missed the ··· menu
# this way). Re-tap the video area before each retry so the controls are
# freshly shown when the dump runs. Only used for player-control ids.
tap_id_wake() {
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
    adb shell input tap 540 500
    sleep 1
  done
  echo "tap_id_wake: $id not found"
  return 1
}

adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1
# Cold start varies run to run: round 4 was already on the home at +5s,
# round 5 still pre-draw (pure black) at +3s. The ~2.7s animation starts
# when the app draws (roughly +2s to +4s), so bracket it with three shots
# a second apart; the home follows at ~+9s.
sleep 3
shot 01-splash.png
sleep 1
shot 01b-splash.png
sleep 1
shot 01c-splash.png
sleep 4
# Subscription seeding: the emulator starts with no interfaces, so the
# content states (home/drama rows, live channels, both players) could
# never be screenshotted. Add ka's real subscription through the new add
# dialog itself (which also exercises that flow): My page -> add -> type
# the URL -> confirm -> wait for the config fetch + parse. The emulator
# is fresh every run, so the add is never a duplicate. If the fetch
# fails, the walk still proceeds and the shots just show empty states.
tap_id navTabSetting
sleep 2
tap_id addConfig
sleep 2
if tap_id inputUrl; then
  adb shell input text 'https://clun.top/box.json'
  sleep 1
  # Tap a neutral spot (the 分类 label) to dismiss any keyboard, then
  # confirm. Best-effort: the confirm tap retries three times.
  adb shell input tap 100 1790
  sleep 1
  tap_id confirmBtn
  echo "seed: subscription submitted, waiting for config load"
  sleep 15
else
  echo "seed: add dialog did not open, continuing without subscription"
fi
tap_id navTabVod
sleep 6
shot 02-home.png

tap_id navTabDrama
sleep 6
shot 03-drama.png

tap_id navTabLive
sleep 6
shot 04-live.png
# The live tab now lands on the channel-list page, not the player. With
# the seeded subscription a nowCard exists, so we open a channel and
# walk the player: controls auto-hide after 5s, so the ··· button is
# invisible in 04. Tap the video area to show them and capture the top
# bar (with the ··· button and the keep star) while they are fresh, then
# open the ··· menu with the wake-tap variant. The outside tap
# afterwards dismisses the menu if it opened; the single BACK then exits
# LiveActivity as before. If seeding failed there is no nowCard and the
# player steps are skipped — the list page's empty state is what 04
# shows. All steps are best-effort.
if tap_id nowCard; then
  sleep 2
  adb shell input tap 540 500
  sleep 1
  shot 04b-live-controls.png
  tap_id_wake mitaoMore
  sleep 1
  shot 04c-live-more.png
  adb shell input tap 540 300
  sleep 1
  adb shell input keyevent BACK
  sleep 2
else
  echo "no nowCard: live player steps skipped (no subscription in emulator)"
fi

tap_id navTabSetting
sleep 3
shot 05-my.png
# Batch C: open the add-subscription sheet from the My page and capture
# it (form + category chips + recommended list), then close it with the
# x button so the walk continues on the My page. Best-effort.
tap_id addConfig
sleep 2
shot 05b-add-dialog.png
tap_id closeBtn
sleep 1
# The My page is taller than the screen: scroll down and capture the
# lower half (个性化与智能 / 数据与网络 groups + footer note) so the
# whole page is checked against the design, not just the top.
adb shell input swipe 540 1600 540 500 300
sleep 1
shot 05c-my-scrolled.png

tap_id navTabVod
sleep 2
shot 06-home-again.png

adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > shots/home-dump.xml 2>/dev/null
adb logcat -d 2>/dev/null | grep -i -A 8 "FATAL EXCEPTION" | head -60 > shots/crashes.txt
echo "done"
