#!/usr/bin/env python3
"""
Records the UniRide demo video on a running emulator: one screen recording per scene, from creating an
account to using every service. Writes the clips and scenes.json to the output folder; demo_compose.py then
adds the captions and title cards. Run by .github/workflows/demo-video.yml.

Usage: demo_video.py path/to/app-debug.apk out-dir
"""
import json
import os
import subprocess
import time

import user_journey as uj
from user_journey import sh, tap, has_text, launch, PKG

OUT = uj.SHOTS
scenes = []


def pause(s):
    time.sleep(s)


def type_slow(id, value):
    """Type into a field a few letters at a time, so the video shows it being typed."""
    tap(id=id, wait=0.4)
    sh("input keyevent KEYCODE_MOVE_END")
    for _ in range(40):
        sh("input keyevent KEYCODE_DEL")
    for i in range(0, len(value), 3):
        sh("input text " + value[i:i + 3].replace(" ", "%s"))
    pause(0.4)
    got = uj.get_text(id)
    if not (got == value or (got and len(got) == len(value) and set(got) <= {"•", "*"})):
        print(f"   typing into {id} did not stick ({got!r}), typing it again", flush=True)
        uj.type_into(id, value)


class Scene:
    """Records the screen while the block runs: with Scene("title", "caption"): ..."""

    def __init__(self, title, caption):
        self.title, self.caption = title, caption

    def __enter__(self):
        self.n = len(scenes) + 1
        self.remote = f"/sdcard/scene{self.n:02d}.mp4"
        sh("rm -f " + self.remote)
        self.proc = subprocess.Popen(["adb", "shell", "screenrecord", "--bit-rate", "8000000",
                                      "--size", "720x1600", self.remote])
        pause(1.2)
        print(f"== scene {self.n}: {self.title}", flush=True)
        return self

    def __exit__(self, *exc):
        pause(1.0)
        sh("pkill -INT screenrecord")
        try:
            self.proc.wait(timeout=20)
        except subprocess.TimeoutExpired:
            self.proc.kill()
        pause(2)
        name = f"scene{self.n:02d}.mp4"
        uj.adb("pull", self.remote, os.path.join(OUT, name), timeout=120)
        ok = os.path.exists(os.path.join(OUT, name)) and os.path.getsize(os.path.join(OUT, name)) > 10000
        print(f"   saved {name}: {ok}", flush=True)
        if ok:
            scenes.append({"file": name, "title": self.title, "caption": self.caption})
        return False  # let errors show, but the scenes recorded so far are kept


def main():
    uj.adb("install", "-r", uj.APK, timeout=300)
    sh("settings put secure show_ime_with_hard_keyboard 0")
    sh("settings put secure autofill_service null")
    for ime in sh("ime list -s").split():
        sh("ime disable " + ime)
    sh("settings put system show_touches 1")
    # Render at the recording size (same layout, a third of the pixels), so the software GPU keeps up.
    sh("wm size 720x1600")
    sh("wm density 280")
    sh("settings put global window_animation_scale 1")
    sh("settings put global transition_animation_scale 1")
    sh("settings put global animator_duration_scale 1")
    # The size change restarts the home screen app, which can show "isn't responding" for a while.
    # Hide such system pop-ups, let the system settle, and make a short throwaway recording first.
    sh("settings put global hide_error_dialogs 1")
    pause(20)
    sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    sh("input keyevent KEYCODE_HOME")
    pause(5)
    sh("screenrecord --time-limit 3 /sdcard/warmup.mp4", timeout=30)
    sh("rm -f /sdcard/warmup.mp4")
    sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    sh("settings put global sysui_demo_allowed 1")
    for cmd in ["enter", "clock -e hhmm 0800", "battery -e level 100 -e plugged false",
                "network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4",
                "notifications -e visible false"]:
        sh(f"am broadcast -a com.android.systemui.demo -e command {cmd}")
    launch(fresh=True)
    pause(2)

    try:
        with Scene("Welcome to UniRide",
                   "Carpooling for UTAR Kampar. Verified campus members share rides to and from campus "
                   "and split the fuel cost fairly."):
            pause(5)

        with Scene("Create an account",
                   "Only UTAR emails are accepted: a Gmail address is turned away, a 1utar.my address gets in. "
                   "A meter rates the password as you type."):
            tap(id="link_register", wait=2)
            type_slow("name", "Alex Lee")
            type_slow("email", "alexlee@gmail.com")
            type_slow("password", "secret123")
            type_slow("confirm", "secret123")
            pause(1)
            tap(id="btn_register", wait=0.2)
            pause(3)
            type_slow("email", "alexlee@1utar.my")
            pause(1)
            tap(id="btn_register", wait=4)

        with Scene("Find a ride",
                   "Rides to and from campus, with the next one to leave on top. Type part of a place to "
                   "search, then narrow it down with filters."):
            pause(2.5)
            uj.swipe_up()
            pause(1.5)
            uj.swipe_down()
            pause(1)
            type_slow("from_input", "West")
            tap(text="Westlake", wait=3, scroll=False)
            pause(1.5)
            uj.clear_input("from_input")
            tap(id="chip_filters", wait=2.5)
            tap(text="Tomorrow", wait=1.5, scroll=False)
            tap(id="filter_women", wait=1.5)
            tap(id="filters_reset", wait=1.5)
            tap(id="filters_apply", wait=2)

        with Scene("Book a seat",
                   "The road route on a map, the driver and their car, seats left and the fair price per seat. "
                   "One tap books it, and a ticket is saved on the phone."):
            tap(id="route", wait=6)
            pause(1)
            tap(id="btn_book", wait=4)
            tap(id="popup_secondary", wait=2)

        with Scene("Know your driver",
                   "See the driver's rating, the tags riders gave and recent reviews. "
                   "Then rate your trip with stars, quick tags and a comment."):
            tap(id="driver_card", wait=3.5, scroll=False)
            uj.swipe_up()
            pause(2.5)
            sh("input keyevent KEYCODE_BACK")
            pause(2)
            tap(id="btn_rate", wait=2)
            tap(id="star5", wait=1.2)
            tap(text="On time", wait=0.8, scroll=False)
            tap(text="Safe driving", wait=0.8, scroll=False)
            type_slow("rate_comment", "Smooth ride, very punctual")
            pause(1.5)
            tap(id="popup_primary", wait=3)

        with Scene("Stay safe",
                   "Save an emergency contact. On a trip, SOS calls or texts them with the trip details, "
                   "or calls 999. Nothing is sent until you confirm."):
            sh("input keyevent KEYCODE_BACK")
            pause(2)
            tap(id="avatar", wait=2.5)
            tap(id="profile_safety", wait=2.5)
            type_slow("phone", "0123456789")
            type_slow("em_name", "Mum")
            type_slow("em_phone", "0198765432")
            pause(1)
            tap(id="btn_save", wait=2)
            if uj.top() == ".SafetyActivity":
                sh("input keyevent KEYCODE_BACK")
                pause(2)
            tap(id="tab_trips", wait=2)
            tap(id="route", wait=5)
            tap(id="btn_sos", wait=3.5)
            sh("input keyevent KEYCODE_BACK")
            pause(1)
            sh("input keyevent KEYCODE_BACK")
            pause(1.5)

        with Scene("Offer a ride",
                   "Drivers pick the route, day, time and seats. The fair rate per seat updates live and "
                   "uses the real road distance."):
            tap(id="tab_post", wait=2.5)
            tap(text="Tmrw", wait=1.2)
            tap(id="btn_plus", wait=1.2)
            tap(text="9:00 am", wait=1.2)
            pause(1)
            tap(id="btn_post", wait=1)
            has_text("Ride posted", timeout=25)
            pause(3)

        with Scene("My trips",
                   "Rides you booked and rides you drive, with a countdown and how many riders joined. "
                   "It works offline."):
            if uj.top() == ".MainActivity" and not has_text("My trips", timeout=1):
                tap(id="tab_trips", wait=2)
            pause(4)

        with Scene("Your impact",
                   "CO2 saved, a carpool tree that grows with every trip, medals and achievements. "
                   "Shown here with demo history."):
            tap(id="tab_impact", wait=2)
            uj.seen_below("Load demo history", contains=True)
            tap(id="btn_demo", wait=2)
            for _ in range(8):
                uj.swipe_down()
            pause(3)
            for _ in range(6):
                uj.swipe_up()
                pause(1.2)

        with Scene("Activity and reminders",
                   "The bell lists rides leaving soon, drivers to rate and riders who joined your trip. "
                   "A reminder arrives before you leave."):
            tap(id="tab_search", wait=2)
            tap(id="bell", wait=4)
            sh("input keyevent KEYCODE_BACK")
            pause(1)

        with Scene("Your way",
                   "Dark mode, and four languages: English, Chinese, Malay and Tamil. "
                   "Every screen follows your choice."):
            tap(id="avatar", wait=2)
            tap(id="profile_theme", wait=1.5)
            tap(text="Dark", wait=3.5)
            tap(id="route", wait=5)
            sh("input keyevent KEYCODE_BACK")
            pause(1.5)
            tap(id="avatar", wait=2)
            tap(id="profile_lang", wait=1.5)
            tap(text="中文 (简体)", wait=4)
            has_text("找车", timeout=8)  # wait for the list to load again in Chinese
            pause(4)
    finally:
        with open(os.path.join(OUT, "scenes.json"), "w") as f:
            json.dump(scenes, f, ensure_ascii=False, indent=1)
        print(len(scenes), "scenes recorded")


if __name__ == "__main__":
    main()
