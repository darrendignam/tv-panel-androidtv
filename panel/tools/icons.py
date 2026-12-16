"""Copies the weather icons and the font into the app's assets.

Icons: Meteocons by Bas Milius (MIT), the "fill" set, rendered from SVG to PNG once with Inkscape into
tools/cache/icons/png (see README). Each is cropped to its drawing, since Meteocons leave a quarter of the
tile empty, and scaled to fit 160 px: the largest the panel draws them is 64 px, on a 2x screen.
Font: Outfit (SIL Open Font License), the launcher's own, so the panel matches the Home screen.

Usage: python3 tools/icons.py
"""
import shutil
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parent / "app" / "src" / "main" / "assets"
SOURCE = HERE / "cache" / "icons" / "png"
FONT = HERE.parent.parent / "launcher" / "app" / "src" / "main" / "res" / "font" / "outfit.ttf"
FONT_LICENSE = HERE.parent.parent / "launcher" / "FONT-LICENSE-OFL.txt"
ICON_LICENSE = HERE / "cache" / "icons" / "pkg" / "package" / "LICENSE"
SIZE = 160

ICONS = [
    "clear-day", "clear-night", "partly-cloudy-day", "partly-cloudy-night", "overcast-day", "overcast-night", "cloudy",
    "fog-day", "fog-night", "drizzle", "rain", "sleet", "snow", "partly-cloudy-day-rain", "partly-cloudy-night-rain",
    "partly-cloudy-day-snow", "partly-cloudy-night-snow", "thunderstorms-rain", "snowflake",
]


def main():
    target = ASSETS / "icons"
    target.mkdir(parents=True, exist_ok=True)
    for name in ICONS:
        image = Image.open(SOURCE / f"{name}.png").convert("RGBA")
        image = image.crop(image.getbbox())
        image.thumbnail((SIZE, SIZE), Image.LANCZOS)
        image.save(target / f"{name}.png", optimize=True)
    fonts = ASSETS / "fonts"
    fonts.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(FONT, fonts / "outfit.ttf")
    shutil.copyfile(FONT_LICENSE, fonts / "OFL.txt")
    shutil.copyfile(ICON_LICENSE, target / "LICENSE")
    total = sum(f.stat().st_size for f in target.glob("*.png"))
    print(f"{len(ICONS)} icons, {total} B; font {(fonts / 'outfit.ttf').stat().st_size} B")


if __name__ == "__main__":
    main()
