#!/usr/bin/env python3
"""
Runs the app built with the real Supabase project on an emulator: sign up, see the online rides,
book and cancel, ask for a ride, log out and back in on a wiped phone (the data comes back from
the cloud), and check a second phone account sees the request. Run by .github/workflows/cloud-check.yml.
It only books the ride its own test driver posts, and at the end both test accounts delete themselves,
so no test data is left in the project.

Usage: cloud_app.py path/to/app-debug.apk out-dir
"""
import os
import time

import cloud_check as cc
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


def log_in(email):
    launch(fresh=True)
    type_into("email", email)
    type_into("password", "secret123")
    tap(id="btn_login", wait=1)
    for _ in range(15):
        if top() == ".MainActivity":
            break
        time.sleep(1)
    return check(f"log in as {email}", top() == ".MainActivity")


def test_driver_ride():
    """Through the web API: Cloud Driver signs up and posts the only ride this test books."""
    s, j = cc.call("POST", "/auth/v1/signup", {"email": DRIVER, "password": "secret123", "data": {"name": "Cloud Driver"}})
    if not check("the test driver signs up through the web API", s == 200 and "access_token" in (j or {}), f"HTTP {s}: {str(j)[:200]}"):
        return False
    ride = {"driver_id": j["user"]["id"], "origin": "Cloud app test", "dest": "UTAR Kampar Campus",
            "depart_ms": cc.now_ms() + 2 * 86400_000, "seats_total": 3, "seats_left": 3, "km": 4.0, "rate_cents": 160,
            "type": "COMMUTE", "women_only": False}
    s, j = cc.call("POST", "/rest/v1/rides", ride, j["access_token"], "return=representation")
    return check("the test driver posts a ride", s == 201, f"HTTP {s}: {j}")


def clean_up():
    """Both test accounts delete themselves, with every ride, booking, request and message they made."""
    for email in (RIDER, DRIVER):
        token, _ = login_rest(email)
        if token:
            s, j = cc.call("POST", "/rest/v1/rpc/delete_my_account", {}, token)
            check(f"{email} deletes itself", s == 200 and j is True, f"HTTP {s}: {str(j)[:200]}")


def log_out():
    tap(id="tab_search", wait=2)
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)


def login_rest(email):
    s, j = cc.call("POST", "/auth/v1/token?grant_type=password", {"email": email, "password": "secret123"})
    return (j["access_token"], j["user"]["id"]) if s == 200 else (None, None)


def live_ride():
    """Through the web API: the rider asks for a ride leaving in 6 minutes, Cloud Driver accepts it, shares
    where he is and sends a chat message. The app, logged in as the rider, should then show both."""
    step("5b. The driver shares his location and writes in the ride chat (web API)")
    rider, rider_id = login_rest(RIDER)
    driver, driver_id = login_rest(DRIVER)
    if not check("both test accounts can log in through the web API", rider and driver):
        return None
    req = {"rider_id": rider_id, "origin": "Cloud live test", "dest": "UTAR Kampar Campus", "depart_ms": cc.now_ms() + 6 * 60_000,
           "km": 3.0, "status": "OPEN", "created_ms": cc.now_ms(), "o_lat": 4.3270, "o_lon": 101.1430, "d_lat": 4.3385, "d_lon": 101.1391}
    s, j = cc.call("POST", "/rest/v1/requests", req, rider, "return=representation")
    s, rid = cc.call("POST", "/rest/v1/rpc/accept_request", {"p_request": j[0]["id"] if s == 201 else -1, "p_seats": 1}, driver)
    if not check("the driver accepts a ride leaving in 6 minutes", s == 200 and isinstance(rid, int) and rid > 0, f"HTTP {s}: {rid}"):
        return None
    s, j = cc.call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", {"ride_id": rid, "lat": 4.3300, "lon": 101.1420},
                   driver, "resolution=merge-duplicates")
    if not check("the driver shares his location", s in (200, 201), f"HTTP {s}: {j}"):
        print("      -> run supabase/add_chat_and_location.sql in the Supabase SQL Editor")
        return None
    s, j = cc.call("POST", "/rest/v1/messages", {"ride_id": rid, "sender_id": driver_id, "body": "Cloud Driver here, leaving now"}, driver)
    check("the driver writes in the ride chat", s == 201, f"HTTP {s}: {j}")
    return rid, driver


def see_live_ride(rid, driver):
    step("6b. The rider sees the driver's car and the chat")
    tap(id="tab_trips", wait=3)
    tap(contains="Cloud live test", wait=5)
    check("the accepted ride opens", top() == ".RideDetailActivity")
    check("the rider sees the driver's live location", has_text("Live: Cloud Driver's car", contains=True, timeout=20),
          str(get_text("live_status")))
    uj.shot("cloud-live-rider")
    tap(id="btn_chat", wait=3)
    check("the rider sees the driver's message", has_text("Cloud Driver here, leaving now", timeout=15)
          and has_text("Cloud Driver (driver)"))
    type_into("chat_input", "Cloud rider reply")
    tap(id="chat_send", wait=3, scroll=False)
    check("the rider's reply shows", has_text("Cloud rider reply", timeout=15))
    uj.shot("cloud-chat")
    s, j = cc.call("GET", f"/rest/v1/messages?select=body&ride_id=eq.{rid}&order=id", token=driver)
    check("the driver gets the reply online", s == 200 and [m["body"] for m in j][-1:] == ["Cloud rider reply"], f"HTTP {s}: {j}")
    tap(id="back", wait=1, scroll=False)
    cc.call("DELETE", f"/rest/v1/ride_locations?ride_id=eq.{rid}", token=driver)
    time.sleep(10)
    check("when the driver stops, the rider no longer sees a live car", has_text("hasn't shared", contains=True, timeout=15),
          str(get_text("live_status")))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)


def driver_shares_in_app(rid):
    """The real path: the driver taps Share in the app, and the rider can read the spot from the database."""
    step("7. The driver shares his location from the app")
    rider, _ = login_rest(RIDER)
    if not log_in(DRIVER):
        return
    for perm in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "POST_NOTIFICATIONS"):
        sh(f"pm grant {uj.PKG} android.permission.{perm}")
    uj.adb("emu", "geo", "fix", "101.1420", "4.3300")
    uj.adb("logcat", "-c")
    tap(id="tab_trips", wait=3)
    tap(contains="Cloud live test", wait=5)
    check("the driver opens the live ride", top() == ".RideDetailActivity")
    check("the driver sees Share my live location", tap(id="btn_live", wait=2), str(get_text("btn_live")))
    tap(id="popup_primary", wait=3)
    spot = None
    for i in range(12):
        uj.adb("emu", "geo", "fix", f"{101.1420 + i * 0.0001:.4f}", "4.3300")
        s, j = cc.call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}", token=rider)
        if s == 200 and j:
            spot = j[0]
            break
        time.sleep(3)
    log = uj.adb("logcat", "-d", timeout=60)
    problems = [l for l in log.splitlines() if "Live " in l or "Supabase" in l and "failed" in l]
    check("the spot the driver shares in the app reaches the rider online", spot is not None,
          f"status: {get_text('live_status')} | " + " / ".join(problems[:5]))
    uj.shot("cloud-live-driver")
    # Everyone is in the car: Start trip. Then at the campus: End trip.
    check("the driver can start the trip", tap(id="btn_start_trip", wait=2))
    tap(id="popup_primary", wait=4)
    check("after starting, the driver gets End trip", uj.read("btn_end_trip") is not None, str(get_text("error")))
    tap(id="btn_end_trip", wait=2)
    check("End trip asks the driver to confirm everyone has arrived", has_text("End this trip?"))
    uj.shot("cloud-end-trip-confirm")
    tap(id="popup_primary", wait=4)
    check("the ride shows Trip completed for the driver", has_text("Trip completed at", contains=True, timeout=12),
          str(get_text("trip_done_note")) + " " + str(get_text("error")))
    uj.shot("cloud-trip-completed-driver")
    nodes = dump()
    check("after the trip, no End trip, live location or SOS button",
          all(find(nodes, id=i) is None for i in ("btn_end_trip", "btn_live", "btn_sos")))
    s, j = cc.call("GET", f"/rest/v1/rides?select=ended_ms&id=eq.{rid}", token=rider)
    check("the trip is completed online", s == 200 and j and j[0].get("ended_ms"), f"HTTP {s}: {j}")
    s, j = cc.call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}", token=rider)
    check("ending the trip takes the live location off online", s == 200 and j == [], f"HTTP {s}: {j}")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    log_out()

    step("8. The rider sees the completed trip and is asked to rate the driver")
    if not log_in(RIDER):
        return
    tap(id="tab_trips", wait=4)
    tap(id="seg_past", wait=2)
    check("the completed trip is under Past", has_text("Cloud live test", contains=True, timeout=10))
    tap(contains="Cloud live test", wait=5)
    check("the Trip completed page opens for the rider", has_text("You've arrived!", timeout=10)
          and uj.read("btn_rate_submit") is not None)
    uj.shot("cloud-arrived-rate")
    tap(id="star5", wait=1.5)
    tap(text="Safe driving", wait=0.5)
    uj.shot("cloud-rate-5-stars")
    tap(id="btn_rate_submit", wait=0.2)
    check("rating from the Trip completed page says thanks", has_text("Thanks for rating", timeout=10))
    time.sleep(2)
    check("the ride shows Trip completed for the rider", has_text("Trip completed at", contains=True, timeout=8),
          str(get_text("trip_done_note")))
    uj.shot("cloud-trip-completed-rider")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    log_out()


def journey():
    step("1. Sign up against Supabase")
    if not test_driver_ride() or not register("Cloud Rider", RIDER):
        return
    check("greeting shows the name", has_text("Cloud Rider", contains=True))

    step("2. Find shows the rides from Supabase")
    time.sleep(3)
    check("Find lists the test driver's ride from Supabase", uj.seen_below("Cloud app test", contains=True),
          " | ".join(uj.texts()[:15]))
    uj.shot("cloud-find")

    step("3. Book and cancel (only the test driver's ride)")
    tap(contains="Cloud app test", wait=4)
    check("the test ride opens", top() == ".RideDetailActivity")
    before = seats_left()
    tap(id="btn_book", wait=1)
    check("booking online shows Seat booked", has_text("Seat booked!", timeout=15))
    tap(id="popup_secondary", wait=2)
    after = seats_left()
    check("one seat fewer after booking", before and after and after[0] == before[0] - 1, f"{before} -> {after}")
    tap(id="btn_book", wait=1)
    # Cancelling first asks why (Emergency, Car trouble, Plans changed, Something else).
    check("cancelling asks why", has_text("Cancel your seat?", timeout=5) and has_text("Plans changed"))
    tap(text="Plans changed", wait=0.3)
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
    check("typed places show on the map", uj.post_route("Westlake", "Gopeng"), str(get_text("map_info")))
    uj.shot("cloud-post-map")
    tap(id="btn_post", wait=0.3)
    # The banner shows for a moment and then My Trips opens, so also accept the request waiting there.
    check("posting a request online shows the banner", has_text("Request posted", contains=True, timeout=15)
          or has_text("Waiting for a driver", timeout=5))
    time.sleep(3)
    check("the request waits in My Trips", has_text("Waiting for a driver"))
    uj.shot("cloud-request")

    step("5. A second phone account sees the request")
    log_out()
    if log_in(DRIVER):
        tap(id="chip_requests", wait=4)
        check("the driver sees Cloud Rider's request", has_text("Cloud Rider", contains=True, timeout=10),
              " | ".join(uj.texts()[:15]))
        uj.shot("cloud-driver-requests")
        log_out()

    live = live_ride()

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
    if live:
        see_live_ride(*live)
    tap(id="tab_trips", wait=3)
    had = has_text("Cancel request", timeout=5)
    tap(text="Cancel request", wait=0.3)
    # The banner is short, so also accept the request being gone from My Trips.
    gone = has_text("Request cancelled", timeout=15)
    if not gone:
        time.sleep(3)
        gone = not has_text("Waiting for a driver", timeout=2)
    check("cancelling the request online works", had and gone)
    log_out()
    check("log out returns to the welcome screen", top() == ".LoginActivity")
    if live:
        driver_shares_in_app(live[0])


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
    clean_up()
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
