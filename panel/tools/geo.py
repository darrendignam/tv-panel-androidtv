"""Map levels and projections shared by the base-map renderer and the catalogue.

The Android app mirrors these numbers (levels.json, written next to the base maps), so a station's
pixel on the TV is the pixel the base map was drawn for.
"""
import math
from dataclasses import dataclass

MAP_WIDTH = 960
MAP_HEIGHT = 540
EARTH_RADIUS_KM = 6371.0088
KM_PER_DEGREE = math.pi * EARTH_RADIUS_KM / 180


@dataclass(frozen=True)
class Level:
    key: str
    title: str
    latitude: float
    longitude: float
    height_km: float
    projection: str  # "local": equirectangular around the centre; "laea": Lambert azimuthal equal-area

    @property
    def pixels_per_km(self) -> float:
        return MAP_HEIGHT / self.height_km

    def project_km(self, latitude: float, longitude: float) -> tuple[float, float]:
        """East and north of the centre, in km."""
        if self.projection == "local":
            east = (longitude - self.longitude) * math.cos(math.radians(self.latitude)) * KM_PER_DEGREE
            north = (latitude - self.latitude) * KM_PER_DEGREE
            return east, north
        phi0, lam0 = math.radians(self.latitude), math.radians(self.longitude)
        phi, lam = math.radians(latitude), math.radians(longitude)
        cos_c = math.sin(phi0) * math.sin(phi) + math.cos(phi0) * math.cos(phi) * math.cos(lam - lam0)
        k = math.sqrt(2 / max(1e-9, 1 + cos_c))
        east = EARTH_RADIUS_KM * k * math.cos(phi) * math.sin(lam - lam0)
        north = EARTH_RADIUS_KM * k * (math.cos(phi0) * math.sin(phi) - math.sin(phi0) * math.cos(phi) * math.cos(lam - lam0))
        return east, north

    def pixel(self, latitude: float, longitude: float, scale: float = 1.0) -> tuple[float, float]:
        east, north = self.project_km(latitude, longitude)
        k = self.pixels_per_km * scale
        return MAP_WIDTH * scale / 2 + east * k, MAP_HEIGHT * scale / 2 - north * k

    def contains(self, latitude: float, longitude: float, margin: float = 0) -> bool:
        x, y = self.pixel(latitude, longitude)
        return margin <= x <= MAP_WIDTH - margin and margin <= y <= MAP_HEIGHT - margin

    def bounds(self, pad: float = 0.15) -> tuple[float, float, float, float]:
        """A lat/lon box that holds the map with some room, for clipping source data: south, west, north, east."""
        half_north = self.height_km / 2 * (1 + pad)
        half_east = self.height_km * MAP_WIDTH / MAP_HEIGHT / 2 * (1 + pad)
        if self.projection == "laea":
            return 25.0, -35.0, 75.0, 60.0
        dlat = half_north / KM_PER_DEGREE
        dlon = half_east / (KM_PER_DEGREE * math.cos(math.radians(self.latitude)))
        return self.latitude - dlat, self.longitude - dlon, self.latitude + dlat, self.longitude + dlon

    def as_json(self) -> dict:
        return {"key": self.key, "title": self.title, "latitude": self.latitude, "longitude": self.longitude,
                "heightKm": self.height_km, "projection": self.projection, "width": MAP_WIDTH, "height": MAP_HEIGHT}


LEVELS = [
    Level("basel-city", "Basel", 47.5585, 7.6000, 6.5, "local"),
    Level("greater-basel", "Greater Basel", 47.5300, 7.6600, 26.0, "local"),
    Level("three-countries", "Three countries", 47.4700, 7.7500, 150.0, "local"),
    Level("switzerland", "Switzerland", 46.8000, 8.2300, 245.0, "local"),
    Level("europe", "Europe", 49.0000, 13.5000, 2900.0, "laea"),
]
