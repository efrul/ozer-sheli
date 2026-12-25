#!/usr/bin/env python3
"""Writes the icons of the phone's home screen, in android/designsystem (docs/design/README.md §4): their colours and
their pictures.

    python3 tools/icons/drawn_icons.py path/to/svg-400/rounded path/to/svg-600/rounded

The arguments are the folders `rounded/` of the npm packages `@material-symbols/svg-400` and `@material-symbols/svg-600`
(Apache-2.0): the rounded Material Symbols as SVG, in two weights. To add an icon: a line in ICONS, a run of this, an
entry in ShortcutIcon.kt and its name in values/strings_icons.xml. The id stays for good: a shortcut on a home screen
finds its picture by it.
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


def linear(light, chroma, hue):
    """The linear sRGB of a colour of OKLCH."""
    a, b = chroma * math.cos(math.radians(hue)), chroma * math.sin(math.radians(hue))
    x = (light + 0.3963377774 * a + 0.2158037573 * b) ** 3
    y = (light - 0.1055613458 * a - 0.0638541728 * b) ** 3
    z = (light - 0.0894841775 * a - 1.2914855480 * b) ** 3
    return (
        4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z,
        -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z,
        -0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z,
    )


def tone(tone, chroma, hue):
    """The colour whose tone (L* of CIELAB, as in Material 3) is [tone], with as much of [chroma] as sRGB has there."""
    luminance = ((tone + 16) / 116) ** 3
    while True:
        low, high = 0.0, 1.0
        for _ in range(40):
            middle = (low + high) / 2
            red, green, blue = linear(middle, chroma, hue)
            if 0.2126 * red + 0.7152 * green + 0.0722 * blue < luminance:
                low = middle
            else:
                high = middle
        colour = linear(high, chroma, hue)
        if chroma <= 0 or all(-0.0005 <= v <= 1.0005 for v in colour):
            break
        chroma = max(0, chroma - 0.002)

    def byte(v):
        v = max(0.0, v)
        return max(0, min(255, round(255 * (12.92 * v if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055))))

    return "#%02X%02X%02X" % tuple(byte(v) for v in colour)


def colours(name):
    """
    The "fixed" roles of Material 3, which are the same in light and in dark: a container of tone 90 and what is on it,
    of tone 30. Turquoise looks stronger than the others, so it has less colour.
    """
    return {"container": tone(90, 0.06 if name == "time" else 0.08, HUES[name]), "content": tone(30, 0.12, HUES[name])}


def path(file):
    svg = file.read_text()
    assert 'viewBox="0 -960 960 960"' in svg, file
    return "".join(re.findall(r'<path d="([^"]+)"', svg))


def write(name, text):
    file = RES / name
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(HEAD + text, encoding="utf-8")


def palette():
    rows = "".join(
        f'    <color name="icon_{hue}_{role}">{value}</color>\n' for hue in HUES for role, value in colours(hue).items()
    )
    write("values/colors_icons.xml", f"""<!--
  The icons of the phone's home screen (docs/design/README.md §4): a hue for each kind of thing, in two tones. The
  container is one flat colour, and the symbol on it is drawn in the content's.
-->
<resources>
{rows}</resources>
""")


def icon(name, symbol, hue, regular, bold):
    """
    The filled form of [symbol], in the middle of the 108 by 108 of an adaptive icon: 39 of the 72 that are seen, as an
    icon of 24dp is in the circle of 44dp of a shortcut. A symbol made of lines alone has no filled form, so it is taken
    in the heavier weight, to be as strong as the others.
    """
    line, filled = regular / f"{symbol}.svg", regular / f"{symbol}-fill.svg"
    has_fill = filled.exists() and path(filled) != path(line)
    data = path(filled) if has_fill else path(bold / f"{symbol}.svg")
    scale, move = ("-0.040625", "73.5") if name in MIRRORED else ("0.040625", "34.5")
    write(f"drawable/ic_shortcut_{name}_foreground.xml", f"""<!-- "{symbol}" of Material Symbols Rounded, {"filled" if has_fill else "weight 600"}. -->
<vector {NS}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
  <group
      android:scaleX="{scale}"
      android:scaleY="0.040625"
      android:translateX="{move}"
      android:translateY="73.5">
    <path
        android:fillColor="@color/icon_{hue}_content"
        android:pathData="{data}" />
  </group>
</vector>
""")
    write(f"mipmap-anydpi/ic_shortcut_{name}.xml", f"""<adaptive-icon {NS}>
    <background android:drawable="@color/icon_{hue}_container" />
    <foreground android:drawable="@drawable/ic_shortcut_{name}_foreground" />
    <monochrome android:drawable="@drawable/ic_shortcut_{name}_foreground" />
</adaptive-icon>
""")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    palette()
    for row in ICONS:
        icon(*row, Path(sys.argv[1]), Path(sys.argv[2]))
    print(f"{len(ICONS)} icons in {RES}")
