#!/usr/bin/env python3
"""
Lists the named places OpenStreetMap has around UTAR Kampar (buildings, blocks, hostels, shops, housing areas),
with their coordinates, and tries a few searches the way the app does. Used to fill Places.all in logic/Places.kt.
Run by .github/workflows/campus-places.yml (the map servers are reachable from GitHub, not from every computer).
"""
import json
import os
import subprocess
import sys
import time
import urllib.parse
import urllib.request

UA = {"User-Agent": "UniRide/1.3 (student carpool app; campus place list)"}
LAT, LON = 4.3382, 101.1390
RADIUS = int(os.environ.get("RADIUS", "4000"))   # metres around UTAR


def get(url, data=None):
    req = urllib.request.Request(url, data=data, headers=UA)
    with urllib.request.urlopen(req, timeout=90) as r:
        return json.loads(r.read().decode())


query = f"""
[out:json][timeout:60];
(
  nwr(around:{RADIUS},{LAT},{LON})[name][building];
  nwr(around:{RADIUS},{LAT},{LON})[name][amenity];
  nwr(around:{RADIUS},{LAT},{LON})[name][shop];
  nwr(around:{RADIUS},{LAT},{LON})[name][landuse=residential];
  nwr(around:{RADIUS},{LAT},{LON})[name][place];
  nwr(around:{RADIUS},{LAT},{LON})[name][leisure];
  nwr(around:{RADIUS},{LAT},{LON})[name][tourism];
);
out center tags;
"""
for server in ("https://overpass-api.de/api/interpreter", "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
               "https://overpass.private.coffee/api/interpreter", "https://overpass.kumi.systems/api/interpreter"):
    try:
        res = get(server, urllib.parse.urlencode({"data": query}).encode())
        break
    except Exception as e:
        print("overpass failed:", server, e, file=sys.stderr)
else:
    res = {"elements": []}   # every Overpass server is busy: still list Overture's places

def overture():
    """Named places from Overture Maps (open data from Meta, Microsoft, Amazon and others), in the same area."""
    try:
        rel = subprocess.run(["aws", "s3", "ls", "--no-sign-request", "--region", "us-west-2",
                              "s3://overturemaps-us-west-2/release/"], capture_output=True, text=True, timeout=120).stdout
        release = sorted(l.split()[-1].strip("/") for l in rel.splitlines() if l.strip().startswith("PRE"))[-1]
        import duckdb
        d = RADIUS / 111000
        con = duckdb.connect()
        con.execute("INSTALL httpfs; LOAD httpfs; SET s3_region='us-west-2';")
        src = f"read_parquet('s3://overturemaps-us-west-2/release/{release}/theme=places/type=place/*', hive_partitioning=1)"
        con.execute("INSTALL spatial; LOAD spatial;")
        cols = {r[0] for r in con.execute(f"DESCRIBE SELECT * FROM {src}").fetchall()}
        # The category column was renamed between releases.
        kind = "basic_category" if "basic_category" in cols else "categories.primary" if "categories" in cols else "NULL"
        q = f"""
            SELECT names.primary AS name, ST_Y(geometry) AS lat, ST_X(geometry) AS lon,
                   {kind} AS kind, confidence
            FROM {src}
            WHERE bbox.xmin BETWEEN {LON - d} AND {LON + d} AND bbox.ymin BETWEEN {LAT - d} AND {LAT + d}
              AND names.primary IS NOT NULL"""
        rows = con.execute(q).fetchall()
    except Exception as e:
        print("overture failed:", e, file=sys.stderr)
        return
    rows.sort(key=lambda r: r[0].lower())
    print(f"=== {len(rows)} Overture places (release {release})")
    for name, lat, lon, kind, conf in rows:
        print(f"OVERTURE\t{name}\t{round(lat, 5)}\t{round(lon, 5)}\t{kind or ''}\t{round(conf or 0, 2)}")


rows = []
for el in res["elements"]:
    c = el.get("center") or el
    if "lat" not in c:
        continue
    t = el.get("tags", {})
    kind = t.get("building") or t.get("amenity") or t.get("shop") or t.get("landuse") or t.get("place") or t.get("leisure") or t.get("tourism")
    rows.append((t["name"], round(c["lat"], 5), round(c["lon"], 5), kind, t.get("name:en", ""), el["type"]))
rows.sort(key=lambda r: r[0].lower())
print(f"=== {len(rows)} named places within {RADIUS} m of UTAR Kampar")
for r in rows:
    print("PLACE\t" + "\t".join(str(x) for x in r))

overture()

print("=== searches")
for q in ["UTAR Block B", "Block B UTAR Kampar", "Unisuites", "UniSuites Kampar", "Westlake Kampar", "Kampar Putra",
          "Meadow Park Kampar", "Grand Kampar Hotel", "Kampar bus station", "Tesco Kampar", "Lotus's Kampar"]:
    for name, url in [
        ("photon", "https://photon.komoot.io/api/?" + urllib.parse.urlencode(
            {"q": q, "lat": LAT, "lon": LON, "limit": 4, "lang": "en", "bbox": "100.9,4.05,101.45,4.65"})),
        ("nominatim", "https://nominatim.openstreetmap.org/search?" + urllib.parse.urlencode(
            {"format": "json", "limit": 3, "countrycodes": "my", "viewbox": "100.6,4.9,101.6,3.9", "q": q})),
    ]:
        try:
            j = get(url)
            if name == "photon":
                hits = [(f["properties"].get("name"), f["properties"].get("street", ""), f["properties"].get("city", ""),
                         f["geometry"]["coordinates"][1], f["geometry"]["coordinates"][0]) for f in j["features"]]
            else:
                hits = [(h["display_name"][:70], h["lat"], h["lon"]) for h in j]
            print(f"SEARCH\t{name}\t{q}\t{hits}")
        except Exception as e:
            print(f"SEARCH\t{name}\t{q}\tERROR {e}")
        time.sleep(1.2)
