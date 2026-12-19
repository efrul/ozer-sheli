#!/usr/bin/env python3
"""The previous assistant's variant requests as a blind test (docs/nlu/evaluation.md §2, roadmap 0.3 item 7).

The previous assistant of the repository's owner had a generator of 2,581 requests: every person and form of a verb,
with synonyms, written by hand without seeing this project's templates. This script loads that generator from the
owner's knowledge folder (it is not part of this repository), maps its labels to this project's tools, and writes
nlu-data/benchmark/blind/old-variants.jsonl. Labels with no tool here are left out; "oos" stays out of scope.

    python3 -I tools/nlu-eval/old_variants.py <path to variants_gen.py> [out.jsonl]
"""
import importlib.util
import json
import sys
from collections import Counter

OPEN = {"פתח", "פתחי", "תפתח", "תפתחי", "תפתחו", "לפתוח"}
SHABBAT_IN = ("כניסת", "נכנסת", "נרות")


def camera(text):
    """"תפתח את המצלמה" opens the camera app (apps.open, as in the main benchmark); the rest take a photo."""
    return "apps.open" if OPEN & set(text.split()) else "camera.photo"


def shabbat(text):
    """Both times are zmanim.shabbat ("זמני שבת"); only one of them is zmanim.get ("מתי נכנסת שבת")."""
    return "zmanim.shabbat" if "זמני" in text else "zmanim.get"


def zmanim(text):
    """"זמני היום" is all of the day's times (zmanim.day, from 2026-12-19); one time alone is zmanim.get."""
    return "zmanim.day" if "זמני היום" in text else "zmanim.get"


def shabbat_params(text):
    if "זמני" in text:
        return None
    return {"which": "candle_lighting" if any(w in text for w in SHABBAT_IN) else "havdalah"}


# Old label -> tool here, and the params expected. A function decides by the text where one label covers two tools.
LABELS = {
    "flashlight_on": ("torch.set", {"state": "on"}),
    "flashlight_off": ("torch.set", {"state": "off"}),
    "alarm_set": ("alarm.set", None),
    "timer": ("timer.set", None),
    "stopwatch": ("stopwatch.start", None),
    "reminder_add": ("reminders.create", None),
    "call": ("phone.call", None),
    "sms": ("sms.compose", None),
    "navigate": (lambda text: "navigate.home" if "הביתה" in text else "navigate.to", None),
    "app_open": ("apps.open", None),
    "volume_up": ("volume.adjust", {"direction": "up"}),
    "volume_down": ("volume.adjust", {"direction": "down"}),
    "brightness": ("brightness.set", None),
    "note_add": ("notes.create", None),
    "note_delete": ("notes.delete", None),
    "shop_add": ("lists.add", None),
    "shop_show": ("lists.show", None),
    "music_play": ("media.control", None),
    "music_pause": ("media.control", None),
    "music_next": ("media.control", None),
    "reminders_list": ("reminders.list", None),
    "notes_list": ("notes.search", None),
    "alarms_show": ("alarms.show", None),
    "messages_read": ("notifications.read", None),
    "camera": (camera, None),
    "selfie": ("camera.selfie", None),
    "silent": ("ringer.set", None),
    "vibrate": ("ringer.set", None),
    "wifi": ("setting.switch", {"setting": "wifi"}),
    "bluetooth": ("setting.switch", {"setting": "bluetooth"}),
    "calc": ("calc.evaluate", None),
    "battery": ("battery.status", None),
    "time": ("time.now", None),
    "date": ("date.today", None),
    "hebdate": ("hebcal.today", None),
    "zmanim": (zmanim, None),
    "shabbat": (shabbat, shabbat_params),
    "agenda": ("calendar.events", None),
    "calls_log": ("calls.last", None),
    "where_am_i": ("location.here", None),
    "contact_number": ("contacts.number", None),
    "record": ("recorder.start", None),
    "oos": (None, None),
}


# The verb form in the old id -> this benchmark's tags (nlu-data/benchmark/README.md).
FORM_TAGS = {
    "impm": ["masc"],
    "impf": ["fem"],
    "futm": ["masc"],
    "futf": ["fem"],
    "futpl": ["plural"],
    "inf": ["infinitive", "polite"],
    "plain": ["short"],
}


def main(generator: str, out: str) -> None:
    spec = importlib.util.spec_from_file_location("old_variants_gen", generator)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    lines, skipped = [], Counter()
    for row_id, part, label, text in module.rows():
        first = label.split("|")[0]
        if first not in LABELS:
            skipped[label] += 1
            continue
        tool, params = LABELS[first]
        tool = tool(text) if callable(tool) else tool
        params = params(text) if callable(params) else params
        line = {"id": "old-" + row_id, "text": text, "tool": tool}
        if params:
            line["params"] = params
        form = row_id.split("-")[-2] if row_id.count("-") >= 3 else "plain"
        line["tags"] = FORM_TAGS.get(form, []) + (["out-of-scope"] if tool is None else [])
        lines.append(line)
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        for line in lines:
            f.write(json.dumps(line, ensure_ascii=False) + "\n")
    print(f"{len(lines)} lines to {out}; left out: {dict(skipped)}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "nlu-data/benchmark/blind/old-variants.jsonl")
