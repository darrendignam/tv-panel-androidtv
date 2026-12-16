"""Writes app/src/main/assets/catalogue.json: every place the panel can show, with the station that measures it.

The hand-picked lists live here. Station codes are resolved once, on the PC, so the TV never downloads a station
list: DWD stations from DWD's MOSMIX catalogue (tools/cache/dwd, positions in degrees.minutes) cut to those that
publish POI observations, SLF stations to the nearest one that reports a snow depth, and Basel's quarter and town
names from the OpenStreetMap extract in tools/cache/osm.

Usage: python3 tools/catalogue.py [output file]
"""
import json
import math
import re
import sys
import urllib.request
from pathlib import Path

from geo import LEVELS

HERE = Path(__file__).resolve().parent
CACHE = HERE / "cache"
USER_AGENT = "tv-home-panel/0.1 (Android TV)"
DWD_POI = "https://opendata.dwd.de/weather/weather_reports/poi/"
SLF_API = "https://measurement-api.slf.ch/public/api/imis"

BASEL = {"name": "Basel", "latitude": 47.5596, "longitude": 7.5886}

LANDMARKS = [
    ("Feldberg", 47.8740, 8.0040), ("Klewenalp", 46.9387, 8.4757), ("Freiburg Minster", 47.9955, 7.8529),
    ("Rhine Falls", 47.6779, 8.6155), ("Lucerne Chapel Bridge", 47.0517, 8.3075), ("Mulhouse", 47.7508, 7.3359),
    ("Grand Ballon", 47.9010, 7.0980), ("Chasseral", 47.1330, 7.0580), ("Zürich Grossmünster", 47.3700, 8.5440),
    ("Bern Zytglogge", 46.9480, 7.4474), ("Matterhorn", 45.9763, 7.6586), ("Jungfraujoch", 46.5474, 7.9854),
    ("Lugano", 46.0037, 8.9511), ("Geneva Jet d'Eau", 46.2074, 6.1557), ("St. Moritz", 46.4983, 9.8390),
    ("Säntis", 47.2494, 9.3433), ("Lausanne Cathedral", 46.5228, 6.6355),
    ("Eiffel Tower", 48.8584, 2.2945), ("Big Ben", 51.5007, -0.1246), ("Colosseum", 41.8902, 12.4922),
    ("Brandenburg Gate", 52.5163, 13.3777), ("Sagrada Família", 41.4036, 2.1744), ("Acropolis", 37.9715, 23.7257),
    ("Prague Castle", 50.0909, 14.4005), ("St. Stephen's, Vienna", 48.2085, 16.3731), ("Rijksmuseum", 52.3600, 4.8852),
    ("Little Mermaid", 55.6929, 12.5993), ("St. Sophia, Kyiv", 50.4529, 30.5143), ("Belém Tower", 38.6916, -9.2160),
    ("Hagia Sophia", 41.0086, 28.9802), ("Edinburgh Castle", 55.9486, -3.1999),
]

# Most wanted first: placement is greedy, so Bern, the home capital, must not lose its spot to a neighbour.
CAPITALS = [
    ("Bern", 46.948, 7.447), ("London", 51.507, -0.128), ("Dublin", 53.350, -6.260), ("Paris", 48.857, 2.352), ("Madrid", 40.417, -3.704),
    ("Lisbon", 38.722, -9.139), ("Rome", 41.893, 12.483), ("Berlin", 52.520, 13.405), ("Warsaw", 52.230, 21.012),
    ("Vienna", 48.208, 16.373), ("Prague", 50.075, 14.438), ("Budapest", 47.498, 19.040), ("Stockholm", 59.329, 18.069),
    ("Oslo", 59.914, 10.752), ("Helsinki", 60.170, 24.938), ("Copenhagen", 55.676, 12.568), ("Amsterdam", 52.368, 4.904),
    ("Brussels", 50.850, 4.352), ("Athens", 37.984, 23.728), ("Bucharest", 44.427, 26.103),
    ("Kyiv", 50.450, 30.523), ("Belgrade", 44.787, 20.457), ("Istanbul", 41.008, 28.978), ("Reykjavik", 64.147, -21.942),
    ("Riga", 56.950, 24.105), ("Minsk", 53.900, 27.559), ("Moscow", 55.756, 37.617), ("Sofia", 42.698, 23.322),
    ("Zagreb", 45.815, 15.982), ("Tunis", 36.806, 10.181), ("Algiers", 36.754, 3.059), ("Ankara", 39.934, 32.860),
    ("Edinburgh", 55.953, -3.188), ("Barcelona", 41.389, 2.159), ("Munich", 48.137, 11.575), ("Milan", 45.464, 9.190),
]
CAPITALS_METEOSWISS = {"Bern": "BER"}
CAPITAL_STATION_KM = 35

# Peaks that carry snow depth on the three-countries map; the rest are model values.
PEAKS = [
    ("Feldberg", 47.8740, 8.0040, 1493, "dwd:10908"),
    ("Klewenalp", 46.9387, 8.4757, 1600, None),
    ("Chasseral", 47.1330, 7.0580, 1607, "slf:CSL2"),
    ("Belchen", 47.8225, 7.8336, 1414, None),
    ("Grand Ballon", 47.9010, 7.0980, 1424, None),
]

# Resorts for Switzerland's snow, spread out first so the greedy placement covers the map.
RESORTS = [
    ("Zermatt", 46.0207, 7.7491), ("Davos", 46.8027, 9.8360), ("Engelberg", 46.8205, 8.4057), ("Verbier", 46.0961, 7.2286),
    ("Grindelwald", 46.6244, 8.0413), ("St. Moritz", 46.4983, 9.8390), ("Andermatt", 46.6356, 8.5939), ("Laax", 46.8064, 9.2581),
    ("Adelboden", 46.4920, 7.5600), ("Saas-Fee", 46.1080, 7.9270),
]
RESORT_STATION_KM = 15

# MeteoSwiss stations every level prefers, in order: the big towns first.
SWISS_ANCHORS = ["BAS", "SMA", "BER", "GVE", "LUG", "LUZ", "SIO", "CHU", "STG", "NEU", "PUY", "SAM", "INT", "ALT", "PAY"]
# Towns over the border with no observation of their own: model values.
FOREIGN_TOWNS = [("Mulhouse", 47.7508, 7.3359), ("Colmar", 48.0794, 7.3585), ("Belfort", 47.6380, 6.8628),
                 ("Waldshut", 47.6230, 8.2140), ("Lörrach", 47.6156, 7.6614), ("Titisee", 47.9010, 8.1520),
                 ("Montbéliard", 47.5100, 6.7980)]
DWD_NAMES = {"07299": "EuroAirport", "10803": "Freiburg", "10929": "Konstanz", "10908": "Feldberg", "07190": "Strasbourg"}
# Swiss WMO block: MeteoSwiss measures these already.
SWISS_WMO = ("066", "067")


def fetch(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    return math.hypot((lat2 - lat1) * 111.2, (lon2 - lon1) * 111.2 * math.cos(math.radians((lat1 + lat2) / 2)))


def degrees_minutes(value: str) -> float:
    number = float(value)
    whole = int(abs(number))
    return math.copysign(whole + round((abs(number) - whole) * 100) / 60, number)


def dwd_stations() -> list[dict]:
    reporting = set(re.findall(r'href="([A-Z0-9_]+)-BEOB\.csv"', fetch(DWD_POI).decode("latin-1")))
    stations = []
    for line in (CACHE / "dwd" / "mosmix_stationskatalog.cfg").read_text(encoding="latin-1").splitlines()[2:]:
        code = line[:5].strip()
        if code not in reporting:
            continue
        latitude, longitude, altitude = line[31:].split()[:3]
        stations.append({"code": code, "name": DWD_NAMES.get(code, line[11:31].strip().title()),
                         "latitude": round(degrees_minutes(latitude), 4), "longitude": round(degrees_minutes(longitude), 4),
                         "altitude": int(float(altitude))})
    return stations


def slf_reporting() -> list[dict]:
    """IMIS stations whose last day of measurements has a snow depth."""
    stations = {s["code"]: s for s in json.loads(fetch(f"{SLF_API}/stations"))}
    with_snow = {r["station_code"] for r in json.loads(fetch(f"{SLF_API}/measurements")) if r.get("HS") is not None}
    return [stations[code] for code in sorted(with_snow) if code in stations]


def osm_names(kinds: set[str]) -> list[dict]:
    elements = json.loads((CACHE / "osm" / "basel.json").read_text(encoding="utf-8"))["elements"]
    rank = {"city": 0, "town": 1, "suburb": 2, "quarter": 3, "village": 4}
    found = []
    for element in elements:
        tags = element.get("tags", {})
        if element["type"] == "node" and tags.get("place") in kinds and tags.get("name"):
            population = int(re.sub(r"\D", "", tags.get("population", "")) or 0)
            found.append((rank[tags["place"]], -population, tags["name"], element["lat"], element["lon"]))
    return [{"name": n, "latitude": round(la, 5), "longitude": round(lo, 5)} for _, _, n, la, lo in sorted(found)]


def place(name: str, latitude: float, longitude: float, **extra) -> dict:
    return {"name": name, "latitude": latitude, "longitude": longitude, **extra}


def main():
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parent / "app" / "src" / "main" / "assets" / "catalogue.json"
    dwd = dwd_stations()
    slf = slf_reporting()
    three_countries = next(level for level in LEVELS if level.key == "three-countries")
    region = [s for s in dwd if not s["code"].startswith(SWISS_WMO) and s["code"] != "10908"
              and three_countries.contains(s["latitude"], s["longitude"], margin=0)]
    region.sort(key=lambda s: (s["code"] != "10803", km(BASEL["latitude"], BASEL["longitude"], s["latitude"], s["longitude"])))

    capitals = []
    for name, latitude, longitude in CAPITALS:
        if name in CAPITALS_METEOSWISS:
            capitals.append(place(name, latitude, longitude, source="meteoswiss:" + CAPITALS_METEOSWISS[name]))
            continue
        nearest = min(dwd, key=lambda s: km(latitude, longitude, s["latitude"], s["longitude"]))
        near = km(latitude, longitude, nearest["latitude"], nearest["longitude"]) <= CAPITAL_STATION_KM
        capitals.append(place(name, latitude, longitude, **({"source": "dwd:" + nearest["code"]} if near else {})))

    resorts = []
    for name, latitude, longitude in RESORTS:
        nearest = min(slf, key=lambda s: km(latitude, longitude, s["lat"], s["lon"]))
        if km(latitude, longitude, nearest["lat"], nearest["lon"]) > RESORT_STATION_KM:
            print(f"{name}: no SLF snow station within {RESORT_STATION_KM} km", file=sys.stderr)
            continue
        resorts.append(place(name, latitude, longitude, altitude=int(nearest["elevation"]), source="slf:" + nearest["code"]))

    catalogue = {
        "basel": BASEL,
        "landmarks": [place(*landmark) for landmark in LANDMARKS],
        "capitals": capitals,
        "peaks": [place(n, la, lo, altitude=alt, **({"source": s} if s else {})) for n, la, lo, alt, s in PEAKS],
        "resorts": resorts,
        "swissAnchors": SWISS_ANCHORS,
        "foreignTowns": [place(*town) for town in FOREIGN_TOWNS],
        "dwdRegion": [place(s["name"], s["latitude"], s["longitude"], altitude=s["altitude"], source="dwd:" + s["code"]) for s in region],
        "dwdAirport": next(place(s["name"], s["latitude"], s["longitude"], altitude=s["altitude"], source="dwd:" + s["code"])
                           for s in dwd if s["code"] == "07299"),
        "cityNames": osm_names({"suburb", "quarter"}),
        "townNames": osm_names({"city", "town"}),
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(catalogue, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"{out}: {len(region)} DWD region stations, {sum('source' in c for c in capitals)}/{len(capitals)} capitals measured, "
          f"{len(resorts)} resorts, {len(catalogue['cityNames'])} quarters, {len(catalogue['townNames'])} towns")


if __name__ == "__main__":
    main()
