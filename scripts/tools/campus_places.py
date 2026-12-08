#!/usr/bin/env python3
"""
Lists the named places OpenStreetMap has around UTAR Kampar (buildings, blocks, hostels, shops, housing areas),
with their coordinates, and tries a few searches the way the app does. Used to fill Places.all in logic/Places.kt.
Run by .github/workflows/campus-places.yml (the map servers are reachable from GitHub, not from every computer).
"""
import json
import sys
import time
import urllib.parse
import urllib.request

UA = {"User-Agent": "UniRide/1.3 (student carpool app; campus place list)"}
LAT, LON, RADIUS = 4.3382, 101.1390, 4000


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
    sys.exit(1)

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
