#!/usr/bin/env python3
"""Renders the illustrations used in the README.

The map uses OpenStreetMap tiles and routes from the public OSRM
servers along real roads, so rendering it needs network access.
Each image is built as an HTML page and rendered to PNG with headless Chrome:

    python3 docs/images/render.py
"""
import html
import math
import os
import random
import subprocess
import tempfile

OUT = os.path.dirname(os.path.abspath(__file__))
CHROME = os.environ.get("CHROME", "google-chrome")
FONT = "Inter, Roboto, 'Helvetica Neue', Arial, sans-serif"
MONO = "'JetBrains Mono', 'DejaVu Sans Mono', monospace"

BASE_CSS = f"""
* {{ box-sizing: border-box; }}
body {{ margin: 0; font-family: {FONT}; color: #1c1d21; background: #fff; }}
"""


def render(name, body, width, height, css="", scale=2):
    page = f"<!doctype html><meta charset=utf-8><style>{BASE_CSS}{css}</style><body>{body}</body>"
    with tempfile.NamedTemporaryFile("w", suffix=".html", delete=False, encoding="utf-8") as f:
        f.write(page)
        path = f.name
    out = os.path.join(OUT, name)
    subprocess.run(
        [CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", f"--force-device-scale-factor={scale}",
         f"--window-size={width},{height}", f"--screenshot={out}", "file://" + path],
        check=True, capture_output=True,
    )
    os.unlink(path)
    print("wrote", out)


# ---------------------------------------------------------------------------------------------
# One day of raw location fixes on an OpenStreetMap map
# ---------------------------------------------------------------------------------------------

UA = {"User-Agent": "LifeDroid-docs-render/1.0"}
ZOOM = 16
# Stops of the day (lat, lon). Generic spots in Tokyo, unlabeled on purpose.
HOME, OFFICE, LUNCH, GYM, SHOP = (35.6512, 139.6772), (35.6585, 139.7020), (35.6603, 139.6996), (35.6548, 139.6985), (35.6489, 139.6801)
# (from, to, profile, start, end). The "precise" preset: a fix every minute while moving.
TRIPS = [
    (HOME, OFFICE, "car", "08:05", "08:35"),
    (OFFICE, LUNCH, "foot", "12:10", "12:16"),
    (LUNCH, OFFICE, "foot", "12:54", "13:00"),
    (OFFICE, GYM, "car", "18:31", "18:47"),
    (GYM, SHOP, "car", "20:08", "20:15"),
    (SHOP, HOME, "car", "20:37", "20:45"),
]
MOVING_S, STATIONARY_S, QUIET_S = 60, 360, 180


def fetch(url):
    import urllib.request
    with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=30) as r:
        return r.read()


def route(a, b, profile):
    import json
    base = {"car": "https://router.project-osrm.org/route/v1/driving/",
            "foot": "https://routing.openstreetmap.de/routed-foot/route/v1/driving/"}[profile]
    data = json.loads(fetch(f"{base}{a[1]},{a[0]};{b[1]},{b[0]}?overview=full&geometries=geojson"))
    return [(lat, lon) for lon, lat in data["routes"][0]["geometry"]["coordinates"]]


def meters(a, b):
    dy = (a[0] - b[0]) * 111_320
    dx = (a[1] - b[1]) * 111_320 * math.cos(math.radians(a[0]))
    return math.hypot(dx, dy)


def offset(p, sigma, rng):
    return (p[0] + rng.gauss(0, sigma) / 111_320, p[1] + rng.gauss(0, sigma) / (111_320 * math.cos(math.radians(p[0]))))


def secs(t):
    h, m = t.split(":")
    return int(h) * 3600 + int(m) * 60


def along(path, d):
    """The point `d` meters along a polyline."""
    for a, b in zip(path, path[1:]):
        step = meters(a, b)
        if d <= step and step > 0:
            f = d / step
            return (a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f)
        d -= step
    return path[-1]


def trace(rng):
    """Fixes (time s, lat, lon, accuracy m) of one day, as the precise preset would record them."""
    fixes = []
    places = [HOME] + [t[1] for t in TRIPS]
    stays = [(0, secs(TRIPS[0][3]))] + [(secs(TRIPS[i][4]), secs(TRIPS[i + 1][3]) if i + 1 < len(TRIPS) else 86_400) for i in range(len(TRIPS))]
    for place, (start, end) in zip(places, stays):
        t = start
        indoor_sigma = rng.uniform(8, 18)
        while t < end:
            acc = rng.choice([rng.uniform(10, 25), rng.uniform(25, 60)])
            fixes.append((t, *offset(place, indoor_sigma if acc < 40 else acc * 0.6, rng), acc))
            t += (MOVING_S if t - start < QUIET_S else STATIONARY_S) + rng.uniform(-3, 4)
    for a, b, profile, start, end in TRIPS:
        path = route(a, b, profile)
        length = sum(meters(p, q) for p, q in zip(path, path[1:]))
        t0, t1 = secs(start), secs(end)
        # Traffic lights and crossings: random stops; constant speed in between.
        stops = sorted((rng.uniform(0.05, 0.95), rng.uniform(15, 75)) for _ in range(int((t1 - t0) / 150)))
        moving = (t1 - t0) - sum(d for _, d in stops)
        t = t0 + rng.uniform(5, 40)
        while t < t1:
            elapsed, frac, clock = t - t0, 0.0, 0.0
            # Walk the timeline: moving segments and stops.
            remaining = elapsed
            prev = 0.0
            for f, d in stops + [(1.0, 0)]:
                seg = (f - prev) * moving
                if remaining <= seg:
                    frac = prev + remaining / moving
                    break
                remaining -= seg
                if remaining <= d:
                    frac = f
                    break
                remaining -= d
                prev = f
            else:
                frac = 1.0
            acc = rng.uniform(3, 9) if profile == "car" else rng.uniform(4, 14)
            fixes.append((t, *offset(along(path, min(frac, 1.0) * length), acc * 0.5, rng), acc))
            t += MOVING_S + rng.uniform(-2, 3)
    return sorted(fixes)


def to_pixel(lat, lon, zoom=ZOOM):
    n = 256 * 2 ** zoom
    x = (lon + 180) / 360 * n
    y = (1 - math.log(math.tan(math.radians(lat)) + 1 / math.cos(math.radians(lat))) / math.pi) / 2 * n
    return x, y


def time_color(t):
    """Night blue → morning teal → midday amber → evening red → night violet."""
    stops = [(0, (62, 99, 221)), (8 * 3600, (18, 165, 148)), (13 * 3600, (226, 163, 54)), (19 * 3600, (229, 72, 77)), (86_400, (142, 78, 198))]
    for (ta, ca), (tb, cb) in zip(stops, stops[1:]):
        if t <= tb:
            f = (t - ta) / (tb - ta)
            return "#%02x%02x%02x" % tuple(round(x + (y - x) * f) for x, y in zip(ca, cb))
    return "#8e4ec6"


def map_image():
    import base64
    rng = random.Random(23)
    fixes = trace(rng)
    pts = [to_pixel(lat, lon) for _, lat, lon, _ in fixes]
    pad = 90
    x0, y0 = min(p[0] for p in pts) - pad, min(p[1] for p in pts) - pad
    x1, y1 = max(p[0] for p in pts) + pad, max(p[1] for p in pts) + pad
    w, h = int(x1 - x0), int(y1 - y0)

    tiles = ""
    for tx in range(int(x0 // 256), int(x1 // 256) + 1):
        for ty in range(int(y0 // 256), int(y1 // 256) + 1):
            png = base64.b64encode(fetch(f"https://tile.openstreetmap.org/{ZOOM}/{tx}/{ty}.png")).decode()
            tiles += f'<img src="data:image/png;base64,{png}" style="left:{tx * 256 - x0:.0f}px;top:{ty * 256 - y0:.0f}px">'

    svg = [f'<svg width="{w}" height="{h}">']
    line = " ".join(f"{x - x0:.1f},{y - y0:.1f}" for x, y in pts)
    svg.append(f'<polyline points="{line}" fill="none" stroke="#1c1d21" stroke-opacity="0.45" stroke-width="1.5"/>')
    for (t, _, _, acc), (x, y) in zip(fixes, pts):
        r = acc / (156_543 * math.cos(math.radians(35.65)) / 2 ** ZOOM)  # meters → pixels
        c = time_color(t)
        if acc > 20:
            svg.append(f'<circle cx="{x - x0:.1f}" cy="{y - y0:.1f}" r="{r:.1f}" fill="{c}" fill-opacity="0.06" stroke="{c}" stroke-opacity="0.25"/>')
        svg.append(f'<circle cx="{x - x0:.1f}" cy="{y - y0:.1f}" r="4" fill="{c}" stroke="#fff" stroke-width="1.5"/>')
    svg.append("</svg>")

    gradient = ", ".join(f"{time_color(h * 3600)} {h / 24 * 100:.1f}%" for h in range(25))
    ticks = "".join(f'<span style="left:{hh / 24 * 100}%">{hh:02d}:00</span>' for hh in range(0, 25, 6))
    body = f"""
<div class=wrap style="width:{w + 56}px">
  <div class=head>
    <div class=title>location.jsonl · 2026-11-23 · {len(fixes)} fixes</div>
    <div class=scale><div class=grad style="background:linear-gradient(90deg, {gradient})"></div><div class=ticks>{ticks}</div></div>
  </div>
  <div class=map style="width:{w}px;height:{h}px">{tiles}{"".join(svg)}<div class=attr>© OpenStreetMap contributors</div></div>
</div>"""
    css = """
.wrap { padding: 24px 28px; }
.head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.title { font-size: 22px; font-weight: 600; font-family: """ + MONO + """; }
.scale { width: 360px; }
.grad { height: 10px; border-radius: 5px; }
.ticks { position: relative; height: 18px; font-size: 12px; color: #6F7079; }
.ticks span { position: absolute; top: 4px; transform: translateX(-50%); }
.ticks span:first-child { transform: none; } .ticks span:last-child { transform: translateX(-100%); }
.map { position: relative; overflow: hidden; border-radius: 12px; }
.map img { position: absolute; width: 256px; height: 256px; }
.map svg { position: absolute; left: 0; top: 0; }
.attr { position: absolute; right: 0; bottom: 0; background: rgba(255,255,255,.85); font-size: 12px; padding: 2px 8px; color: #3a3b42; }
"""
    render("day-map.png", body, w + 56, h + 110, css, scale=1)


# ---------------------------------------------------------------------------------------------
# A week of calendar events estimated by an AI agent
# ---------------------------------------------------------------------------------------------

KINDS = {
    "sleep": ("#E4DEFC", "#4B3A99"),
    "work": ("#D5EFFF", "#0B5CAD"),
    "move": ("#EDEEF0", "#55575F"),
    "gym": ("#D6F1DF", "#1F7A4D"),
    "food": ("#FFE8D7", "#B54708"),
    "errand": ("#FFF4C9", "#8A6100"),
    "leisure": ("#FCE5F3", "#A3236E"),
}

WEEK = [
    ("Mon 23", [("00:00", "07:05", "sleep", "Sleep"), ("08:05", "08:35", "move", "Drive to work"),
                ("08:40", "12:10", "work", "Work · Northgate"), ("12:15", "12:55", "food", "Lunch · Corner Café"),
                ("13:00", "18:25", "work", "Work"), ("18:50", "20:05", "gym", "Ironworks Gym"),
                ("20:15", "20:35", "errand", "FreshMart")]),
    ("Tue 24", [("00:05", "07:10", "sleep", "Sleep"), ("08:00", "08:30", "move", "Drive to work"),
                ("08:35", "12:05", "work", "Work · Northgate"), ("12:10", "12:50", "food", "Lunch · Sakura Ramen"),
                ("12:55", "18:40", "work", "Work"), ("19:10", "20:20", "food", "Dinner · Harbor Bistro"),
                ("21:00", "24:00", "leisure", "Streaming at home")]),
    ("Wed 25", [("00:00", "01:12", "leisure", "Streaming"), ("01:20", "07:05", "sleep", "Sleep (short)"), ("08:10", "08:40", "move", "Drive to work"),
                ("08:45", "12:10", "work", "Work · Northgate"), ("12:15", "12:45", "food", "Lunch · Corner Café"),
                ("12:50", "18:20", "work", "Work"), ("18:45", "19:55", "gym", "Ironworks Gym"),
                ("23:55", "24:00", "sleep", "")]),
    ("Thu 26", [("00:00", "07:15", "sleep", "Sleep"), ("09:00", "12:30", "work", "Work from home"),
                ("12:30", "13:10", "food", "Lunch at home"), ("13:10", "17:45", "work", "Work from home"),
                ("18:00", "18:40", "move", "Walk · Linden Park"), ("19:30", "21:00", "leisure", "Video call")]),
    ("Fri 27", [("00:30", "07:00", "sleep", "Sleep"), ("08:05", "08:35", "move", "Drive to work"),
                ("08:40", "12:00", "work", "Work · Northgate"), ("12:05", "12:50", "food", "Team lunch"),
                ("12:55", "17:30", "work", "Work"), ("17:50", "18:55", "gym", "Ironworks Gym"),
                ("20:00", "23:10", "food", "Drinks · Harbor Bar")]),
    ("Sat 28", [("00:30", "09:10", "sleep", "Sleep"), ("10:00", "10:50", "gym", "Run · 7.4 km"),
                ("13:30", "13:55", "move", "Drive"), ("14:00", "16:30", "errand", "Riverside Mall"),
                ("18:30", "20:45", "leisure", "Cinema"), ("23:40", "24:00", "sleep", "")]),
    ("Sun 29", [("00:00", "08:30", "sleep", "Sleep"), ("11:20", "12:00", "move", "Drive"),
                ("12:00", "17:00", "leisure", "Parents' house"), ("17:00", "17:40", "move", "Drive home"),
                ("19:00", "20:00", "food", "Dinner at home")]),
]


def calendar_image():
    hour = 26
    cols = ""
    for day, events in WEEK:
        blocks = ""
        for a, b, kind, title in events:
            ha, ma = map(int, a.split(":"))
            hb, mb = map(int, b.split(":"))
            top = (ha + ma / 60) * hour
            height = (hb + mb / 60) * hour - top
            bg, fg = KINDS[kind]
            label = "" if height < 14 else f"<b>{html.escape(title)}</b>" + (f"<span>{a}–{b}</span>" if height >= 40 else "")
            blocks += f'<div class=ev style="top:{top:.1f}px;height:{height - 2:.1f}px;background:{bg};color:{fg};border-left-color:{fg}">{label}</div>'
        cols += f'<div class=col><div class=day>{day}</div><div class=body>{blocks}</div></div>'
    hours = "".join(f'<div class=h style="top:{h * hour}px">{h:02d}:00</div>' for h in range(0, 24, 2))
    lines = "".join(f'<div class=line style="top:{h * hour}px"></div>' for h in range(0, 25, 2))
    keys = "".join(f'<span><i style="background:{bg};border-color:{fg}"></i>{k}</span>' for k, (bg, fg) in KINDS.items())
    body = f"""
<div class=wrap>
  <div class=head>
    <div><div class=title>Life log · week of 23 November</div>
    <div class=sub>Calendar events written by an AI agent from location, app usage, screen, battery and steps logs</div></div>
  </div>
  <div class=grid><div class=hours>{hours}</div><div class=cols>{lines}{cols}</div></div>
  <div class=keys>{keys}</div>
</div>"""
    css = f"""
.wrap {{ padding: 24px 28px; width: 1180px; }}
.title {{ font-size: 26px; font-weight: 700; }}
.sub {{ color: #5b5d66; font-size: 15px; margin-top: 4px; }}
.grid {{ display: flex; margin-top: 18px; }}
.hours {{ position: relative; width: 52px; margin-top: 34px; height: {24 * hour}px; }}
.h {{ position: absolute; font-size: 11px; color: #8B8D98; transform: translateY(-6px); }}
.cols {{ position: relative; flex: 1; display: flex; }}
.line {{ position: absolute; left: 0; right: 0; margin-top: 34px; border-top: 1px solid #EDEEF0; }}
.col {{ flex: 1; position: relative; }}
.day {{ height: 34px; font-weight: 700; font-size: 15px; padding-left: 6px; }}
.body {{ position: relative; height: {24 * hour}px; border-left: 1px solid #EDEEF0; }}
.ev {{ position: absolute; left: 3px; right: 3px; border-radius: 6px; border-left: 3px solid; padding: 3px 6px; font-size: 12px; line-height: 1.25; overflow: hidden; }}
.ev b {{ display: block; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }}
.ev span {{ opacity: .8; font-size: 11px; }}
.keys {{ margin-top: 14px; font-size: 13px; color: #3a3b42; }}
.keys span {{ margin-right: 16px; }}
.keys i {{ display: inline-block; width: 12px; height: 12px; border-radius: 3px; border-left: 3px solid; margin-right: 6px; vertical-align: -1px; }}
"""
    render("calendar.png", body, 1180, 24 * hour + 190, css)


if __name__ == "__main__":
    map_image()
    calendar_image()
