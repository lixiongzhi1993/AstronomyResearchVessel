"""Build offline chart positions from the same snapshots as astronomy/knowledge.db.

Run with the astronomy-text/work directory as the argument. Directions are
catalogue equatorial coordinates. Estimated distances are for gameplay only.
"""
import argparse
import csv
import gzip
import math
import re
import sqlite3
import zlib
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/astronomy"


def angle(value):
    degrees, minutes, seconds = map(float, value.split(":"))
    return math.copysign(abs(degrees) + minutes / 60 + seconds / 3600, degrees)


def estimate(uid, kind, z, arcmin):
    # Same flow cutoff as tools/deep-sky/build_deep_sky_catalog.py.
    if z >= 0.01:
        return z * 299792.458 / 70 * 3.26156e6
    # Illustrative size priors. Convert the angular diameter to a distance,
    # using stable variation by UID for objects without a measured distance.
    scale = 0.75 + zlib.crc32(uid.encode()) / 2**33
    galaxy = kind in ("G", "C")
    diameter = (100000 if galaxy else 25) * scale
    return min(1.4e8 if galaxy else 80000, diameter / math.radians((arcmin or 10) / 60))


def build(work):
    with sqlite3.connect((ASSETS / "knowledge.db").as_uri() + "?mode=ro", uri=True) as db:
        cards = {uid: (name, kind) for uid, name, kind in db.execute("SELECT uid,name,kind FROM cards")}
    rows = {}

    def put(uid, kind, ra, dec, distance, estimated):
        if uid in cards:
            assert 0 <= ra < 24 and -90 <= dec <= 90 and 0 < distance < 5e10, uid
            rows[uid] = (kind, f"{ra:.7f}", f"{dec:.7f}", f"{distance:.9g}", int(estimated), cards[uid][0])

    for path in ("NGC.csv", "addendum.csv"):
        with (work / path).open(encoding="utf-8-sig") as source:
            for r in csv.DictReader(source, delimiter=";"):
                uid = "deepsky:" + r["Name"].strip()
                if uid not in cards:
                    continue
                label = cards[uid][1]
                kind = "C" if label in ("星系群", "星系团") else "G" if "星系" in label else "S"
                ra, dec = angle(r["RA"]), angle(r["Dec"])
                distance = estimate(uid, kind, float(r["Redshift"] or 0), float(r["MajAx"] or 0))
                put(uid, kind, ra, dec, distance, True)
                if uid == "deepsky:NGC4486":  # M87 traces the central Virgo region
                    put("cluster:virgo", "C", ra, dec, distance, True)

    with gzip.open(work / "abell.tdat.gz", "rt", encoding="utf8", errors="replace") as source:
        for line in source.read().split("<DATA>")[1].splitlines():
            parts = line.split("|")
            if len(parts) < 26:
                continue
            uid = "cluster:" + parts[18].strip().lower()
            if uid in cards:
                put(uid, "C", float(parts[21]) / 15, float(parts[8]), estimate(uid, "C", float(parts[23]), 0), True)

    with (work / "hygdata_v41.csv").open(encoding="utf-8-sig") as source:
        for r in csv.DictReader(source):
            uid = "star:hyg:" + r["id"]
            if uid in cards:
                pc = float(r["dist"] or 0)
                known = 0 < pc < 100000
                put(uid, "S", float(r["ra"]), float(r["dec"]),
                    pc * 3.26156 if known else estimate(uid, "S", 0, 0), not known)

    def slug(name):
        return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")

    with (work / "pscomppars.csv").open(encoding="utf-8-sig") as source:
        for r in csv.DictReader(source):
            uid = "host:" + slug(r["hostname"])
            pc = float(r["sy_dist"] or 0)
            planet = "exo:" + slug(r["pl_name"])
            put(uid if uid in cards else planet, "S", float(r["ra"]) / 15, float(r["dec"]),
                pc * 3.26156 if pc else estimate(uid, "S", 0, 0), not pc)
            if planet in cards and uid in cards:
                rows[planet] = (uid,)

    missing = [uid for uid in cards if uid.startswith(("host:", "exo:", "star:", "cluster:", "deepsky:")) and uid not in rows]
    if missing:
        raise ValueError(f"Missing {len(missing)} positions: {missing[:10]}")
    with (ASSETS / "positions.tsv").open("w", encoding="utf8", newline="") as output:
        for uid in sorted(rows):
            print(uid, *rows[uid], sep="\t", file=output)
    print(f"{len(rows)} card links, {sum(len(v) > 1 for v in rows.values())} positions")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("work", type=Path)
    build(parser.parse_args().work)
