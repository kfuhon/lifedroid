#!/usr/bin/env python3
"""Builds the project website into _site/: the landing page, its images and the privacy policy.

    pip install markdown && python3 site/build.py
"""
import html
import os
import re
import shutil

import markdown

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SITE = os.path.join(ROOT, "site")
OUT = os.path.join(ROOT, "_site")
IMAGES = ["home.png", "day-map.png", "calendar.png", "lifedroid-long.png"]

PAGE = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title} · LifeDroid</title>
<link rel="stylesheet" href="style.css">
<link rel="icon" type="image/png" href="favicon.png">
</head>
<body>
<main>
<p class="links"><a href="./">LifeDroid</a></p>
{body}
<footer><a href="https://github.com/kfuhon/lifedroid">GitHub</a><a href="./">Home</a></footer>
</main>
</body>
</html>
"""


def main():
    shutil.rmtree(OUT, ignore_errors=True)
    os.makedirs(os.path.join(OUT, "images"))
    for name in ("index.html", "style.css", "favicon.png"):
        shutil.copy(os.path.join(SITE, name), OUT)
    for name in IMAGES:
        shutil.copy(os.path.join(ROOT, "docs", "images", name), os.path.join(OUT, "images"))

    with open(os.path.join(ROOT, "docs", "PRIVACY.md"), encoding="utf-8") as f:
        text = f.read()
    title = re.match(r"#\s*(.+)", text).group(1)
    body = markdown.markdown(text, extensions=["tables"])
    with open(os.path.join(OUT, "privacy.html"), "w", encoding="utf-8") as f:
        f.write(PAGE.format(title=html.escape(title + " policy"), body=body))
    print("built", OUT)


if __name__ == "__main__":
    main()
