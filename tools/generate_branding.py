#!/usr/bin/env python3
"""Generate branding derivatives without modifying the supplied root PNG originals.

Requires Pillow: python3 -m pip install Pillow
Run from any directory: python3 tools/generate_branding.py
"""
from pathlib import Path

from PIL import Image, ImageOps

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
STORE = ROOT / "fastlane/metadata/android/en-US/images"
DOCS = ROOT / "docs/images"


def on_white(image):
    image = image.convert("RGBA")
    background = Image.new("RGBA", image.size, "white")
    return Image.alpha_composite(background, image).convert("RGB")


def main():
    # Read-only inputs. Never save to either of these source paths.
    with Image.open(ROOT / "lifedroid.png") as image:
        square = on_white(image)
    with Image.open(ROOT / "lifedroid_long.png") as image:
        long = on_white(image)

    # Keep the line artwork as alpha on a separate white adaptive background.
    # The 88dp source footprint leaves the bird inside the 66dp safe circle.
    alpha = ImageOps.invert(square.convert("L")).point(lambda value: value if value >= 32 else 0)
    bird = Image.new("RGBA", square.size, (0, 0, 0, 0))
    bird.putalpha(alpha)
    for density, scale in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
        size = round(108 * scale)
        foreground = Image.new("RGBA", (size, size))
        resized = ImageOps.contain(bird, (round(88 * scale), round(88 * scale)), Image.Resampling.LANCZOS)
        foreground.alpha_composite(resized, ((size - resized.width) // 2, (size - resized.height) // 2))
        destination = RES / f"mipmap-{density}"
        destination.mkdir(parents=True, exist_ok=True)
        foreground.save(destination / "ic_launcher_foreground.png")

    STORE.mkdir(parents=True, exist_ok=True)
    square.resize((512, 512), Image.Resampling.LANCZOS).save(STORE / "icon.png")
    feature = Image.new("RGB", (1024, 500), "white")
    banner = ImageOps.contain(long, (880, 380), Image.Resampling.LANCZOS)
    feature.paste(banner, ((1024 - banner.width) // 2, (500 - banner.height) // 2))
    feature.save(STORE / "featureGraphic.png")

    DOCS.mkdir(parents=True, exist_ok=True)
    ImageOps.contain(long, (1400, 1400), Image.Resampling.LANCZOS).save(DOCS / "lifedroid-long.png")
    square.resize((512, 512), Image.Resampling.LANCZOS).save(DOCS / "lifedroid.png")
    square.resize((180, 180), Image.Resampling.LANCZOS).save(ROOT / "site/favicon.png")
    print("Generated launcher, store, documentation, and favicon assets; originals unchanged.")


if __name__ == "__main__":
    main()
