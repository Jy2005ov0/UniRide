#!/usr/bin/env python3
"""
Checks that updating from an old UniRide (database version 1) to the new one keeps the data and
does not crash. Run by .github/workflows/code-check.yml on an emulator.

Usage: db_upgrade.py old.apk new.apk
"""
import os
import sqlite3
import subprocess
import sys
import time

PKG = "my.edu.utar.uniride"
OLD, NEW = sys.argv[1], sys.argv[2]
fails = []


def adb(*a, timeout=120):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=timeout).stdout


def check(name, ok, detail=""):
    print(("PASS  " if ok else "FAIL  ") + name + ("" if ok else "  " + detail), flush=True)
    if not ok:
        fails.append(name)


def launch():
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(6)


def pull_db(name):
    adb("shell", "am", "force-stop", PKG)
    time.sleep(1)
    data = subprocess.run(["adb", "exec-out", "run-as", PKG, "cat", "databases/uniride.db"],
                          capture_output=True, timeout=60).stdout
    with open(name, "wb") as f:
        f.write(data)
    return sqlite3.connect(name)


def count(con, table):
    return con.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0]


def count_where(con, table, where):
    return con.execute(f"SELECT COUNT(*) FROM {table} WHERE {where}").fetchone()[0]


def cols(con, table):
    return {r[1] for r in con.execute(f"PRAGMA table_info({table})")}


adb("install", OLD, timeout=300)
adb("logcat", "-c")
launch()
old = pull_db("old.db")
v_old = old.execute("PRAGMA user_version").fetchone()[0]
before = {t: count(old, t) for t in ("users", "rides", "bookings", "ratings")}
# UniRide is now for trips around campus only: the update removes rides over 30 km and what was on them.
FAR = "SELECT id FROM rides WHERE km > 30"
far = {"rides": count_where(old, "rides", "km > 30"),
       "bookings": count_where(old, "bookings", f"ride_id IN ({FAR})"),
       "ratings": count_where(old, "ratings", f"ride_id IN ({FAR})")}
print("old database version", v_old, before)
check("old app made a version 1 database with seed data", v_old == 1 and before["rides"] > 0, str(v_old))

adb("install", "-r", NEW, timeout=300)
launch()
pid = adb("shell", "pidof", PKG).strip()
check("new app starts after the update", bool(pid))
new = pull_db("new.db")
v_new = new.execute("PRAGMA user_version").fetchone()[0]
check("database upgraded to version 11", v_new == 11, str(v_new))
for t, n in before.items():
    keep = n - far.get(t, 0)
    check(f"{t} kept after the update ({keep} of {n})", count(new, t) >= keep, str(count(new, t)))
check("rides over 30 km are removed by the update", count_where(new, "rides", "km > 30") == 0)
check("users got phone and emergency contact", {"phone", "em_name", "em_phone"} <= cols(new, "users"))
check("rides got women_only", "women_only" in cols(new, "rides"))
check("ratings got tags", "tags" in cols(new, "ratings"))
check("users got remote_id for Supabase", "remote_id" in cols(new, "users"))
tables = {r[0] for r in new.execute("SELECT name FROM sqlite_master WHERE type='table'")}
check("reports, blocks and requests tables exist", {"reports", "blocks", "requests"} <= tables, str(tables))
check("rides and requests got the map spot columns",
      {"o_lat", "o_lon", "d_lat", "d_lon"} <= cols(new, "rides") and {"o_lat", "o_lon", "d_lat", "d_lon"} <= cols(new, "requests"))
check("chat and live location tables exist", {"messages", "ride_locations"} <= tables, str(tables))
check("rides and bookings got the cancel reason columns",
      {"cancel_reason", "cancelled_ms"} <= cols(new, "rides") and {"cancel_reason", "cancelled_ms"} <= cols(new, "bookings"))
check("rides got the trip start column", "started_ms" in cols(new, "rides"))
check("rides got the trip end column (version 11)", "ended_ms" in cols(new, "rides"))
low = new.execute("SELECT COUNT(*) FROM rides WHERE rate_cents < 100").fetchone()[0]
check("old rides are repriced: every seat is at least RM1.00", low == 0, f"{low} rides below RM1.00")
check("schema is sound", new.execute("PRAGMA integrity_check").fetchone()[0] == "ok")

log = adb("logcat", "-d", "-b", "crash", "-b", "main", timeout=120)
fatal = [l for l in log.splitlines() if "FATAL EXCEPTION" in l]
check("no crash in Logcat", not fatal)
if fatal:
    i = log.find("FATAL EXCEPTION")
    print(log[i:i + 3000])

print(f"\n{len(fails)} failed")
sys.exit(1 if fails else 0)
