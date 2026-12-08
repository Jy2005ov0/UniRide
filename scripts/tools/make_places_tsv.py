"""Builds app/src/main/assets/places.tsv from the log of campus_places.py (OpenStreetMap PLACE lines, Overture OVERTURE lines).

Usage: python3 make_places_tsv.py LOG app/src/main/java/my/edu/utar/uniride/logic/Places.kt app/src/main/assets/places.tsv
"""
import math, re, sys
log, kt, out = sys.argv[1], sys.argv[2], sys.argv[3]
DROP = {"toilets", "bench", "parking", "motorcycle_parking", "bicycle_parking", "atm", "artwork", "grave_yard", "information",
        "roof", "pitch", "grandstand", "money_lender", "pawnbroker", "lottery", "e-cigarette", "alcohol", "house", "vending_machine",
        "telecommunication", "waste_basket", "shelter", "bar", "karaoke_box", "massage", "cemetery", "funeral_home",
        "atms", "parking_lot", "b2b_service", "professional_service", "religious_organization", "gas_station_attendant", "tobacco_shop", "betting", "gambling", "liquor_store", "adult_entertainment"}
def norm(n): return " ".join(re.sub(r"[^\w\s]", "", n.lower()).split())
def km(a, b):
    dl = math.radians(b[0]-a[0]); dn = math.radians(b[1]-a[1])
    h = math.sin(dl/2)**2 + math.cos(math.radians(a[0]))*math.cos(math.radians(b[0]))*math.sin(dn/2)**2
    return 6371*2*math.atan2(math.sqrt(h), math.sqrt(1-h))
builtin = [(m[0], float(m[1]), float(m[2])) for m in re.findall(r'Place\("([^"]+)", ([\d.]+), ([\d.]+)\)', open(kt).read())]
kept = []
def clean(name):
    """Drops a trailing ", Kampar, Perak" or "@Kampar" that some names carry, and tidies spaces and commas."""
    name = " ".join(name.split()).strip()
    for _ in range(3):
        name = re.sub(r"\s*[,@]?\s*(\d{5}\s*)?(perak|malaysia|kampar)\.?\s*$", "", name, flags=re.I).strip(" ,.@-")
    return re.sub(r"\s*,\s*", ", ", name)


def add(name, lat, lon, kind, src):
    full = name
    name = clean(name)
    if len(name) < 3: name = " ".join(full.split())
    n = norm(name)
    if len(n) < 3 or kind in DROP: return
    # The whole campus as one name sits in its lake: the app's own "UTAR Kampar Campus" pin is used instead.
    if n in ("utar", "universiti tunku abdul rahman", "universiti tunku abdul rahman utar", "utar kampar", "utar kampar campus",
             "universiti tunku abdul rahman kampar campus", "kampar campus") or "society" in n or "club" in n: return
    if re.match(r"^\d", name) or re.match(r"^(jalan|jln|lorong|lrg)\b", n): return   # addresses and roads
    if not (4.25 < lat < 4.42 and 101.06 < lon < 101.22): return
    for b in builtin:
        bn = norm(b[0])
        # Our own name, the same words in another order, or the start of ours ("UTAR Block P" of "UTAR Block P (FAS)").
        if set(bn.split()) == set(n.split()) or bn.startswith(n + " "): return
        if bn == n or (km((lat, lon), b[1:]) < 0.08 and (n in norm(b[0]) or norm(b[0]) in n)): return
    for k in kept:
        if k[4] == n and km((lat, lon), (k[1], k[2])) < 0.3: return
    kept.append((name, lat, lon, kind, n, src))
lines = open(log, encoding="utf-8").read().splitlines()
for l in lines:
    f = l.split("\t")
    if f[0] == "PLACE" and len(f) >= 5:
        add(f[1], float(f[2]), float(f[3]), f[4], "osm")
for l in lines:
    f = l.split("\t")
    if f[0] == "OVERTURE" and len(f) >= 6:
        need = 0.5 if f[4] in ("lodging", "hotel", "college_university", "dormitory", "apartment_building") else 0.6
        if float(f[5] or 0) < need: continue
        add(f[1], float(f[2]), float(f[3]), f[4], "overture")
kept.sort(key=lambda k: k[4])
with open(out, "w", encoding="utf-8") as o:
    o.write("# Places around UTAR Kampar from open map data: OpenStreetMap (© OpenStreetMap contributors, ODbL)\n")
    o.write("# and Overture Maps places (CDLA Permissive 2.0). Made by scripts/tools/campus_places.py.\n")
    o.write("# name<TAB>lat<TAB>lon<TAB>kind\n")
    for name, lat, lon, kind, n, src in kept:
        o.write(f"{name}\t{lat:.5f}\t{lon:.5f}\t{kind}\n")
from collections import Counter
print(len(kept), Counter(k[5] for k in kept))
