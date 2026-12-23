#!/usr/bin/env python3
"""Writes the drawn icons of android/designsystem (docs/design/README.md §4): their colours, grounds and pictures.

    python3 tools/icons/drawn_icons.py path/to/rounded

The argument is the folder of the rounded Material Symbols as SVG, `rounded/` of the npm package
`@material-symbols/svg-400` (Apache-2.0). To add an icon: a line in ICONS, a run of this, an entry in ShortcutIcon.kt and
its name in values/strings_icons.xml. The id stays for good: a shortcut on a home screen finds its picture by it.
"""

import math
import re
import sys
from pathlib import Path

RES = Path(__file__).resolve().parents[2] / "android/designsystem/src/main/res"
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n'

# The hue of each kind of thing, in degrees of OKLCH.
HUES = {
    "assistant": 262, "notes": 75, "lists": 150, "calendar": 245, "sky": 55, "reminders": 25, "time": 195,
    "automation": 300, "light": 95, "music": 350, "phone": 225,
}

# id, Material Symbol, hue.
ICONS = [line.split() for line in """
listen mic assistant
type keyboard assistant
create add_circle assistant
assistant wand_stars assistant
ideas lightbulb assistant
notes sticky_note_2 notes
note note_add notes
dictate speech_to_text notes
lists checklist lists
shopping shopping_cart lists
calendar calendar_month calendar
event calendar_add_on calendar
agenda view_agenda calendar
zmanim wb_twilight sky
candle candle sky
reminders notifications reminders
reminder notification_add reminders
alarm alarm reminders
timer hourglass_empty time
stopwatch timer time
automation bolt automation
history history automation
torch flashlight_on light
call call lists
music music_note music
play play_circle music
wifi wifi phone
bluetooth bluetooth phone
airplane flight phone
battery battery_5_bar lists
settings settings phone
home home sky
work work notes
school school calendar
synagogue synagogue calendar
book menu_book notes
moon bedtime assistant
sun sunny light
coffee local_cafe notes
food restaurant sky
medicine medication reminders
sport fitness_center time
heart favorite music
star star light
child child_care sky
pets pets notes
laundry local_laundry_service phone
car directions_car reminders
bus directions_bus lists
walk directions_walk time
place location_on reminders
navigate navigation assistant
message chat lists
mail mail reminders
camera photo_camera automation
headphones headphones automation
silent volume_off automation
quiet do_not_disturb_on reminders
lock lock time
key key light
money payments lists
gift featured_seasonal_and_gifts music
tv tv phone
web language phone
""".strip().splitlines()]

# Drawn the other way round, as Hebrew is written.
MIRRORED = {"notes", "lists", "message"}


def oklch(light, chroma, hue):
    """The colour in sRGB, with as much of [chroma] as sRGB has."""
    def rgb(c):
        a, b = c * math.cos(math.radians(hue)), c * math.sin(math.radians(hue))
        x = (light + 0.3963377774 * a + 0.2158037573 * b) ** 3
        y = (light - 0.1055613458 * a - 0.0638541728 * b) ** 3
        z = (light - 0.0894841775 * a - 1.2914855480 * b) ** 3
        return (
            4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z,
            -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z,
            -0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z,
        )

    while chroma > 0 and not all(-0.0005 <= v <= 1.0005 for v in rgb(chroma)):
        chroma -= 0.002

    def byte(v):
        v = max(0.0, v)
        return max(0, min(255, round(255 * (12.92 * v if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055))))

    return "%02X%02X%02X" % tuple(byte(v) for v in rgb(max(chroma, 0)))


def colours(name):
    """Yellow is only yellow while it is light and strong, so it has values of its own."""
    hue = HUES[name]
    light = name == "light"
    return {
        "light": "#" + (oklch(0.98, 0.05, hue) if light else oklch(0.955, 0.042, hue)),
        "deep": "#" + (oklch(0.915, 0.13, hue) if light else oklch(0.865, 0.10, hue)),
        "line": "#" + (oklch(0.38, 0.09, hue) if light else oklch(0.37, 0.12, hue)),
        "fill": "#8C" + (oklch(0.78, 0.155, hue) if light else oklch(0.66, 0.15, hue)),
    }


def path(file):
    svg = file.read_text()
    assert 'viewBox="0 -960 960 960"' in svg, file
    return "".join(re.findall(r'<path d="([^"]+)"', svg))


def write(name, text):
    file = RES / name
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(HEAD + text, encoding="utf-8")


def grounds():
    rows = ""
    for hue in HUES:
        rows += "".join(f'    <color name="icon_{hue}_{part}">{value}</color>\n' for part, value in colours(hue).items())
        write(f"drawable/ic_shortcut_ground_{hue}.xml", f"""<shape {NS}
    android:shape="rectangle">
  <gradient
      android:angle="315"
      android:endColor="@color/icon_{hue}_deep"
      android:startColor="@color/icon_{hue}_light" />
</shape>
""")
    write("values/colors_icons.xml", f"""<!--
  The drawn icons (docs/design/README.md §4): a hue for each kind of thing. The ground goes from light to deep, the
  symbol is drawn in the line's colour, and its inside is filled softly.
-->
<resources>
{rows}</resources>
""")


def icon(name, symbol, hue, symbols):
    """The filled form of [symbol] under its outline, in the middle of the 108 by 108 of an adaptive icon."""
    line = path(symbols / f"{symbol}.svg")
    filled = symbols / f"{symbol}-fill.svg"
    fill = path(filled) if filled.exists() else line
    layers = [("line", line)] if fill == line else [("fill", fill), ("line", line)]
    scale, move = ("-0.045", "75.6") if name in MIRRORED else ("0.045", "32.4")
    paths = "".join(f"""    <path
        android:fillColor="@color/icon_{hue}_{part}"
        android:pathData="{data}" />
""" for part, data in layers)
    write(f"drawable/ic_shortcut_{name}_foreground.xml", f"""<!-- "{symbol}" of Material Symbols Rounded, its filled form under its outline. -->
<vector {NS}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
  <group
      android:scaleX="{scale}"
      android:scaleY="0.045"
      android:translateX="{move}"
      android:translateY="75.6">
{paths}  </group>
</vector>
""")
    write(f"mipmap-anydpi/ic_shortcut_{name}.xml", f"""<adaptive-icon {NS}>
    <background android:drawable="@drawable/ic_shortcut_ground_{hue}" />
    <foreground android:drawable="@drawable/ic_shortcut_{name}_foreground" />
    <monochrome android:drawable="@drawable/ic_shortcut_{name}_foreground" />
</adaptive-icon>
""")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    grounds()
    for row in ICONS:
        icon(*row, Path(sys.argv[1]))
    print(f"{len(ICONS)} icons in {RES}")
