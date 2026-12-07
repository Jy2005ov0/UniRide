#!/usr/bin/env python3
"""
Runs the app built with the real Supabase project on an emulator: sign up, see the online rides,
book and cancel, ask for a ride, log out and back in on a wiped phone (the data comes back from
the cloud), and check a second phone account sees the request. Run by .github/workflows/cloud-check.yml.

Usage: cloud_app.py path/to/app-debug.apk out-dir
"""
import os
import time

import user_journey as uj
from user_journey import sh, tap, type_into, has_text, launch, find, dump, top, check, step, seats_left, get_text

RUN = os.environ.get("GITHUB_RUN_ID", str(int(time.time())))
RIDER = f"cloudapp-{RUN}-rider@1utar.my"
DRIVER = f"cloudapp-{RUN}-driver@1utar.my"


def register(name, email):
    launch(fresh=True)
    tap(id="link_register", wait=2)
    type_into("name", name)
    type_into("email", email)
    type_into("password", "secret123")
    type_into("confirm", "secret123")
    tap(id="btn_register", wait=1)
    for _ in range(15):
        if top() == ".MainActivity" or has_text("Check your email", contains=True, timeout=1):
            break
    if has_text("Check your email", contains=True, timeout=1):
        print("      -> Supabase still asks new users to confirm their email (Confirm email is on).")
    return check(f"sign up {email} opens the app", top() == ".MainActivity", " | ".join(uj.texts()[:15]))


def log_out():
    tap(id="tab_search", wait=2)
    tap(id="avatar", wait=2)
    tap(text="Log out", wait=3)


def journey():
    step("1. Sign up against Supabase")
    if not register("Cloud Rider", RIDER):
        return
    check("greeting shows the name", has_text("Cloud Rider", contains=True))

    step("2. Find shows the online demo rides")
    time.sleep(3)
    nodes = dump()
    check("Find lists rides from Supabase", find(nodes, id="route") is not None, " | ".join(uj.texts()[:15]))
    check("demo driver names are shown", any(has_text(n, contains=True, timeout=2) for n in ("Aiman", "Mei Ling", "Karthik")))
    uj.shot("cloud-find")

    step("3. Book and cancel")
    tap(id="route", wait=4)
    before = seats_left()
    tap(id="btn_book", wait=1)
    check("booking online shows Seat booked", has_text("Seat booked!", timeout=15))
    tap(id="popup_secondary", wait=2)
    after = seats_left()
    check("one seat fewer after booking", before and after and after[0] == before[0] - 1, f"{before} -> {after}")
    tap(id="btn_book", wait=0.3)
    # The banner only shows for 2 seconds, so also accept the button turning back into Book seat.
    check("cancelling online works", has_text("Booking cancelled", timeout=15)
          or (get_text("btn_book") or "").startswith("Book seat"))
    time.sleep(2)
    again = seats_left()
    check("the seat is back", before and again and again[0] == before[0], f"{before} -> {again}")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    step("4. Ask for a ride")
    tap(id="tab_post", wait=2)
    tap(id="seg_need", wait=1)
    check("typed places show on the map", uj.post_route("Westlake", "Aeon Mall Ipoh"), str(get_text("map_info")))
    uj.shot("cloud-post-map")
    tap(id="btn_post", wait=0.3)
    check("posting a request online shows the banner", has_text("Request posted", contains=True, timeout=15))
    time.sleep(3)
    check("the request waits in My Trips", has_text("Waiting for a driver"))
    uj.shot("cloud-request")

    step("5. A second phone account sees the request")
    log_out()
    if register("Cloud Driver", DRIVER):
        tap(id="chip_requests", wait=4)
        check("the driver sees Cloud Rider's request", has_text("Cloud Rider", contains=True, timeout=10),
              " | ".join(uj.texts()[:15]))
        uj.shot("cloud-driver-requests")
        log_out()

    step("6. Log in again on a wiped phone: the data comes back from Supabase")
    launch(fresh=True)
    type_into("email", RIDER)
    type_into("password", "wrongpass")
    tap(id="btn_login", wait=1)
    check("a wrong password is refused", has_text("Wrong email or password", timeout=15))
    type_into("password", "secret123")
    tap(id="btn_login", wait=1)
    for _ in range(15):
        if top() == ".MainActivity":
            break
        time.sleep(1)
    check("logging in opens the app", top() == ".MainActivity")
    check("the name comes back from Supabase", has_text("Cloud Rider", contains=True, timeout=10))
    tap(id="tab_trips", wait=4)
    check("the open request comes back from Supabase", has_text("Waiting for a driver", timeout=10))
    tap(text="Cancel request", wait=0.3)
    check("cancelling the request online works", has_text("Request cancelled", timeout=15))
    log_out()
    check("log out returns to the welcome screen", top() == ".LoginActivity")


def main():
    uj.adb("install", "-r", uj.APK, timeout=300)
    sh("settings put secure show_ime_with_hard_keyboard 0")
    sh("settings put secure autofill_service null")
    for ime in sh("ime list -s").split():
        sh("ime disable " + ime)
    uj.adb("logcat", "-c")
    try:
        journey()
    except Exception as e:
        check("cloud journey ran to the end", False, repr(e))
    log = uj.adb("logcat", "-d", "-b", "crash", "-b", "main", timeout=120)
    check("no crash in Logcat", "FATAL EXCEPTION" not in log)
    errors = [l for l in log.splitlines() if "Supabase" in l and "failed" in l]
    for l in errors[:10]:
        print("  log: " + l)
    fails = [r for r in uj.results if r[0] == "FAIL"]
    print(f"\n{len(uj.results) - len(fails)} passed, {len(fails)} failed")
    raise SystemExit(1 if fails else 0)


if __name__ == "__main__":
    main()
