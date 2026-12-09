#!/usr/bin/env python3
"""
Checks the real Supabase project (URL and key from gradle.properties) the way the app talks to it:
accounts, booking, ride requests, ratings, reports, blocks and privacy rules.

Run by .github/workflows/cloud-check.yml. Every run makes three test accounts
(cloudtest-<run>-rider@1utar.my, -driver@ and -other@) and only books, reports and blocks rides
those accounts posted, never a real student's. At the end the accounts delete themselves
(delete_my_account), which removes everything they made, so no test data is left behind.
"""
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

props = dict(l.strip().split("=", 1) for l in open("gradle.properties") if "=" in l and not l.startswith("#"))
URL = props["uniride.supabaseUrl"].rstrip("/")
KEY = props["uniride.supabaseKey"]
RUN = os.environ.get("GITHUB_RUN_ID", str(int(time.time())))
results = []


def call(method, path, body=None, token=None, prefer=None):
    req = urllib.request.Request(URL + path, method=method, data=None if body is None else json.dumps(body).encode())
    req.add_header("apikey", KEY)
    req.add_header("Accept", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    if body is not None:
        req.add_header("Content-Type", "application/json")
    if prefer:
        req.add_header("Prefer", prefer)
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            text = r.read().decode()
            return r.status, json.loads(text) if text.strip() else None
    except urllib.error.HTTPError as e:
        text = e.read().decode()
        try:
            return e.code, json.loads(text)
        except ValueError:
            return e.code, text


def check(name, ok, detail=""):
    results.append(ok)
    print(("PASS  " if ok else "FAIL  ") + name + ("" if ok or not detail else f"  ({detail})"), flush=True)
    return ok


def now_ms():
    return int(time.time() * 1000)


def sign_up(who, name):
    email = f"cloudtest-{RUN}-{who}@1utar.my"
    s, j = call("POST", "/auth/v1/signup", {"email": email, "password": "secret123", "data": {"name": name}})
    ok = s == 200 and isinstance(j, dict) and "access_token" in j
    if not check(f"sign up {email} logs straight in", ok, f"HTTP {s}: {str(j)[:300]}"):
        if s == 200:
            print("      -> Supabase wants the email confirmed first. Turn off Authentication > Sign In / Providers > "
                  "Email > Confirm email, or new users cannot log in until they open the email.")
        return None, None, email
    return j["access_token"], j["user"]["id"], email


def clear_leftovers():
    """A run that was stopped half-way could not delete its test accounts: delete those of the last runs."""
    token, repo = os.environ.get("GITHUB_TOKEN"), os.environ.get("GITHUB_REPOSITORY")
    if not token or not repo:
        return
    req = urllib.request.Request(f"https://api.github.com/repos/{repo}/actions/workflows/cloud-check.yml/runs?per_page=15")
    req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            runs = [str(x["id"]) for x in json.loads(r.read())["workflow_runs"]]
    except Exception as e:
        print("  could not list earlier runs:", e)
        return
    for run in runs:
        if run == os.environ.get("GITHUB_RUN_ID"):
            continue
        for email in [f"cloudtest-{run}-{w}@1utar.my" for w in ("rider", "driver", "other")] + \
                     [f"cloudapp-{run}-{w}@1utar.my" for w in ("rider", "driver")]:
            s, j = call("POST", "/auth/v1/token?grant_type=password", {"email": email, "password": "secret123"})
            if s == 200:
                s, j = call("POST", "/rest/v1/rpc/delete_my_account", {}, j["access_token"])
                print(f"  deleted a test account left by a stopped run: {email} (HTTP {s})")


def main():
    print("Supabase project:", URL)
    clear_leftovers()

    # ---- guest
    s, rides = call("GET", "/rest/v1/rides?select=*")
    check("guest can browse rides", s == 200 and isinstance(rides, list), f"HTTP {s}: {rides}")
    s, j = call("GET", "/rest/v1/rides?select=o_lat,o_lon,d_lat,d_lon&limit=1")
    if not check("rides have the map pin columns (add_map_spots.sql)", s == 200, f"HTTP {s}: {str(j)[:200]}"):
        print("      -> run supabase/add_map_spots.sql in the Supabase SQL Editor")
    s, drivers = call("GET", "/rest/v1/drivers?select=*")
    # What is in the project now (after clear_demo_and_test_data.sql and campus_trips_and_price.sql).
    if s == 200 and isinstance(rides, list):
        names = {d.get("id"): d.get("name") for d in drivers}
        print(f"  Now online: {len(drivers)} driver profile(s), {len(rides)} ride(s)")
        for r in rides:
            print(f"    ride {r['id']}: {r['origin']} -> {r['dest']}, {r['km']} km, {r['seats_left']}/{r['seats_total']} seats,"
                  f" RM{r['rate_cents'] / 100:.2f}, driver {names.get(r['driver_id'], '?')}")
        demo = [d.get("name") for d in drivers if str(d.get("id", "")).startswith("00000000-0000-0000-0000-00000000a00")]
        check("no demo drivers are left (clear_demo_and_test_data.sql)", not demo, f"{demo}")
        check("no test accounts are left", not any(str(d.get("name", "")).startswith("Cloud ") for d in drivers),
              f"{[d.get('name') for d in drivers]}")
        far = [r["id"] for r in rides if r["km"] > 30]
        check("no ride is over 30 km", not far, f"{far}")
        wrong = [(r["id"], r["rate_cents"]) for r in rides
                 if r["rate_cents"] != int((100 + r["km"] * 60 / (r["seats_total"] + 1)) / 10 + 0.5) * 10]
        check("every ride has the new price (RM1.00 + km x RM0.60 / (seats + 1))", not wrong, f"{wrong}")
    check("guest can see driver names", s == 200 and isinstance(drivers, list), f"HTTP {s}: {drivers}")
    check("driver list shows no emails or phones", s == 200 and not any(k in d for d in drivers for k in ("email", "phone", "em_name", "em_phone")),
          str(drivers[:1]))
    s, j = call("GET", "/rest/v1/profiles?select=*")
    check("guest cannot read profiles", s != 200 or j == [], f"HTTP {s}: {str(j)[:200]}")
    s, j = call("GET", "/rest/v1/bookings?select=*")
    check("guest cannot read bookings", s != 200 or j == [], f"HTTP {s}: {str(j)[:200]}")

    # ---- accounts
    s, j = call("POST", "/auth/v1/signup", {"email": f"cloudtest-{RUN}@gmail.com", "password": "secret123", "data": {"name": "X"}})
    check("a non-UTAR email is refused", s >= 400, f"HTTP {s}: {str(j)[:200]}")
    rider, rider_id, rider_email = sign_up("rider", "Cloud Rider")
    driver, driver_id, driver_email = sign_up("driver", "Cloud Driver")
    other, _, other_email = sign_up("other", "Cloud Other")   # a third student, on no ride
    made.extend([rider_email, driver_email, other_email])
    if not rider or not driver:
        return finish()
    s, j = call("POST", "/auth/v1/token?grant_type=password", {"email": rider_email, "password": "secret123"})
    check("log in with email and password", s == 200 and "access_token" in j, f"HTTP {s}: {str(j)[:200]}")
    s, j = call("POST", "/auth/v1/token?grant_type=password", {"email": rider_email, "password": "wrong-pass"})
    check("a wrong password is refused", s in (400, 401), f"HTTP {s}")
    s, j = call("GET", f"/rest/v1/profiles?select=*&id=eq.{rider_id}", token=rider)
    check("sign-up made the profile with the name", s == 200 and j and j[0]["name"] == "Cloud Rider", f"HTTP {s}: {j}")
    check("the profile keeps the email", s == 200 and j and j[0].get("email") == rider_email, str(j)[:200])

    # ---- my info
    info = {"phone": "0123456789", "em_name": "Mum", "em_phone": "0198765432", "car_model": "Myvi", "car_colour": "Red", "car_plate": "ABC 1234"}
    s, j = call("PATCH", f"/rest/v1/profiles?id=eq.{rider_id}", info, rider, "return=representation")
    check("save phone, emergency contact and car", s == 200 and j and j[0]["phone"] == "0123456789", f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/profiles?select=*&id=eq.{rider_id}", token=driver)
    check("another user cannot read my phone", s == 200 and j == [], f"HTTP {s}: {j}")
    s, j = call("PATCH", f"/rest/v1/profiles?id=eq.{rider_id}", {"phone": "666"}, driver, "return=representation")
    check("another user cannot change my profile", s != 200 or j == [], f"HTTP {s}: {j}")

    # ---- the test driver posts a ride two days ahead; only this ride is booked, reported and blocked
    test_ride = {"driver_id": driver_id, "origin": "Cloud check", "dest": "UTAR Kampar Campus", "depart_ms": now_ms() + 2 * 86400_000,
                 "seats_total": 3, "seats_left": 3, "km": 4.0, "rate_cents": 160, "type": "COMMUTE", "women_only": False}
    s, j = call("POST", "/rest/v1/rides", test_ride, driver, "return=representation")
    if not check("the test driver posts a ride", s == 201 and j, f"HTTP {s}: {j}"):
        return finish()
    ride = j[0]
    s, j = call("GET", f"/rest/v1/rides?select=*&id=eq.{ride['id']}")
    check("a guest sees the new ride", s == 200 and len(j) == 1, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/rides", dict(test_ride, km=45.0), driver)
    check("a ride over 30 km is refused (campus_trips_and_price.sql)", s >= 400, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/rides", dict(test_ride, driver_id=rider_id, origin="Cloud check (rider)"), rider, "return=representation")
    own_ride = j[0] if s == 201 and j else ride

    # ---- booking
    s, code = call("POST", "/rest/v1/rpc/book_seat", {"p_ride": ride["id"]}, rider)
    check(f"book a seat on ride {ride['id']}", s == 200 and code == 0, f"HTTP {s}: {code}")
    s, j = call("GET", f"/rest/v1/rides?select=seats_left&id=eq.{ride['id']}")
    check("the ride has one seat less", s == 200 and j[0]["seats_left"] == ride["seats_left"] - 1, f"{j}")
    s, code = call("POST", "/rest/v1/rpc/book_seat", {"p_ride": ride["id"]}, rider)
    check("booking the same ride twice is refused", code == 2, f"HTTP {s}: {code}")
    s, j = call("GET", "/rest/v1/bookings?select=*", token=rider)
    check("I see my booking", s == 200 and any(b["ride_id"] == ride["id"] and b["status"] == "BOOKED" for b in j), f"{j}")
    s, j = call("GET", "/rest/v1/bookings?select=*", token=other)
    check("another student does not see my booking", s == 200 and not any(b["user_id"] == rider_id for b in j), f"{j}")
    s, ok = call("POST", "/rest/v1/rpc/cancel_booking", {"p_ride": ride["id"]}, rider)
    check("cancel the booking", s == 200 and ok is True, f"HTTP {s}: {ok}")
    s, j = call("GET", f"/rest/v1/rides?select=seats_left&id=eq.{ride['id']}")
    check("the seat is free again", s == 200 and j[0]["seats_left"] == ride["seats_left"], f"{j}")
    s, j = call("POST", "/rest/v1/bookings", {"ride_id": ride["id"], "user_id": rider_id, "status": "BOOKED"}, rider)
    check("bookings cannot be written directly (only through book_seat)", s >= 400, f"HTTP {s}")
    s, j = call("PATCH", f"/rest/v1/rides?id=eq.{ride['id']}", {"seats_left": 99}, rider, "return=representation")
    check("a rider cannot change someone's ride", s != 200 or j == [], f"HTTP {s}: {j}")

    # ---- report and block
    s, j = call("POST", "/rest/v1/reports?on_conflict=ride_id,reporter_id",
                {"ride_id": ride["id"], "reporter_id": rider_id, "driver_id": ride["driver_id"], "reason": "Cloud check", "created_ms": now_ms()},
                rider, "resolution=merge-duplicates")
    check("report a driver", s in (200, 201), f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/blocks?on_conflict=user_id,driver_id", {"user_id": rider_id, "driver_id": ride["driver_id"]},
                rider, "resolution=ignore-duplicates")
    check("block a driver", s in (200, 201), f"HTTP {s}: {j}")
    s, code = call("POST", "/rest/v1/rpc/book_seat", {"p_ride": ride["id"]}, rider)
    check("a blocked driver's ride cannot be booked", code == 5, f"HTTP {s}: {code}")
    s, j = call("DELETE", f"/rest/v1/blocks?user_id=eq.{rider_id}&driver_id=eq.{ride['driver_id']}", token=rider)
    check("unblock the driver", s in (200, 204), f"HTTP {s}: {j}")

    # ---- ride requests
    soon = now_ms() + 3 * 60 * 1000
    req = {"rider_id": rider_id, "origin": "UTAR Kampar", "dest": "Gopeng", "depart_ms": soon, "km": 18.0,
           "status": "OPEN", "created_ms": now_ms(), "o_lat": 4.3385, "o_lon": 101.1391, "d_lat": 4.4710, "d_lon": 101.1660}
    s, j = call("POST", "/rest/v1/requests", req, rider, "return=representation")
    check("post a ride request", s == 201 and j, f"HTTP {s}: {j}")
    first = j[0]["id"] if s == 201 else None
    s, j = call("PATCH", f"/rest/v1/requests?id=eq.{first}&status=eq.OPEN", {"status": "CANCELLED"}, rider, "return=representation")
    check("cancel my request", s == 200 and j and j[0]["status"] == "CANCELLED", f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/requests", req, rider, "return=representation")
    second = j[0]["id"] if s == 201 else None
    s, j = call("GET", "/rest/v1/requests?select=*", token=driver)
    ids = [q["id"] for q in j] if s == 200 else []
    check("a driver sees the open request", second in ids, f"HTTP {s}: {ids}")
    check("a driver does not see the cancelled one", first not in ids, f"{ids}")
    s, j = call("PATCH", f"/rest/v1/requests?id=eq.{second}", {"status": "CANCELLED"}, driver, "return=representation")
    check("a driver cannot cancel someone's request", s != 200 or j == [], f"HTTP {s}: {j}")
    s, rid = call("POST", "/rest/v1/rpc/accept_request", {"p_request": second, "p_seats": 3}, rider)
    check("I cannot accept my own request", rid == -2, f"HTTP {s}: {rid}")
    s, rid = call("POST", "/rest/v1/rpc/accept_request", {"p_request": second, "p_seats": 3}, driver)
    check("the driver accepts it and a ride is made", s == 200 and isinstance(rid, int) and rid > 0, f"HTTP {s}: {rid}")
    s, j = call("GET", f"/rest/v1/rides?select=*&id=eq.{rid}")
    check("the new ride keeps the passenger's map pins", s == 200 and j and j[0].get("d_lat") == 4.4710, str(j)[:300])
    check("the new ride: driver, route, 3 seats with 1 taken",
          s == 200 and j and j[0]["driver_id"] == driver_id and j[0]["dest"] == "Gopeng"
          and j[0]["seats_total"] == 3 and j[0]["seats_left"] == 2, f"{j}")
    s, j = call("GET", "/rest/v1/bookings?select=*", token=rider)
    check("the rider is booked on it", s == 200 and any(b["ride_id"] == rid and b["status"] == "BOOKED" for b in j), f"{j}")
    s, j = call("GET", "/rest/v1/bookings?select=*", token=driver)
    check("the driver sees the rider's booking on his ride", s == 200 and any(b["ride_id"] == rid for b in j), f"{j}")
    s, j = call("GET", f"/rest/v1/requests?select=*&id=eq.{second}", token=rider)
    check("the request shows as accepted with the ride", s == 200 and j and j[0]["status"] == "ACCEPTED" and j[0]["ride_id"] == rid, f"{j}")
    s, again = call("POST", "/rest/v1/rpc/accept_request", {"p_request": second, "p_seats": 3}, driver)
    check("a request can only be accepted once", again == -1, f"HTTP {s}: {again}")

    # ---- rating
    rating = {"ride_id": rid, "rater_id": rider_id, "driver_id": driver_id, "stars": 5, "tags": "on_time",
              "comment": "Cloud check", "created_ms": now_ms()}
    s, j = call("POST", "/rest/v1/ratings?on_conflict=ride_id,rater_id", rating, rider, "resolution=merge-duplicates")
    check("rate the driver of a booked ride", s in (200, 201), f"HTTP {s}: {j}")
    rating["stars"] = 4
    s, j = call("POST", "/rest/v1/ratings?on_conflict=ride_id,rater_id", rating, rider, "resolution=merge-duplicates")
    check("change my rating", s in (200, 201), f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/ratings?select=stars&ride_id=eq.{rid}")
    check("everyone sees one rating of 4 stars", s == 200 and [r["stars"] for r in j] == [4], f"{j}")
    s, j = call("POST", "/rest/v1/ratings", dict(rating, ride_id=ride["id"], driver_id=ride["driver_id"]), driver)
    check("rating a ride you did not book is refused", s >= 400, f"HTTP {s}: {j}")

    # ---- chat and live location (add_chat_and_location.sql). The ride made from the request leaves in
    # 3 minutes, so its driver may share where he is; the first test ride is one the rider is no longer on.
    chat_and_location(rider, rider_id, driver, driver_id, rid, ride, own_ride)

    # ---- posting a ride (into the past, so nobody sees it in Find)
    body = {"driver_id": driver_id, "origin": "Cloud check", "dest": "Cloud check", "depart_ms": now_ms() - 60_000,
            "seats_total": 2, "seats_left": 2, "km": 1.0, "rate_cents": 100, "type": "COMMUTE", "women_only": False}
    s, j = call("POST", "/rest/v1/rides", body, driver, "return=representation")
    check("a driver can post a ride", s == 201 and j, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/rides", dict(body, driver_id=rider_id), driver)
    check("posting a ride as someone else is refused", s >= 400, f"HTTP {s}: {j}")
    if s_tables:
        s, j = call("POST", "/rest/v1/rides", dict(body, depart_ms=now_ms() - 5 * 3600_000), driver, "return=representation")
        old_ride = j[0]["id"] if s == 201 and j else None
        s, j = call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", {"ride_id": old_ride, "lat": 4.3, "lon": 101.1},
                    driver, "resolution=merge-duplicates")
        check("location cannot be shared 4 hours after the ride left", s >= 400, f"HTTP {s}: {j}")

    emergency_cancel(rider, driver, other, ride)
    push_messages(rider, driver, other, ride)
    shared_places(rider, other)

    s, j = call("POST", "/auth/v1/logout", {}, rider)
    check("log out", s in (200, 204), f"HTTP {s}: {j}")
    finish()


made = []   # emails of the test accounts this run made


def clean_up():
    """Each test account deletes itself, and with it every ride, booking, review and message it made."""
    for email in made:
        s, j = call("POST", "/auth/v1/token?grant_type=password", {"email": email, "password": "secret123"})
        if s != 200:
            check(f"log in as {email} to delete it", False, f"HTTP {s}: {str(j)[:200]}")
            continue
        uid = j["user"]["id"]
        s, j = call("POST", "/rest/v1/rpc/delete_my_account", {}, j["access_token"])
        if not check(f"{email} deletes itself (delete_my_account)", s == 200 and j is True, f"HTTP {s}: {str(j)[:200]}"):
            print("      -> run supabase/clear_demo_and_test_data.sql in the Supabase SQL Editor")
            continue
        s, j = call("POST", "/auth/v1/token?grant_type=password", {"email": email, "password": "secret123"})
        check("the deleted account can no longer log in", s >= 400, f"HTTP {s}")
        s, j = call("GET", f"/rest/v1/rides?select=id&driver_id=eq.{uid}")
        check("its rides are gone", s == 200 and j == [], f"HTTP {s}: {j}")


def shared_places(student, other):
    """Places students add for everyone (add_shared_places.sql). The test accounts' places go when they delete themselves."""
    s, j = call("GET", "/rest/v1/places?select=name,lat,lon&limit=1")
    if not check("anyone can read the places students added (add_shared_places.sql)", s == 200, f"HTTP {s}: {str(j)[:200]}"):
        print("      -> run supabase/add_shared_places.sql in the Supabase SQL Editor")
        return
    name = f"Cloud Test Hostel {now_ms()}"
    s, ok = call("POST", "/rest/v1/rpc/add_place", {"p_name": name, "p_lat": 4.3301, "p_lon": 101.1402})
    check("a guest cannot add a place", s >= 400, f"HTTP {s}: {ok}")
    s, ok = call("POST", "/rest/v1/rpc/add_place", {"p_name": name, "p_lat": 4.3301, "p_lon": 101.1402}, student)
    check("a student adds a place", s == 200 and ok is True, f"HTTP {s}: {ok}")
    s, ok = call("POST", "/rest/v1/rpc/add_place", {"p_name": "  " + name.lower() + " ", "p_lat": 4.0, "p_lon": 101.0}, other)
    check("the same name (other capitals or spaces) is not added twice", s == 200 and ok is False, f"HTTP {s}: {ok}")
    s, ok = call("POST", "/rest/v1/rpc/add_place", {"p_name": name + " London", "p_lat": 51.5, "p_lon": -0.12}, student)
    check("a place far from Perak is refused", s >= 400, f"HTTP {s}: {ok}")
    s, j = call("GET", "/rest/v1/places?select=name,lat,lon&name=eq." + urllib.parse.quote(name))
    check("everyone sees the new place at its spot", s == 200 and len(j) == 1 and abs(j[0]["lat"] - 4.3301) < 1e-6, f"HTTP {s}: {j}")
    s, j = call("DELETE", "/rest/v1/places?name=eq." + urllib.parse.quote(name), token=other, prefer="return=representation")
    check("another student cannot remove it", s >= 400 or j == [], f"HTTP {s}: {j}")


def emergency_cancel(rider, driver, other, ride):
    """Cancelling with a reason (add_emergency_cancel.sql), on the test driver's own ride only."""
    s, j = call("GET", "/rest/v1/drivers?select=id,trips")
    check("driver list has each user's trip count for the level badge", s == 200 and all(isinstance(d.get("trips"), int) for d in j),
          f"HTTP {s}: {str(j)[:200]}")
    s, j = call("GET", "/rest/v1/rides?select=cancel_reason&limit=1")
    if not check("rides have the cancel columns (add_emergency_cancel.sql)", s == 200, f"HTTP {s}: {str(j)[:200]}"):
        print("      -> run supabase/add_emergency_cancel.sql in the Supabase SQL Editor")
        return
    call("POST", "/rest/v1/rpc/book_seat", {"p_ride": ride["id"]}, rider)
    s, ok = call("POST", "/rest/v1/rpc/cancel_booking", {"p_ride": ride["id"], "p_reason": "emergency"}, rider)
    check("a passenger cancels their seat with a reason", s == 200 and ok is True, f"HTTP {s}: {ok}")
    s, j = call("GET", f"/rest/v1/bookings?select=status,cancel_reason,cancelled_ms&ride_id=eq.{ride['id']}&order=id.desc", token=driver)
    check("the driver sees why the seat was cancelled", s == 200 and j and j[0]["cancel_reason"] == "emergency"
          and j[0]["cancelled_ms"], f"HTTP {s}: {j}")
    s, code = call("POST", "/rest/v1/rpc/book_seat", {"p_ride": ride["id"]}, rider)
    check("the passenger books again", s == 200 and code == 0, f"HTTP {s}: {code}")
    s, ok = call("POST", "/rest/v1/rpc/cancel_ride", {"p_ride": ride["id"], "p_reason": "car_trouble"}, rider)
    check("a passenger cannot cancel the driver's ride", s >= 400 or ok is False, f"HTTP {s}: {ok}")
    s, ok = call("POST", "/rest/v1/rpc/cancel_ride", {"p_ride": ride["id"], "p_reason": "car_trouble"}, other)
    check("another student cannot cancel it either", s >= 400 or ok is False, f"HTTP {s}: {ok}")
    s, ok = call("POST", "/rest/v1/rpc/cancel_ride", {"p_ride": ride["id"], "p_reason": "car_trouble"}, driver)
    check("the driver cancels the ride with a reason", s == 200 and ok is True, f"HTTP {s}: {ok}")
    s, j = call("GET", f"/rest/v1/rides?select=cancel_reason,cancelled_ms&id=eq.{ride['id']}")
    check("everyone sees the ride is cancelled and why", s == 200 and j and j[0]["cancel_reason"] == "car_trouble", f"HTTP {s}: {j}")
    s, j = call("GET", "/rest/v1/bookings?select=ride_id,status&status=eq.BOOKED", token=rider)
    check("the passenger keeps the booking, so the app can tell them", s == 200 and any(b["ride_id"] == ride["id"] for b in j), f"{j}")
    s, code = call("POST", "/rest/v1/rpc/book_seat", {"p_ride": ride["id"]}, other)
    check("a cancelled ride cannot be booked", s == 200 and code == 7, f"HTTP {s}: {code}")
    s, ok = call("POST", "/rest/v1/rpc/cancel_ride", {"p_ride": ride["id"], "p_reason": "other"}, driver)
    check("a ride cannot be cancelled twice", s == 200 and ok is False, f"HTTP {s}: {ok}")
    s, j = call("POST", "/rest/v1/rides", {"driver_id": ride["driver_id"], "origin": "Cloud check", "dest": "UTAR Kampar Campus",
                "depart_ms": now_ms() + 86400_000, "seats_total": 1, "seats_left": 1, "km": 2.0, "rate_cents": 130,
                "type": "COMMUTE", "cancel_reason": "other"}, driver)
    check("a ride cannot be posted as already cancelled", s >= 400, f"HTTP {s}: {j}")


def push_messages(rider, driver, other, ride):
    """Push messages (add_push.sql and the notify-change function), on the test driver's own ride."""
    fake = f"cloudtest-{RUN}-" + "x" * 40   # not a real phone, so Firebase refuses it and the function forgets it
    s, j = call("POST", "/rest/v1/rpc/save_push_token", {"p_token": fake}, rider)
    if not check("a phone can save its push address (add_push.sql)", s in (200, 204), f"HTTP {s}: {j}"):
        print("      -> run supabase/add_push.sql in the Supabase SQL Editor")
        return
    s, j = call("GET", "/rest/v1/push_tokens?select=token", token=rider)
    check("nobody can read the push addresses", s >= 400 or j == [], f"HTTP {s}: {j}")
    s, j = call("POST", "/functions/v1/notify-change", {"ride_id": ride["id"]}, other)
    if s == 404 and "not found" in str(j).lower() and "ride" not in str(j).lower():
        check("the notify-change function is deployed", False, f"HTTP {s}: {j}")
        print("      -> create the Edge Function notify-change (supabase/functions/notify-change/index.ts)")
        return
    if s == 401 and "jwt" in str(j).lower():
        check("notify-change accepts the app's login", False, f"HTTP {s}: {j}")
        print("      -> turn off Verify JWT for notify-change (the function checks the login itself)")
        return
    check("someone not on the ride cannot send pushes about it", s == 403, f"HTTP {s}: {j}")
    s, j = call("POST", "/functions/v1/notify-change", {"ride_id": ride["id"]})
    check("pushes need a login", s == 401, f"HTTP {s}: {j}")
    s, j = call("POST", "/functions/v1/notify-change", {"ride_id": ride["id"]}, driver)
    if not check("the driver's cancel sends a push through Firebase", s == 200 and isinstance(j, dict) and "sent" in j, f"HTTP {s}: {j}"):
        if "FCM_SERVICE_ACCOUNT" in str(j) or "Google login" in str(j):
            print("      -> add the secret FCM_SERVICE_ACCOUNT (the whole Firebase private key file) under Edge Functions > Secrets")
    s, j = call("POST", "/rest/v1/rpc/drop_push_token", {"p_token": fake}, rider)
    check("a phone stops pushes when its user logs out", s in (200, 204), f"HTTP {s}: {j}")


s_tables = False


def chat_and_location(rider, rider_id, driver, driver_id, rid, other, riders_ride):
    global s_tables
    s, j = call("GET", "/rest/v1/messages?select=id&limit=1", token=rider)
    s2, j2 = call("GET", "/rest/v1/ride_locations?select=ride_id&limit=1", token=rider)
    s_tables = check("chat and location tables exist (add_chat_and_location.sql)", s == 200 and s2 == 200,
                     f"HTTP {s}/{s2}: {str(j)[:150]} {str(j2)[:150]}")
    if not s_tables:
        print("      -> run supabase/add_chat_and_location.sql in the Supabase SQL Editor")
        return

    # chat
    s, j = call("POST", "/rest/v1/messages", {"ride_id": rid, "sender_id": rider_id, "body": "Hi, I'm at the gate", "created_ms": 1},
                rider, "return=representation")
    check("a booked rider can send a message", s == 201 and j, f"HTTP {s}: {j}")
    check("the database sets the message time, not the phone",
          s == 201 and j and abs(j[0]["created_ms"] - now_ms()) < 10 * 60_000, str(j)[:200])
    s, j = call("POST", "/rest/v1/messages", {"ride_id": rid, "sender_id": driver_id, "body": "Coming in 2 minutes"}, driver)
    check("the driver can send a message", s == 201, f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/messages?select=*&ride_id=eq.{rid}&order=id", token=driver)
    check("the driver reads both messages in order", s == 200 and [m["body"] for m in j] == ["Hi, I'm at the gate", "Coming in 2 minutes"],
          f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/messages?select=*&ride_id=eq.{rid}&order=id", token=rider)
    check("the rider reads both messages", s == 200 and len(j) == 2, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/messages", {"ride_id": rid, "sender_id": driver_id, "body": "fake"}, rider)
    check("a message cannot be sent in someone else's name", s >= 400, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/messages", {"ride_id": rid, "sender_id": rider_id, "body": "   "}, rider)
    check("an empty message is refused", s >= 400, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/messages", {"ride_id": other["id"], "sender_id": rider_id, "body": "Hello?"}, rider)
    check("someone not on a ride cannot write in its chat", s >= 400, f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/messages?select=*&ride_id=eq.{rid}")
    check("a guest cannot read the chat", s != 200 or j == [], f"HTTP {s}: {str(j)[:200]}")
    s, j = call("PATCH", f"/rest/v1/messages?ride_id=eq.{rid}", {"body": "changed"}, rider, "return=representation")
    check("messages cannot be changed afterwards", s != 200 or j == [], f"HTTP {s}: {j}")

    # live location
    loc = {"ride_id": rid, "lat": 4.3385, "lon": 101.1391, "updated_ms": 1}
    s, j = call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", loc, driver, "resolution=merge-duplicates")
    check("the driver can share his location just before the ride", s in (200, 201), f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", dict(loc, lat=4.3400), driver, "resolution=merge-duplicates")
    check("the driver's location can move", s in (200, 201), f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}", token=rider)
    check("the booked rider sees one, up-to-date spot", s == 200 and len(j) == 1 and j[0]["lat"] == 4.34
          and abs(j[0]["updated_ms"] - now_ms()) < 10 * 60_000, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", dict(loc, lat=1.0), rider, "resolution=merge-duplicates")
    check("a rider cannot set the driver's location", s >= 400, f"HTTP {s}: {j}")
    s, j = call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", dict(loc, ride_id=riders_ride["id"]), driver, "resolution=merge-duplicates")
    check("nobody can share a location on someone else's ride", s >= 400, f"HTTP {s}: {j}")
    s, j = call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}")
    check("a guest cannot see the driver's location", s != 200 or j == [], f"HTTP {s}: {str(j)[:200]}")
    s, j = call("DELETE", f"/rest/v1/ride_locations?ride_id=eq.{rid}", token=rider)
    s, j = call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}", token=rider)
    check("a rider cannot stop the driver's sharing", s == 200 and len(j) == 1, f"HTTP {s}: {j}")
    s, j = call("DELETE", f"/rest/v1/ride_locations?ride_id=eq.{rid}", token=driver)
    s2, j2 = call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}", token=rider)
    check("the driver stops sharing and the spot is gone", s in (200, 204) and s2 == 200 and j2 == [], f"HTTP {s}/{s2}: {j2}")
    # This ride leaves in a few minutes, inside the last 30 minutes, so neither side can cancel it.
    s, ok = call("POST", "/rest/v1/rpc/cancel_booking", {"p_ride": rid, "p_reason": "other"}, rider)
    if not check("a seat cannot be cancelled in the last 30 minutes before the ride", s == 200 and ok is False, f"HTTP {s}: {ok}"):
        print("      -> run supabase/add_cancel_cutoff.sql in the Supabase SQL Editor")
    s, ok = call("POST", "/rest/v1/rpc/cancel_ride", {"p_ride": rid, "p_reason": "other"}, driver)
    check("the driver cannot cancel in the last 30 minutes either", s == 200 and ok is False, f"HTTP {s}: {ok}")

    # Start trip: only the driver, once, and everyone on the ride sees it.
    s, ok = call("POST", "/rest/v1/rpc/start_trip", {"p_ride": rid}, rider)
    if check("a passenger cannot start the driver's trip", (s == 200 and ok is False) or (s >= 400 and "start_trip" not in str(ok)), f"HTTP {s}: {ok}"):
        s, ok = call("POST", "/rest/v1/rpc/start_trip", {"p_ride": rid}, driver)
        if not check("the driver starts the trip once the passengers are in", s == 200 and ok is True, f"HTTP {s}: {ok}"):
            print("      -> run supabase/add_start_trip.sql in the Supabase SQL Editor")
        s, ok = call("POST", "/rest/v1/rpc/start_trip", {"p_ride": rid}, driver)
        check("a trip cannot be started twice", s == 200 and ok is False, f"HTTP {s}: {ok}")
        s, j = call("GET", f"/rest/v1/rides?select=started_ms&id=eq.{rid}", token=rider)
        check("the passenger sees that the trip started", s == 200 and j and j[0]["started_ms"], f"HTTP {s}: {j}")
        s, ok = call("POST", "/rest/v1/rpc/start_trip", {"p_ride": other["id"]}, driver)
        check("a trip days away cannot be started yet", s == 200 and ok is False, f"HTTP {s}: {ok}")

        # End trip: only the driver, only a started trip, once; it takes the driver's live location off.
        s, ok = call("POST", "/rest/v1/rpc/end_trip", {"p_ride": other["id"]}, driver)
        if not check("a trip that has not started cannot be ended", s == 200 and ok is False, f"HTTP {s}: {ok}"):
            print("      -> run supabase/add_end_trip.sql in the Supabase SQL Editor")
        call("POST", "/rest/v1/ride_locations?on_conflict=ride_id", loc, driver, "resolution=merge-duplicates")
        s, ok = call("POST", "/rest/v1/rpc/end_trip", {"p_ride": rid}, rider)
        check("a passenger cannot end the driver's trip", s == 200 and ok is False, f"HTTP {s}: {ok}")
        s, ok = call("POST", "/rest/v1/rpc/end_trip", {"p_ride": rid}, driver)
        check("the driver ends the trip once everyone has arrived", s == 200 and ok is True, f"HTTP {s}: {ok}")
        s, ok = call("POST", "/rest/v1/rpc/end_trip", {"p_ride": rid}, driver)
        check("a trip cannot be ended twice", s == 200 and ok is False, f"HTTP {s}: {ok}")
        s, j = call("GET", f"/rest/v1/rides?select=ended_ms&id=eq.{rid}", token=rider)
        check("the passenger sees that the trip is completed", s == 200 and j and j[0].get("ended_ms"), f"HTTP {s}: {j}")
        s, j = call("GET", f"/rest/v1/ride_locations?select=*&ride_id=eq.{rid}", token=rider)
        check("ending the trip takes the driver's live location off", s == 200 and j == [], f"HTTP {s}: {j}")


def finish():
    clean_up()
    made.clear()
    failed = results.count(False)
    print(f"\n{len(results) - failed} passed, {failed} failed")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
