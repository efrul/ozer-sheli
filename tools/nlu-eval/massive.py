#!/usr/bin/env python3
"""MASSIVE he-IL, mapped to this project's tools, as a separate test (docs/nlu/evaluation.md §2, roadmap 0.3 item 7).

MASSIVE (Amazon, CC BY 4.0) is a set of assistant requests in 51 languages, localized from SLURP (CC BY 4.0). This
script reads the Hebrew file of release 1.1 (amazon-massive-dataset-1.1.tar.gz, 1.1/data/he-IL.jsonl), keeps the test
partition, maps its 60 intents to our tools, and writes nlu-data/benchmark/massive/massive-he-test.jsonl.

What we have no tool for and must not run (weather, news, email, smart home, jokes…) is out of scope (`"tool": null`).
Intents that one of our tools could plausibly take, but that are not ours, are left out (turning off the room lights
is not the torch; "next train" needs a stop; a radio station needs a radio), and so are the few we cannot tell apart
from the text, and the time in another city. A podcast or an audiobook is music.play: a player can play it.

    python3 -I tools/nlu-eval/massive.py <path to he-IL.jsonl> [out.jsonl]
"""
import json
import re
import sys
from collections import Counter

OUT_OF_SCOPE = {
    "weather_query", "news_query", "general_quirky", "general_joke", "general_greet", "email_query",
    "email_sendemail", "social_post", "social_query", "cooking_recipe", "cooking_query", "play_game",
    "recommendation_events", "recommendation_locations",
    "recommendation_movies", "qa_currency", "qa_stock", "music_likeness", "music_dislikeness", "takeaway_query",
    "takeaway_order", "transport_ticket", "transport_taxi", "transport_traffic", "iot_coffee", "iot_cleaning",
    "iot_wemo_on", "iot_wemo_off", "iot_hue_lightchange",
}

REMIND = re.compile(r"תזכ|להזכיר|הזכר")


def calendar_set(text):
    return "reminders.create" if REMIND.search(text) else "calendar.add"


def calendar_query(text):
    return "reminders.list" if REMIND.search(text) else "calendar.events"


def calendar_remove(text):
    return "reminders.cancel" if REMIND.search(text) else None


def datetime_query(text):
    if re.search(r"השעה (?:הנוכחית |עכשיו )?ב(?!דיוק|בקשה)\S", text):
        return None  # the time in another city: there is no world clock here
    if "שעה" in text:
        return "time.now"
    return "date.today" if re.search(r"תאריך|איזה יום|באיזה יום", text) else None


def play_music(text):
    """A bare "play some music" resumes what was playing; a song, an artist or a style is music.play."""
    generic = len(text.split()) <= 3 and re.search(r"מוזיקה|שירים|משהו", text)
    return "media.control" if generic else "music.play"


def alarm_query(text):
    return "alarm.next" if re.search(r"מתי|לאיזו שעה|לאיזה שעה|הבא", text) else "alarms.show"


def contact(text):
    return "contacts.number" if re.search(r"מספר|טלפון", text) else None


# MASSIVE intent -> tool here (a function decides by the text; None leaves the line out), and expected params.
INTENTS = {
    "alarm_set": ("alarm.set", None),
    "alarm_query": (alarm_query, None),
    "audio_volume_up": ("volume.adjust", {"direction": "up"}),
    "audio_volume_down": ("volume.adjust", {"direction": "down"}),
    "audio_volume_mute": ("volume.mute", None),
    "calendar_set": (calendar_set, None),
    "calendar_query": (calendar_query, None),
    "calendar_remove": (calendar_remove, None),
    "datetime_query": (datetime_query, None),
    "lists_createoradd": ("lists.add", None),
    "lists_query": ("lists.show", None),
    "lists_remove": ("lists.remove", None),
    "play_music": (play_music, None),
    "play_podcasts": ("music.play", None),
    "play_audiobook": ("music.play", None),
    "music_query": ("media.now", None),
    "qa_factoid": ("web.search", None),
    "qa_definition": ("web.search", None),
    "qa_maths": ("calc.evaluate", None),
    "email_querycontact": (contact, None),
}


def main(source: str, out: str) -> None:
    lines, skipped = [], Counter()
    for row in open(source, encoding="utf-8"):
        r = json.loads(row)
        if r["partition"] != "test":
            continue
        intent, text = r["intent"], r["utt"].strip()
        if intent in OUT_OF_SCOPE:
            lines.append({"id": f"massive-{r['id']}", "text": text, "tool": None, "tags": ["out-of-scope"]})
            continue
        if intent not in INTENTS:
            skipped[intent] += 1
            continue
        tool, params = INTENTS[intent]
        tool = tool(text) if callable(tool) else tool
        if tool is None:
            skipped[intent] += 1
            continue
        line = {"id": f"massive-{r['id']}", "text": text, "tool": tool}
        if params:
            line["params"] = params
        line["tags"] = []
        lines.append(line)
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        for line in lines:
            f.write(json.dumps(line, ensure_ascii=False) + "\n")
    print(f"{len(lines)} lines to {out}; left out: {dict(skipped)}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "nlu-data/benchmark/massive/massive-he-test.jsonl")
