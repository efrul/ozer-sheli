#!/usr/bin/env python3
"""MASSIVE he-IL, mapped to this project's tools, as a separate test (docs/nlu/evaluation.md §2, roadmap 0.3 item 7).

MASSIVE (Amazon, CC BY 4.0) is a set of assistant requests in 51 languages, localized from SLURP (CC BY 4.0). This
script reads the Hebrew file of release 1.1 (amazon-massive-dataset-1.1.tar.gz, 1.1/data/he-IL.jsonl), keeps the test
partition, maps its 60 intents to our tools, and writes nlu-data/benchmark/massive/massive-he-test.jsonl.

What we have no tool for and must not run (email, smart home, jokes…) is out of scope (`"tool": null`). Weather, news
and currency rates have tools since #113 (web.weather, web.news, web.rates), which answer that there is no internet and
offer a web search.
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
    "general_quirky", "general_joke", "general_greet", "email_query",
    "email_sendemail", "social_post", "social_query", "cooking_recipe", "cooking_query", "play_game",
    "recommendation_events", "recommendation_locations",
    "recommendation_movies", "qa_stock", "music_likeness", "music_dislikeness", "takeaway_query",
    "takeaway_order", "transport_ticket", "transport_taxi", "transport_traffic", "iot_coffee", "iot_cleaning",
    "iot_wemo_on", "iot_wemo_off", "iot_hue_lightchange",
}

# Out-of-scope requests that a tool added later answers, read one by one (2026-12-20, app.maps and app.contacts): a kind
# of place around the user or in a town, the traffic, and a new contact. Events, films and taxis stay out of scope.
LATER = {
    **dict.fromkeys(
        (
            11607, 11628, 11665, 11678, 11700, 11706, 11751, 11778, 11802, 11825, 11903, 11916, 11922, 11942, 11947,
            11953, 11954, 11959, 12004, 12019, 12020, 12051, 12066, 13031,
        ),
        "map.nearby",
    ),
    **dict.fromkeys((6353, 12409), "map.fuel"),
    **dict.fromkeys(
        (12182, 12254, 12256, 12289, 12413, 12442, 12672, 12675, 12685, 12717, 12736, 12789, 12838, 12869),
        "map.traffic",
    ),
    12693: "map.eta_saved",
    11146: "contacts.new",
    # Events that repeat, since the calendar has tools of their own for them.
    **dict.fromkeys((7152, 7955, 7956, 8294, 8436, 8453), "calendar.add.weekly"),
    8366: "calendar.add.yearly",
    # Lists as a whole, since core.lists has tools for them (2026-12-28): the list itself and not something in it, and
    # which lists there are. "Clear the list" is lists.clear_done, as the pack decided.
    **dict.fromkeys(
        (
            10471, 10472, 10513, 10563, 10636, 10712, 10792, 10858, 10893, 10915, 10940, 11140, 11157, 11238,
        ),
        "lists.create",
    ),
    **dict.fromkeys((10577, 10684, 10851, 10909, 10957, 11075, 11081, 11172, 11174), "lists.all"),
    **dict.fromkeys(
        (
            10433, 10527, 10568, 10655, 10673, 10674, 10755, 10786, 10827, 10848, 10887, 10936, 10985, 11023, 11024,
            11098, 11133, 11168,
        ),
        "lists.delete",
    ),
    **dict.fromkeys((10427, 10756, 10824, 10825), "lists.clear_done"),
    10579: "lists.empty",
    # The time in another place, since time.in.
    **dict.fromkeys((686, 3566, 4183), "time.in"),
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


WHAT_IS = re.compile(
    r"(?<![א-ת])((מה זה|מה זאת|מהו|מהי|מי היה|מי הייתה|מי היו) (?!אומר)"
    r"|(ספר|ספרי|ספרו|תספר|תספרי|תספרו|לספר) (לי |לנו )?(הכול |הכל |קצת |עוד )?על"
    r"|(הסבר|הסבירי|תסביר|תסבירי|להסביר) (?!איך|למה|לי איך)"
    r"|(תן|תני|תנו|לתת) (לי |לנו )?(מידע|פרטים) על|אתה יודע על|את יודעת על"
    r"|(תאר|תארי|תתאר|תתארי) |כל מה שאתה? יודעת? על |ה?הגדרה של|ה?משמעות של|ויקיפדיה|^הגדר )")
NOT_AN_ARTICLE = re.compile(r"המילה|מילה|מתכון|מחיר|מניי?[הות]|מכירת|אירוע|יריד|הסרט הבא|מזג|(חפש|חפשי|תחפשי?) |גגל|איך עובד")


# One thing that is asked of a person or a place (the lists `fact` and `fact_in` of core.wiki).
A_FACT = re.compile(
    r"(?<![א-ת])((איפה|היכן|מתי|באיזו (עיר|מדינה|שנה)|באיזה גיל) (נולד|נפטר|מת|קבור|נקבר|נהרג|נרצח|הוקם|הוקמ|נוסד|קם|קמ)ה? "
    r"|(בן|בת) כמה (?!בחודש)|(מקום|תאריך|שנת) (הלידה|הפטירה|הקבורה|הייסוד) של "
    r"|(מה|מהי) (בירת|הבירה של|עיר הבירה של) |(מה|מהו|מה היה) (השטח|הגודל|הגובה|האורך) של |כמה גבוהה? "
    r"|מה (האוכלוסייה|מספר התושבים) של |מי (כתבה?|חיברה?|הלחינה?|ייסדה?|הקימה?|המציאה?|המציאו|גילת?ה|ביימה?|ציירה?) את (?!ההודע)"
    r"|מתי (הומצאה?|הומצאו|המציאו את|יצא הסרט|יצא הספר) |(מה|מהו) המטבע של |באיז[הו] (מדינה|ארץ) נמצאת? "
    r"|(מי|מיהו) (ראשת? (הממשלה|העיר|המדינה) (הנוכחי )?של|ראשת? (ממשלת|עיריית)|הנשיאה? של|נשיאת?|המלך של|מלך) "
    r"|(מה|מהו) ההמנון (הלאומי )?של |באיז[הו] יבשת )")
A_LIFE = re.compile(r"^(מתי|איפה|היכן|באיז[הו] (עיר|מדינה|שנה|תאריך)) .+ (נולדה?|נפטרה?|מתה?|נהרגה?|נרצחה?)\??$")
A_WAR = re.compile(r"(מתי|באיז[הו] שנה|כמה זמן) (הייתה|היתה|פרצה|התחילה|החלה|נגמרה|הסתיימה|נמשכה|ארכה) (מלחמת|מהפכת|המהפכה) ")
OF_A_PLACE = re.compile(r"כמה תושבים (יש )?ב|כמה אנשים (גרים|חיים) ב|איז[הו] שפה מדברים ב|מי (שיחקה?|משחקת?|מככבת?) ב|מי השחקנים ב")


def question(text):
    """What an encyclopedia answers ("מה זה פארסק", "ספר לי על ג'איפור") is wiki.ask, from 2026-12-27 (core.wiki), and
    the meaning of a word, a recipe, a price and any other question are a search. In what the user asked to search
    ("חפש את ההגדרה של שגיאה") the web is what they asked for."""
    if A_FACT.search(text):
        return "wiki.detail"
    if A_LIFE.search(text):
        return "wiki.life"
    if A_WAR.search(text):
        return "wiki.event"
    if OF_A_PLACE.search(text):
        return "wiki.place"
    return "wiki.ask" if WHAT_IS.search(text) and not NOT_AN_ARTICLE.search(text) else "web.search"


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
    "qa_factoid": (question, None),
    "qa_definition": (question, None),
    "qa_maths": ("calc.evaluate", None),
    "email_querycontact": (contact, None),
    "weather_query": ("web.weather", None),
    "news_query": ("web.news", None),
    "qa_currency": ("web.rates", None),
}


def main(source: str, out: str) -> None:
    lines, skipped = [], Counter()
    for row in open(source, encoding="utf-8"):
        r = json.loads(row)
        if r["partition"] != "test":
            continue
        intent, text = r["intent"], r["utt"].strip()
        later = LATER.get(int(r["id"]))
        if later:
            lines.append({"id": f"massive-{r['id']}", "text": text, "tool": later, "tags": []})
            continue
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
