#!/usr/bin/env python3
"""Pairs to teach a small language model to write a request as the separate requests that it is made of.

Every pair is put together from what the repository has: single requests (nlu-data/phrasings), the triggers and conditions
of the packs, and the names and texts that the phrasings mark as values. So the answer is known without anyone labelling it:

    {"text": "תתקשרי לסבא וגם תזכירי לי מחר לקנות חלב", "when": null, "parts": ["תתקשרי לסבא", "תזכירי לי מחר לקנות חלב"]}

    python3 -m pip install pyyaml
    python3 tools/nlu-eval/split_pairs.py --out pairs.jsonl --count 30000

`split_written.jsonl`, next to this file, has 3,492 more that were written one by one, by nine writers who saw the tools and not
the test. They are in the same form, most of them of the kinds that are hard to put together: "same" and "answer". The 403 with
"aside" are never learned from: they show what a model does with a request that nobody made from a template.

The pairs are written outside the repository. MASSIVE is in them (CC BY 4.0), so a model that learns from them says so.
What they are for, and what they lack: docs/research/planner-0.7.md.
"""

import argparse
import json
import random
from collections import Counter, defaultdict
from pathlib import Path

import yaml
from split_requests import ANSWER, PHRASINGS, ROOT, joined, single_requests

# How often each kind is made. "one" teaches to leave a request alone, the most important thing to know.
KINDS = {"one": 30, "several": 34, "turned": 8, "same": 12, "answer": 10, "when": 16}

# {a} and {b} are whole requests. They are said in one order and done in the other.
TURNED = ["{b} אבל קודם {a}", "{b} אבל לפני זה {a}", "קודם כל {a} ורק אז {b}", "{b} ורגע לפני {a}", "בסוף {b} וקודם {a}"]

# The second request speaks of someone or something in the first. {who}, {app}… are values; "|" is between the parts.
SAME = [
    ("תשלח ל{who} הודעה ש{text} ואז תתקשר אליו", "תשלח ל{who} הודעה ש{text}|תתקשר ל{who}"),
    ("תתקשרי ל{who} ואם אין תשובה תכתבי לה {text}", "תתקשרי ל{who}|תכתבי ל{who} {text}"),
    ("תן לי את המספר של {who} ותשלח לו {text}", "תן לי את המספר של {who}|תשלח ל{who} {text}"),
    ("תכתוב ל{who} בוואטסאפ {text} ותחייג אליה", "תכתוב ל{who} בוואטסאפ {text}|תחייג ל{who}"),
    ("תוסיפי {item} לרשימת הקניות ותקריאי לי אותה", "תוסיפי {item} לרשימת הקניות|תקריאי לי את רשימת הקניות"),
    ("תמחק {item} מהקניות ותוסיף {item2} במקום", "תמחק {item} מהקניות|תוסיף {item2} לקניות"),
    ("כמה זמן נסיעה ל{place} ותנווט לשם", "כמה זמן נסיעה ל{place}|תנווט ל{place}"),
    ("איפה זה {place} וקחי אותי לשם", "איפה זה {place}|קחי אותי ל{place}"),
    ("תדליק את הפנס ואחרי {minutes} דקות תכבה אותו", "תדליק את הפנס|תחכה {minutes} דקות|תכבה את הפנס"),
    ("טיימר ל{minutes} דקות ועוד אחד ל{minutes2}", "טיימר ל{minutes} דקות|טיימר ל{minutes2} דקות"),
    ("תעיר אותי ב{hour} וגם ב{hour2}", "תעיר אותי ב{hour}|תעיר אותי ב{hour2}"),
    ("תפתחי את {app} ואחר כך את {app2}", "תפתחי את {app}|תפתחי את {app2}"),
]
# {q} is a question, whose answer the second request uses.
ANSWERED = [
    ("{q} ותשלח את זה ל{who}", "{q}|תשלח ל{who} הודעה {answer}"),
    ("{q} תרשמי לי את זה בפתק", "{q}|תרשמי לי פתק {answer}"),
    ("תכתבי ל{who} {q}", "{q}|תכתבי ל{who} הודעה {answer}"),
    ("תודיע ל{who} בוואטסאפ {q}", "{q}|תכתוב ל{who} בוואטסאפ {answer}"),
    ("{q} ותעתיק את התשובה", "{q}|תעתיק ללוח {answer}"),
    ("{q} ותוסיף את זה לפתק של {place}", "{q}|תוסיף לפתק של {place} {answer}"),
]
QUESTIONS = ("zmanim.get", "hebcal.today", "hebcal.next", "battery.status", "calc.percent", "calc.evaluate", "convert.unit",
             "calendar.events", "contacts.number", "media.now", "lists.show", "moovidos.route", "map.eta", "date.today")
VALUES = {"who": [("phone.call", "contact"), ("sms.compose", "contact")], "text": [("sms.compose", "text")],
          "item": [("lists.add", "item")], "place": [("navigate.to", "destination")], "app": [("apps.open", "app")]}
HOURS = "שש|שבע|שבע וחצי|שמונה|שמונה ורבע|תשע|עשר וחצי".split("|")
MINUTES = "שתי|שלוש|חמש|שבע|עשר|עשרים|30|45".split("|")
WHEN = ["כש{t}", "כש{t}", "ברגע ש{t}", "בכל פעם ש{t}", "אם {t}"]


def material():
    """The requests, values and clauses that pairs are made of."""
    asked, values = defaultdict(list), defaultdict(set)
    for line in (PHRASINGS / "tools.jsonl").open(encoding="utf-8"):
        row = json.loads(line)
        asked[row["tool"]].append(row["text"])
        for name, value in (row.get("values") or {}).items():
            values[row["tool"], name].update(value if isinstance(value, list) else [value])
    clauses = defaultdict(list)
    for pack in sorted((ROOT / "skills").glob("*/pack.yaml")):
        for tool in yaml.safe_load(pack.read_text(encoding="utf-8")).get("tools", []):
            if tool.get("kind") in ("trigger", "condition"):
                examples = [e["text"] if isinstance(e, dict) else e for e in tool.get("examples", [])]
                clauses[tool["kind"]] += examples
    words = {name: sorted(set().union(*(values[key] for key in keys))) for name, keys in VALUES.items()}
    return {"one": single_requests(), "questions": [q for tool in QUESTIONS for q in asked[tool]], "values": words, **clauses}


def filled(rnd, said, parts, have):
    names = {name: rnd.choice(some) for name, some in have["values"].items()}
    names |= {"item2": rnd.choice(have["values"]["item"]), "app2": rnd.choice(have["values"]["app"]), "answer": ANSWER,
              "q": rnd.choice(have["questions"]).strip(" ?.")}
    names["hour"], names["hour2"] = rnd.sample(HOURS, 2)
    names["minutes"], names["minutes2"] = rnd.sample(MINUTES, 2)
    return said.format(**names), [part.format(**names) for part in parts.split("|")]


def pair(rnd, kind, have):
    some = [rnd.choice(have["one"]) for _ in range(rnd.choices([2, 3, 4], [70, 25, 5])[0])]
    if kind == "one":
        return some[0], None, some[:1]
    if kind == "several":
        return " ".join(joined(some, rnd)[0]), None, some
    if kind == "turned":
        return rnd.choice(TURNED).format(a=some[0], b=some[1]), None, some[:2]
    if kind in ("same", "answer"):
        said, parts = filled(rnd, *rnd.choice(SAME if kind == "same" else ANSWERED), have)
        return said, None, parts
    clause = rnd.choice(have["trigger"])
    if not clause.startswith(("כל ", "פעם ", "בכל ")) and not clause[0].isdigit() and " לפני " not in clause:
        clause = rnd.choice(WHEN).format(t=clause)
    if rnd.random() < 0.3:
        clause += rnd.choice([" ו", " אם "]) + rnd.choice(have["condition"])
    some = some[:rnd.choice([1, 2, 2])]
    body = " ".join(joined(some, rnd)[0])
    return (f"{body} {clause}" if len(some) == 1 and rnd.random() < 0.25 else f"{clause} {body}"), clause, some


def main():
    args = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    args.add_argument("--out", type=Path, required=True)
    args.add_argument("--count", type=int, default=30_000)
    args.add_argument("--without", type=Path, help="JSONL of the test's requests: a pair with the same text is left out")
    args = args.parse_args()
    rnd, have = random.Random(1), material()
    tested = {json.loads(line)["text"] for line in args.without.open(encoding="utf-8")} if args.without else set()
    seen, kinds = set(tested), Counter()
    with args.out.open("w", encoding="utf-8") as out:
        while sum(kinds.values()) < args.count:
            kind = rnd.choices(list(KINDS), KINDS.values())[0]
            text, when, parts = pair(rnd, kind, have)
            if text not in seen:
                seen.add(text)
                kinds[kind] += 1
                out.write(json.dumps({"kind": kind, "text": text, "when": when, "parts": parts}, ensure_ascii=False) + "\n")
    print(dict(kinds))


if __name__ == "__main__":
    main()
