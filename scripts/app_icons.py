#!/usr/bin/env python3
"""The two apps' icons, drawn from one definition.

Maid on Demand: a white house with a sparkle on brand green (a clean home).
MoD Partner:    the same house in green on white, with a tick badge, so both can sit on one phone.

The shapes live once, below, on Android's 108 x 108 adaptive-icon canvas (the middle 66 is always visible).
From them this writes, for each app:
  - Android adaptive icon layers as vector drawables: background, foreground and a monochrome layer for
    Android 13+ themed icons, plus the launcher XML that uses all three;
  - the same icon as PNGs for every mipmap density (min SDK 26 always uses the adaptive icon; the PNGs keep
    tools and older launchers that read them in step);
  - the iOS 1024 x 1024 app icon.

Usage (from the project root; needs Python 3 with Pillow):
  python3 scripts/app_icons.py --preview <folder>   # writes side-by-side previews only
  python3 scripts/app_icons.py --write              # writes the icons into both apps
Colours follow designsystem Palette (Leaf, Mint); change them there and here together.
"""
import argparse
import os
import re

from PIL import Image, ImageDraw

LEAF = "#0D8F4F"   # Palette.Leaf, the brand
WHITE = "#FFFFFF"

# --- The shapes, in 108 x 108 canvas units ------------------------------------------------------------------
STROKE = 6.0
ROOF = "M33,52 L54,34 L75,52"
WALLS = "M39,48 L39,67 Q39,73 45,73 L63,73 Q69,73 69,67 L69,48"
SPARKLE = "M54,50 Q55.2,59 63,60.5 Q55.2,62 54,71 Q52.8,62 45,60.5 Q52.8,59 54,50 Z"
BADGE_CENTRE, BADGE_RADIUS, BADGE_RING = (70.0, 70.0), 10.0, 3.0
TICK = "M65.2,70.4 L68.6,73.6 L74.8,66.8"
TICK_STROKE = 3.2

APPS = {
    # name: (Android module, iOS app folder, background, mark colour, sparkle?, badge?)
    "customer": ("androidApp", "iosApp", LEAF, WHITE, True, False),
    "partner": ("partnerAndroidApp", "partnerIosApp", WHITE, LEAF, False, True),
}
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
IOS_CROP = (15.0, 93.0)  # the part of the canvas an iOS icon shows, edge to edge
# Android launchers show more of the canvas than the 66-unit safe zone and often scale the icon up, so the mark
# is drawn smaller there to sit like other apps' icons. iOS shows IOS_CROP edge to edge and needs no scaling.
ANDROID_MARK_SCALE = 0.84
ANDROID_CROP = (18.0, 90.0)  # what a round launcher mask typically shows


# --- Path sampling (M, L, Q, Z are all the shapes use) ---------------------------------------------------------
def sample(path, steps=24):
    """The path as lists of points, one list per subpath."""
    tokens = re.findall(r"[MLQZ]|-?\d+(?:\.\d+)?", path)
    shapes, points, i = [], [], 0
    while i < len(tokens):
        command = tokens[i]
        i += 1
        if command == "M":
            if points:
                shapes.append(points)
            points = [(float(tokens[i]), float(tokens[i + 1]))]
            i += 2
        elif command == "L":
            points.append((float(tokens[i]), float(tokens[i + 1])))
            i += 2
        elif command == "Q":
            (x0, y0) = points[-1]
            cx, cy, x1, y1 = (float(t) for t in tokens[i:i + 4])
            i += 4
            for s in range(1, steps + 1):
                t = s / steps
                points.append(((1 - t) ** 2 * x0 + 2 * (1 - t) * t * cx + t * t * x1,
                               (1 - t) ** 2 * y0 + 2 * (1 - t) * t * cy + t * t * y1))
        elif command == "Z":
            points.append(points[0])
    if points:
        shapes.append(points)
    return shapes


# --- Raster -------------------------------------------------------------------------------------------------
SUPERSAMPLE = 4


def raster(app, size, crop=(0.0, 108.0), round_mask=False, mark_scale=1.0):
    """The icon at size x size pixels, showing the canvas between crop[0] and crop[1], the mark scaled about the centre."""
    _, _, background, mark, sparkle, badge = APPS[app]
    big = size * SUPERSAMPLE
    scale = big / (crop[1] - crop[0])

    def px(point):
        x, y = (54 + (c - 54) * mark_scale for c in point)
        return ((x - crop[0]) * scale, (y - crop[0]) * scale)

    image = Image.new("RGBA", (big, big), background)
    draw = ImageDraw.Draw(image)

    def stroke(path, width, colour):
        # Each segment as a filled band, and a disc at every point: round caps and joins, with no seams.
        r = width * mark_scale * scale / 2
        for points in sample(path):
            pts = [px(p) for p in points]
            for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
                length = ((x1 - x0) ** 2 + (y1 - y0) ** 2) ** 0.5 or 1.0
                nx, ny = -(y1 - y0) / length * r, (x1 - x0) / length * r
                draw.polygon([(x0 + nx, y0 + ny), (x1 + nx, y1 + ny), (x1 - nx, y1 - ny), (x0 - nx, y0 - ny)],
                             fill=colour)
            for x, y in pts:
                draw.ellipse((x - r, y - r, x + r, y + r), fill=colour)

    stroke(ROOF, STROKE, mark)
    stroke(WALLS, STROKE, mark)
    if sparkle:
        for points in sample(SPARKLE):
            draw.polygon([px(p) for p in points], fill=mark)
    if badge:
        cx, cy = px(BADGE_CENTRE)
        outer = (BADGE_RADIUS + BADGE_RING) * mark_scale * scale
        inner = BADGE_RADIUS * mark_scale * scale
        draw.ellipse((cx - outer, cy - outer, cx + outer, cy + outer), fill=background)
        draw.ellipse((cx - inner, cy - inner, cx + inner, cy + inner), fill=mark)
        stroke(TICK, TICK_STROKE, background)

    image = image.resize((size, size), Image.LANCZOS)
    if round_mask:
        mask = Image.new("L", (big, big), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, big - 1, big - 1), fill=255)
        image.putalpha(mask.resize((size, size), Image.LANCZOS))
    return image


# --- Android vector drawables -------------------------------------------------------------------------------
def vector(body, mark_scale=None):
    if mark_scale is not None:
        body = (f'    <group\n        android:pivotX="54"\n        android:pivotY="54"\n'
                f'        android:scaleX="{mark_scale}"\n        android:scaleY="{mark_scale}">\n'
                + "".join("    " + line + "\n" for line in body.splitlines()) + "    </group>\n")
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- Generated by scripts/app_icons.py: edit the shapes there, not here. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
            f"{body}</vector>\n")


def stroke_path(path, width, colour):
    return (f'    <path\n        android:pathData="{path}"\n        android:strokeColor="{colour}"\n'
            f'        android:strokeWidth="{width}"\n        android:strokeLineCap="round"\n'
            '        android:strokeLineJoin="round" />\n')


def fill_path(path, colour):
    return f'    <path\n        android:pathData="{path}"\n        android:fillColor="{colour}" />\n'


def circle(radius_extra=0.0):
    cx, cy = BADGE_CENTRE
    r = BADGE_RADIUS + radius_extra
    return f"M{cx - r:g},{cy:g} A{r:g},{r:g} 0 1,1 {cx + r:g},{cy:g} A{r:g},{r:g} 0 1,1 {cx - r:g},{cy:g} Z"


def foreground(app, monochrome=False):
    _, _, background, mark, sparkle, badge = APPS[app]
    ink = "#000000" if monochrome else mark
    body = stroke_path(ROOF, STROKE, ink) + stroke_path(WALLS, STROKE, ink)
    if sparkle:
        body += fill_path(SPARKLE, ink)
    if badge:
        if monochrome:  # one colour: a ring with the tick inside reads the same
            body += stroke_path(circle(-1.0), 2.4, ink) + stroke_path(TICK, TICK_STROKE, ink)
        else:
            body += (fill_path(circle(BADGE_RING), background) + fill_path(circle(), mark)
                     + stroke_path(TICK, TICK_STROKE, background))
    return vector(body, ANDROID_MARK_SCALE)


def background_layer(app):
    return vector(fill_path("M0,0h108v108h-108z", APPS[app][2]))


LAUNCHER = ('<?xml version="1.0" encoding="utf-8"?>\n'
            "<!-- Generated by scripts/app_icons.py. -->\n"
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@drawable/ic_launcher_background" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            "</adaptive-icon>\n")


def write_text(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write(text)


def write(root):
    for app, (module, ios, *_rest) in APPS.items():
        res = os.path.join(root, module, "src/main/res")
        write_text(os.path.join(res, "drawable/ic_launcher_background.xml"), background_layer(app))
        write_text(os.path.join(res, "drawable-v24/ic_launcher_foreground.xml"), foreground(app))
        write_text(os.path.join(res, "drawable/ic_launcher_monochrome.xml"), foreground(app, monochrome=True))
        for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
            write_text(os.path.join(res, "mipmap-anydpi-v26", name), LAUNCHER)
        for density, size in DENSITIES.items():
            folder = os.path.join(res, f"mipmap-{density}")
            os.makedirs(folder, exist_ok=True)
            raster(app, size, ANDROID_CROP, mark_scale=ANDROID_MARK_SCALE).save(os.path.join(folder, "ic_launcher.png"))
            raster(app, size, ANDROID_CROP, round_mask=True, mark_scale=ANDROID_MARK_SCALE).save(
                os.path.join(folder, "ic_launcher_round.png"))
        icon = raster(app, 1024, crop=IOS_CROP).convert("RGB")  # App Store icons have no transparency
        icon.save(os.path.join(root, ios, "iosApp/Assets.xcassets/AppIcon.appiconset/app-icon-1024.png"))
        print(f"{app}: wrote {module} and {ios}")


def preview(folder):
    """Both icons side by side: iOS square, Android circle, and small sizes, on a light and a dark wallpaper."""
    os.makedirs(folder, exist_ok=True)
    for wallpaper, name in (("#E9ECEF", "light"), ("#1C1F23", "dark")):
        sheet = Image.new("RGB", (1160, 420), wallpaper)
        x = 40
        for app in APPS:
            ios = raster(app, 300, crop=IOS_CROP)
            mask = Image.new("L", (300, 300), 0)
            ImageDraw.Draw(mask).rounded_rectangle((0, 0, 299, 299), radius=68, fill=255)
            sheet.paste(ios, (x, 60), mask)
            android = raster(app, 220, ANDROID_CROP, round_mask=True, mark_scale=ANDROID_MARK_SCALE)
            sheet.paste(android, (x + 330, 100), android)
            small = raster(app, 48, ANDROID_CROP, round_mask=True, mark_scale=ANDROID_MARK_SCALE)
            sheet.paste(small, (x + 330 + 86, 350), small)
            x += 560
        sheet.save(os.path.join(folder, f"icons-{name}.png"))
    print(f"previews in {folder}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--preview", metavar="FOLDER")
    group.add_argument("--write", action="store_true")
    args = parser.parse_args()
    project = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    if args.preview:
        preview(args.preview)
    else:
        write(project)
