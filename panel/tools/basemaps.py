"""Draws the five black-and-white base maps the panel's weather sits on, and levels.json beside them.

Sources (downloaded once into tools/cache/ by hand, see README): Natural Earth 10m and 50m GeoJSON (public domain)
and an OpenStreetMap extract of the Basel area from Overpass (ODbL: the panel credits "OpenStreetMap contributors").
Drawn at 3x and scaled down, for clean edges without a GIS stack.

Usage: python3 tools/basemaps.py [output dir]   (default: app/src/main/assets/maps)
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw

from geo import LEVELS, MAP_HEIGHT, MAP_WIDTH, Level

HERE = Path(__file__).resolve().parent
CACHE = HERE / "cache"
SCALE = 3

BLACK = 0
LAND = 30
WATER = 34


def geometries(path: Path):
    for feature in json.loads(path.read_text(encoding="utf-8"))["features"]:
        geometry = feature.get("geometry")
        if geometry:
            yield feature.get("properties", {}), geometry


def lines_of(geometry) -> list[list[tuple[float, float]]]:
    """Every ring or line as [(lon, lat), ...]."""
    kind, coordinates = geometry["type"], geometry["coordinates"]
    if kind == "LineString":
        return [coordinates]
    if kind in ("MultiLineString", "Polygon"):
        return list(coordinates)
    if kind == "MultiPolygon":
        return [ring for polygon in coordinates for ring in polygon]
    return []


def polygons_of(geometry) -> list[list[list[tuple[float, float]]]]:
    """Each polygon as [outer, hole, ...]."""
    if geometry["type"] == "Polygon":
        return [geometry["coordinates"]]
    if geometry["type"] == "MultiPolygon":
        return geometry["coordinates"]
    return []


class Canvas:
    def __init__(self, level: Level, background: int = BLACK):
        self.level = level
        self.image = Image.new("L", (MAP_WIDTH * SCALE, MAP_HEIGHT * SCALE), background)
        self.draw = ImageDraw.Draw(self.image)
        south, west, north, east = level.bounds()
        self.box = (south, west, north, east)

    def visible(self, points) -> bool:
        south, west, north, east = self.box
        lons = [p[0] for p in points]
        lats = [p[1] for p in points]
        return not (max(lons) < west or min(lons) > east or max(lats) < south or min(lats) > north)

    def xy(self, points):
        return [self.level.pixel(lat, lon, SCALE) for lon, lat in points]

    def line(self, points, shade: int, width: float):
        if len(points) > 1 and self.visible(points):
            self.draw.line(self.xy(points), fill=shade, width=max(1, round(width * SCALE)), joint="curve")

    def area(self, ring) -> float:
        """The ring's area on the final map, in square pixels."""
        points = self.xy(ring)
        twice = sum(x0 * y1 - x1 * y0 for (x0, y0), (x1, y1) in zip(points, points[1:] + points[:1]))
        return abs(twice) / 2 / SCALE ** 2

    def polygon(self, rings, fill: int, outline: int | None = None, width: float = 1.0, min_area: float = 0):
        if not rings or len(rings[0]) < 3 or not self.visible(rings[0]):
            return
        if min_area and self.area(rings[0]) < min_area:
            return
        self.draw.polygon(self.xy(rings[0]), fill=fill)
        for hole in rings[1:]:
            if len(hole) >= 3:
                self.draw.polygon(self.xy(hole), fill=BLACK)
        if outline is not None:
            for ring in rings:
                self.line(ring, outline, width)

    def finish(self) -> Image.Image:
        return self.image.resize((MAP_WIDTH, MAP_HEIGHT), Image.LANCZOS)


def natural_earth(level: Level, canvas: Canvas, resolution: str):
    ne = CACHE / "ne"
    if level.projection == "laea":
        for _, geometry in geometries(ne / f"ne_{resolution}_admin_0_countries.geojson"):
            for polygon in polygons_of(geometry):
                canvas.polygon(polygon, LAND)
    for _, geometry in geometries(ne / f"ne_{resolution}_lakes.geojson"):
        for polygon in polygons_of(geometry):
            canvas.polygon(polygon, WATER, outline=170, width=0.9)
    if level.projection == "local":
        for properties, geometry in geometries(ne / f"ne_{resolution}_roads.geojson"):
            if properties.get("expressway") == 1 or properties.get("type") in ("Major Highway", "Beltway"):
                for line in lines_of(geometry):
                    canvas.line(line, 55, 1.0)
        for properties, geometry in geometries(ne / f"ne_{resolution}_rivers_lake_centerlines.geojson"):
            major = (properties.get("scalerank") or 9) <= 6
            for line in lines_of(geometry):
                canvas.line(line, 115 if major else 80, 1.7 if major else 1.0)
    if level.projection == "laea":
        for _, geometry in geometries(ne / f"ne_{resolution}_coastline.geojson"):
            for line in lines_of(geometry):
                canvas.line(line, 230, 1.4)
    border_shade, border_width = (120, 0.9) if level.projection == "laea" else (200, 2.0)
    for _, geometry in geometries(ne / f"ne_{resolution}_admin_0_boundary_lines_land.geojson"):
        for line in lines_of(geometry):
            canvas.line(line, border_shade, border_width)


def rings(segments: list[list[tuple[float, float]]]) -> list[list[tuple[float, float]]]:
    """Joins a multipolygon's member ways, which OSM splits anywhere along a ring, into closed rings."""
    open_segments = [list(s) for s in segments if len(s) > 1]
    closed = []
    while open_segments:
        ring = open_segments.pop(0)
        grew = True
        while ring[0] != ring[-1] and grew:
            grew = False
            for i, segment in enumerate(open_segments):
                if segment[0] == ring[-1]:
                    ring += segment[1:]
                elif segment[-1] == ring[-1]:
                    ring += segment[-2::-1]
                elif segment[-1] == ring[0]:
                    ring = segment[:-1] + ring
                elif segment[0] == ring[0]:
                    ring = segment[:0:-1] + ring
                else:
                    continue
                open_segments.pop(i)
                grew = True
                break
        closed.append(ring)
    return closed


ROAD_STYLES = {
    # highway: (shade, width) for the city map, then for greater Basel
    "motorway": ((150, 3.2), (140, 2.2)),
    "trunk": ((120, 2.4), (105, 1.6)),
    "primary": ((100, 2.0), (80, 1.2)),
    "secondary": ((60, 1.4), (45, 0.8)),
}


def osm(level: Level, canvas: Canvas):
    city = level.key == "basel-city"
    elements = json.loads((CACHE / "osm" / "basel.json").read_text(encoding="utf-8"))["elements"]

    def points(way):
        return [(node["lon"], node["lat"]) for node in way.get("geometry", []) if node]

    # Water first, so roads and borders draw over the Rhine's bridges and banks.
    for element in elements:
        tags = element.get("tags", {})
        if tags.get("natural") != "water":
            continue
        # Ponds and pools under a few pixels are noise at this scale.
        min_area = 60 if city else 30
        if element["type"] == "way":
            canvas.polygon([points(element)], WATER, outline=170, width=1.4 if city else 1.0, min_area=min_area)
        elif element["type"] == "relation":
            outers = [points(m) for m in element.get("members", []) if m.get("role") == "outer" and m.get("geometry")]
            for ring in rings(outers):
                canvas.polygon([ring], WATER, outline=170, width=1.4 if city else 1.0, min_area=min_area)
    for element in elements:
        tags = element.get("tags", {})
        if element["type"] == "way" and tags.get("waterway") == "river":
            canvas.line(points(element), 120, 2.2 if city else 1.4)
    for element in elements:
        tags = element.get("tags", {})
        if element["type"] == "relation" and tags.get("admin_level") == "8":
            for member in element.get("members", []):
                if member.get("geometry"):
                    canvas.line(points(member), 45, 1.0)
    for element in elements:
        tags = element.get("tags", {})
        if element["type"] == "way" and tags.get("railway") == "rail":
            canvas.line(points(element), 55, 1.0 if city else 0.7)
    for highway in ("secondary", "primary", "trunk", "motorway"):
        shade, width = ROAD_STYLES[highway][0 if city else 1]
        if highway == "secondary" and not city:
            continue
        for element in elements:
            if element["type"] == "way" and element.get("tags", {}).get("highway") == highway:
                canvas.line(points(element), shade, width)
    for element in elements:
        tags = element.get("tags", {})
        if element["type"] == "relation" and tags.get("admin_level") == "2":
            for member in element.get("members", []):
                if member.get("geometry"):
                    canvas.line(points(member), 200, 2.6 if city else 2.2)


def render(level: Level) -> Image.Image:
    canvas = Canvas(level)
    if level.key in ("basel-city", "greater-basel"):
        osm(level, canvas)
    else:
        natural_earth(level, canvas, "50m" if level.projection == "laea" else "10m")
    return canvas.finish()


def main():
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE.parent / "app" / "src" / "main" / "assets" / "maps"
    out.mkdir(parents=True, exist_ok=True)
    for level in LEVELS:
        image = render(level)
        image.save(out / f"{level.key}.png", optimize=True)
        print(f"{level.key}: {(out / f'{level.key}.png').stat().st_size} B")
    (out / "levels.json").write_text(json.dumps([level.as_json() for level in LEVELS], indent=2) + "\n")


if __name__ == "__main__":
    main()
