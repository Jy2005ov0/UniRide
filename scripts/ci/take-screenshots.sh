#!/usr/bin/env bash
# Walks through every screen of UniRide on a running emulator and saves a
# screenshot of each into the folder given as $2 (used for the README).
# Usage: take-screenshots.sh path/to/app-debug.apk out-dir
set -u
APK="$1"; OUT="$2"; PKG=my.edu.utar.uniride
mkdir -p "$OUT"
adb install -r "$APK" >/dev/null
adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell pm clear $PKG >/dev/null

# Clean status bar: fixed clock, full battery and signal, no notifications.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 0800
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4
demo notifications -e visible false

ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml; }

centre() {  # centre of the first node whose attribute $1 equals $2
  ui | python3 -c '
import re, sys
xml, attr, want = sys.stdin.read(), sys.argv[1], sys.argv[2]
for n in re.finditer(r"<node [^>]*>", xml):
    m = re.search(" " + attr + r"=\"([^\"]*)\"", n.group(0))
    if m and m.group(1) == want:
        a, b, c, d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n.group(0)).groups())
        print((a + c) // 2, (b + d) // 2); break
' "$1" "$2"
}
# The emulator's own apps sometimes freeze and show "isn't responding" over UniRide; tap Wait.
dismiss_anr() {
  local xy; xy=$(centre resource-id "android:id/aerr_wait")
  [ -n "$xy" ] && { echo "dismissed a system 'not responding' dialog"; adb shell input tap $xy; sleep 2; }
}
tap_id()   { dismiss_anr;  local xy; xy=$(centre resource-id "$PKG:id/$1"); [ -n "$xy" ] && adb shell input tap $xy || echo "missing id $1"; sleep 2; }
tap_text() { dismiss_anr;  local xy; xy=$(centre text "$1"); [ -n "$xy" ] && adb shell input tap $xy || echo "missing text $1"; sleep 2; }
type_id()  { tap_id "$1"; adb shell input text "$2"; }
shot()     { sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/$1.png"; echo "saved $1.png"; }

adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
adb shell am start -W -n $PKG/.LoginActivity >/dev/null
sleep 3; dismiss_anr
shot 01-login 1

tap_id link_register
shot 02-register
type_id name "Wei Jiun"
type_id email "weijiun@gmail.com"
type_id password "secret123"
type_id confirm "secret123"
tap_id btn_register
shot 03-register-error 1
tap_id email; adb shell input keyevent KEYCODE_MOVE_END
for i in $(seq 1 20); do adb shell input keyevent KEYCODE_DEL; done
adb shell input text "weijiun@1utar.my"
tap_id btn_register
shot 04-find 4

tap_text "Commute"
shot 05-find-commute

tap_text "All"
tap_id route
shot 06-ride-detail 12

tap_id btn_book
shot 07-booked 1
tap_id popup_primary   # View my trips
tap_id tab_post
shot 08-post 3
tap_text "More"
shot 08b-date-picker 1
tap_id popup_primary
# "Other" is at the end of the scrolling row of times: swipe the row left first.
xy=$(centre text "8:00 am"); [ -n "$xy" ] && adb shell input swipe 900 ${xy#* } 100 ${xy#* } 400; sleep 1
tap_text "Other"
shot 08c-time-picker 1
tap_id popup_primary

tap_id tab_trips
shot 09-trips 3
tap_id route
sleep 8
tap_id btn_rate
tap_id star4
shot 10-rate 1
adb shell input tap $(centre resource-id "$PKG:id/popup_primary")
shot 10b-rated 0.8   # the banner stays for about 2 seconds
sleep 3
adb shell input keyevent KEYCODE_BACK; sleep 2

tap_id tab_impact
shot 11-impact 3

tap_id tab_search
tap_id avatar
shot 12-profile 2
tap_id profile_lang
shot 14-language 1
tap_text "中文 (简体)"
shot 15-find-chinese 4
tap_id avatar
tap_id profile_lang
tap_text "English"
sleep 3

# Guest mode: browse is allowed, booking asks to log in.
tap_id avatar
tap_id popup_primary   # Log out
tap_id btn_guest
tap_id route
sleep 6
tap_id btn_book
shot 13-guest-prompt 2
demo exit
ls -la "$OUT"
