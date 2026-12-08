#!/usr/bin/env python3
"""
Takes the README screenshots on a running emulator, with a clean status bar and tidy demo data.
Run by .github/workflows/screenshots.yml. Reuses the adb helpers of user_journey.py.

Usage: readme_shots.py path/to/app-debug.apk out-dir
"""
import time

import user_journey as uj
from user_journey import sh, tap, type_into, has_text, launch, PKG

done = []


def shot(name, wait=1.0):
    time.sleep(wait)
    # A slow emulator sometimes shows "Pixel Launcher isn't responding" on top: wait it out.
    for _ in range(3):
        if not uj.dismiss_anr(uj.dump()):
            break
    uj.shot(name)
    done.append(name)
    print("saved", name, flush=True)


def demo(cmd):
    sh(f"am broadcast -a com.android.systemui.demo -e command {cmd}")


def clean_status_bar():
    sh("settings put global sysui_demo_allowed 1")
    demo("enter")
    demo("clock -e hhmm 0800")
    demo("battery -e level 100 -e plugged false")
    demo("network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4")
    demo("notifications -e visible false")


def home():
    """Back to the main screen with the tabs, from a ride, a chat or a pop-up."""
    for _ in range(5):
        if uj.top() == ".MainActivity" and uj.find(uj.dump(), id="tab_trips") is not None:
            return
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)


def open_ride(label):
    home()
    tap(id="tab_trips", wait=2)
    tap(text=label, wait=6)
    print("opened", label, "->", uj.top(), flush=True)


def login(email):
    home()
    tap(id="tab_search", wait=2)
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    type_into("email", email)
    type_into("password", "secret123")
    tap(id="btn_login", wait=4)
    print("logged in as", email, "->", uj.top(), flush=True)


def chat_and_live():
    """Needs adb root to move the clock to just before the ride, when the driver can share."""
    import datetime as dt
    open_ride("YOU'RE DRIVING")
    tap(id="btn_chat", wait=2)
    type_into("chat_input", "Hi Alex, white Myvi at the main gate")
    tap(id="chat_send", wait=3, scroll=False)
    print("driver's message sent:", has_text("white Myvi", contains=True), flush=True)
    tap(id="back", wait=2, scroll=False)
    start = uj.ride_start(uj.get_text("date") or "", uj.get_text("time") or "")
    if start is None:
        print("could not read the ride's time: no live location pictures", flush=True)
        return
    device_now = dt.datetime.strptime(sh("date +%Y%m%d%H%M%S").strip(), "%Y%m%d%H%M%S")
    began = time.time()
    try:
        uj.set_clock(start - dt.timedelta(minutes=20))
        clean_status_bar()
        for perm in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "POST_NOTIFICATIONS"):
            sh(f"pm grant {PKG} android.permission.{perm}")
        uj.adb("emu", "geo", "fix", "101.1405", "4.3330")
        open_ride("YOU'RE DRIVING")
        tap(id="btn_live", wait=2)
        tap(id="popup_primary", wait=6)
        shot("31-live-share", 2)
        tap(id="btn_live", wait=2)

        # Alex, booked on the ride. Logging Sam out stops his sharing, so put his last spot back by hand.
        login("alexlee@1utar.my")
        rid = sh(f"sqlite3 /data/data/{PKG}/databases/uniride.db 'select max(id) from rides'").strip()
        ms = int(sh("date +%s").strip()) * 1000
        sh(f"sqlite3 /data/data/{PKG}/databases/uniride.db "
           f"'insert or replace into ride_locations(ride_id, lat, lon, updated_ms) values ({rid}, 4.3330, 101.1405, {ms})'")
        tap(id="tab_trips", wait=2)
        sh(f"am start -n {PKG}/.ui.ride.RideDetailActivity --el ride_id {rid}")
        shot("32-live-rider", 10)
        tap(id="btn_chat", wait=3)
        type_into("chat_input", "Thanks Sam, coming down now")
        tap(id="chat_send", wait=3, scroll=False)
        uj.hide_keyboard()
        shot("30-chat", 2)
        tap(id="back", wait=2, scroll=False)
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    except Exception as e:
        print("live location pictures failed:", repr(e), flush=True)
    finally:
        uj.set_clock(device_now + dt.timedelta(seconds=time.time() - began + 3))
        sh("settings put global auto_time 1")
        clean_status_bar()
    login("samtan@1utar.my")


def main():
    uj.adb("install", "-r", uj.APK, timeout=300)
    sh("settings put secure show_ime_with_hard_keyboard 0")
    sh("settings put secure autofill_service null")
    for ime in sh("ime list -s").split():
        sh("ime disable " + ime)
    clean_status_bar()

    # 1. Getting in
    launch(fresh=True)
    shot("01-login", 2)
    tap(id="link_register", wait=2)
    type_into("name", "Alex Lee")
    type_into("email", "alexlee@gmail.com")
    type_into("password", "secret123")
    type_into("confirm", "secret123")
    shot("02-register")
    tap(id="btn_register")
    shot("03-register-error", 0.3)
    type_into("email", "alexlee@1utar.my")
    tap(id="btn_register", wait=4)

    # 2. Finding a ride
    shot("04-find", 2)
    type_into("from_input", "West")
    tap(text="Westlake", wait=2, scroll=False)
    shot("05-search")
    uj.clear_input("from_input")
    tap(id="chip_filters", wait=2)
    tap(text="Tomorrow", wait=1, scroll=False)
    shot("06-filters")
    tap(id="filters_reset", wait=1)
    tap(id="filters_apply", wait=2)

    # 3. Booking, rating and safety
    tap(id="route", wait=8)
    shot("07-ride-detail", 2)
    tap(id="btn_book", wait=2)
    shot("08-booked")
    tap(id="popup_secondary")
    # Cancelling asks for a reason first; Back keeps the seat.
    tap(id="btn_book", wait=2)
    shot("33-cancel-reasons")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    tap(id="btn_rate", wait=2)
    tap(id="star5", wait=1)
    tap(text="On time", wait=0.5, scroll=False)
    tap(text="Safe driving", wait=0.5, scroll=False)
    type_into("rate_comment", "Smooth ride, very punctual")
    shot("09-rate")
    tap(id="popup_primary", wait=4)
    tap(id="driver_card", wait=3, scroll=False)
    shot("10-driver")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    tap(id="tab_search", wait=2)
    tap(id="tab_me", wait=2)
    shot("12-profile")
    tap(id="me_level", wait=2, scroll=False)
    shot("34-levels")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    tap(id="profile_safety", wait=3)
    type_into("phone", "0123456789")
    type_into("em_name", "Mum")
    type_into("em_phone", "0198765432")
    uj.hide_keyboard()
    shot("13-safety")
    tap(id="btn_save", wait=2)
    if uj.top() == ".SafetyActivity":
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    tap(id="tab_search", wait=2)   # the bell is in the Find header
    tap(id="bell", wait=2)
    shot("14-feed")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    # SOS, now that an emergency contact is saved.
    tap(id="tab_trips", wait=2)
    tap(id="route", wait=6)
    tap(id="btn_sos", wait=2)
    shot("11-sos")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)

    # 4. Offering a ride
    tap(id="tab_post", wait=2)
    # Suggestions drop down while a place is typed.
    tap(id="post_from", wait=0.5)
    sh("input text Unisuites%sB")
    time.sleep(3)
    shot("35-suggestions")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    uj.post_route("UTAR Kampar Campus", "Westlake")
    shot("15-post", 3)
    tap(text="More", wait=2)
    shot("16-date-picker")
    tap(id="popup_primary")
    tap(text="Other", wait=2)
    shot("17-time-picker")
    tap(id="popup_primary")

    # 4b. Asking for a ride as a passenger
    tap(id="seg_need", wait=1)
    shot("26-request-form", 2)
    tap(id="btn_post", wait=10)
    shot("27-request-waiting")

    # 5. Trips and impact
    tap(id="tab_trips", wait=2)
    shot("18-trips")
    tap(id="tab_impact", wait=3)
    uj.seen_below("Load demo history", contains=True)
    tap(id="btn_demo", wait=3)
    # Reopen on the Impact tab so the page starts at the top.
    sh(f"am start -S -n {PKG}/.ui.auth.LoginActivity --ei tab 3", timeout=30)
    time.sleep(6)
    shot("19-impact")
    uj.seen_below("Medals", contains=True)
    shot("20-medals")
    uj.seen_below("Load demo history", contains=True) or uj.seen_below("Remove demo history", contains=True)
    tap(id="btn_demo", wait=2)
    sh(f"am start -S -n {PKG}/.ui.auth.LoginActivity", timeout=30)
    time.sleep(5)

    # 6. Dark mode
    tap(id="tab_search", wait=2)
    tap(id="tab_me", wait=2)
    tap(id="profile_theme", wait=2)
    tap(text="Dark", wait=4)
    tap(id="tab_search", wait=2)
    shot("21-dark-find")
    tap(id="route", wait=8)
    shot("22-dark-ride", 2)
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    tap(id="tab_me", wait=2)
    tap(id="profile_theme", wait=2)
    tap(text="Light", wait=4)

    # 7. Language
    tap(id="tab_me", wait=2)
    tap(id="profile_lang", wait=2)
    shot("23-language")
    tap(text="中文 (简体)", wait=4)
    tap(id="tab_search", wait=2)
    shot("24-find-chinese")
    tap(id="tab_me", wait=2)
    tap(id="profile_lang", wait=2)
    tap(text="English", wait=4)

    # 7b. Another student, as a driver, takes Alex's request
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    tap(id="link_register", wait=2)
    type_into("name", "Sam Tan")
    type_into("email", "samtan@1utar.my")
    type_into("password", "secret123")
    type_into("confirm", "secret123")
    tap(id="btn_register", wait=4)
    tap(id="chip_requests", wait=2)
    shot("28-requests")
    tap(id="route", wait=2)
    shot("29-accept")
    tap(text="3 seats", wait=10)

    # 7c. On the day: Sam writes in the ride chat and shares where he is; Alex sees both
    chat_and_live()

    # 8. Guest mode
    tap(id="tab_me", wait=2)
    tap(text="Log out", wait=3)
    tap(id="btn_guest", wait=3)
    tap(id="route", wait=6)
    tap(id="btn_book", wait=2)
    shot("25-guest")

    demo("exit")
    print(len(done), "screenshots")


if __name__ == "__main__":
    main()
