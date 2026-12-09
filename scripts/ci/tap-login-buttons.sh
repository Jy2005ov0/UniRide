#!/usr/bin/env bash
# Drives the login screen on a running emulator the way a person would:
# taps each button and checks which activity is on screen afterwards.
# Usage: tap-login-buttons.sh path/to/app-debug.apk
set -u
APK="$1"
PKG=my.edu.utar.uniride
FAILS=0

adb install -r "$APK" >/dev/null
# The app asks to show notifications after logging in (Android 13+); allow it so the pop-up does not cover the app.
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
# Keep the on-screen keyboard from covering the buttons while typing.
adb shell settings put secure show_ime_with_hard_keyboard 0
# Switch off the on-screen keyboards so they never cover buttons; "input text" still types.
# (Closing the keyboard with ESC is not safe: on Android 8 ESC acts as Back.)
for ime in $(adb shell ime list -s | tr -d '\r'); do adb shell ime disable "$ime" >/dev/null; done

top() {   # name of the resumed activity, e.g. .MainActivity
  adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' \
    | grep -oE "$PKG/[.A-Za-z]+" | sed "s#$PKG/##; s#.*\.#.#"
}

ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml; }

find_text() {  # print the centre of the visible, clickable view whose text is exactly $1
  ui | python3 -c '
import re, sys
xml, want = sys.stdin.read(), sys.argv[1]
hits = []
for n in re.finditer(r"<node [^>]*>", xml):
    t = re.search(r" text=\"([^\"]*)\"", n.group(0))
    if t and t.group(1) == want and "clickable=\"true\"" in n.group(0):
        hits.append(n.group(0))
if hits:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", hits[0]).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1"
}

tap_id() {     # tap the view with resource id $1
  local xy
  xy=$(ui | python3 -c '
import re, sys
xml, want = sys.stdin.read(), sys.argv[1]
for n in re.finditer(r"<node [^>]*>", xml):
    if " resource-id=\"" + want + "\"" in n.group(0):
        a, b, c, d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n.group(0)).groups())
        print((a + c) // 2, (b + d) // 2); break
' "$PKG:id/$1")
  if [ -z "$xy" ]; then echo "  could not find id $1 on screen"; return 1; fi
  adb shell input tap $xy
}

scroll_down() {
  local w h
  read -r w h < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
  sleep 1
  # Swipe in the top half only, so it never lands on a keyboard (swipe-typing).
  adb shell input swipe $((w / 2)) $((h * 9 / 20)) $((w / 2)) $((h / 10)) 300
}

tap_text() {   # tap the view with text $1, scrolling down if it is below the visible area
  local xy i
  for i in 1 2 3; do
    xy=$(find_text "$1")
    [ -n "$xy" ] && break
    scroll_down; sleep 1
  done
  if [ -z "$xy" ]; then echo "  could not find \"$1\" on screen"; return 1; fi
  adb shell input tap $xy
}

type_into() {  # tap the field showing hint/text $1 and type $2
  tap_text "$1" && adb shell input text "$2"
}

fresh_start() {
  adb shell pm clear $PKG >/dev/null
  adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
  adb logcat -c
  # A cold emulator can take a while to bring the app up: wait for the login screen.
  local i
  for i in 1 2 3 4 5 6; do
    adb shell am start -W -n $PKG/.ui.auth.LoginActivity >/dev/null
    sleep 3
    [ "$(top)" = ".LoginActivity" ] && return
    echo "  login screen not up yet, retrying"
  done
}

check() {      # check NAME EXPECTED_ACTIVITY
  sleep 4
  local got; got=$(top)
  if [ "$got" = "$2" ]; then echo "PASS  $1 -> $got"
  else
    echo "FAIL  $1 -> expected $2, on screen: ${got:-<app not in foreground>}"; FAILS=$((FAILS+1))
    echo "  texts on screen:"; ui | grep -oE ' text="[^"]+"' | sed 's/^/    /'
  fi
  echo "  --- logcat (AndroidRuntime / FATAL) ---"
  adb logcat -d -b main -b crash | grep -E -A25 'FATAL EXCEPTION|AndroidRuntime' | head -60 || true
}

echo "== Continue as guest"
fresh_start; tap_text "Continue as guest"; check "Continue as guest" ".MainActivity"

echo "== New here? Create an account"
fresh_start; tap_text "New here? Create an account"; check "Register link" ".RegisterActivity"

echo "== Log in with empty fields shows an error"
fresh_start; tap_text "Log in"; sleep 2
if ui | grep -q 'Wrong email or password'; then echo "PASS  error message shown"
else echo "FAIL  no error message after empty login"; FAILS=$((FAILS+1)); fi
check "Log in (empty)" ".LoginActivity"

echo "== Register, log out, then log in with that account"
fresh_start; tap_text "New here? Create an account"; sleep 3
type_into "Full name" "Test"
type_into "UTAR email (name@1utar.my)" "ci.test@1utar.my"
type_into "Password" "secret123"
type_into "Confirm password" "secret123"
tap_text "Create account"; check "Create account" ".MainActivity"
tap_id tab_me; sleep 2               # the Me tab: Log out is at the bottom
scroll_down; scroll_down
tap_id me_logout; sleep 2; check "Log out" ".LoginActivity"
type_into "UTAR email (name@1utar.my)" "ci.test@1utar.my"
type_into "Password" "secret123"
tap_text "Log in"; check "Log in (valid account)" ".MainActivity"

echo
if [ $FAILS -gt 0 ]; then echo "$FAILS check(s) failed"; exit 1; fi
echo "All checks passed"
