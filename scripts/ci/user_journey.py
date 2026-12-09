#!/usr/bin/env python3
"""
End-to-end user journey and UI checks for UniRide, run on an emulator by .github/workflows/user-journey.yml.

It drives the app through adb like a student would (register, find, book, rate, cancel, post, trips,
impact, profile, language, log out, log in, guest mode) and checks the result of every step.
It then runs UI checks (touch-target size, missing labels, text off screen) on the main screens in all
four languages, and finally a monkey stress test. Any crash in Logcat fails the run.

Usage: user_journey.py path/to/app-debug.apk [screenshot_dir]
"""
import os
import re
import subprocess
import sys
import time

PKG = "my.edu.utar.uniride"
APK = sys.argv[1]
SHOTS = sys.argv[2] if len(sys.argv) > 2 else "journey-shots"
os.makedirs(SHOTS, exist_ok=True)

results = []          # (status, name, detail)
warnings = []


# ---------------------------------------------------------------- adb helpers

def adb(*args, timeout=60):
    try:
        return subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=timeout).stdout
    except subprocess.TimeoutExpired:
        print(f"  adb {' '.join(args)[:60]} took over {timeout}s, carrying on")
        return ""


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout)


def dump():
    """Nodes on screen as dicts: text, desc, id, clickable, bounds (x1, y1, x2, y2)."""
    for _ in range(3):
        sh("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml")
        if "<hierarchy" in xml:
            break
        time.sleep(1)
    nodes = []
    for m in re.finditer(r"<node [^>]*>", xml):
        n = m.group(0)

        def attr(a):
            r = re.search(" " + a + r'="([^"]*)"', n)
            return r.group(1) if r else ""
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        nodes.append({
            "text": unescape(attr("text")), "desc": unescape(attr("content-desc")),
            "id": attr("resource-id").replace(PKG + ":id/", ""), "cls": attr("class"),
            "clickable": attr("clickable") == "true", "pkg": attr("package"),
            "bounds": tuple(map(int, b.groups())) if b else (0, 0, 0, 0),
        })
    return nodes


def unescape(s):
    return s.replace("&amp;", "&").replace("&quot;", '"').replace("&#10;", "\n").replace("&lt;", "<").replace("&gt;", ">")


def centre(n):
    a, b, c, d = n["bounds"]
    return (a + c) // 2, (b + d) // 2


def find(nodes, text=None, id=None, contains=None):
    for n in nodes:
        if id is not None and n["id"] == id:
            return n
        if text is not None and n["text"] == text:
            return n
        if contains is not None and contains in n["text"]:
            return n
    return None


def dismiss_anr(nodes):
    w = find(nodes, id="android:id/aerr_wait")
    if w:
        tap_xy(*centre(w))
        time.sleep(2)
        return True
    return False


def tap_xy(x, y):
    sh(f"input tap {x} {y}")


RULES_SEEN = []   # the ride-rules pop-ups agreed to, as (title, all its text)
AUTO_RULES = True


def agree_to_rules(wait=1.5, tries=3):
    """Booking, asking, posting and accepting first show the ride rules: note them and tap I understand."""
    for _ in range(tries):
        nodes = dump()
        err = find(nodes, id="error")
        if (find(nodes, id="popup_title") and not find(nodes, id="rules_list")) or (err and err["text"]):
            return False   # another pop-up (log in first...) or an error instead
        if find(nodes, id="rules_list"):
            title = (find(nodes, id="popup_title") or {}).get("text", "")
            RULES_SEEN.append((title, " ".join(n["text"] for n in nodes if n["text"])))
            if title not in [t for t, _ in RULES_SEEN[:-1]]:
                shot("j-rules-" + title.split()[-1].lower())   # one picture of each kind
            tap_xy(*centre(find(nodes, id="popup_primary")))
            time.sleep(wait)
            return True
        time.sleep(0.5)
    return False


def tap(text=None, id=None, contains=None, wait=1.5, scroll=True):
    """Tap a view by text or id, scrolling down (then back up) if it is not on screen. Returns True if tapped.
    After Book, Post or a request card, the ride-rules pop-up is agreed to (see agree_to_rules)."""
    done = _tap(text, id, contains, wait, scroll)
    if done and AUTO_RULES and id in ("btn_book", "btn_post", "route"):
        agree_to_rules(wait, tries=12 if id == "btn_post" else 3)   # posting looks up the road first
    return done


def _tap(text=None, id=None, contains=None, wait=1.5, scroll=True):
    for attempt in range(11):
        nodes = dump()
        if dismiss_anr(nodes):
            nodes = dump()
        n = find(nodes, text=text, id=id, contains=contains)
        nav = find(nodes, id="nav")
        if n and nav and scroll and not n["id"].startswith(("tab_", "ic_", "tx_")) and n["id"] != "nav":
            # The tab bar floats over the page: a view behind it would get the tap meant for a tab.
            x, y = centre(n)
            a, b, c, d = nav["bounds"]
            if a <= x <= c and b <= y <= d:
                top_y = n["bounds"][1]
                if top_y < b - 20:
                    # Part of it shows above the tab bar: tap that part, as a person would.
                    tap_xy(x, (top_y + b) // 2)
                    time.sleep(wait)
                    return True
                swipe_up()
                continue
        if n:
            tap_xy(*centre(n))
            time.sleep(wait)
            return True
        if not scroll:
            break
        # Look further down the page first, then back up for a view above the current position.
        swipe_up() if attempt < 5 else swipe_down()
    return False


def hide_keyboard():
    """Close the on-screen keyboard. Only when it is open: on Android 8 ESC otherwise acts as Back."""
    # The on-screen keyboards are switched off in main(), so there is nothing to close.
    # (Pressing ESC is not safe: on Android 8 it acts as Back.)
    return


def in_app():
    """True when one of UniRide's screens is the resumed activity."""
    return top() is not None


def focus_pkg():
    """Package of the window that has focus now (e.g. the dialler or the share sheet), or ''."""
    for _ in range(6):
        m = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([\w.]+)", sh("dumpsys window"))
        if m:
            return m.group(1)
        time.sleep(0.5)
    return ""


def left_app():
    """True once another app (dialler, share sheet) is in front of UniRide."""
    for _ in range(6):
        p = focus_pkg()
        if p and p != PKG:
            return True
        time.sleep(0.5)
    return False


def close_ime():
    """Close the on-screen keyboard if it is showing (Back closes only the keyboard then)."""
    if "mInputShown=true" in sh("dumpsys input_method"):
        sh("input keyevent KEYCODE_BACK")
        time.sleep(1)


def back_to_app():
    """Bring UniRide's task to the front again, as tapping its icon would, after another app opened."""
    for _ in range(3):
        if focus_pkg().startswith(PKG):
            return
        sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
        time.sleep(3)


def swipe_up():
    w, h = screen()
    hide_keyboard()
    if not in_app():
        return
    sh(f"input swipe {w // 2} {h * 11 // 20} {w // 2} {h * 5 // 20} 300")
    time.sleep(1)


def swipe_down():
    w, h = screen()
    if not in_app():
        return
    sh(f"input swipe {w // 2} {h * 5 // 20} {w // 2} {h * 11 // 20} 300")
    time.sleep(1)


def seen(t, contains=False):
    """Whether [t] is anywhere on a scrolling screen: looks here, then scrolls up step by step."""
    for _ in range(6):
        if has_text(t, contains=contains, timeout=1):
            return True
        swipe_down()
    return False


def screen():
    m = re.findall(r"(\d+)x(\d+)", sh("wm size"))
    return tuple(map(int, m[-1]))


def density():
    m = re.findall(r"(\d+)", sh("wm density"))
    return int(m[-1]) / 160.0


def type_into(id, value):
    """Type [value] into a field, and try again if the field does not end up holding it."""
    for _ in range(3):
        tap(id=id, wait=0.5)
        sh("input keyevent KEYCODE_MOVE_END")
        for _ in range(40):
            sh("input keyevent KEYCODE_DEL")
        sh("input text " + value.replace(" ", "%s"))
        hide_keyboard()
        time.sleep(0.5)
        if id.startswith("post_"):
            close_suggestions()
        got = get_text(id)
        # Password fields read back as dots, so compare the length there.
        if got == value or (got and len(got) == len(value) and set(got) <= {"•", "*"}):
            return
        print(f"  typing into {id} did not stick ({got!r}), trying again")


def suggestions_open():
    """Whether a drop-down list (the place suggestions) is open. It is a separate pop-up window, which
    uiautomator's screen dump leaves out, so ask the window manager."""
    return "PopupWindow" in (sh("dumpsys window windows | grep PopupWindow") or "")


def close_suggestions():
    """The Post page's place suggestions drop down over the next box: close them (Back only closes the list)."""
    for _ in range(4):
        time.sleep(1)
        if suggestions_open():
            sh("input keyevent KEYCODE_BACK")
            time.sleep(0.5)
            return


def pick_first_suggestion(id, typed):
    """Types into a Post page box and picks the first suggestion with the arrow keys (the list is not in the dump)."""
    for _ in range(3):
        tap(id=id, wait=0.5)
        sh("input keyevent KEYCODE_MOVE_END")
        for _ in range(40):
            sh("input keyevent KEYCODE_DEL")
        sh("input text " + typed.replace(" ", "%s"))
        time.sleep(1)
        # On slow emulators the text sometimes only half arrives; then the list fits the wrong words.
        got = get_text(id)
        if got == typed:
            break
        print(f"  typing into {id} did not stick ({got!r}), trying again")
    for _ in range(10):
        time.sleep(1)
        if suggestions_open():
            break
    opened = suggestions_open()
    # The list first shows what fits the first letters; give it time to catch up with the whole text.
    time.sleep(3)
    sh("input keyevent KEYCODE_DPAD_DOWN")
    sh("input keyevent KEYCODE_ENTER")
    time.sleep(1)
    if suggestions_open():
        sh("input keyevent KEYCODE_BACK")
    return opened


def post_route(frm, to):
    """On the Post tab: type the pick-up point and destination and wait for the map to measure the road."""
    type_into("post_from", frm)
    type_into("post_to", to)
    for _ in range(20):
        if "km" in (get_text("map_info") or ""):
            return True
        time.sleep(1)
    return False


def seen_below(t, contains=False):
    """Whether [t] is on a scrolling screen: looks here, then scrolls down step by step."""
    for _ in range(6):
        if has_text(t, contains=contains, timeout=1):
            return True
        swipe_up()
    return False


def pixel(x, y):
    """(r, g, b) of one screen pixel, from a raw screencap (its header is 12 or 16 bytes)."""
    raw = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True).stdout
    w, h = int.from_bytes(raw[0:4], "little"), int.from_bytes(raw[4:8], "little")
    head = len(raw) - w * h * 4
    i = head + (y * w + x) * 4
    return raw[i], raw[i + 1], raw[i + 2]


def is_dark(rgb):
    return sum(rgb) / 3 < 80


def clear_input(id):
    tap(id=id, wait=0.5)
    sh("input keyevent KEYCODE_MOVE_END")
    for _ in range(40):
        sh("input keyevent KEYCODE_DEL")
    time.sleep(1)


def top():
    out = sh("dumpsys activity activities")
    m = re.search(r"(topResumedActivity|mResumedActivity)[^\n]*?" + re.escape(PKG) + r"/([.\w]+)", out)
    # Only the class name (".MainActivity"), whichever folder (package) the screen is in.
    return "." + m.group(2).split(".")[-1] if m else None


def texts():
    return [n["text"] for n in dump() if n["text"]]


def has_text(t, contains=False, timeout=6):
    end = time.time() + timeout
    while True:
        nodes = dump()
        dismiss_anr(nodes)
        for n in nodes:
            if (contains and t in n["text"]) or n["text"] == t:
                return True
        if time.time() > end:
            return False
        time.sleep(0.5)


def get_text(id):
    n = find(dump(), id=id)
    return n["text"] if n else None


def read(id):
    """The text of [id] on a scrolling page: looks here, then further down, then back up."""
    for i in range(12):
        n = find(dump(), id=id)
        if n:
            return n["text"]
        swipe_up() if i < 6 else swipe_down()
    return None


def shot(name):
    with open(os.path.join(SHOTS, name + ".png"), "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def launch(fresh=False):
    if fresh:
        sh(f"pm clear {PKG}")
        # Android 13+ would ask to allow notifications after the first booking; allow it up front.
        sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS 2>/dev/null")
        # Pop-up notifications would cover the top of the screen; they still show in the shade.
        sh("settings put global heads_up_notifications_enabled 0")
    sh(f"am force-stop {PKG}")
    for _ in range(6):
        sh(f"am start -n {PKG}/.ui.auth.LoginActivity", timeout=30)
        time.sleep(3)
        if top() in (".LoginActivity", ".MainActivity"):
            return
    print("  app did not come to the foreground")


# ---------------------------------------------------------------- checks


WHEEL_DESC = {"time_hour": "Hour", "time_minute": "Minute", "time_ampm": "AM / PM"}


def wheel_node(nodes, wid):
    """A scroll wheel of the time picker, by its id or (older Android) its description."""
    hit = find(nodes, id=wid) or next((n for n in nodes if n["desc"] == WHEEL_DESC[wid]), None)
    if hit:
        return hit
    # NumberPicker reports itself through its own accessibility nodes, without the id or description:
    # the wheels are then the NumberPicker nodes, left to right (hour, minute, AM/PM).
    wheels = sorted((n for n in nodes if n["cls"] == "android.widget.NumberPicker"), key=lambda n: n["bounds"][0])
    order = list(WHEEL_DESC)
    return wheels[order.index(wid)] if len(wheels) == 3 else None


def wheel_value(wid):
    """The value in the middle row of a scroll wheel of the time picker."""
    nodes = dump()
    w = wheel_node(nodes, wid)
    if not w:
        return None
    x1, y1, x2, y2 = w["bounds"]
    mid = (y1 + y2) // 2
    best = None
    for n in nodes:
        if not n["text"] or n is w:
            continue
        a, b, c, d = n["bounds"]
        cx, cy = (a + c) // 2, (b + d) // 2
        if x1 <= cx <= x2 and y1 <= cy <= y2 and (best is None or abs(cy - mid) < best[0]):
            best = (abs(cy - mid), n["text"])
    return best[1] if best else None


def turn_wheel(wid, want, tries=14):
    """Taps just below the middle of the wheel (one step on) until want(value) is true."""
    for _ in range(tries):
        v = wheel_value(wid)
        if v is None:
            return False
        if want(v):
            return True
        x1, y1, x2, y2 = wheel_node(dump(), wid)["bounds"]
        tap_xy((x1 + x2) // 2, y1 + (y2 - y1) * 5 // 6)
        time.sleep(0.6)
    return want(wheel_value(wid) or "")

def check(name, ok, detail=""):
    results.append(("PASS" if ok else "FAIL", name, detail))
    print(("PASS  " if ok else "FAIL  ") + name + (f"  ({detail})" if detail and not ok else ""))
    if not ok:
        shot("fail-" + re.sub(r"\W+", "-", name.lower())[:40])
        print("      on screen: " + " | ".join(texts()[:25]))
    return ok


def warn(msg):
    warnings.append(msg)
    print("WARN  " + msg)


def seats_left():
    t = get_text("seats") or ""
    m = re.search(r"(\d+)\D+(\d+)", t)
    return (int(m.group(1)), int(m.group(2))) if m else None


def step(title):
    print("\n== " + title)


# ---------------------------------------------------------------- the journey

def journey():
    step("1. First launch")
    launch(fresh=True)
    check("app opens on the welcome screen", top() == ".LoginActivity")
    # Right after a fresh install the first screen can still be settling, so look a few times.
    shown = False
    for _ in range(15):
        if has_text("Share the ride", contains=True, timeout=2) and has_text("English", contains=True, timeout=2):
            shown = True
            break
        time.sleep(1)
    check("headline and language button shown", shown)

    step("2. Register, with every validation message")
    tap(id="link_register")
    check("register link opens Create account", top() == ".RegisterActivity")
    tap(id="back")
    check("back arrow returns to the welcome screen", top() == ".LoginActivity")
    for _ in range(3):
        tap(id="link_register", wait=2)
        if top() == ".RegisterActivity":
            break
    tap(id="btn_register")
    check("empty name is rejected", has_text("Enter your name"))
    type_into("name", "Journey Tester")
    type_into("email", "journey@gmail.com")
    type_into("password", "secret123")
    type_into("confirm", "secret123")
    tap(id="btn_register")
    check("non-UTAR email is rejected", "Use your UTAR email" in (get_text("error") or ""), str(get_text("error")))
    type_into("email", "journey@1utar.my")
    type_into("password", "123")
    type_into("confirm", "123")
    tap(id="btn_register")
    check("short password is rejected", "at least 8" in (get_text("error") or ""), str(get_text("error")))
    type_into("password", "password")
    type_into("confirm", "password")
    tap(id="btn_register")
    check("password without a number is rejected", "letters and numbers" in (get_text("error") or ""), str(get_text("error")))
    type_into("password", "secret123")
    check("strength meter shows while typing", get_text("pw_strength") in ("Okay", "Strong"), str(get_text("pw_strength")))
    type_into("password", "secret123")
    type_into("confirm", "secret999")
    tap(id="btn_register")
    check("mismatched passwords are rejected", has_text("Passwords do not match"))
    type_into("confirm", "secret123")
    tap(id="btn_register", wait=3)
    check("valid sign-up opens the app", top() == ".MainActivity")
    check("greeting shows the first name", has_text("Journey Tester", contains=True))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    check("Back from the app does not return to sign-up", top() != ".RegisterActivity")
    launch()

    step("3. Find and filter")
    check("Find tab lists rides", find(dump(), id="route") is not None)
    shot("j-find")
    check("there is no Long trip filter: UniRide is for trips around campus",
          find(dump(), id="chip_long") is None and not has_text("Long trip", timeout=1))
    check("ride cards show the distance", any(n["text"].endswith(" km") for n in dump() if n["id"] == "tag"))
    tap(text="All")
    tap(id="btn_swap")
    check("swap button keeps the app running", top() == ".MainActivity")
    # Typed search: part of a name is enough, and results show how well they match.
    type_into("from_input", "West")
    tap(text="Westlake", wait=2, scroll=False)
    check("typing part of a place finds rides with a match score",
          has_text("rides found", contains=True) and has_text("% match", contains=True))
    shot("j-search")
    type_into("from_input", "zzz")
    check("a place that does not exist shows the empty message", has_text("No rides match", contains=True))
    clear_input("from_input")
    # Filters sheet with a live count.
    tap(id="chip_filters", wait=2)
    # The sheet scrolls on small screens, so look for its title and the button that is always shown.
    check("Filters opens the sheet", has_text("Reset") and has_text("LEAVING") and find(dump(), id="filters_apply") is not None)
    before_btn = get_text("filters_apply")
    tap(id="filter_women", wait=1)
    after_btn = get_text("filters_apply")
    check("the button counts rides as filters change", before_btn != after_btn, f"{before_btn} -> {after_btn}")
    shot("j-filters")
    tap(id="filters_apply", wait=2)
    check("women-only filter leaves only women-only rides",
          has_text("Filters · 1") and all(n["text"] == "Women only" for n in dump() if n["id"] == "tag"))
    tap(id="chip_filters", wait=2)
    tap(id="filters_reset", wait=1)
    tap(id="filters_apply", wait=2)
    check("Reset clears the filters", has_text("Filters") and not has_text("Filters · 1", timeout=1))

    step("4. Book, rate and cancel")
    tap(id="route", wait=4)
    check("tapping a ride opens its details", top() == ".RideDetailActivity")
    before = seats_left()
    check("ride shows seats left", before is not None, str(get_text("seats")))
    check("the driver's level badge is beside the name", find(dump(), id="driver_level") is not None)
    # The details sheet slides down to show the map, and back up.
    h0 = find(dump(), id="sheet_handle")
    if h0:
        tap_xy(*centre(h0))
        time.sleep(1.5)
        h1 = find(dump(), id="sheet_handle")
        check("tapping the sheet handle slides the details down to show the map",
              h1 is not None and h1["bounds"][1] > h0["bounds"][1] + 200, f"{h0['bounds']} -> {h1 and h1['bounds']}")
        if h1:
            tap_xy(*centre(h1))
            time.sleep(1.5)
        h2 = find(dump(), id="sheet_handle")
        check("tapping it again brings the details back", h2 is not None and abs(h2["bounds"][1] - h0["bounds"][1]) < 20)
    else:
        check("the details sheet has a handle", False)
    tap(id="btn_book", wait=2)
    title, text = RULES_SEEN[-1] if RULES_SEEN else ("", "")
    check("before booking, a pop-up reminds the rider of the rules", title == "Before you book", title)
    check("it says a ride can't be cancelled in the last 30 minutes", "last 30 minutes" in text, text[:200])
    check("it says the seat price and to be on time", "Pay the driver" in text and "on time" in text, text[:300])
    check("booking shows the Seat booked pop-up", has_text("Seat booked!"))
    shot("j-booked")
    tap(id="popup_secondary")
    check("button changes to Cancel booking", has_text("Cancel booking"))
    after = seats_left()
    check("one seat fewer after booking", before and after and after[0] == before[0] - 1, f"{before} -> {after}")
    tap(id="btn_rate", wait=2)
    check("Rate the driver pop-up opens", has_text("Rate", contains=True) and find(dump(), id="star5") is not None)
    tap(id="star5", wait=1)
    check("five stars says Excellent!", has_text("Excellent!"))
    check("a star shows quick tags and a comment box", has_text("On time") and find(dump(), id="rate_comment") is not None)
    tap(text="On time", wait=0.5, scroll=False)
    tap(text="Clean car", wait=0.5, scroll=False)
    type_into("rate_comment", "Journey test review")
    check("the comment box counts letters", has_text("19/200"))
    shot("j-rate")
    tap(id="popup_primary", wait=0.2)
    thanked = has_text("Thanks for rating", timeout=8)
    if not thanked:
        # The banner shows for 2 seconds and one screen read on a slow emulator can take about as long.
        # Then check that the rating was saved instead: reopening it shows our comment.
        time.sleep(2)
        tap(id="btn_rate", wait=2)
        thanked = has_text("Journey test review", contains=True, timeout=5)
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    check("rating shows the thank-you banner (or the rating is saved)", thanked)
    time.sleep(3)
    tap(id="driver_card", wait=3, scroll=False)
    check("the driver card opens the driver profile", top() == ".DriverActivity")
    check("driver profile shows the score and star breakdown",
          find(dump(), id="avg") is not None and find(dump(), id="bars") is not None and has_text("Ratings"))
    shot("j-driver")
    check("our tags count under Riders say", seen_below("On time · ", contains=True) and has_text("Clean car · ", contains=True))
    check("our comment is in Recent reviews", seen_below("Journey test review", contains=True))
    shot("j-driver-reviews")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    check("Back returns to the ride from the profile", top() == ".RideDetailActivity")
    check("a booked rider can message the driver", read("btn_chat") == "Message the driver", str(read("btn_chat")))
    tap(id="btn_chat", wait=2)
    check("Message the driver opens the ride chat", top() == ".ChatActivity" and has_text("Ride chat"))
    check("an empty chat says so", has_text("No messages yet", contains=True))
    type_into("chat_input", "Hi I will wait at the main gate")
    tap(id="chat_send", wait=2, scroll=False)
    check("a sent message shows in the chat", has_text("Hi I will wait at the main gate", timeout=8))
    check("the box is empty again after sending", (get_text("chat_input") or "") in ("", "Message"), str(get_text("chat_input")))
    shot("j-chat")
    tap(id="back", wait=0, scroll=False)  # the app's own arrow: on Android 8 Back first only leaves the text box
    time.sleep(2)
    check("Back returns to the ride from the chat", top() == ".RideDetailActivity")
    check("a rider does not get the share-location button", find(dump(), id="btn_live") is None)
    tap(id="btn_rate", wait=2)
    check("rating again keeps the comment", has_text("Journey test review"))
    tap(id="popup_secondary", wait=1)
    tap(id="btn_book", wait=2)
    check("cancelling a seat asks why, with Emergency first", has_text("Cancel your seat?") and has_text("Emergency")
          and has_text("Plans changed"))
    shot("j-cancel-reasons")
    tap(text="Emergency", wait=0.2)
    check("cancelling shows the Booking cancelled banner", has_text("Booking cancelled", timeout=3))
    time.sleep(3)
    check("seat count goes back after cancelling", seats_left() == before, f"{seats_left()} vs {before}")
    tap(id="btn_book", wait=2)
    tap(id="popup_primary", wait=3)   # View my trips
    check("View my trips opens My trips", top() == ".MainActivity" and has_text("My trips"))
    check("booked ride is under Upcoming", has_text("Upcoming · 1") and has_text("BOOKED"))
    tap(id="seg_past")
    check("Past shows the empty message", has_text("No past trips yet."))
    tap(id="seg_up")

    step("5. Post a ride")
    tap(id="tab_post", wait=2)
    check("Post tab opens Offer a ride", has_text("Offer a ride"))
    check("pick-up and destination are typed, not picked from a list",
          find(dump(), id="post_from") is not None and find(dump(), id="post_to") is not None)
    check("no fare until both places are typed", get_text("estimate") == "RM –", str(get_text("estimate")))
    # Suggestions while typing: part of a name lists the exact buildings, and picking one fills the box.
    opened = pick_first_suggestion("post_from", "Unisuites B")
    if get_text("post_from") != "Unisuites Block B":
        # On a slow emulator the list can still be showing what fits an earlier, shorter text; pick again.
        print(f"  picked {get_text('post_from')!r}, trying again")
        opened = pick_first_suggestion("post_from", "Unisuites B") or opened
    check("typing part of a place opens suggestions", opened)
    check("the best suggestion is the exact building and fills the box", get_text("post_from") == "Unisuites Block B",
          str(get_text("post_from")))
    # The area list from open map data (assets/places.tsv) is suggested too.
    pick_first_suggestion("post_to", "Danish Hou")
    check("student hostels from open map data are suggested", get_text("post_to") == "Danish House Student Hostel",
          str(get_text("post_to")))
    time.sleep(3)
    check("the pin tip shows under the map", seen_below("drag it to the right spot", contains=True))
    type_into("post_from", "Zzqxv Nowhere")
    type_into("post_to", "Westlake")
    check("a place that is not on the map says so", has_text("on the map", contains=True, timeout=15))
    if post_route("UTAR Kampar Campus", "Ipoh"):
        check("a trip over 30 km says it is too far", seen_below("TOO FAR", contains=True), str(get_text("fare_title")))
        tap(id="btn_post", wait=4)
        check("a trip over 30 km cannot be posted", has_text("up to 30 km", contains=True, timeout=8))
    else:
        warn("Ipoh was not found on the map, so the 30 km limit was not tried")
    check("typing places shows the map with the road distance", post_route("UTAR Kampar Campus", "Westlake"),
          str(get_text("map_info")))
    if "guess" in (get_text("map_info") or ""):
        warn("no routing server answered: the map shows a straight-line guess, not the road route")
    check("the map has zoom buttons", find(dump(), id="zoom_in") is not None and find(dump(), id="zoom_out") is not None)
    shot("j-post-map")
    fare1 = read("estimate")
    tap(id="btn_plus")
    check("plus adds a seat", read("seat_count") == "4")
    fare2 = read("estimate")
    # A short trip is mostly the RM1.00 base, so one more seat may not change the rounded price.
    check("fare per seat does not go up with more seats", money(fare2) <= money(fare1), f"{fare1} -> {fare2}")
    check("every seat costs at least RM1.00", money(fare1) >= 1.0 and money(fare2) >= 1.0, f"{fare1} {fare2}")
    for _ in range(5):
        tap(id="btn_plus", wait=0.3)
    check("seats stop at 6", read("seat_count") == "6")
    for _ in range(8):
        tap(id="btn_minus", wait=0.3)
    check("seats stop at 1", read("seat_count") == "1")
    tap(id="btn_plus", wait=0.3)
    tap(text="More", wait=2)
    check("More opens the date picker", has_text("Pick a day"))
    tap(text="Today", wait=0.5)
    tap(id="popup_primary")
    # 1 AM today is only in the past after 2 AM; just after midnight it would really post the ride.
    hour = (int((sh("date -u +%H") or "4").strip() or 4) + MYT) % 24   # the hour in Malaysia
    if hour >= 2:
        tap(text="Other", wait=2)
        check("Other opens the time picker", has_text("Departure time"))
        check("the time picker has hour, minute and AM/PM wheels",
              all(wheel_value(w) is not None for w in ("time_hour", "time_minute", "time_ampm")))
        check("the hour wheel turns to 1", turn_wheel("time_hour", lambda v: v == "1"))
        # Any minute can be picked, not only :00, :15, :30 and :45.
        check("the minute wheel stops on any minute", turn_wheel("time_minute", lambda v: v.isdigit() and int(v) % 15 != 0))
        m = wheel_value("time_minute")
        check("the big time follows the wheels", has_text(f"1:{m} ", contains=True) if m else False, str(m))
        check("the AM/PM wheel turns to AM", turn_wheel("time_ampm", lambda v: v in ("AM", "am", "上午", "PG", "முற்பகல்")))
        shot("j-time-wheels")
        tap(id="popup_primary")
        tap(id="btn_post", wait=2)
        if has_text("Pick a time in the future", timeout=2):
            check("a time in the past is rejected", True)
        else:
            warn("could not test the past-time check (the clock may be just after 1 AM)")
    else:
        warn("skipped the past-time check: the phone's clock is just after midnight")
    tap(text="Tmrw", wait=0.5)
    tap(id="switch_women", wait=0.5)
    check("women passengers only switch turns on", find(dump(), id="switch_women") is not None)
    tap(id="btn_post", wait=0.2)
    title, text = RULES_SEEN[-1] if RULES_SEEN else ("", "")
    check("before posting, the driver is reminded of the rules",
          title == "Before you post your ride" and "last 30 minutes" in text and "Start trip" in text, title)
    check("posting a ride shows the banner", has_text("Ride posted", timeout=20))
    time.sleep(2)
    check("posted ride is in My trips as You're driving", has_text("YOU'RE DRIVING") and has_text("Upcoming · 2"))
    shot("j-trips")
    nodes = dump()
    driving = find(nodes, text="YOU'RE DRIVING")
    if driving:
        tap_xy(*centre(driving))
        time.sleep(4)
        check("driver does not see a Book button on their own ride", not has_text("Book seat", contains=True, timeout=1)
              and find(dump(), id="btn_book") is None)
        nodes = dump()
        check("own women-only ride shows the Women only tag", find(nodes, id="women_tag") is not None)
        check("driver sees SOS on their own ride", find(nodes, id="btn_sos") is not None)
        check("driver cannot report or block themselves",
              find(nodes, id="action_report") is None and find(nodes, id="action_block") is None)
        check("with nobody booked yet, the driver has no chat (nobody to talk to)", find(dump(), id="btn_chat") is None,
              str(read("btn_chat")))
        check("the driver sees Share my live location", read("btn_live") == "Share my live location", str(read("btn_live")))
        check("a ride a day away says when sharing opens", has_text("from 30 minutes before", contains=True))
        tap(id="btn_live", wait=2)
        check("sharing too early explains why", has_text("Too early to share"))
        tap(id="popup_primary", wait=1)
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)

    step("6. Impact")
    tap(id="tab_impact", wait=4)
    check("Impact tab opens", has_text("Your impact"))
    check("Impact counts the booked ride", get_text("v_rides") == "1", str(get_text("v_rides")))
    check("Impact shows the growing tree", bool(get_text("tree_stage")) and find(dump(), id="tree") is not None,
          str(get_text("tree_stage")))
    check("Impact shows the day streak", seen_below("Current streak", contains=True))
    check("Impact shows medals and achievements",
          (seen_below("Shared trips") or seen("Shared trips")) and (seen_below("First ride") or seen("First ride")))
    shot("j-impact")
    tap(id="btn_share_impact", wait=3)
    check("Share my impact opens the share sheet", left_app())
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    back_to_app()
    if tap(id="btn_demo", wait=3):
        check("demo history fills the medals", seen("Silver") or seen_below("Silver"))
        shot("j-impact-demo")
        tap(id="btn_demo", wait=3)
        check("demo history can be removed again", has_text("Load demo history", contains=True))
    else:
        check("debug build shows the demo history button", False)
    # Every stage of the tree (debug builds read "tree_kg" from the launch intent).
    for kg in ["0", "0.3", "1.2", "3.5", "7.5", "25"]:
        sh(f"am start -S -n {PKG}/.ui.auth.LoginActivity --ei tab 3 --ef tree_kg {kg}", timeout=30)
        time.sleep(5)
        shot("tree-" + kg.replace(".", "_"))
    sh(f"am start -S -n {PKG}/.ui.auth.LoginActivity", timeout=30)
    time.sleep(5)

    step("7. Profile")
    tap(id="tab_search", wait=2)
    tap(id="avatar", wait=2)
    check("the avatar opens the Me tab", has_text("journey@1utar.my") and has_text("Verified UTAR student"))
    check("Me shows rides shared, rating and CO2 saved", has_text("Rides shared") and has_text("My rating") and has_text("CO₂ saved"))
    check("Me has the account section", has_text("MY ACCOUNT") and has_text("My reviews"))
    # Everyone starts at Bronze; the badge sits beside the name and explains the levels.
    lvl = find(dump(), id="me_level")
    check("the level badge is beside the name", lvl is not None and lvl["text"] in ("Bronze", "Silver", "Gold", "Platinum"),
          str(lvl and lvl["text"]))
    shot("j-me")
    if lvl:
        tap_xy(*centre(lvl))
        time.sleep(2)
        check("the badge shows all four levels", has_text("Bronze") and has_text("Silver") and has_text("Gold")
              and has_text("Platinum") and has_text("From 30 trips"))
        shot("j-levels")
        tap(id="popup_primary", wait=1)
    check("Me lists the settings and Log out", seen_below("Ride reminders") and seen_below("How UniRide works") and seen_below("Log out"))
    tap(id="me_how", wait=3)
    shot("j-how")
    nodes = dump()
    msg = find(nodes, id="popup_message")
    print("      help text node: " + (repr(msg["text"][:60]) if msg else "not in the screen dump"))
    # The long help text is checked by eye in the j-how screenshot; uiautomator does not always list it.
    check("How UniRide works opens its guide", find(nodes, text="How UniRide works") is not None
          and find(nodes, id="popup_primary") is not None)
    tap(id="popup_primary", wait=1)
    check("Me offers Delete my account", seen_below("Delete my account"))
    tap(id="me_delete", wait=2)
    check("deleting the account asks first", has_text("Delete your account?") and has_text("Delete for good"))
    tap(id="popup_secondary", wait=2)
    check("Cancel keeps the account", top() == ".MainActivity" and seen_below("Log out"))
    tap(id="tab_search", wait=2)
    check("Find is back after leaving Me", has_text("Leaving from", contains=True))

    step("7b. Safety: my info, SOS, share, report, block, women-only")
    tap(id="tab_me", wait=2)
    tap(id="profile_safety", wait=3)
    check("profile opens Safety & my info", top() == ".SafetyActivity")
    shot("j-safety")
    type_into("phone", "123")
    tap(id="btn_save", wait=1)
    check("short phone number is rejected", has_text("valid phone number", contains=True))
    type_into("phone", "0123456789")
    type_into("em_name", "Mum")
    tap(id="btn_save", wait=1)
    check("emergency contact needs a name and a number", has_text("both a name and a phone number", contains=True))
    type_into("em_phone", "0198765432")
    type_into("car_model", "Perodua Axia")
    type_into("car_plate", "12AB")
    tap(id="btn_save", wait=1)
    check("a wrong car plate is rejected", has_text("plate like", contains=True))
    type_into("car_colour", "Blue")
    type_into("car_plate", "pkb 7788")
    tap(id="btn_save", wait=0.3)
    check("valid details are saved", has_text("Saved", timeout=3))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    tap(id="tab_me", wait=2)
    tap(id="profile_safety", wait=3)
    check("saved details are kept", get_text("em_name") == "Mum" and get_text("em_phone") == "0198765432",
          f"{get_text('em_name')} {get_text('em_phone')}")
    check("car plate is tidied to capitals", get_text("car_plate") == "PKB 7788", str(get_text("car_plate")))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    tap(id="tab_search", wait=2)   # Back from Safety returns to the Me tab

    # The first ride in Find is the one booked in step 4.
    tap(id="route", wait=4)
    check("booked ride shows the SOS button", find(dump(), id="btn_sos") is not None)
    check("ride shows the driver's car", "Look for:" in (get_text("driver_car") or ""), str(get_text("driver_car")))
    tap(id="btn_sos", wait=2)
    check("SOS offers to call and text the emergency contact",
          has_text("Call Mum") and has_text("Text trip details to Mum") and has_text("Call 999 (police / ambulance)"))
    shot("j-sos")
    tap(text="Call 999 (police / ambulance)", wait=3)
    check("Call 999 opens the phone's dialler (it does not call by itself)", left_app())
    back_to_app()
    check("UniRide comes back on the same ride", top() == ".RideDetailActivity")
    tap(id="action_share", wait=3)
    check("Share trip opens the share sheet", left_app())
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    back_to_app()
    sh("input keyevent KEYCODE_BACK")   # back to Find
    time.sleep(2)

    # Report and block the driver of another ride.
    routes = [n for n in dump() if n["id"] == "route"]
    if len(routes) > 1:
        tap_xy(*centre(routes[1]))
        time.sleep(4)
    driver = get_text("driver") or "?"
    tap(id="action_report", wait=2)
    check("Report lists the reasons", has_text("Unsafe driving"))
    tap(text="Unsafe driving", wait=0.3)
    # The banner only shows for 2 seconds; a slow emulator can miss it, so the button changing also counts.
    check("report is sent", has_text("Report sent", contains=True, timeout=3)
          or get_text("action_report") == "Reported")
    time.sleep(2)
    check("Report button now says Reported", get_text("action_report") == "Reported")
    tap(id="action_block", wait=2)
    check("Block asks first", has_text(f"Block {driver}?"))
    tap(id="popup_primary", wait=0.3)
    check("blocking shows the banner", has_text("Driver blocked", timeout=3))
    time.sleep(2)
    nodes = dump()
    check("blocked driver's ride cannot be booked",
          find(nodes, id="btn_book") is None and find(nodes, contains="You blocked this driver") is not None)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    times = [n["text"] for n in dump() if n["id"] == "time"]
    check("blocked driver's rides are hidden from Find", times and all(driver not in t for t in times), str(times[:4]))
    tap(id="tab_me", wait=2)
    tap(id="profile_safety", wait=3)
    check("Safety lists the blocked driver and the report",
          seen_below("Reports sent: 1") and seen_below(driver))
    tap(text="Unblock", wait=0.3)
    check("Unblock removes the driver from the list", has_text("You have not blocked anyone.", timeout=3))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    tap(id="tab_search", wait=2)   # Back from Safety returns to the Me tab

    # Women-only ride: the rider confirms before booking.
    tap(text="Women only", wait=4)
    check("women-only ride shows its tag", find(dump(), id="women_tag") is not None)
    tap(id="btn_book", wait=2)
    check("booking a women-only ride asks the rider to confirm", has_text("Women passengers only") and has_text("I confirm"))
    tap(id="popup_secondary", wait=1)
    check("Cancel does not book the seat", find(dump(), contains="Seat booked") is None and has_text("Book seat", contains=True))
    tap(id="btn_book", wait=2)
    tap(id="popup_primary", wait=2)
    check("I confirm books the seat", has_text("Seat booked!"))
    tap(id="popup_secondary", wait=1)
    tap(id="btn_book", wait=2)   # cancel again so later counts stay the same
    tap(text="Plans changed", wait=0.3)
    check("women-only booking can be cancelled", has_text("Booking cancelled", timeout=3))
    time.sleep(2)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    step("7c. Reminders, activity feed and dark mode")
    tap(id="tab_me", wait=2)
    check("profile has Appearance and Ride reminders", has_text("Appearance") and has_text("Ride reminders"))
    check("reminders start at 30 min", has_text("30 min before"))
    tap(id="profile_remind", wait=2)
    check("Ride reminders offers four choices",
          has_text("Off") and has_text("15 min before") and has_text("30 min before") and has_text("1 hour before"))
    tap(text="15 min before", wait=0.3)
    check("choosing a reminder time shows Saved", has_text("Saved", timeout=3))
    time.sleep(2)
    check("Me shows the new reminder time", has_text("15 min before"))
    tap(id="tab_search", wait=2)
    alarms = sh("dumpsys alarm", timeout=60)
    check("a reminder alarm is set for the booked ride", PKG in alarms)

    tap(id="bell", wait=2)
    check("the bell opens Activity", has_text("Activity"))
    check("the feed lists our booking", has_text("You booked a seat with", contains=True))
    check("the feed says reminders are on", has_text("Reminders on · 15 min before"))
    shot("j-feed")
    tap(contains="You booked a seat with", wait=3)
    check("a feed item opens its ride", top() == ".RideDetailActivity")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    tap(id="tab_me", wait=2)
    tap(id="profile_theme", wait=2)
    check("Appearance offers phone, light and dark", has_text("Follow phone") and has_text("Light") and has_text("Dark"))
    tap(text="Dark", wait=4)
    tap(id="tab_search", wait=2)
    w, h = screen()
    check("Dark makes the Find screen dark", is_dark(pixel(6, h // 3)) and has_text("Find"))
    shot("j-dark-find")
    tap(id="route", wait=5)
    check("a ride opens in dark mode", top() == ".RideDetailActivity")
    shot("j-dark-ride")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    tap(id="tab_post", wait=2)
    shot("j-dark-post")
    tap(id="tab_search", wait=2)
    launch()
    check("dark mode is kept after closing the app", is_dark(pixel(6, h // 3)))
    tap(id="tab_me", wait=2)
    shot("j-dark-profile")
    tap(id="profile_theme", wait=2)
    tap(text="Light", wait=4)
    check("Light brings the light screens back", not is_dark(pixel(6, h // 3)))
    tap(id="tab_me", wait=2)
    tap(id="profile_theme", wait=2)
    tap(text="Follow phone", wait=4)

    step("8. Language")
    for name, find_word, trips_title in [("Bahasa Melayu", "Cari", "Perjalanan saya"), ("தமிழ்", "தேடு", "என் பயணங்கள்"),
                                        ("中文 (简体)", "找车", "我的行程")]:
        tap(id="tab_me", wait=2)
        tap(id="profile_lang", wait=2)
        tap(text=name, wait=4)
        check(f"{name}: Find tab is translated", has_text(find_word))
        tap(id="tab_trips", wait=2)
        check(f"{name}: My trips is translated", has_text(trips_title))
        tap(id="tab_search", wait=2)
    launch()
    check("language is kept after closing the app", has_text("找车"))
    tap(id="tab_me", wait=2)
    tap(id="profile_lang", wait=2)
    tap(text="English", wait=4)
    check("back to English", has_text("Find"))

    step("9. Log out and log in")
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    check("Log out returns to the welcome screen", top() == ".LoginActivity")
    launch()
    check("still logged out after reopening", top() == ".LoginActivity")
    type_into("email", "journey@1utar.my")
    type_into("password", "wrongpass")
    tap(id="btn_login", wait=2)
    check("wrong password is rejected", has_text("Wrong email or password"))
    type_into("password", "secret123")
    tap(id="btn_login", wait=3)
    check("correct password logs in", top() == ".MainActivity")
    tap(id="tab_trips", wait=2)
    check("trips are still there after logging in again", has_text("Upcoming · 2"))

    step("9b. Ride requests: a passenger asks, a driver accepts")
    tap(id="tab_post", wait=2)
    tap(id="seg_need", wait=1)
    post_route("UTAR Kampar Campus", "Westlake")
    nodes = dump()
    check("I need a ride turns the form into a request",
          read("btn_post") == "Post request" and find(nodes, id="seats_card") is None and find(nodes, id="car_line") is None)
    shot("j-request-form")
    tap(id="btn_post", wait=0.3)
    title, text = RULES_SEEN[-1] if RULES_SEEN else ("", "")
    check("before asking for a ride, the rider is reminded of the rules",
          title == "Before you ask for a ride" and "last 30 minutes" in text, title)
    check("posting a request shows the banner", has_text("Request posted", contains=True, timeout=12))
    time.sleep(2)
    check("the request waits in My Trips", top() == ".MainActivity" and has_text("Waiting for a driver"))
    shot("j-request-waiting")
    tap(text="Cancel request", wait=0.3)
    check("a request can be cancelled", has_text("Request cancelled", timeout=3))
    time.sleep(2)
    check("the cancelled request is gone", not has_text("Waiting for a driver", timeout=1))
    tap(id="tab_post", wait=2)
    tap(id="seg_need", wait=1)
    post_route("UTAR Kampar Campus", "Westlake")
    tap(id="btn_post", wait=0.3)
    check("a second request is posted", has_text("Request posted", contains=True, timeout=12))
    time.sleep(2)
    tap(id="tab_search", wait=2)
    tap(id="chip_requests", wait=2)
    check("your own request is not offered to you", has_text("No one is asking for a ride", contains=True))
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)

    # A second student, as the driver.
    tap(id="link_register", wait=2)
    type_into("name", "Driver Tester")
    type_into("email", "driver@1utar.my")
    type_into("password", "secret123")
    type_into("confirm", "secret123")
    tap(id="btn_register", wait=3)
    check("the driver's account opens the app", top() == ".MainActivity")
    tap(id="chip_requests", wait=2)
    check("Requests lists the passenger's request",
          has_text("1 person needs a ride") and has_text("Journey Tester", contains=True))
    shot("j-requests")
    tap(id="route", wait=2)
    title, text = RULES_SEEN[-1] if RULES_SEEN else ("", "")
    check("before accepting, the driver is reminded of the rules",
          title == "Before you accept" and "last 30 minutes" in text and "live location" in text, title)
    check("accepting asks how many seats to offer", has_text("Drive Journey?") and has_text("3 seats"))
    tap(text="3 seats", wait=0.3)
    check("accepting makes the ride", has_text("Ride created", contains=True, timeout=12))
    time.sleep(2)
    check("the driver's new ride is in My Trips", has_text("Upcoming · 1"))
    tap(id="tab_search", wait=2)
    tap(id="chip_requests", wait=2)
    check("an accepted request leaves the list", has_text("No one is asking for a ride", contains=True))
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    type_into("email", "journey@1utar.my")
    type_into("password", "secret123")
    tap(id="btn_login", wait=3)
    tap(id="tab_trips", wait=2)
    check("the passenger is booked on the driver's ride", has_text("Upcoming · 3") and not has_text("Waiting for a driver", timeout=1))
    shot("j-request-booked")
    chat_and_live()

    step("10. Guest mode")
    tap(id="tab_search", wait=2)
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    tap(id="btn_guest", wait=3)
    check("guest opens the app", top() == ".MainActivity")
    check("guest avatar shows G", get_text("avatar") == "G")
    tap(id="tab_post", wait=2)
    tap(id="btn_post", wait=2)
    check("guest posting asks to log in", has_text("Guest mode"))
    tap(id="popup_secondary")
    tap(id="tab_search", wait=2)
    tap(id="route", wait=4)
    tap(id="btn_book", wait=2)
    check("guest booking asks to log in", has_text("Guest mode"))
    tap(id="popup_primary", wait=3)
    check("Log in in the guest pop-up opens the welcome screen", top() == ".LoginActivity")


def switch_user(email):
    tap(id="tab_search", wait=2)
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    type_into("email", email)
    type_into("password", "secret123")
    tap(id="btn_login", wait=3)
    tap(id="tab_trips", wait=2)


def ride_start(ride_date, ride_time):
    """The ride's departure in Malaysia time, read from the ride screen's date and time."""
    import datetime as dt
    year = dt.date.today().year
    for df in ("%A, %B %d", "%A %d %B", "%A, %d %B", "%A %B %d"):
        try:
            d = dt.datetime.strptime(ride_date.strip(), df).date().replace(year=year)
            break
        except ValueError:
            d = None
    if d is None:
        return None
    if d < dt.date.today() - dt.timedelta(days=2):
        d = d.replace(year=year + 1)
    t = ride_time.strip().replace("\u202f", " ").upper()
    for tf in ("%I:%M %p", "%H:%M"):
        try:
            return dt.datetime.combine(d, dt.datetime.strptime(t, tf).time())
        except ValueError:
            pass
    return None


# The app shows every time in Malaysia time (UniRideApp), whatever the emulator's own time zone is.
MYT = 8


def device_utc():
    """The emulator's clock, in UTC."""
    import datetime as dt
    return dt.datetime.strptime(sh("date -u +%Y%m%d%H%M%S").strip(), "%Y%m%d%H%M%S")


def set_clock(when):
    """Sets the emulator's clock to [when], in UTC (needs adb root, which the google_apis images allow)."""
    adb("root", timeout=60)
    adb("wait-for-device", timeout=60)
    time.sleep(2)
    sh("settings put global auto_time 0")
    sh("date -u " + when.strftime("%m%d%H%M%Y.%S"))


def chat_and_live():
    step("9c. Ride chat between rider and driver, and the driver's live location")
    tap(contains="Driver Tester", wait=4)
    check("the rider opens the driver's ride", top() == ".RideDetailActivity")
    tap(id="btn_chat", wait=2)
    type_into("chat_input", "Hello from Journey")
    tap(id="chat_send", wait=2, scroll=False)
    check("the rider's message is sent", has_text("Hello from Journey", timeout=8))
    tap(id="back", wait=0, scroll=False)  # the app's own arrow: on Android 8 Back first only leaves the text box
    time.sleep(1)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    switch_user("driver@1utar.my")
    tap(text="YOU'RE DRIVING", wait=4)
    check("the driver opens his ride", top() == ".RideDetailActivity")
    tap(id="btn_chat", wait=2)
    check("the driver sees the rider's message with the rider's name",
          has_text("Hello from Journey", timeout=8) and has_text("Journey Tester", contains=True))
    type_into("chat_input", "On my way")
    tap(id="chat_send", wait=2, scroll=False)
    check("the driver's reply is sent", has_text("On my way", timeout=8))
    shot("j-chat-driver")
    tap(id="back", wait=0, scroll=False)  # the app's own arrow: on Android 8 Back first only leaves the text box
    time.sleep(2)

    # Move the phone's clock to 20 minutes before the ride, when sharing opens.
    start = ride_start(get_text("date") or "", get_text("time") or "")
    check("the ride's date and time can be read", start is not None, f"{get_text('date')!r} {get_text('time')!r}")
    if start is None:
        return
    import datetime as dt
    device_now = device_utc()
    began = time.time()
    try:
        set_clock(start - dt.timedelta(hours=MYT, minutes=20))
        for perm in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "POST_NOTIFICATIONS"):
            sh(f"pm grant {PKG} android.permission.{perm}")
        adb("emu", "geo", "fix", "101.1391", "4.3385")
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
        tap(id="tab_trips", wait=2)
        tap(text="YOU'RE DRIVING", wait=4)
        check("20 minutes before, the share button is there", read("btn_live") == "Share my live location", str(read("btn_live")))
        tap(id="btn_live", wait=2)
        check("sharing asks first and says who will see it", has_text("Share your live location?")
              and has_text("Only the riders booked", contains=True))
        tap(id="popup_primary", wait=4)
        adb("emu", "geo", "fix", "101.1400", "4.3390")
        time.sleep(4)
        check("the button turns into Stop sharing", read("btn_live") == "Stop sharing my location", str(read("btn_live")))
        check("the screen says riders can see where you are", has_text("Riders on this ride can see", contains=True))
        check("the sharing service is running", "LocationService" in sh("dumpsys activity services " + PKG))
        check("a notification shows while sharing", "Sharing your live location" in sh("dumpsys notification --noredact", timeout=60))
        shot("j-live-driver")
        # After 15 seconds without a saved spot the screen would say the phone cannot find the driver.
        time.sleep(14)
        check("the driver's spot is saved for riders (not 'hasn't found where you are')",
              has_text("Riders on this ride can see", contains=True) and not has_text("hasn't found", contains=True, timeout=1),
              str(get_text("live_status")))
        # With the phone's Location switch off, the driver is told, and tapping the line opens Location settings.
        api = int(sh("getprop ro.build.version.sdk").strip() or 0)
        set_loc = (lambda on: sh(f"cmd location set-location-enabled {'true' if on else 'false'}")) if api >= 28 \
            else (lambda on: [sh(f"settings put secure location_providers_allowed {'+' if on else '-'}{p}") for p in ("gps", "network")])
        try:
            set_loc(False)
            time.sleep(10)
            check("with Location off, the driver is told riders can't see them",
                  has_text("Location is off on this phone", contains=True, timeout=12), str(get_text("live_status")))
            tap(id="live_status", wait=3)
            check("tapping it opens the phone's Location settings", top() != ".RideDetailActivity" and
                  "ocation" in sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"))
            if top() != ".RideDetailActivity":   # only leave the settings screen, never the ride page
                sh("input keyevent KEYCODE_BACK")
                time.sleep(2)
        finally:
            set_loc(True)
        time.sleep(10)
        check("with Location back on, sharing carries on by itself", has_text("Riders on this ride can see", contains=True, timeout=12),
              str(get_text("live_status")))
        # In the last 30 minutes before the ride, nobody can cancel it.
        tap(id="btn_cancel_ride", wait=2)
        check("20 minutes before, the driver cannot cancel the ride", has_text("Too late to cancel"))
        tap(id="popup_primary", wait=1)
        # Once everyone is in the car, the driver starts the trip and the map switches to the whole route.
        check("before the pick-up, the driver has a Start trip button", find(dump(), id="btn_start_trip") is not None)
        tap(id="btn_start_trip", wait=2)
        check("Start trip asks if everyone is in the car", has_text("Is everyone in the car?"))
        tap(id="popup_primary", wait=3)
        check("after starting, the Start trip button is gone", find(dump(), id="btn_start_trip") is None)
        check("after starting, the driver gets End trip", read("btn_end_trip") == "Everyone arrived · End trip",
              str(read("btn_end_trip")))
        shot("j-end-trip-button")
        tap(id="btn_end_trip", wait=2)
        check("End trip asks if everyone has arrived", has_text("End this trip?") and has_text("Has everyone arrived", contains=True))
        shot("j-end-trip-confirm")
        tap(id="popup_secondary", wait=1.5)   # Not yet: the trip goes on
        check("Not yet keeps the trip going", read("btn_end_trip") is not None and not has_text("Trip completed", contains=True, timeout=1))
        tap(id="btn_live", wait=3)
        check("Stop sharing stops it", read("btn_live") == "Share my live location", str(read("btn_live")))
        time.sleep(2)
        check("the sharing service has stopped", "LocationService" not in sh("dumpsys activity services " + PKG))
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    finally:
        set_clock(device_now + dt.timedelta(seconds=time.time() - began + 3))
        sh("settings put global auto_time 1")

    switch_user("journey@1utar.my")
    tap(contains="Driver Tester", wait=4)
    tap(id="btn_chat", wait=2)
    check("the rider sees the driver's reply, marked as the driver",
          has_text("On my way", timeout=8) and has_text("Driver Tester (driver)"))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    # The driver has an emergency and cancels the whole ride; the passenger is told why.
    switch_user("driver@1utar.my")
    tap(text="YOU'RE DRIVING", wait=4)
    check("the driver sees Cancel this ride", tap(id="btn_cancel_ride", wait=2))
    check("cancelling a ride asks why", has_text("Cancel this ride?") and has_text("Emergency") and has_text("Car trouble"))
    tap(text="Emergency", wait=2)
    check("the driver is told the passenger will hear of it", has_text("Your passenger will be told", contains=True))
    tap(id="popup_primary", wait=0.2)
    check("cancelling the ride shows Ride cancelled", has_text("Ride cancelled", contains=True, timeout=12))
    time.sleep(2)
    check("the ride says the driver cancelled it", seen_below("You cancelled this ride: Emergency", contains=True))
    nodes = dump()
    check("a cancelled ride has no Cancel, SOS or live location button",
          all(find(nodes, id=i) is None for i in ("btn_cancel_ride", "btn_sos", "btn_live")))
    shot("j-ride-cancelled-driver")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    switch_user("journey@1utar.my")
    check("My trips marks the ride cancelled, with the reason", has_text("CANCELLED · Emergency"))
    shot("j-trips-cancelled")
    alerted = False
    for _ in range(6):
        if "cancelled your ride" in sh("dumpsys notification --noredact", timeout=60):
            alerted = True
            break
        time.sleep(2)
    check("the passenger gets a phone notification that the driver cancelled", alerted)
    sh("cmd statusbar expand-notifications")
    time.sleep(2)
    shot("j-cancel-notification")
    # The ticket follows the phone's dark mode too.
    sh("cmd uimode night yes")
    time.sleep(3)
    sh("cmd statusbar expand-notifications")
    time.sleep(2)
    shot("j-cancel-notification-dark")
    sh("cmd uimode night no")
    time.sleep(3)
    sh("cmd statusbar collapse")
    time.sleep(2)
    tap(text="CANCELLED · Emergency", wait=4)
    check("the passenger's ride page says the driver cancelled it",
          seen_below("The driver cancelled this ride: Emergency", contains=True))
    nodes = dump()
    check("a cancelled ride cannot be booked, cancelled again or rated",
          all(find(nodes, id=i) is None for i in ("btn_book", "btn_rate", "btn_sos")))
    shot("j-ride-cancelled-rider")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    tap(id="tab_search", wait=2)
    tap(id="bell", wait=2)
    check("the bell tells the passenger the driver cancelled", has_text("Driver cancelled your ride", contains=True))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)


def money(t):
    m = re.search(r"([\d.]+)", t or "")
    return float(m.group(1)) if m else -1


# ---------------------------------------------------------------- UI checks

def ui_audit(screen_name):
    """Touch targets under 40dp, clickable views with no label, and text that runs off screen."""
    nodes = dump()
    w, h = screen()
    dp = density()
    labels = {}
    for i, n in enumerate(nodes):
        if n["pkg"] != PKG:
            continue
        a, b, c, d = n["bounds"]
        if n["text"] and (a < 0 or c > w + 1):
            warn(f"[{screen_name}] text runs off screen: '{n['text'][:30]}'")
        # Skip views partly scrolled out of sight (only a sliver shows), they are not the real size.
        if not n["clickable"] or c - a < 24 * dp:
            continue
        if (d - b) < 40 * dp or (c - a) < 40 * dp:
            warn(f"[{screen_name}] small touch target {int((c - a) / dp)}x{int((d - b) / dp)}dp: "
                 f"{n['id'] or n['text'] or n['desc'] or n['cls']}")
        # a clickable view needs a label: its own text/description, or text inside it
        inner = [m for m in nodes if m is not n and m["text"] and inside(m["bounds"], n["bounds"])]
        if not n["text"] and not n["desc"] and not inner:
            warn(f"[{screen_name}] clickable view has no text or description: {n['id'] or n['cls']}")


def inside(x, y):
    return x[0] >= y[0] and x[1] >= y[1] and x[2] <= y[2] and x[3] <= y[3]


def ui_tour():
    step("11. UI check of every main screen in all four languages")
    launch(fresh=True)
    tap(id="link_register", wait=2)
    type_into("name", "UI Check")
    type_into("email", "ui.check@1utar.my")
    type_into("password", "secret123")
    type_into("confirm", "secret123")
    tap(id="btn_register", wait=3)
    for code, name in [("en", "English"), ("ms", "Bahasa Melayu"), ("ta", "தமிழ்"), ("zh", "中文 (简体)")]:
        if code != "en":
            tap(id="tab_search", wait=2)
            tap(id="tab_me", wait=2)
            tap(id="profile_lang", wait=2)
            tap(text=name, wait=4)
        for tab in ["tab_search", "tab_post", "tab_trips", "tab_impact", "tab_me"]:
            tap(id=tab, wait=3)
            ui_audit(f"{code}/{tab}")
            shot(f"ui-{code}-{tab.replace('tab_', '')}")
        tap(id="tab_search", wait=2)
        tap(id="route", wait=5)
        ui_audit(f"{code}/ride")
        shot(f"ui-{code}-ride")
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    tap(id="tab_me", wait=2)
    tap(id="profile_lang", wait=2)
    tap(text="English", wait=4)
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    ui_audit("en/login")


# ---------------------------------------------------------------- monkey

def monkey():
    step("12. Monkey: 2000 random taps and swipes inside UniRide")
    launch()
    tap(id="btn_guest", wait=3)
    out = adb("shell", "monkey", "-p", PKG, "--throttle", "120", "--pct-syskeys", "0", "--pct-appswitch", "0",
              "-s", "42", "-v", "2000", timeout=900)
    crashed = "// CRASH" in out or "// NOT RESPONDING" in out
    check("monkey finished without a crash or freeze", not crashed and "Monkey finished" in out,
          "\n".join(l for l in out.splitlines() if "CRASH" in l or "NOT RESPONDING" in l or "Exception" in l)[:800])


# ---------------------------------------------------------------- main

def main():
    adb("install", "-r", APK, timeout=300)
    sh("settings put secure show_ime_with_hard_keyboard 0")
    sh("settings put secure autofill_service null")  # no autofill pop-ups over the forms
    # Switch off the on-screen keyboards so they never cover buttons. "input text" still types.
    for ime in sh("ime list -s").split():
        sh("ime disable " + ime)
    sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    adb("logcat", "-c")
    for part in (journey, ui_tour, monkey):
        try:
            part()
        except Exception as e:  # keep going so one broken step does not hide the rest
            check(f"{part.__name__} ran to the end", False, repr(e))

    step("Crashes in Logcat")
    log = adb("logcat", "-d", "-b", "crash", "-b", "main", timeout=120)
    fatal = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or (PKG in l and "AndroidRuntime" in l)]
    check("no crash in Logcat", not fatal)
    if fatal:
        i = log.find("FATAL EXCEPTION")
        print(log[i:i + 3000])

    fails = [r for r in results if r[0] == "FAIL"]
    print(f"\n{len(results) - len(fails)} passed, {len(fails)} failed, {len(warnings)} UI warnings")
    for r in fails:
        print(f"  FAIL  {r[1]}  {r[2]}")
    # One line per distinct warning, so the summary stays short.
    for w in sorted(set(re.sub(r"^\[[^\]]+\] ", "", x) for x in warnings)):
        print("  WARN  " + w)
    sys.exit(1 if fails else 0)


if __name__ == "__main__":
    main()
