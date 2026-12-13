#!/usr/bin/env python3
"""Maintenance tool (runs in GitHub Actions, needs internet; standard library only).

1. geocode  - finds coordinates for every curated city in CityData.java with the Open-Meteo
              geocoding API. A result is accepted only if its country AND its time zone match
              the city's entry (time zones are compared by their actual UTC offsets, so links
              like Europe/Kyiv = Europe/Kiev count as equal). Writes out/coords.txt.
2. probe    - asks Open-Meteo for every candidate weather model separately and reports which
              variables each one really returns (out/probe.txt).
3. fixtures - saves real responses (Open-Meteo multi-model, MET Norway) for 3 cities, used by
              the offline unit tests (out/fixtures/).
"""
import json, os, re, sys, time, unicodedata, urllib.parse, urllib.request
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

UA = "TimeAtlas-tools/1.1 github.com/samaliyan/TimeAtlas"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "out")
CITY_DATA = os.path.join(ROOT, "app/src/main/java/io/github/samaliyan/timeatlas/CityData.java")
MODELS = ["ecmwf_ifs025", "ecmwf_ifs", "gfs_seamless", "icon_seamless", "ukmo_seamless",
          "meteofrance_seamless", "jma_seamless", "gem_seamless"]
HOURLY = "temperature_2m,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,is_day"


def get(url, raw=False):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=40) as r:
                body = r.read()
                return (body, dict(r.headers)) if raw else json.loads(body)
        except Exception as e:
            if attempt == 3:
                raise
            time.sleep(2 + attempt * 3)


def entries():
    src = open(CITY_DATA, encoding="utf-8").read()
    for m in re.finditer(r'^\s*"([^"]+)",\s*$', src, re.M):
        p = m.group(1).split("|")
        yield p


def same_zone(a, b):
    if a == b:
        return True
    try:
        za, zb = ZoneInfo(a), ZoneInfo(b)
    except Exception:
        return False
    t = datetime(2025, 1, 1, tzinfo=timezone.utc)
    while t < datetime(2028, 1, 1, tzinfo=timezone.utc):
        if t.astimezone(za).utcoffset() != t.astimezone(zb).utcoffset():
            return False
        t += timedelta(days=7)
    return True


def ascii_of(s):
    return unicodedata.normalize("NFD", s).encode("ascii", "ignore").decode()


def geocode_one(p):
    name, cc, zone = p[0], p[1], p[2]
    aliases = [a.strip() for a in (p[3].split(",") if len(p) > 3 else []) if len(a.strip()) > 3]
    if not cc:
        return f"{name}|{cc}|{zone}|-|-|no location", None
    queries = []
    for q in [name, ascii_of(name), name.split(",")[0], name.replace("'", "")] + aliases:
        if q and q not in queries:
            queries.append(q)
    # Pass 1 per query: a populated place whose name matches the query (Bali -> not "Balikpapan").
    # If no query gives one, pass 2 accepts any matching feature (islands such as Easter Island).
    fallback = None
    for q in queries:
        url = "https://geocoding-api.open-meteo.com/v1/search?" + urllib.parse.urlencode(
            {"name": q, "count": 30, "language": "en", "format": "json"})
        try:
            res = get(url).get("results", []) or []
        except Exception as e:
            return f"{name}|{cc}|{zone}|?|?|ERROR {e}", name
        ok = [r for r in res if isinstance(r.get("latitude"), (int, float)) and isinstance(r.get("longitude"), (int, float))
              and (r.get("country_code") or "").upper() == cc and r.get("timezone") and same_zone(r["timezone"], zone)]
        rank = {"PPLC": 3, "PPLA": 2, "PPLA2": 1}       # capitals / admin seats first, then population
        key = lambda r: (rank.get(r.get("feature_code"), 0), r.get("population") or 0)
        good = [r for r in ok if (r.get("feature_code") or "").startswith("PPL") and name_matches(r.get("name", ""), q)]
        if good:
            return line(name, cc, zone, q, max(good, key=key)), None
        named = [r for r in ok if name_matches(r.get("name", ""), q)]
        if named and fallback is None:
            fallback = (q, max(named, key=key))
    if fallback:
        return line(name, cc, zone, fallback[0], fallback[1]), None
    return f"{name}|{cc}|{zone}|?|?|NOT FOUND (tried {queries})", name


def name_matches(found, query):
    """'Frankfurt am Main' matches 'Frankfurt'; 'Balikpapan' does not match 'Bali'."""
    f, q = norm(found), norm(query)
    return f == q or f.startswith(q + " ") or q.startswith(f + " ") or f.replace("saint ", "st ") == q.replace("saint ", "st ")


def norm(s):
    return re.sub(r"[^a-z0-9]+", " ", ascii_of(s).lower().replace("'", "").replace("\u02bb", "")).strip()


def line(name, cc, zone, q, b):
    return (f"{name}|{cc}|{zone}|{b['latitude']:.4f}|{b['longitude']:.4f}|q={q} -> {b.get('name')}, "
            f"{b.get('admin1', '')}, pop={b.get('population')}, {b.get('feature_code')}, tz={b.get('timezone')}")


def geocode():
    from concurrent.futures import ThreadPoolExecutor
    todo = list(entries())
    with ThreadPoolExecutor(max_workers=3) as ex:          # ~8 requests/s, under the API's per-minute limit
        results = list(ex.map(geocode_one, todo))
    lines = [r[0] for r in results]
    bad = [r[1] for r in results if r[1]]
    open(os.path.join(OUT, "coords.txt"), "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print(f"geocoded {len(lines)} entries, not found: {bad}")


LOCS = [("tehran", 35.6944, 51.4215), ("melbourne", -37.814, 144.9633), ("new_york", 40.7143, -74.006)]


def probe():
    out = []
    lat = ",".join(str(l[1]) for l in LOCS)
    lon = ",".join(str(l[2]) for l in LOCS)
    for m in MODELS:
        url = ("https://api.open-meteo.com/v1/forecast?" + urllib.parse.urlencode({
            "latitude": lat, "longitude": lon, "hourly": HOURLY, "models": m, "past_days": 1,
            "forecast_days": 10, "timeformat": "unixtime", "timezone": "GMT", "wind_speed_unit": "kmh"}))
        try:
            data = get(url)
            first = data[0] if isinstance(data, list) else data
            h = first["hourly"]
            counts = {k: sum(1 for v in vals if v is not None) for k, vals in h.items() if k != "time"}
            out.append(f"{m}: hours={len(h['time'])} keys={counts}")
        except Exception as e:
            out.append(f"{m}: ERROR {e}")
    # Also the exact combined request the app will make, to learn the key naming.
    chosen = sys.argv[2] if len(sys.argv) > 2 else "ecmwf_ifs,gfs_seamless,icon_seamless,ukmo_seamless"
    url = ("https://api.open-meteo.com/v1/forecast?" + urllib.parse.urlencode({
        "latitude": lat, "longitude": lon, "hourly": HOURLY, "models": chosen, "past_days": 1,
        "forecast_days": 10, "timeformat": "unixtime", "timezone": "GMT", "wind_speed_unit": "kmh"}))
    body, headers = get(url, raw=True)
    data = json.loads(body)
    out.append("combined keys: " + ", ".join(sorted(data[0]["hourly"].keys())))
    os.makedirs(os.path.join(OUT, "fixtures"), exist_ok=True)
    open(os.path.join(OUT, "fixtures", "openmeteo_3cities.json"), "wb").write(body)
    out.append("combined url: " + url)
    open(os.path.join(OUT, "probe.txt"), "w").write("\n".join(out) + "\n")
    print("\n".join(out))


def fixtures():
    os.makedirs(os.path.join(OUT, "fixtures"), exist_ok=True)
    for name, la, lo in LOCS:
        url = f"https://api.met.no/weatherapi/locationforecast/2.0/compact?lat={la:.4f}&lon={lo:.4f}"
        body, headers = get(url, raw=True)
        open(os.path.join(OUT, "fixtures", f"met_{name}.json"), "wb").write(body)
        print(name, "MET", len(body), "Expires:", headers.get("Expires"), "Last-Modified:", headers.get("Last-Modified"))
        time.sleep(1)


def holidays():
    """Probe Nager.Date v3 and v4 and record real answers for the unit tests."""
    os.makedirs(os.path.join(OUT, "fixtures"), exist_ok=True)
    out = []
    for url, name in [("https://date.nager.at/api/v3/AvailableCountries", "nager_v3_countries.json"),
                      ("https://date.nager.at/api/v3/PublicHolidays/2027/AU", "nager_v3_AU_2027.json"),
                      ("https://date.nager.at/api/v3/PublicHolidays/2027/US", "nager_v3_US_2027.json"),
                      ("https://date.nager.at/api/v3/PublicHolidays/2027/GB", "nager_v3_GB_2027.json"),
                      ("https://nagerholidays.com/api/v4/Holidays/AU/2027", "nager_v4_AU_2027.json"),
                      ("https://nagerholidays.com/api/v4/Holidays/US/2027", "nager_v4_US_2027.json"),
                      ("https://nagerholidays.com/api/v4/AvailableCountries", "nager_v4_countries.json"),
                      ("https://date.nager.at/api/v3/PublicHolidays/2027/IR", "nager_v3_IR_2027.json")]:
        try:
            body, headers = get(url, raw=True)
            open(os.path.join(OUT, "fixtures", name), "wb").write(body)
            out.append(f"OK {url} {len(body)} bytes, Cache-Control={headers.get('Cache-Control')}")
        except Exception as e:
            out.append(f"FAIL {url}: {e}")
    open(os.path.join(OUT, "holidays.txt"), "w").write("\n".join(out) + "\n")
    print("\n".join(out))


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    what = sys.argv[1] if len(sys.argv) > 1 else "all"
    if what in ("all", "probe"):
        probe()
    if what in ("all", "fixtures"):
        fixtures()
    if what in ("all", "holidays"):
        holidays()
    if what in ("all", "geocode"):
        geocode()
