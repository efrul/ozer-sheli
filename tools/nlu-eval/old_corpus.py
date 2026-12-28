#!/usr/bin/env python3
"""The previous assistant's hand-written requests as a blind test (docs/nlu/evaluation.md §2, roadmap 0.3 item 7).

The previous assistant of the repository's owner had a main corpus of 706 requests, written by hand for its 85 labels,
and 53 compound requests (pairs, chains that pass data from one part to the next, routines, and single requests with
"ו" inside). Both were written without seeing this project's templates. This script reads them from the owner's
knowledge folder (they are not part of this repository), maps the labels to this project's tools, and writes
nlu-data/benchmark/blind/old-corpus.jsonl and old-compound.jsonl.

Labels with no tool here are left out, and so are requests that need one. "oos" stays out of scope. Chains need data
from an earlier part, which plans cannot pass yet, so they are tagged "future"; routines that run on a spoken phrase
have no trigger yet and are left out.

    python3 -I tools/nlu-eval/old_corpus.py <path to the corpus folder> [out folder]
"""
import json
import re
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from massive import question  # noqa: E402

OPEN = {"פתח", "פתחי", "תפתח", "תפתחי", "תפתחו", "לפתוח"}
MODES = ("ברגל", "באופניים", "בתחבורה", "באוטובוס")


def words(text):
    return set(re.findall(r"[\w\"׳'-]+", text))


def navigate(text):
    if "הביתה" in text:
        return "navigate.home"
    if any(m in text for m in MODES) or "הולכים" in words(text):
        return "navigate.mode"
    # "ניווט מתל אביב לירושלים" says from where too.
    return "navigate.route" if re.match(r"(?:ניווט|תנווטי?|נווטי?) מ\S+ .*ל", text) else "navigate.to"


def dated(today):
    """A date other than today ("מה התאריך העברי מחר") is hebcal.convert; today's is [today]."""
    return lambda text: "hebcal.convert" if re.search(r"\bמחר\b", text) else today


def parasha(text):
    """The portion of a Shabbat that is named ("בשבת הקרובה") is hebcal.parsha_on, from 2026-12-27."""
    return "hebcal.parsha_on" if "בשבת הקרובה" in text else "hebcal.parsha"


def rosh_chodesh(text):
    """That of a month that is named ("ראש חודש טבת") is a date to count to, from 2026-12-27."""
    return "hebcal.until" if re.search(r"ראש חודש (?!הבא|מתי)[א-ת]", text) else "hebcal.next"


def call(text):
    """Whoever called ("תתקשר למי שהתקשר") is told and offered to call back by calls.last, from 2026-12-28."""
    if "למי שהתקשר" in text:
        return "calls.last"
    return "phone.dial_number" if re.search(r"\d{3}", text) else "phone.call"


def camera(text):
    """"תפתח את המצלמה" opens the camera app (apps.open, as in the main benchmark); the rest take a photo."""
    return "apps.open" if OPEN & words(text) else "camera.photo"


def shabbat(text):
    """Both times are zmanim.shabbat ("זמני שבת"); one of them alone is zmanim.get ("מתי נכנסת שבת")."""
    return "zmanim.shabbat" if "זמני" in text else "zmanim.get"


def zmanim(text):
    """"זמני היום" is all of the day's times (zmanim.day, from 2026-12-19); one time alone is zmanim.get."""
    return "zmanim.day" if "זמני היום" in text else "zmanim.get"


def messages(text):
    return "notifications.from" if re.search(r"(הודעה|הודעות) מ\S", text) else "notifications.read"


def reminder(text):
    return "reminders.repeat" if re.search(r"\bכל (יום|בוקר|ערב|שבוע)", text) else "reminders.create"


def reminder_delete(text):
    """All of them at once is reminders.cancel_all, from 2026-12-28 (core.reminders)."""
    return "reminders.cancel_all" if "כל התזכורות" in text else "reminders.cancel"


def alarms(text):
    return "alarm.next" if ("לאיזו שעה" in text or "מכוון" in text) else "alarms.show"


def stopwatch(text):
    if any(w in text for w in ("עצור", "תעצור", "תעצרי")):
        return "stopwatch.stop"
    return "stopwatch.status" if "כמה זמן" in text else "stopwatch.start"


def music(text):
    """"נגן את עומר אדם" plays something by name (music.play); "נגן מוזיקה" resumes what was playing."""
    named = re.search(r"\bאת (?!המוזיקה|השיר)\S", text) or re.search(r"\bשל \S", text) or "פלייליסט" in text
    return "music.play" if named else "media.control"


def silent(text):
    """"תשתיק" alone mutes the media, as in the main benchmark (dev-0058); with the phone it is silent mode. To end it is
    ringer.normal, from 2026-12-28 (core.device)."""
    if text.startswith("תבטל"):
        return "ringer.normal"
    return "volume.mute" if text.strip() in ("תשתיק", "השתק") else "ringer.set"


def app_open(text):
    """"פתח את השעון" opens the alarms ("alarms.show"), as the clock pack decides, and "תפתח את ההגדרות" the settings.
    "תפעיל וואטסאפ", without "את", is apps.start from 2026-12-28 (core.apps), which opens it as apps.open does."""
    if "ההגדרות" in words(text):
        return "settings.open"
    if re.fullmatch(r"(הפעל|[הת]פעיל[יו]?) \S+", text):
        return "apps.start"
    return "alarms.show" if "השעון" in words(text) else "apps.open"


def agenda(text):
    """Whether one is free is calendar.free, from 2026-12-28 (core.calendar)."""
    return "calendar.free" if "פנוי" in text else "calendar.events"


def calc(text):
    """A part of a number ("15 אחוז מ-240", "חצי מ-90", "שליש של 600") is calc.percent."""
    return "calc.percent" if re.search(r"אחוז|חצי מ|שליש|רבע מ", text) else "calc.evaluate"


def calls_log(text):
    """A day's calls ("מי התקשר היום") are calls.day; the bare list ("שיחות אחרונות", "שיחות שלא נענו") opens the call
    log (calls.log); the rest is the last call (calls.last). From 2026-12-21, after core.calls 0.5."""
    if re.search(r"(היום|אתמול|הבוקר)", text):
        return "calls.day"
    if re.fullmatch(r"(השיחות|שיחות) (אחרונות|האחרונות|שלא נענו)\??", text.strip()):
        return "calls.log"
    return "calls.last"


def wiki(text):
    """"מי זה …" is a contact (contacts.show): a name goes to the web only when asked to, and contacts.show says how
    when there is no such contact (U55, from 2026-12-21). What an encyclopedia answers ("מה זה חור שחור") is wiki.ask,
    from 2026-12-27 (core.wiki). Other questions, and the meaning of a word, stay web.search."""
    if re.match(r"מי (זה|זאת) ", text):
        return "contacts.show"
    return "wiki.ask" if question(text) == "wiki.ask" else "web.search"


def out_of_scope(text):
    """Out of scope in the old assistant. Translation is translate.to from 2026-12-20 (app.translate). From 2026-12-21
    the questions that need the internet are answered that the assistant works without it (core.web, U74): the
    weather, the news, sports results and exchange rates. The time in another place ("מה השעה בלונדון") is time.in, from
    2026-12-28 (core.hebcal)."""
    if text.startswith("תתרגם "):
        return "translate.to"
    if re.search(r"מזג האוויר|גשם|הטמפרטורה", text):
        return "web.weather"
    if re.search(r"החדשות|מי ניצח", text):
        return "web.news"
    if re.search(r"שער ה", text):
        return "web.rates"
    if text.startswith("מה השעה ב"):
        return "time.in"
    return None


def switch(text):
    if "הגדרות" in text:
        return "settings.open"
    return None if text.endswith("?") else "setting.switch"


# Old label -> tool here, and the params expected. A function decides by the text where one label covers two tools,
# and None leaves the request out.
LABELS = {
    "time": ("time.now", None),
    "date": (dated("date.today"), None),
    "hebdate": (dated("hebcal.today"), None),
    "date_convert": ("hebcal.convert", None),
    "holiday": ("hebcal.next", None),
    "roshchodesh": (rosh_chodesh, None),
    "parasha": (parasha, None),
    "zmanim": (zmanim, None),
    "shabbat": (shabbat, None),
    "dafyomi": ("hebcal.daf_yomi", None),
    "omer": ("hebcal.omer", None),
    "call": (call, None),
    "call|emergency": ("phone.emergency", None),
    "emergency": ("phone.emergency", None),
    "sms": ("sms.compose", None),
    "whatsapp": ("whatsapp.send", None),
    # None of them says whose message it is ("תענה לו שאני בדרך"), so it is the newest one, from 2026-12-28.
    "reply_msg": ("notifications.reply_latest", None),
    "messages_read": (messages, None),
    "notifs_read": ("notifications.read", None),
    "contact_number": ("contacts.number", None),
    "calls_log": (calls_log, None),
    "navigate": (navigate, None),
    "where_am_i": ("location.here", None),
    "reminder_add": (reminder, None),
    "reminders_list": ("reminders.list", None),
    "reminder_delete": (reminder_delete, None),
    "alarm_set": ("alarm.set", None),
    "alarms_show": (alarms, None),
    "timer": ("timer.set", None),
    "stopwatch": (stopwatch, None),
    "note_add": ("notes.create", None),
    "notes_list": ("notes.search", None),
    "notes_search": ("notes.search", None),
    "shop_add": ("lists.add", None),
    "shop_show": ("lists.show", None),
    "music_play": (music, None),
    "music_pause": ("media.control", {"command": "pause"}),
    "music_next": ("media.control", {"command": "next"}),
    "music_prev": ("media.control", {"command": "previous"}),
    "music_now": ("media.now", None),
    "volume_up": ("volume.adjust", {"direction": "up"}),
    "volume_down": ("volume.adjust", {"direction": "down"}),
    "volume_set": ("volume.set", None),
    "brightness": ("brightness.set", None),
    "flashlight_on": ("torch.set", {"state": "on"}),
    "flashlight_off": ("torch.set", {"state": "off"}),
    "silent": (silent, lambda text: {"mode": "silent"} if silent(text) == "ringer.set" else None),
    "vibrate": ("ringer.set", {"mode": "vibrate"}),
    "ring_normal": ("ringer.set", {"mode": "normal"}),
    "dnd_on": ("dnd.set", None),
    "dnd_off": ("dnd.set", None),
    "wifi": (switch, None),
    "bluetooth": (switch, None),
    "battery": ("battery.status", None),
    "units": ("convert.unit", None),
    "calc": (calc, None),
    "gematria": ("calc.gematria", None),
    "agenda": (agenda, None),
    "event_add": ("calendar.add", None),
    "daily": ("assistant.morning", None),
    "help": ("assistant.help", None),
    "repeat": ("assistant.repeat", None),
    "app_open": (app_open, None),
    "camera": (camera, None),
    "selfie": ("camera.selfie", None),
    "record": ("recorder.start", None),
    "screen_read": ("screen.read", None),
    "wiki": (wiki, None),
    "oos": (out_of_scope, None),
}

# Chains that one tool does by itself: "תשלח לאבא את המיקום שלי" (app.maps, from 2026-12-20).
WHOLE = {("location.here", "sms.compose"): "map.send"}


def tags(text, tool):
    """This benchmark's tags (nlu-data/benchmark/README.md) that the text shows by itself."""
    out = []
    if tool is None:
        out.append("out-of-scope")
    if len(text.split()) <= 2:
        out.append("short")
    if re.search(r"\d", text):
        out.append("digits")
    return out


def resolve(label, text):
    if label not in LABELS:
        return False, None, None
    tool, params = LABELS[label]
    tool = tool(text) if callable(tool) else tool
    params = params(text) if callable(params) else params
    if tool is None and label != "oos":
        return False, None, None
    return True, tool, params


def corpus(folder, out, skipped):
    lines = []
    for row in (folder / "ozer.tsv").read_text(encoding="utf-8").splitlines():
        if not row or row.startswith("#"):
            continue
        row_id, _part, label, text = row.split("\t")[:4]
        ok, tool, params = resolve(label, text)
        if not ok:
            skipped[label] += 1
            continue
        line = {"id": "old-" + row_id, "text": text, "tool": tool}
        if params:
            line["params"] = params
        line["tags"] = tags(text, tool)
        lines.append(line)
    write(out / "old-corpus.jsonl", lines)
    return len(lines)


def compound(folder, out, skipped):
    rows = [r.split("\t")[:5] for r in (folder / "compound.tsv").read_text(encoding="utf-8").splitlines()
            if r and not r.startswith("#")]
    # The right parts of each request ("gold"), in order: each step is resolved by its own words.
    gold = {}
    for group, kind, _turn, expect, text in rows:
        if kind == "gold":
            gold.setdefault(group, []).append((expect, text))
    lines = []
    for group, kind, _turn, expect, text in rows:
        if not kind.startswith("full-"):
            continue
        if kind == "full-routine":
            skipped["routine"] += 1
            continue
        if kind == "full-single":
            ok, tool, _params = resolve(expect, text)
            if not ok:
                skipped[expect] += 1
                continue
            lines.append({"id": f"old-{group}", "text": text, "tool": tool, "tags": tags(text, tool)})
            continue
        labels = re.split(r"[+>]", expect)
        parts = gold.get(group, [])
        texts = [t for _, t in parts] if [lbl for lbl, _ in parts] == labels else [text] * len(labels)
        steps = [resolve(label, part) for label, part in zip(labels, texts)]
        if not all(ok and tool for ok, tool, _ in steps):
            skipped[kind] += 1
            continue
        whole = WHOLE.get(tuple(tool for _, tool, _ in steps))
        if whole:
            lines.append({"id": f"old-{group}", "text": text, "tool": whole, "tags": tags(text, whole)})
            continue
        chain = kind == "full-chain"
        line = {
            "id": f"old-{group}",
            "text": text,
            "plan": {"kind": "immediate", "steps": [tool for _, tool, _ in steps]},
            "tags": ["sequence"] + (["future"] if chain else []),
        }
        lines.append(line)
    write(out / "old-compound.jsonl", lines)
    return len(lines)


def write(path, lines):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        for line in lines:
            f.write(json.dumps(line, ensure_ascii=False) + "\n")


def main(folder: str, out: str) -> None:
    skipped = Counter()
    n = corpus(Path(folder), Path(out), skipped)
    c = compound(Path(folder), Path(out), skipped)
    print(f"{n} requests and {c} compound requests to {out}; left out: {dict(skipped)}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "nlu-data/benchmark/blind")
