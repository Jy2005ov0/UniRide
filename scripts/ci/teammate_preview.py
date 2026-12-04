#!/usr/bin/env python3
"""
TEMPORARY: walks through a teammate's UniRide build (Compose, package com.uniride.app) on an emulator,
takes a screenshot of every screen, then runs a monkey test and reports crashes.
Usage: teammate_preview.py app.apk out_dir
"""
import os, re, subprocess, sys, time

PKG = "com.uniride.app"
APK, OUT = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
n = [0]


def adb(*a, timeout=90):
    try:
        return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=timeout).stdout
    except subprocess.TimeoutExpired:
        return ""


def sh(c, timeout=90):
    return adb("shell", c, timeout=timeout)


def nodes():
    sh("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
    xml = adb("exec-out", "cat", "/sdcard/ui.xml")
    out = []
    for m in re.finditer(r"<node [^>]*>", xml):
        s = m.group(0)
        t = re.search(r' text="([^"]*)"', s)
        d = re.search(r' content-desc="([^"]*)"', s)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s)
        if b:
            out.append(((t.group(1) if t else ""), (d.group(1) if d else ""), tuple(map(int, b.groups()))))
    return out


def tap(label, contains=False, wait=2.0, scroll=True):
    for _ in range(4):
        for text, desc, (a, b, c, d) in nodes():
            for v in (text, desc):
                if v and (v == label or (contains and label in v)):
                    sh(f"input tap {(a + c) // 2} {(b + d) // 2}")
                    time.sleep(wait)
                    return True
        if not scroll:
            break
        swipe()
    print(f"  could not find '{label}'")
    return False


def swipe(up=True):
    m = re.findall(r"(\d+)x(\d+)", sh("wm size"))
    w, h = map(int, m[-1])
    if up:
        sh(f"input swipe {w // 2} {h * 7 // 10} {w // 2} {h * 3 // 10} 400")
    else:
        sh(f"input swipe {w // 2} {h * 3 // 10} {w // 2} {h * 7 // 10} 400")
    time.sleep(1.2)


def top_of_page():
    for _ in range(4):
        swipe(up=False)


def shot(name):
    n[0] += 1
    path = os.path.join(OUT, f"{n[0]:02d}-{name}.png")
    with open(path, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    print("shot", os.path.basename(path), "| texts:", " | ".join(t for t, _, _ in nodes() if t)[:300])


def ensure_app():
    if PKG not in sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'"):
        sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
        time.sleep(4)


def tab(label):
    ensure_app()
    return tap(label, scroll=False)


def back():
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1.5)


def main():
    adb("install", "-r", APK, timeout=300)
    for ime in sh("ime list -s").split():
        sh("ime disable " + ime)
    adb("logcat", "-c")
    sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
    time.sleep(6)
    shot("start")

    # Home
    shot("home"); swipe(); shot("home-scrolled"); top_of_page()
    tap("Filters"); shot("filters"); back()
    tap("Find a Ride"); shot("search-results")
    tap("Notifications"); shot("notifications"); tap("Close")
    # Ride details, booking, SOS, complete, rate
    tap("John D.", contains=True, wait=3); shot("ride-details"); swipe(); shot("ride-details-scrolled")
    tap("Book Seat", wait=2); shot("booked")
    if tap("I confirm", scroll=False): shot("booked-confirmed")
    if tap("SOS / Emergency"): shot("sos"); back()
    if tap("Report driver"): shot("report-driver"); back()
    if tap("Mark trip as completed"): shot("completed-rate"); swipe(); shot("completed-rate-2")
    ensure_app(); back(); ensure_app()
    # Trips
    tab("Trips"); shot("trips-upcoming"); tap("History", scroll=False); shot("trips-history")
    # Post
    tab("Post"); shot("post")
    tap("Suggest fare from route distance", wait=8); shot("post-fare"); swipe(); shot("post-scrolled")
    # Impact
    tab("Impact"); shot("impact"); swipe(); shot("impact-2"); swipe(); shot("impact-3")
    if tap("Load demo history (debug only)", wait=3):
        top_of_page(); shot("impact-demo"); swipe(); shot("impact-demo-2"); swipe(); shot("impact-demo-3")
    # Profile
    tab("Profile"); shot("profile"); swipe(); shot("profile-scrolled")
    for label in ("My Information", "Vehicle", "Ratings & Reviews"):
        top_of_page()
        if tap(label, contains=True):
            shot(label.split()[0].lower()); swipe(); shot(label.split()[0].lower() + "-2"); back(); ensure_app()
    top_of_page()
    if tap("Settings"):
        shot("settings"); tap("Dark", scroll=False); shot("settings-dark"); swipe(); shot("settings-dark-2"); back()
        tab("Home"); shot("home-dark")
        tab("Impact"); shot("impact-dark")
        tab("Profile"); top_of_page(); tap("Settings"); tap("Light", scroll=False); back()
    # Log out -> login and register
    tab("Profile"); tap("Log out", wait=3); shot("login")
    tap("Log in", wait=2); shot("login-errors")
    tap("Create account", contains=True, wait=2); shot("register"); swipe(); shot("register-scrolled")

    # Monkey stress test
    sh(f"am force-stop {PKG}")
    sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1")
    time.sleep(4)
    out = adb("shell", "monkey", "-p", PKG, "--throttle", "120", "--pct-syskeys", "0", "--pct-appswitch", "0",
              "-s", "42", "-v", "1500", timeout=900)
    print("MONKEY:", "CRASH" if "// CRASH" in out else ("FROZE" if "NOT RESPONDING" in out else "ok"))
    for line in out.splitlines():
        if "CRASH" in line or "Exception" in line or "NOT RESPONDING" in line:
            print("  ", line)

    log = adb("logcat", "-d", "-b", "crash", timeout=120)
    i = log.find("FATAL EXCEPTION")
    print("CRASHES IN LOGCAT:", "none" if i < 0 else "")
    if i >= 0:
        print(log[i:i + 4000])


main()
