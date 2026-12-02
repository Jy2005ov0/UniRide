#!/usr/bin/env bash
# Drives the login screen on a running emulator the way a person would:
# taps each button and checks which activity is on screen afterwards.
# Usage: tap-login-buttons.sh path/to/app-debug.apk
set -u
APK="$1"
PKG=my.edu.utar.uniride
FAILS=0

adb install -r "$APK" >/dev/null

top() {   # name of the resumed activity, e.g. .MainActivity
  adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' \
    | grep -oE "$PKG/[.A-Za-z]+" | sed "s#$PKG/##"
}

ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml; }

tap_text() {   # tap the centre of the view whose text is exactly $1 (clickable views first)
  local xy
  xy=$(ui | python3 -c '
import re, sys
xml, want = sys.stdin.read(), sys.argv[1]
hits = []
for n in re.finditer(r"<node [^>]*>", xml):
    t = re.search(r" text=\"([^\"]*)\"", n.group(0))
    if t and t.group(1) == want:
        hits.append(n.group(0))
hits.sort(key=lambda h: "clickable=\"true\"" not in h)
if hits:
    a, b, c, d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", hits[0]).groups())
    print((a + c) // 2, (b + d) // 2)
' "$1")
  if [ -z "$xy" ]; then echo "  could not find \"$1\" on screen"; return 1; fi
  adb shell input tap $xy
}

type_into() {  # tap the field showing hint/text $1 and type $2
  tap_text "$1" && adb shell input text "$2" && adb shell input keyevent 111 # ESC hides keyboard
}

fresh_start() {
  adb shell pm clear $PKG >/dev/null
  adb logcat -c
  adb shell am start -W -n $PKG/.LoginActivity >/dev/null
  sleep 3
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
tap_text "Log out"; check "Log out" ".LoginActivity"
type_into "UTAR email (name@1utar.my)" "ci.test@1utar.my"
type_into "Password" "secret123"
tap_text "Log in"; check "Log in (valid account)" ".MainActivity"

echo
if [ $FAILS -gt 0 ]; then echo "$FAILS check(s) failed"; exit 1; fi
echo "All checks passed"
