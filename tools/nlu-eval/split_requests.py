#!/usr/bin/env python3
"""How far does it go to find where one request ends and the next begins, without a language model?

A linear classifier reads every gap between two words of a request and says whether a new request starts there. It learns
from the single requests in nlu-data/phrasings, joined at random as people join them ("ו", a comma, "ואז", nothing at all).
The engine then reads each part alone, as it reads any request. Three things are measured on a file of requests with their
plans (docs/research/planner-0.7.md):

  today     what the assistant does with the whole request
  split     what it does with the parts that the classifier finds
  by hand   what it does with the parts that a person wrote ("parts" in the file): the most that splitting can give

    python3 -m pip install scikit-learn
    ./gradlew :tools:cli:installDist && ozer learn -o build/learned
    python3 tools/nlu-eval/split_requests.py --requests requests-0.7.jsonl --learned build/learned --show
    python3 tools/nlu-eval/split_requests.py --learned build/learned --singles     # how often it cuts one request in two

A line of the file: {"id", "cat", "text", "plan": {"kind", "trigger", "conditions", "steps"}, "alt": [plan…], "parts": […],
"when": the clause of the trigger, or null}. The categories "part" (no tool does one of the requests), "none" (no tool does
any) and "single" (one request that looks like two) are marked in "cat".
"""

import argparse
import itertools
import json
import math
import os
import random
import re
import subprocess
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PHRASINGS = ROOT / "nlu-data" / "phrasings"
BENCHMARK = ROOT / "nlu-data" / "benchmark"
OZER = ROOT / "tools" / "cli" / "build" / "install" / "ozer" / "bin" / "ozer"
NOW = "2026-12-16T18:00"

SEED = 7
JOINED = 60_000
MOST_PARTS = 4
# How the next request is joined, and how often: "ו" is glued to its first word, the rest are words of their own.
JOINS = {
    "ו": 46, "": 22, ",": 8, "ואז": 5, "וגם": 5, "אחר כך": 2, "ואחר כך": 2, "אחרי זה": 2, "ואחרי זה": 2, "אה וגם": 1,
    "ובנוסף": 1, "ותוך כדי": 1, "ואחרי זה גם": 1, "ועוד": 1,
}
OPENERS = re.compile(
    r"^(?:אה,? |אז )?(?:(?:ו?אחר כך|ו?אחרי זה|ואז|וגם|גם|ובנוסף|ותוך כדי|ואחרי זה גם|בעצם|ו?בסוף|ו?לפני זה|קודם כל|קודם)[, ]+)+"
)
VAV_NAMES = ("וייז", "וולט", "וואטסאפ", "ווטסאפ", "וויפי", "ווליום")  # Words whose own first letter is "ו".
ANSWER = "תוצאה1"  # Stands for the answer of the first request, in a later one that uses it.
ANSWER_WORDS = re.compile(r"את זה|את התוצאה|כמה יוצא(?: לכל אחד)?$|(?:את|ל)?הזמן הזה")


# ---- the classifier -------------------------------------------------------------------------------------------------

def single_requests():
    """Every request of nlu-data/phrasings, and three times those that no tool answers."""
    found = [json.loads(line)["text"] for line in (PHRASINGS / "tools.jsonl").open(encoding="utf-8")]
    found += [line.rstrip("\n").split("\t")[1] for line in (PHRASINGS / "asked.tsv").open(encoding="utf-8")]
    found += [line.rstrip("\n").split("\t")[2] for line in (PHRASINGS / "massive.tsv").open(encoding="utf-8")]
    found += [line.strip() for line in (PHRASINGS / "none.txt").open(encoding="utf-8")] * 3
    found = [re.sub(r"\s+", " ", text.replace("olly ", "").strip(" .?!,")) for text in found]
    return [text for text in found if 1 <= len(text.split()) <= 14]


def joined(parts, rnd):
    """The words of [parts] as one request, and for each word whether a request, or the word that joins it, starts there."""
    words, starts = parts[0].split(), [0] * len(parts[0].split())
    for part in parts[1:]:
        join, own = rnd.choices(list(JOINS), JOINS.values())[0], part.split()
        if join == "ו":
            own[0] = own[0] if own[0].startswith("ו") and len(own[0]) > 4 else "ו" + own[0]
        elif join == ",":
            words[-1] += "," if rnd.random() < 0.5 else ""
        elif join:
            own = join.split() + own
        words += own
        starts += [1] + [0] * (len(own) - 1)
    return words, starts


def features(words, i):
    """What the classifier sees of the gap before word [i]: the words around it, and their first and last letters."""
    def at(j):
        return re.sub(r"[^\w'\"]", "", words[j]) if 0 <= j < len(words) else "<>"

    word = at(i)
    bare = word[1:] if word.startswith("ו") and len(word) > 2 else word
    glued = word != bare
    return [f"w{j}={at(i + j)}" for j in range(-3, 4)] + [
        f"bare={bare}", f"glued={glued}", f"b1={bare[:1]}{glued}", f"b2={bare[:2]}", f"b3={bare[:3]}", f"e2={bare[-2:]}",
        f"length={min(len(bare), 7)}", f"before+bare={at(i - 1)}|{bare}", f"bare+after={bare}|{at(i + 1)}",
        f"ends+starts={at(i - 1)[-2:]}|{bare[:2]}|{glued}", f"two before={at(i - 2)}|{at(i - 1)}",
        f"two after={at(i + 1)}|{at(i + 2)}", f"comma={words[i - 1].endswith(',')}", f"place={min(i, 4)}",
        f"left={min(len(words) - i, 4)}", f"after1={at(i + 1)[:1]}|{bare[:1]}", f"before1={at(i - 1)[:1]}",
        f"first={at(0)}|{bare[:1]}",
    ] + [f"c{k}={bare[k:k + 3]}" for k in range(min(len(bare) - 2, 3))]


class Splitter:
    def __init__(self):
        from sklearn.feature_extraction import FeatureHasher
        from sklearn.linear_model import SGDClassifier

        rnd, pool = random.Random(SEED), single_requests()
        lines = [joined([rnd.choice(pool) for _ in range(rnd.choices([1, 2, 3, 4], [30, 45, 20, 5])[0])], rnd)
                 for _ in range(JOINED)]
        self.hasher = FeatureHasher(2 ** 20, input_type="string", alternate_sign=False)
        self.model = SGDClassifier(loss="log_loss", alpha=2e-6, max_iter=8, tol=None, random_state=1, average=True)
        self.model.fit(self.hasher.transform(features(w, i) for w, _ in lines for i in range(1, len(w))),
                       [s for _, starts in lines for s in starts[1:]])

    def ways(self, text, most=8):
        """The likeliest ways to cut [text] into requests, the best first, each a list of requests."""
        words = text.split()
        if len(words) < 2:
            return [[text]]
        chances = self.model.predict_proba(self.hasher.transform(features(words, i) for i in range(1, len(words))))[:, 1]
        odds = [math.log(min(max(p, 1e-4), 1 - 1e-4) / (1 - min(max(p, 1e-4), 1 - 1e-4))) for p in chances]
        gaps = sorted((i for i in sorted(range(len(odds)), key=lambda i: -odds[i])[:6] if chances[i] > 0.02))
        found = []
        for count in range(min(MOST_PARTS, len(gaps) + 1)):
            for chosen in itertools.combinations(gaps, count):
                cuts = [0] + [i + 1 for i in chosen] + [len(words)]
                parts = [alone(words[a:b], a == 0) for a, b in zip(cuts, cuts[1:])]
                if all(parts):
                    found.append((sum(odds[i] for i in chosen), parts))
        return [parts for _, parts in sorted(found, key=lambda way: -way[0])[:most]]


def alone(words, first):
    """[words] as a request of its own, without what joined it to the one before."""
    text = " ".join(words).strip(" ,")
    cut = OPENERS.sub("", text)
    if cut == text and not first and text.startswith("ו") and len(text.split()[0]) > 2 and not text.startswith(VAV_NAMES):
        cut = text[1:]
    return cut[1:] if cut.startswith(("ווייז", "ווולט")) else cut


def with_answer(parts):
    """The later [parts] with ANSWER where they speak of the answer of the first ("תרשום את זה")."""
    return parts[:1] + [ANSWER_WORDS.sub(ANSWER, part) for part in parts[1:]]


# ---- the engine -----------------------------------------------------------------------------------------------------

def ozer(*args):
    # Many short runs side by side: a quick start matters more than the best code.
    env = dict(os.environ, JAVA_TOOL_OPTIONS="", JAVA_OPTS="-XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2")
    return subprocess.run([str(OZER), "run", *args], capture_output=True, text=True, env=env, cwd=ROOT, check=False)


def readings(requests, learned):
    """What the assistant does with each of [requests] alone: ("does", tool), ("asks", its first suggestion) or ("nothing", None)."""
    requests = list(dict.fromkeys(requests))
    listed = Path(learned).resolve() / "split-requests.txt"
    listed.write_text("\n".join(requests) + "\n", encoding="utf-8")
    run = ozer("--requests", str(listed), "--now", NOW, "--learned", str(Path(learned).resolve()))
    lines = [line.split("\t", 1)[1] for line in run.stdout.splitlines() if "\t" in line]
    if len(lines) != len(requests):
        raise SystemExit(f"{len(lines)} answers to {len(requests)} requests\n{run.stderr[-500:]}")
    return dict(zip(requests, map(reading, lines)))


def reading(line):
    found = re.match(r"(does|confirms|asks) ([\w.]+)", line)
    if found:
        # "asks reminders.create.when" is the tool and what it still has to know. A tool that was only guessed is confirmed.
        tool = found[2].rsplit(".", 1)[0] if found[1] == "asks" else found[2]
        return ("asks" if "התכוונתם לזה" in line else "does"), tool
    found = re.match(r"fails ([\w.]+)", line)  # "תחכה דקה" alone: there is nothing to wait for.
    if found:
        return "does", found[1]
    found = re.match(r"offers ([\w.]+)", line)
    return ("asks", found[1]) if found else ("nothing", None)


def shape(plan):
    """Trigger, conditions and steps of a plan, of the file or of the engine, as tool ids."""
    def calls(node):
        if not node:
            return []
        if isinstance(node, list):
            return node
        if "call" in node:
            return [node["call"]]
        if "not" in node:
            return ["!" + call for call in calls(node["not"])]
        return [call for key in ("all", "any") for item in node.get(key, []) for call in calls(item)]

    trigger = plan.get("trigger")
    return (trigger["call"] if isinstance(trigger, dict) else trigger, tuple(calls(plan.get("conditions"))),
            tuple(step["call"] if isinstance(step, dict) else step for step in plan["steps"]))


WHOLE = {}  # By request: a run takes about a second, and the same request is asked for more than once.


def whole(text, learned):
    """What the assistant does with [text] as it was said: the plans that it makes, and whether it asked instead."""
    if text not in WHOLE:
        WHOLE[text] = run_whole(text, learned)
    return WHOLE[text]


def run_whole(text, learned):
    out = json.loads(ozer(text, "--now", NOW, "--learned", str(Path(learned).resolve()), "--json").stdout)
    plans = [shape(p) for p in out["plans"] + [a.get("plan", a) for a in out["automations"]] if "steps" in p]
    understood = out["responses"] and out["responses"][0]["type"] != "not_understood"
    return plans, bool(understood)


# ---- marks ----------------------------------------------------------------------------------------------------------

def accepted(line):
    return [shape(line["plan"])] + [shape(plan) for plan in line.get("alt") or []]


def mark_whole(line, plans, understood):
    if line["cat"] == "none":
        return "wrong" if plans else "asks" if understood else "right"
    if plans:
        return "right" if any(plan in accepted(line) for plan in plans) else "wrong"
    return "asks" if understood else "nothing"


def mark_parts(line, read):
    """[read] is what the engine makes of each part. The parts that are clear are done, and the rest are asked about."""
    done = [tool for how, tool in read if how == "does"]
    wanted = [steps for _, _, steps in accepted(line)]
    if line["cat"] in ("part", "none"):
        return "right" if any(done == list(steps) for steps in wanted) else "wrong" if done else "asks"
    if len(done) == len(read):
        return "right" if tuple(done) in wanted else "wrong"
    # Doing half of what was asked is right as far as it goes, as long as what was done was asked for.
    return "asks" if any(not Counter(done) - Counter(steps) for steps in wanted) else "wrong"


def choose(ways, read, plans):
    """The parts to go by, or None to do what the assistant does today: the likeliest way whose parts are all clear. With
    no such way, the likeliest one, when the whole request is not clear either."""
    if len(ways[0]) == 1:
        return None
    clear = next((parts for parts in ways if len(parts) > 1 and all(read[part][0] == "does" for part in parts)), None)
    return clear or (None if plans else ways[0])


def mark_automation(line, parts, learned):
    """Every step of an automation read with its clause: "when" and one step at a time."""
    marks = []
    for i, part in enumerate(parts):
        plans, understood = whole(f"{line['when']} {part}", learned)
        good = [(trigger, conditions, steps[i:i + 1]) for trigger, conditions, steps in accepted(line)]
        marks.append("right" if any(p in good for p in plans) else "wrong" if plans else "asks" if understood else "nothing")
    return next((mark for mark in ("wrong", "nothing", "asks") if mark in marks), "right")


def table(title, marks):
    print(f"\n{title}")
    kinds = ("right", "asks", "nothing", "wrong")
    rows = defaultdict(Counter)
    for cat, mark in marks:
        rows[cat][mark] += 1
        rows["all"][mark] += 1
    print(f"  {'':8}" + "".join(f"{kind:>9}" for kind in kinds) + f"{'of':>6}")
    for cat, row in sorted(rows.items(), key=lambda item: item[0] == "all"):
        print(f"  {cat:8}" + "".join(f"{row[kind]:>9}" for kind in kinds) + f"{sum(row.values()):>6}")


def main():
    args = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    args.add_argument("--requests", type=Path, help="JSONL of requests with their plans")
    args.add_argument("--learned", required=True, help="the folder that `ozer learn` wrote")
    args.add_argument("--singles", action="store_true", help="how often a request of the benchmark that is one is cut")
    args.add_argument("--show", action="store_true", help="print every request that the parts do not get right")
    args = args.parse_args()
    splitter = Splitter()

    if args.requests:
        lines = [json.loads(line) for line in args.requests.open(encoding="utf-8") if line.strip()]
        with ThreadPoolExecutor(3) as pool:
            said = dict(zip([line["id"] for line in lines], pool.map(lambda line: whole(line["text"], args.learned), lines)))
        today = {line["id"]: mark_whole(line, *said[line["id"]]) for line in lines}
        ways = {line["id"]: [with_answer(parts) for parts in splitter.ways(line["text"])] for line in lines}
        read = readings([p for line in lines for parts in [*ways[line["id"]], line["parts"]] for p in parts], args.learned)
        cut = {line["id"]: choose(ways[line["id"]], read, said[line["id"]][0]) for line in lines}
        split, by_hand = {}, {}
        for line in lines:
            i = line["id"]
            if line["cat"] == "auto":  # The classifier knows no clauses, so the engine reads these as today.
                split[i], by_hand[i] = today[i], mark_automation(line, line["parts"], args.learned)
                continue
            split[i] = mark_parts(line, [read[p] for p in cut[i]]) if cut[i] else today[i]
            by_hand[i] = today[i] if len(line["parts"]) == 1 else mark_parts(line, [read[p] for p in line["parts"]])
            if args.show and split[i] != "right" and cut[i]:
                print(i, line["cat"], f"{today[i]} -> {split[i]}", " / ".join(cut[i]), [read[p][1] for p in cut[i]],
                      "wanted", line["plan"]["steps"])
        for title, marks in (("today", today), ("split", split), ("by hand", by_hand)):
            table(title, [(line["cat"], marks[line["id"]]) for line in lines])

    if args.singles:
        files = ("he/core.jsonl", "he/from-log.jsonl", "massive/massive-he-test.jsonl")
        lines = [json.loads(line) for name in files for line in (BENCHMARK / name).open(encoding="utf-8")]
        texts = list({line["text"] for line in lines if line.get("tool")})
        cut = {text: parts for text in sorted(texts) if len(parts := splitter.ways(text)[0]) > 1}
        read = readings([part for parts in cut.values() for part in parts], args.learned)
        both = {text: parts for text, parts in cut.items() if all(read[part][0] == "does" for part in parts)}
        print(f"\none request: {len(texts)}, cut: {len(cut)}, and every part is a clear request: {len(both)}")
        if args.show:
            for text, parts in both.items():
                print("  ", " / ".join(parts), [read[part][1] for part in parts])


if __name__ == "__main__":
    main()
