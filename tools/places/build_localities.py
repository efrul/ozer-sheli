#!/usr/bin/env python3
"""Builds the localities list behind "איפה אני" from GeoNames (CC BY 4.0).

Downloads the GeoNames extracts for Israel (IL) and the Palestinian Territories (PS, which holds the Israeli
localities of Judea and Samaria), keeps populated places that have a Hebrew name tagged "he", and writes one line per
place: Hebrew name, latitude, longitude, population, and its height above the sea in meters, by which sunrise and sunset
are calculated there. Abandoned, destroyed and historical places, and neighborhoods (PPLX), are left out.

    python3 tools/places/build_localities.py core/builtins/src/main/resources/io/github/efrul/ozersheli/builtins/localities.tsv

Standard library only. Raw downloads go to a temporary directory and are not kept.
"""
import io
import re
import sys
import tempfile
import urllib.request
import zipfile
from collections import defaultdict

BASE = "https://download.geonames.org/export/dump/"
COUNTRIES = ["IL", "PS"]
# Populated places worth naming: cities, towns, villages, settlements. Not PPLX (neighborhoods), PPLQ (abandoned),
# PPLW (destroyed) or PPLH (historical).
KEEP = {"PPL", "PPLA", "PPLA2", "PPLA3", "PPLA4", "PPLC", "PPLL", "PPLS", "PPLR", "PPLF", "STLMT"}
NIQQUD = re.compile(r"[\u0591-\u05C7]")
MARKS = re.compile(r"[\u200e\u200f\u202a-\u202e]")
HEBREW = re.compile(r"[\u05d0-\u05ea]")
DIGITS = re.compile(r"\d")
# GeoNames writes -9999 where its elevation model has nothing.
NO_ELEVATION = -9999

# Where GeoNames' Hebrew name is wrong ("מטלה" for Metula, "גלגל" for Jaljulia), misspelled, or not the name in use.
# Keyed by geonameid. Checked by hand against the English name and the place; add to it rather than editing the output.
OVERRIDES = {
    "173882": "ע׳ג׳ר",
    "283506": "ג׳נין",
    "293254": "יפיע",
    "293286": "אום אל-פחם",
    "293298": "טובא-זנגריה",
    "293657": "סאג׳ור",
    "293793": "ראמה",
    "294247": "מטולה",
    "294373": "מג׳ד אל-כרום",
    "294387": "מגאר",
    "294539": "ניצן",
    "294571": "כוכב אבו אל-היג׳א",
    "294615": "כאבול",
    "294622": "ג׳דיידה-מכר",
    "294634": "ג׳לג׳וליה",
    "294663": "אעבלין",
    "295127": "טירה",
    "295130": "טייבה",
    "295269": "פוריידיס",
    "295285": "עין מאהל",
    "295365": "דאלית אל-כרמל",
    "295571": "באקה אל-גרביה",
    "295765": "אבו סנאן",
    "8068366": "שלומית",
    "8184212": "רהט",
}


def tidy(name):
    """Hebrew punctuation for what GeoNames writes with typewriter or curly quotes, and the Arabic article joined to its
    word as in Hebrew spelling ("ג׳סר א-זרקא", "ביר אל-מכסור"); "אל" at the start stays apart ("אל רום")."""
    name = MARKS.sub("", name).strip()
    name = re.sub(r"(’’|''|”|\")", "״", name)
    name = re.sub(r"[’']", "׳", name)
    name = re.sub(r"\s*[-–]\s*", "-", name)
    name = re.sub(r"^א (?=\S)", "א-", name)
    name = re.sub(r" (א|אל) (?=\S)", r" \1-", name)
    return name


def fetch(path):
    with urllib.request.urlopen(BASE + path, timeout=120) as response:
        return response.read()


def read_zip(data, name):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        return z.read(name).decode("utf-8")


def hebrew_name(candidates):
    """The preferred Hebrew name: tagged preferred first, then not historic, without niqqud, not colloquial."""

    def score(row):
        name = row[3]
        preferred = len(row) > 4 and row[4] == "1"
        short = len(row) > 5 and row[5] == "1"
        colloquial = len(row) > 6 and row[6] == "1"
        historic = len(row) > 7 and row[7] == "1"
        return (not preferred, historic, bool(NIQQUD.search(name)), colloquial, not short, len(name))

    for row in sorted(candidates, key=score):
        name = tidy(row[3])
        if HEBREW.search(name) and not NIQQUD.search(name) and not DIGITS.search(name):
            return name
    return None


def elevation(row):
    """Meters above the sea: the place's own when GeoNames has it, else its digital elevation model (90 m squares)."""
    for value in (row[15], row[16]):
        if value and int(value) > NO_ELEVATION:
            return int(value)
    return 0


def main(out_path):
    places = {}
    for country in COUNTRIES:
        main_rows = read_zip(fetch(f"{country}.zip"), f"{country}.txt").splitlines()
        alternates = defaultdict(list)
        for line in read_zip(fetch(f"alternatenames/{country}.zip"), f"{country}.txt").splitlines():
            row = line.split("\t")
            if len(row) > 3 and row[2] == "he":
                alternates[row[1]].append(row)
        for line in main_rows:
            row = line.split("\t")
            if len(row) < 17 or row[6] != "P" or row[7] not in KEEP:
                continue
            name = OVERRIDES.get(row[0]) or hebrew_name(alternates.get(row[0], []))
            if not name:
                continue
            population = int(row[14] or 0)
            key = (name, round(float(row[4]), 2), round(float(row[5]), 2))
            if key not in places or population > places[key][3]:
                places[key] = (name, float(row[4]), float(row[5]), population, elevation(row))
    lines = [
        "# Localities with Hebrew names, from GeoNames (https://www.geonames.org), CC BY 4.0.",
        "# Built by tools/places/build_localities.py. name<TAB>latitude<TAB>longitude<TAB>population<TAB>elevation",
    ]
    for name, lat, lon, population, meters in sorted(places.values()):
        lines.append(f"{name}\t{lat:.5f}\t{lon:.5f}\t{population}\t{meters}")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"{len(places)} localities -> {out_path}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
