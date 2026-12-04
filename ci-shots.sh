#!/usr/bin/env bash
# MiTao Verify: install the freshly built APK on the emulator, walk the
# main screens and capture screenshots into shots/. Run by mitao-verify.yml
# inside the android-emulator-runner script step. Never fails the job:
# whatever was captured gets published for review.
# NOTE 2026-11-30: the 74a5399 push of this file did not start any workflow
# run (GitHub missed the push event); this comment-only change re-triggers
# round 13. The 8s wait after opening a live channel is the only behaviour
# change in this file.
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
# Disable the soft keyboards for the run: seeding may type a URL into
# the add dialog, and a popped-up keyboard can cover the confirm button
# (round 7's seed failed, most likely this way). `input text` injects
# key events directly, so it still works with the IME disabled. The
# emulator is discarded after the run, so there is nothing to re-enable.
adb shell ime disable com.android.inputmethod.latin/.LatinIME 2>/dev/null || true
adb shell ime disable com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME 2>/dev/null || true
# Round 21: disable EVERY input method, not just the two keyboards:
# in round 20 the Google voice-typing panel survived, popped over a
# focused add-dialog field and poisoned every dump for minutes.
for IME in $(adb shell ime list -s 2>/dev/null); do adb shell ime disable "$IME" >/dev/null 2>&1 || true; done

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

# Round 22: the system's immersive-mode hint ("Viewing full screen /
# Got it") can surface late (in round 21 it appeared over the
# Following page) and while it is up, taps and backs stop reaching
# the app — the walk then sat on one page for the rest of the run.
# Dismiss it on sight; a no-op when it is not showing.
dismiss_hint() {
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  if grep -q 'Got it' /tmp/dump.xml; then
    local point
    point="$(python3 - <<'PYEOF'
import re
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
for node in re.findall(r'<node[^>]*>', xml):
    if 'text="Got it"' in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PYEOF
)"
    if [ -n "$point" ]; then
      adb shell input tap $point
      sleep 1
    fi
  fi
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

# Open the live player's ··· menu and keep it open. Rounds 12/13 missed
# it with a single wake+tap: the uiautomator dump takes 3-5s under ARM
# translation while the controls auto-hide after 5s, so the tap landed
# after the controls hid (and just toggled them back on). This loop
# re-reads the actual state each round: if the menu marker (the dialog's
# 投屏 row) is in the dump we are done; if the ··· button is in the dump
# we tap it; otherwise we wake the controls and look again.
tap_text_contains() {
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  local point
  point="$(python3 - "$1" <<'PYEOF'
import re, sys
target = sys.argv[1]
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
for node in re.findall(r'<node[^>]*>', xml):
    if 'text="' in node and target in node.split('text="', 1)[1].split('"', 1)[0]:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PYEOF
)"
  if [ -n "$point" ]; then
    adb shell input tap $point
    return 0
  fi
  return 1
}

back_to_home() {
  for attempt in 1 2 3; do
    if dump_grep 'id/navTabVod'; then
      return 0
    fi
    adb shell input keyevent BACK
    sleep 2
  done
  # Round 25: BACKs do nothing on the launcher (round 24's drama
  # block died there) — relaunch the app instead.
  if dump_grep 'Play Store'; then
    adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    sleep 6
  fi
  dump_grep 'id/navTabVod'
}

open_live_menu() {
  for attempt in 1 2 3 4; do
    adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
    if grep -q '投屏' /tmp/dump.xml; then
      echo "open_live_menu: menu open (attempt $attempt)"
      return 0
    fi
    local point
    point="$(python3 - <<'PYEOF'
import re
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
m = re.search(r'resource-id="[^"]*:id/mitaoMore"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if m:
    x1, y1, x2, y2 = map(int, m.groups())
    print((x1 + x2) // 2, (y1 + y2) // 2)
PYEOF
)"
    if [ -n "$point" ]; then
      adb shell input tap $point
    else
      adb shell input tap 540 500
    fi
    sleep 1
  done
  echo "open_live_menu: menu not confirmed open"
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
# dialog itself (which also exercises that flow). Primary path: expand
# the recommended list and tap the first row's "+" (Clun自用) — no
# typing, no soft keyboard involved. Fallback: type the URL and confirm
# (round 7's typed seed failed, most likely a keyboard covering the
# confirm button, so the coordinate tap that probably dismissed the
# sheet is gone). The emulator is fresh every run, so the add is never
# a duplicate. After the attempt, capture a check shot + the current
# hierarchy so a failed seed is diagnosable from the artifacts.
tap_id navTabSetting
sleep 2
tap_id addConfig
sleep 2
SEEDED=0
if tap_id recToggle; then
  sleep 1
  if tap_id recAdd; then
    SEEDED=1
    echo "seed: added Clun自用 via recommended row"
  fi
fi
if [ "$SEEDED" = "0" ] && tap_id inputUrl; then
  adb shell input text 'https://clun.top/box.json'
  sleep 1
  if tap_id confirmBtn; then
    SEEDED=1
    echo "seed: subscription submitted via typed URL"
  fi
fi
if [ "$SEEDED" = "0" ]; then
  echo "seed: FAILED to add subscription, continuing without it"
fi
# The recommended-row path leaves the dialog open (the typed path
# dismisses itself); close it either way so the wait and the walk
# happen on the page behind it, not on the sheet.
tap_id closeBtn || true
sleep 2
# Round 21: verify the add dialog really closed; if it is still up,
# tap its x by coordinates (geometry from the round-20 shots) and
# back out, so the walk never runs against a stuck sheet.
adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
if grep -q '添加订阅源' /tmp/dump.xml; then adb shell input tap 993 553; sleep 1; adb shell input keyevent BACK; sleep 1; fi
sleep 13
shot 02-seed-check.png
adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > shots/seed-dump.xml 2>/dev/null
tap_id navTabVod
sleep 6
shot 02-home.png
sleep 12
shot 02b-home-later.png

tap_id navTabDrama
# The drama home site is a py spider whose first run under ARM
# translation is slow (round 8's 6s wait only caught the spinner).
sleep 15
shot 03-drama.png

tap_id navTabLive
# Same for the live playlist fetch (now parsed in the background by
# the fragment itself on first open).
sleep 15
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
# Round 21: the playlist parse sometimes needs longer than the first
# 15s (round 20's nowCard was not ready and the whole player block
# was skipped), so retry the tap before giving up on the block.
NOW_OK=0
for TRY in 1 2 3 4; do
  if tap_id nowCard; then NOW_OK=1; break; fi
  sleep 10
done
if [ "$NOW_OK" = "1" ]; then
  # Give the stream time to actually start: in round 12 the player was
  # still buffering 2s after the tap, so the wake tap could not show the
  # controls and the ··· tap missed all three retries (the menu never
  # opened). 8s is past the start in every run so far.
  sleep 8
  adb shell input tap 540 500
  sleep 1
  shot 04b-live-controls.png
  open_live_menu
  shot 04c-live-more.png
  # Round 16-18: from the open more menu, open the share sheet and
  # shoot it (dark sheet + app targets + copy row), then close it.
  # tap_text kept missing the row (rounds 16/17), so tap the row's
  # known position directly (2nd row of the open menu), fall back
  # to tap_text, and save the hierarchy for diagnosis either way.
  sleep 2
  adb shell input tap 400 1888
  sleep 2
  if ! dump_grep '复制文案'; then
    tap_text 分享
    sleep 2
    dump_grep '复制文案' || true
  fi
  cp /tmp/dump.xml shots/share-dump.xml 2>/dev/null || true
  shot 04e-live-share.png
  adb shell input keyevent BACK
  sleep 1
  adb shell input tap 540 300
  sleep 1
  adb shell input keyevent BACK
  sleep 2
  # Back on the list page: the playlist parse (~15-20s) has finished by
  # now, so re-shoot it — the 04 shot above catches the page mid-load
  # (blank dark) and never proves the content state.
  sleep 3
  shot 04d-live.png
else
  echo "no nowCard: live player steps skipped (no subscription in emulator)"
fi
# Round 20: the live player in landscape (channel/EPG side panel).
tap_id navTabLive
sleep 3
# Round 34: the list can be scrolled from the earlier live steps, so
# the now-card is off-screen and its tap fails (30/53 missing this
# round) — scroll back to the top, retry the tap once, then gate on
# the player's control bar being in the tree after a wake tap.
adb shell input swipe 540 800 540 1600 300
sleep 1
if ! tap_id nowCard; then
  sleep 3
  tap_id nowCard || true
fi
adb shell input tap 540 500
sleep 1
if dump_grep 'mitaoMore'; then
  sleep 8
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1
  sleep 3
  adb shell input tap 1200 500
  sleep 1
  shot 30-live-land.png
  # Batch 13: the fullscreen live chrome is the design's minimal
  # bar, and 频道 opens the right-edge channel/EPG side panel.
  tap_id_wake mitaoFsChannels || true
  sleep 3
  shot 53-live-lp-panel.png
  adb shell input tap 300 500
  sleep 1
  adb shell settings put system user_rotation 0
  adb shell settings put system accelerometer_rotation 1
  sleep 2
  adb shell input keyevent BACK
  sleep 2
fi
dismiss_hint
# Round 26: the live block can end on the launcher (round 25's 03b
# and 05 were both the launcher) — make sure the app is foreground
# before re-shooting the drama page and moving on to My.
ensure_in_app
# Second look at the drama page: by now its spider has had ~40s total,
# so a slow first load should have landed.
tap_id navTabDrama
sleep 3
shot 03b-drama.png

ensure_in_app
tap_id navTabSetting
sleep 3
shot 05-my.png
# Batch C: open the add-subscription sheet from the My page and capture
# it (form + category chips + recommended list), then close it with the
# x button so the walk continues on the My page. Best-effort.
tap_id addConfig
sleep 2
shot 05b-add-dialog.png
# (The scan capture moved to the end of the walk in round 21: the
# emulator's missing camera makes ZXing show an error dialog, and in
# round 20 that detour left this dialog stuck open for the whole
# My-page block.)
tap_id closeBtn
sleep 1
adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
if grep -q '添加订阅源' /tmp/dump.xml; then adb shell input tap 993 553; sleep 1; adb shell input keyevent BACK; sleep 1; fi
# The My page is taller than the screen: scroll down twice and capture
# the lower half (个性化与智能 / 数据与网络 groups + footer note) so
# the whole page is checked against the design, not just the top. One
# swipe only reached the 个性化与智能 group in round 7.
adb shell input swipe 540 1600 540 500 300
sleep 1
adb shell input swipe 540 1600 540 500 300
sleep 1
adb shell input swipe 540 1600 540 500 300
sleep 1
shot 05c-my-scrolled.png

# Round 20: walk EVERY My-page destination (ka: 没走的全走). mtap is a
# self-contained tap-by-exact-text that scrolls the page down between
# tries (the settings rows sit below the fold; tap_text is only
# defined further down this script).
mtap() {
  dismiss_hint
  for attempt in 1 2 3 4; do
    adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
    local point
    point="$(python3 - "$1" <<'PYEOF'
import re, sys
target = sys.argv[1]
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
for node in re.findall(r'<node[^>]*>', xml):
    if 'text="' + target + '"' in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PYEOF
)"
    if [ -n "$point" ]; then
      adb shell input tap $point
      return 0
    fi
    adb shell input swipe 540 1600 540 600 300
    sleep 1
  done
  echo "mtap: $1 not found"
  return 1
}

# Round 22: make sure we are actually on the My page (any scroll
# depth: its section labels are the markers) before navigating from
# it. Backs out of whatever is covering it first; if that fails,
# hard-recover by relaunching the app onto the My tab. Round 21 sat
# trapped on the Following page for most of the run because nothing
# verified the exit.
ensure_my_page() {
  dismiss_hint
  for try in 1 2 3; do
    adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
    if grep -q 'id/navTabSetting' /tmp/dump.xml && grep -q '订阅管理\|播放与内容\|数据与网络' /tmp/dump.xml; then return 0; fi
    # Round 23: if the walk already fell out to the launcher, BACK
    # presses there only churn the launcher (round 22 exited the app
    # exactly this way) — go straight to the hard recovery instead.
    if grep -q 'Play Store' /tmp/dump.xml && grep -q 'Gmail' /tmp/dump.xml; then
      echo "ensure_my_page: on the launcher, skipping BACK churn"
      break
    fi
    adb shell input keyevent BACK
    sleep 2
    dismiss_hint
  done
  echo "ensure_my_page: hard recovery via relaunch"
  adb shell am force-stop "$PKG"
  sleep 1
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 6
  tap_id navTabSetting || true
  sleep 2
}

# Round 23: cheap foreground guard for the long tail sections. If no
# node in the current hierarchy belongs to our package, the walk fell
# out of the app (launcher, dialer, ...) — relaunch instead of letting
# the section's taps wander another app.
ensure_in_app() {
  dismiss_hint
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  if grep -q "$PKG" /tmp/dump.xml; then return 0; fi
  echo "ensure_in_app: app not foreground, relaunching"
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 6
}

setpage() {
  # $1 = My-page row label, $2 = shot base name. Opens the settings
  # subpage, shoots it, scrolls for a second shot, then goes back.
  # Round 21: shots are NOT gated on the tap's exit code (in round 20
  # every gated shot silently vanished while stray taps wandered the
  # settings pages); always shoot so a failure is diagnosable, and
  # verify we are back on the My page (its 我的收藏 row visible)
  # before returning, pressing BACK again if a sub-sheet or subpage
  # is still up.
  ensure_my_page
  mtap "$1" || true
  sleep 2
  shot "$2.png"
  adb shell input swipe 540 1600 540 600 300
  sleep 1
  adb shell input swipe 540 1600 540 600 300
  sleep 1
  shot "$2b.png"
  adb shell input keyevent BACK
  sleep 2
  for BACKTRY in 1 2; do
    adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
    if grep -q '我的收藏\|订阅管理\|数据与网络' /tmp/dump.xml; then break; fi
    adb shell input keyevent BACK
    sleep 2
  done
}

# Back to the top of the My page for the 常用入口 rows.
adb shell input swipe 540 600 540 1600 300
sleep 1
adb shell input swipe 540 600 540 1600 300
sleep 1
adb shell input swipe 540 600 540 1600 300
sleep 1
ensure_my_page
mtap 我的收藏 || true; sleep 3; shot 10-keep.png; adb shell input keyevent BACK; sleep 2; ensure_my_page
mtap 观看历史 || true; sleep 3; shot 11-history.png; adb shell input keyevent BACK; sleep 2; ensure_my_page
mtap 我的追更 || true; sleep 3; dismiss_hint; shot 12-following.png; adb shell input keyevent BACK; sleep 2; ensure_my_page
mtap 本地文件 || true; sleep 3; shot 13-files.png; adb shell input keyevent BACK; sleep 2; ensure_my_page
# Settings subpages (upstream pages behind the My-page index rows).
setpage 播放设置 14-set-player
setpage 增强功能 15-set-enhance
setpage 去广告 16-set-ad
setpage 弹幕设置 17-set-danmaku
setpage 字幕设置 18-set-subtitle
setpage TMDB 19-set-tmdb
setpage "AI 服务" 20-set-ai
setpage 个性设置 21-set-personal
# Dialog-style rows: appearance picker, DoH picker, app lock, about.
# Round 24: this block needs the My page itself, not just the app in
# the foreground — in rounds 22/23 the taps wandered the home page and
# the BACKs exited to the launcher, losing all four shots.
ensure_my_page
mtap 外观与语言 || true; sleep 2; shot 22-appearance.png
# Batch 13: theme mode must visibly flip the MiTao pages (they used
# to hardcode the dark palette, so 浅色 changed nothing). Flip to
# light, shoot the appearance page + My + home, then restore dark
# so the rest of the walk keeps its usual baseline.
tap_id chipLight || true; sleep 3; shot 41-theme-light.png
adb shell input keyevent BACK; sleep 1; shot 42-theme-light-my.png
tap_id navTabVod || true; sleep 3; shot 43-theme-light-home.png
tap_id navTabSetting || true; sleep 2
mtap 外观与语言 || true; sleep 2; tap_id chipDark || true; sleep 3
adb shell input keyevent BACK; sleep 1
mtap DoH || true; sleep 2; shot 25-doh.png; adb shell input keyevent BACK; sleep 1
mtap 应用锁 || true; sleep 2; shot 23-applock.png; tap_id closeBtn || true; sleep 1
mtap 关于秘桃影视 || true; sleep 2; shot 24-about.png; adb shell input keyevent BACK; sleep 1

tap_id navTabVod
# Round 8's 2s wait only caught the reload spinner.
sleep 6
shot 06-home-again.png
ensure_in_app
# Round 20: the category page behind a row's 更多, then the search
# page and a real search's results.
# Round 25: the row label is "更多 ›", so exact-text mtap never
# matched it (rounds 23/24) — tap by contains, with mtap's scrolling
# as the fallback bringer-into-view.
tap_text_contains 更多 || { mtap 更多 || true; tap_text_contains 更多 || true; }
sleep 4
# Round 24: verify the category page really opened (its filter bar
# only exists in FolderActivity); retry the tap once if not, and only
# BACK out when it opened — a blind BACK on the home page exits the
# app and cost round 23 its search shots.
CATOPEN=0
for TRY in 1 2; do
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  # Open = the filter bar exists OR we simply left home (nav tabs
  # gone). The bar alone is not a reliable marker: for a class with
  # no filters it stays GONE and never appears in the dump — that
  # fooled this check for three rounds.
  if grep -q 'filterBar' /tmp/dump.xml || ! grep -q 'id/navTabVod' /tmp/dump.xml; then CATOPEN=1; break; fi
  if [ "$TRY" = 1 ]; then tap_text_contains 更多 || true; sleep 4; fi
done
shot 32-category.png
# Leave FolderActivity via back_to_home — it presses BACK until the
# home tabs appear (with launcher recovery). Run it unconditionally:
# on home it returns at once, and a misread CATOPEN can no longer
# strand the walk inside the category page.
back_to_home
sleep 1
ensure_in_app
tap_id search || true
sleep 3
shot 26-search.png
# Round 31: adb's `input text` cannot send CJK characters at all —
# that, not the taps, is why the typed keyword never landed in six
# rounds. Try typing anyway, then fall back to a hot-list chip: a
# chip tap runs the exact same search path (onItemClick) and lands
# on the same results page.
tap_id keyword || { adb shell input tap 540 210; sleep 1; }
adb shell input text '万妖图录传'
sleep 1
adb shell input keyevent 66
sleep 15
if ! dump_grep '万妖图录传'; then
  # Tap the 醒来 chip by coordinates, no dump involved. (Round 32's
  # y=490 was an eyeball estimate and landed above the chip; the
  # measured centre of the chip on the 1080x2400 frame is (87,550).
  # The chip's own click handler submits the search directly.)
  adb shell input tap 87 550
  sleep 1
  adb shell input keyevent 66
  sleep 15
fi
if dump_grep '电视榜'; then
  # Still on the search home (the results page has no hot lists) —
  # one id-based attempt with the same ENTER submit.
  tap_text '醒来' || true
  sleep 1
  adb shell input keyevent 66
  sleep 15
fi
shot 27-search-results.png
adb shell input keyevent BACK
sleep 1
ensure_in_app

# Round 15: the picker, VOD player and short-drama player again, with
# round 14's failure modes fixed:
# - round 14's single BACK did not leave VideoActivity, so the "drama"
#   steps ran inside the VOD player; back_to_home now presses BACK
#   until the bottom nav is actually in the hierarchy.
# - the drama tab is confirmed via the nav pill position before the
#   poster tap, and the drama page gets a pre-tap shot (08a) so a
#   failure is diagnosable without another round.
# - the VOD opened is a series (second home row) so the player page
#   carries the episode grid, segment tabs and the eligible 追更
#   action; playback gets a longer wait and one 重试 tap if the
#   no-data overlay appears.
dump_grep() {
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  grep -q "$1" /tmp/dump.xml
}

tap_text() {
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  local point
  point="$(python3 - "$1" <<'PYEOF'
import re, sys
target = sys.argv[1]
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
for node in re.findall(r'<node[^>]*>', xml):
    if 'text="' + target + '"' in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PYEOF
)"
  if [ -n "$point" ]; then
    adb shell input tap $point
    return 0
  fi
  echo "tap_text: $1 not found"
  return 1
}

ensure_in_app
# Round 34: the search block can leave the walk sitting on the
# search page (round 34's 09/50/51 all showed it and the picker was
# never exercised) — go home first, and if the picker did not open,
# go home and retry once.
back_to_home
sleep 1
tap_id switchSite || true
sleep 2
if ! dump_grep 'editToggle'; then
  back_to_home
  sleep 1
  tap_id switchSite || true
  sleep 2
fi
shot 09-site-picker.png
# Batch 13: edit mode grows in-row 移到 buttons on every row (the
# old system chooser dialog is gone) and the search box filters.
# Screenshot only — never tap a move button here, it would
# reclassify a site the later blocks depend on.
tap_id editToggle || true; sleep 1; shot 50-picker-edit.png
tap_id search || true; sleep 1; adb shell input text 360; sleep 1; shot 51-picker-search.png
adb shell input keyevent BACK; sleep 1
adb shell input tap 540 300
sleep 1
# Second home row, first poster: a series, so the player page carries
# the episode grid + segment tabs and the 追更 action is eligible.
adb shell input tap 167 1800
sleep 20
if dump_grep '暂无播放数据'; then
  tap_text 重试
  sleep 12
fi
adb shell input tap 540 500
sleep 1
shot 07-vod-player.png
# Round 17: portrait playback starts slowly in the emulator; wait
# longer and take a second shot as playback evidence (no tap — the
# video frame itself is the evidence).
sleep 15
shot 07c-vod-playing.png
# Round 22: favorite + follow this series so the late revisit of
# the Keep/History/Following pages has real data to show (their
# content states, not just the empty states).
tap_id keepAction || true
sleep 1
tap_id following || true
sleep 1
# Round 23: the MiTao speed popover (vertical frosted column) and the
# film detail page, both new in this batch. Wake the controls first;
# the popover dismisses on an outside tap, the detail page via BACK.
adb shell input tap 540 500
sleep 1
tap_id_wake speed || true
# Round 24: shoot immediately — round 23's extra sleep let the
# controls (and the popover's anchor) hide before the shot.
sleep 1
shot 40-speed-pop.png
adb shell input tap 540 400
sleep 1
tap_id mitaoDetail || true
sleep 3
shot 39-detail.png
adb shell input keyevent BACK
sleep 2
adb shell input swipe 540 1400 540 700 300
sleep 1
adb shell input swipe 540 1400 540 700 300
sleep 1
shot 07b-vod-episodes.png
# Round 20: the cast device panel (··· menu -> 投屏, same bottom
# sheet geometry as live) and the landscape player.
open_live_menu
sleep 1
adb shell input tap 400 1638
sleep 2
# Round 25: only BACK out of what actually opened. In round 24 the
# cast sheet never opened and the two blind BACKs exited first the
# player, then the app — the drama block ran on the launcher.
CASTOPEN=0
if dump_grep '投屏到'; then CASTOPEN=1; fi
shot 29-cast.png
if [ "$CASTOPEN" = 1 ]; then
  adb shell input keyevent BACK
  sleep 1
  if dump_grep '后台播放'; then adb shell input keyevent BACK; sleep 1; fi
elif dump_grep '后台播放'; then
  adb shell input keyevent BACK
  sleep 1
fi
# Round 24: only rotate when the player is still foreground (its
# control bar carries mitaoMore in both orientations). In round 23
# the BACKs had already exited to the home page, and the landscape
# tap on the hero opened the player IN LANDSCAPE, which crashed on
# the portrait-only detail view (fixed in the app since; still, do
# not tap blind).
LANDOK=0
if dump_grep 'mitaoMore'; then LANDOK=1; fi
if [ "$LANDOK" = 0 ]; then
  # Controls asleep hide the ··· button from the accessibility tree
  # entirely (round 25's gate failed for exactly this) — wake the
  # player with a centre tap and check again.
  adb shell input tap 540 500
  sleep 1
  if dump_grep 'mitaoMore'; then LANDOK=1; fi
fi
if [ "$LANDOK" = 0 ]; then
  # Round 39: the cast/detail steps drifted off the player entirely
  # (28 fell to the else branch and the whole fullscreen block was
  # skipped, so the batch-18 sheet fix got no landscape proof).
  # Re-enter the player the same way the VOD block does and check
  # once more before giving up on the block.
  back_to_home
  sleep 1
  adb shell input tap 167 1800
  sleep 20
  if dump_grep '暂无播放数据'; then
    tap_text 重试
    sleep 12
  fi
  adb shell input tap 540 500
  sleep 1
  if dump_grep 'mitaoMore'; then LANDOK=1; fi
fi
if [ "$LANDOK" = 1 ]; then
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1
  sleep 3
  # Round 34: rotation + a single fullscreen tap both missed this
  # round (28/40 came out portrait). Retry until the fullscreen-only
  # chrome is actually in the accessibility tree: asleep/GONE views
  # are absent from the dump, so mitaoFsEpisodes only appears once
  # the new fullscreen bar is really showing. The fullscreen button
  # is a toggle — do not tap it again after this loop.
  FSOK=0
  for attempt in 1 2 3; do
    adb shell input tap 1200 500
    sleep 1
    tap_id_wake fullscreen || true
    sleep 2
    dismiss_hint
    adb shell input tap 1200 500
    sleep 1
    if dump_grep 'mitaoFsEpisodes'; then FSOK=1; break; fi
    adb shell settings put system user_rotation 1
    sleep 2
  done
  echo "fullscreen chrome reached: $FSOK"
  shot 28-vod-land.png
  dismiss_hint
  tap_id_wake speed || true
  sleep 1
  dismiss_hint
  shot 40-speed-pop.png
  adb shell input tap 600 400
  sleep 1
  # Batch 13: the fullscreen chrome is now the design's minimal bar
  # (back + title + ···, one bottom row). The ··· sheet must render
  # whole in fullscreen (it used to clip off the bottom edge), and
  # 选集 opens the right-edge side panel instead of a bottom dialog.
  tap_id_wake mitaoMore || true
  sleep 1
  dismiss_hint
  shot 44-fs-more.png
  adb shell input keyevent BACK
  sleep 1
  tap_id_wake mitaoFsEpisodes || true
  sleep 2
  shot 45-fs-lp-panel.png
  adb shell input tap 1900 400
  sleep 2
  shot 46-fs-lp-after.png
  adb shell input tap 300 500
  sleep 1
  # Batch 13: 悬窗 from the ··· menu must actually enter PiP (the
  # menu handler used to be gated by a portrait-button visibility
  # predicate that forbids fullscreen). The shot should show the
  # launcher with a small PiP window; ensure_in_app relaunches,
  # which also pops the app back out of PiP.
  tap_id_wake mitaoMore || true
  sleep 1
  tap_text 悬窗 || true
  sleep 3
  shot 47-pip.png
  ensure_in_app
else
  shot 28-vod-land.png
fi
adb shell settings put system user_rotation 0
adb shell settings put system accelerometer_rotation 1
sleep 2
back_to_home
sleep 1
# Confirm the drama tab is really selected (nav pill over tab 2)
# before tapping anything.
for attempt in 1 2 3; do
  tap_id navTabDrama
  sleep 2
  adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
  pill_x="$(python3 - <<'PYEOF'
import re
xml = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
m = re.search(r'resource-id="[^"]*:id/navPill"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if m:
    x1, y1, x2, y2 = map(int, m.groups())
    print((x1 + x2) // 2)
PYEOF
)"
  if [ -n "$pill_x" ] && [ "$pill_x" -ge 300 ] && [ "$pill_x" -le 530 ]; then
    echo "drama tab confirmed (pill x=$pill_x)"
    break
  fi
  echo "drama tab not confirmed (pill x=$pill_x), retrying"
done
# The drama spider's first run is slow (round 17: still empty
# after 15s). Wait until a category row actually renders (rows
# carry a 「更多」 header) before capturing the page.
for i in $(seq 1 8); do
  if dump_grep '更多'; then break; fi
  sleep 8
done
shot 08a-drama-page.png
adb shell input tap 167 1215
sleep 15
if dump_grep '暂无播放数据'; then
  tap_text 重试
  sleep 10
fi
adb shell input tap 540 500
sleep 1
# Round 16: the first fullscreen entry shows the system's immersive
# hint ("Viewing full screen" / "Got it") over the player — dismiss
# it, re-wake the controls, then shoot. No-op when it never appears.
tap_text "Got it"
sleep 2
adb shell input tap 540 500
sleep 1
shot 08-drama-player.png
# Round 21: the episode panel is now the MiTao bottom sheet (poster
# header + 简介/选集 tabs + red current cell), opened from the
# bottom glass bar's 选集 pill (id mitaoDramaEpisodes). Wake-tap it,
# shoot the 选集 tab, then switch to the 简介 tab for a second shot
# and close the sheet with BACK.
dismiss_hint
tap_id_wake mitaoDramaEpisodes
sleep 2
# Round 26: if the id tap missed (round 25's uiautomator dump crash
# starved it), fall back to the bar's on-screen centre — geometry
# from round 25's drama player shot.
if ! dump_grep '简介'; then
  adb shell input tap 450 2325
  sleep 2
fi
shot 08b-drama-episodes.png
cp /tmp/dump.xml shots/drama-dump.xml 2>/dev/null || true
if tap_text '简介'; then
  sleep 2
  shot 08c-drama-episodes.png
  adb shell input keyevent BACK
  sleep 1
fi
# Batch 13: episode counts are per-flag data. Switch to the second
# flag in the portrait body and reopen the panel — its header must
# show that flag's own 全N集 (the phone report claimed every drama
# shows only 3 episodes; this proves what each flag really carries).
# Round 34: in a drama session the flags live only inside the
# episode panel (there is no :id/flag strip in the player tree, so
# the old extraction never matched). Reopen the panel and pick the
# second flag capsule among its clickable text views, skipping the
# tabs, the segment tabs and episode numbers.
dismiss_hint
tap_id_wake mitaoDramaEpisodes || true
sleep 2
if ! dump_grep '简介'; then
  adb shell input tap 450 2325
  sleep 2
fi
adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > /tmp/dump.xml 2>/dev/null
FLAGXY="$(python3 - <<'PYEOF'
import re
data = open('/tmp/dump.xml', encoding='utf-8', errors='ignore').read()
cands = []
for m in re.finditer(r'text="([^"]*)"[^>]*clickable="true"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', data):
    text = m.group(1)
    x1, y1, x2, y2 = map(int, m.groups()[1:])
    if not text or len(text) > 14: continue
    if re.fullmatch(r'\d+(-\d+)?', text): continue
    if text in ('简介', '选集'): continue
    if y1 < 600 or (y2 - y1) > 140: continue
    cands.append((y1, x1, (x1 + x2) // 2, (y1 + y2) // 2))
cands.sort()
if len(cands) >= 2:
    row_y = cands[0][0]
    row = [c for c in cands if abs(c[0] - row_y) < 60]
    row.sort(key=lambda c: c[1])
    if len(row) >= 2:
        print(str(row[1][2]) + ' ' + str(row[1][3]))
PYEOF
)"
if [ -n "$FLAGXY" ]; then
  adb shell input tap $FLAGXY
  sleep 8
  shot 52-drama-flag2-panel.png
  adb shell input keyevent BACK
  sleep 1
fi
adb shell input keyevent BACK
sleep 1
adb shell input keyevent BACK
sleep 1
adb shell input keyevent BACK
sleep 2

adb shell uiautomator dump /sdcard/dump.xml >/dev/null 2>&1
adb exec-out cat /sdcard/dump.xml > shots/home-dump.xml 2>/dev/null
# Round 22: revisit the three library pages now that the VOD block
# has played (and favorited/followed) a series, so their content
# states are captured too, not just the empty states.
tap_id navTabSetting
sleep 2
ensure_my_page
adb shell input swipe 540 600 540 1600 300
sleep 1
adb shell input swipe 540 600 540 1600 300
sleep 1
mtap 我的收藏 || true; sleep 3; shot 36-keep-data.png; adb shell input keyevent BACK; sleep 2; ensure_my_page
mtap 观看历史 || true; sleep 3; shot 37-history-data.png; adb shell input keyevent BACK; sleep 2; ensure_my_page
mtap 我的追更 || true; sleep 3; dismiss_hint; shot 38-following-data.png; adb shell input keyevent BACK; sleep 2; ensure_my_page

# Round 21: the scan page, captured near the end (round 20's
# mid-walk scan detour left the add dialog stuck over the My page).
# Reopen the add dialog and tap its scan chip; the emulator has no
# camera, so ZXing shows a camera-error dialog — dismiss it, then
# shoot the scanner UI behind it and back out.
tap_id navTabSetting
sleep 2
tap_id addConfig
sleep 2
if tap_id scanBtn; then
  sleep 3
  tap_text '确定' || true
  sleep 1
  shot 31-scan.png
  adb shell input keyevent BACK
  sleep 1
fi
tap_id closeBtn || true
sleep 1
# Round 20: the app-lock screen, attempted LAST so a failure costs
# nothing (the run is already complete). The PIN row's first toggle
# prompts for a PIN and then enables itself; relaunch and capture
# the lock screen, then try the on-screen pad (digits are text).
# Round 21: if the walk ended on the launcher (round 20's drama
# backs exited the app), relaunch first so this runs inside it.
if ! dump_grep 'id/navTabVod'; then
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 6
fi
tap_id navTabSetting
sleep 2
# Round 24: round 23's finale never engaged the lock (the PIN-set
# taps missed), so 34 caught the home page mid-load. Set the PIN
# with a fallback tap target, then after the relaunch POLL for the
# lock screen before shooting; one full retry if it never appears.
set_pin_and_lock() {
  mtap 应用锁 || true
  sleep 2
  if tap_id pinRow || tap_id lockPinSwitch; then
    sleep 2
    adb shell input text '1111'
    sleep 1
    tap_text 确定
    sleep 1
  fi
  tap_id closeBtn || true
  sleep 1
  adb shell am force-stop "$PKG"
  sleep 1
  adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
}
wait_lock_screen() {
  for W in 1 2 3 4 5 6; do
    sleep 3
    if dump_grep '秘桃影视已锁定'; then return 0; fi
  done
  return 1
}
set_pin_and_lock
if ! wait_lock_screen; then
  tap_id navTabSetting || true
  sleep 2
  set_pin_and_lock
  wait_lock_screen || true
fi
shot 34-lock-screen.png
tap_text 1
sleep 1
tap_text 1
sleep 1
tap_text 1
sleep 1
tap_text 1
sleep 3
shot 35-after-unlock.png
adb logcat -d 2>/dev/null | grep -i -A 8 "FATAL EXCEPTION" | head -60 > shots/crashes.txt
echo "done"
