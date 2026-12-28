#!/usr/bin/env python3
"""What written requests add to the model, and how it understands a skill that is added later (stage2-model.md §2.3).

The encoder is not trained. What learns is the head, a logistic regression over its vectors as in rules_and_model.py,
here from three sources:
  packs     the examples of every action/query tool, about 12 for each
  written   nlu-data/phrasings: requests that a language model wrote, about 30 for each tool, and "none", requests that
            no tool fits
  people    the train part of MASSIVE he-IL, mapped to our tools as in massive.py, with the corrections of people_label
Next to the encoder's vector the head may read the letters of the request: groups of 2 to 5 letters inside its words,
hashed to --letters numbers. They cost no file and almost no time, and hold the exact words that a small encoder blurs.

`learn` compares heads by what they learned from, and what the app may do with the best of them. "Balanced" weighs the
lines so that a tool counts by the root of their number, and no less than a tool with 40: without it a tool with 900
lines pushes the others aside. `added` leaves out a quarter of the tools and learns them afterwards, as a phone does
when a pack is installed: the weights of the tools that are there stay as they are, and only the new ones are learned.
`rules` needs no model: it lists the requests of people where the rules of today run an action that does not fit, which
is work for core/nlu and the packs.

Requests of people are scored by nlu-data/benchmark/massive: accepted.tsv allows more than one action for each line of
MASSIVE's test part, and fresh.tsv does it for 500 lines of its dev part that nothing here was chosen by.
As in rules_and_model.py, a head never saw a line of a writer that it is tested on. A difference between two heads
counts (*) when |only A - only B| > 2 * sqrt(only A + only B).

Usage:
    ./gradlew :tools:cli:installDist
    python3 -I tools/nlu-eval/phrasings.py learn --model e5-small-he-en=MODELS/e5-small-he-en \\
        --massive DATA/1.1/data/he-IL.jsonl --cache CACHE
    python3 -I tools/nlu-eval/phrasings.py added --model ... (the same)
    python3 -I tools/nlu-eval/phrasings.py rules --massive DATA/1.1/data/he-IL.jsonl

    --model NAME=DIR   as in compare_encoders.py; more than one compares encoders. `letters` alone is a head with no
                       encoder at all.
    --letters N        0 leaves the letters out (default: 1024).
    --cache DIR        keep the vectors, and what the rules read, between runs. Empty it when packs or core/nlu change.

Deps: pip install onnxruntime "tokenizers<1.0" numpy scipy scikit-learn pyyaml threadpoolctl
"""
import argparse
import json
import os
import random
import sys
import tempfile
import time
import warnings
import zlib
from collections import Counter, defaultdict
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import CachedEncoder, load_packs, normalize, parse_model  # noqa: E402
from rules_and_model import (  # noqa: E402
    BENCHMARKS, FOLDS, LR_C, NONE, REPO, alone, decide, load_massive, massive_label, ranked, read_rules)

WRITTEN = REPO / "nlu-data" / "phrasings"
MASSIVE = REPO / "nlu-data" / "benchmark" / "massive"
TESTS = {"test": MASSIVE / "accepted.tsv", "fresh": MASSIVE / "fresh.tsv"}
SEARCH = "web.search"
FEW = 40  # a balanced head weighs a tool with fewer lines as if it had this many
NONE_TIMES = 2  # and "none", which has the most lines and the most kinds of them, twice
SURER_AT = 0.9
PARTS = 4  # `added` leaves out one part of the tools at a time
SIZES = ("3", "own", "own+30")
SHOWN = ("+ all the written, with none", "+ people, balanced")  # the heads that `learn` tells more about

# Intents of MASSIVE whose train lines are "none" or left out in massive.py, although a tool of ours fits most of them.
FITS = {
    "cooking_recipe": SEARCH, "recommendation_events": SEARCH, "recommendation_movies": SEARCH, "qa_stock": SEARCH,
    "recommendation_locations": "map.nearby", "transport_traffic": "map.traffic", "general_greet": "assistant.hello",
}
# "נגן את השיר הבא" and "תפסיק את הפודקאסט" have the intent of playing something, and are the player's buttons.
CONTROL = set("""
    המשך המשיכי המשיכו תמשיך תמשיכי תמשיכו להמשיך הפסק הפסיקי הפסיקו תפסיק תפסיקי תפסיקו להפסיק עצור עצרי עצרו תעצור
    תעצרי תעצרו לעצור השהה תשהה תשהי להשהות הבא הבאה הקודם הקודמת דלג דלגי תדלג תדלגי לדלג חזור חזרי תחזור תחזרי שוב
    מחדש
""".split())
# Requests that only open a screen of the assistant, by their id: MASSIVE has them under what is done there.
SCREENS = {
    "7088": "calendar.open", "7089": "calendar.open", "7797": "calendar.open", "8459": "calendar.open",
    "7802": "screens.open", "10773": "screens.open", "11011": "screens.open", "11165": "screens.open",
    "11188": "screens.open",
}
# Requests for an event that repeats, or for Google's calendar by its name: MASSIVE has them all under "calendar_set".
EVENTS = {
    **dict.fromkeys(
        """
        6743 6824 6826 6913 6915 7037 7124 7238 7306 7406 7407 7409 7576 7632 7633 7667 7749 7754 7853 7957 8170 8243
        8292 8293 8312 8326 8352 8353 8424 8452 8499 8614 8620 8661 8869 8994 8996 9028 9064 9146
        """.split(),
        "calendar.add.weekly",
    ),
    **dict.fromkeys("7002 7405 7408 7410 7575 7623 8121 8841 8877".split(), "calendar.add.yearly"),
    **dict.fromkeys("7048 7050 7051 7519".split(), "calendar.add.google"),
}
# Requests that MASSIVE has under a wider intent, and that a tool of ours answers by itself: a new list, an alarm on days,
# one event by its name, birthdays, a list as a whole, a free hour, the time in a city.
NARROWER = {
    **dict.fromkeys("95 1720 3218 6310".split(), "alarm.set_days"),
    "8305": "calendar.add.range",
    **dict.fromkeys("6780 6796 7744 8092 8213 8400 8566".split(), "calendar.free"),
    **dict.fromkeys("10456 10803".split(), "lists.has"),
    **dict.fromkeys("1150 4367 5193 5543".split(), "time.in"),
    **dict.fromkeys(
        """
        10504 10509 10510 10650 10681 10762 10794 10818 10840 10852 10914 10946 11173 11225 11233 11234
        """.split(),
        "lists.all",
    ),
    **dict.fromkeys(
        """
        10428 10432 10464 10564 10567 10583 10656 10735 10736 10785 10802 10849 10873 10874 10882 10935 10986 10987
        11025 11043 11132 11138 11150 11197 11206 11222 11223
        """.split(),
        "lists.delete",
    ),
    **dict.fromkeys("7722 8219".split(), "calendar.birthdays"),
    **dict.fromkeys("6740 7187 7604 7813 8031 8338 8717 8940 9125".split(), "calendar.find"),
    **dict.fromkeys(
        """
        10435 10436 10437 10487 10499 10500 10535 10536 10537 10544 10549 10550 10559 10562 10615 10617 10618 10619
        10620 10703 10704 10713 10714 10793 10876 10892 10906 10907 10922 10972 10994 11000 11001 11005 11006 11032
        11033 11039 11089 11114 11128 11137 11142 11155 11156 11158 11179 11239 11240
        """.split(),
        "lists.create",
    ),
}
# Requests about trains and ways ("transport_query"), read one by one: MASSIVE has one intent for a trip, a stop's times,
# a line, the way in a car and the price of a ticket ("none"). Those that are not here could mean two of them.
TRANSIT = {row: tool for tool, ids in {
    "location.map": "12391 12858",
    "map.eta": "7859 12061 12186 12336 12405 12435 12518 12758 14213",
    "map.eta_between": "12410 12421",
    "map.eta_saved": "12584",
    "map.nearby": "12190 12420 12457 12475",
    "moovidos.last": "12417",
    "moovidos.last_to": "12153 12454 12530 12879",
    "moovidos.nearby_here": "12353 12733",
    "moovidos.next_here": "12922 12924",
    "moovidos.next_line_here": "12570 12902 12920",
    "moovidos.route": """
        12283 12295 12304 12305 12314 12335 12375 12397 12398 12415 12416 12431 12434 12444 12486 12503 12519
        12521 12529 12531 12586 12588 12620 12676 12682 12683 12822 12823 12825 12859 12860 12861 12881 12926
        12927 12928
    """,
    "moovidos.route_at": "12152 12370 12445 12572 12638 12878",
    "moovidos.route_by": "12128 12374",
    "moovidos.route_from": """
        12210 12211 12246 12349 12385 12406 12425 12509 12539 12540 12541 12619 12624 12697 12770 12771 12796
        12798 12865
    """,
    "moovidos.route_from_saved": "12387",
    "moovidos.route_to_saved": "12386 12388 12684",
    "moovidos.stop_named": """
        12132 12313 12344 12365 12403 12426 12485 12571 12621 12622 12630 12640 12646 12647 12661 12696 12698
        12731 12760 12765 12766 12785 12786 12836 12880 12903 12910 12921 12925
    """,
    "navigate.home": "12580",
    "navigate.route": "12650 14524",
    "navigate.route_saved": "12658",
    "navigate.to": """
        12135 12137 12201 12203 12219 12220 12221 12238 12239 12273 12274 12275 12369 12411 12456 12458 12525
        12549 12551 12567 12568 12569 12601 12633 12652 12659 12699 12708 12734 12739 12782 12809 12815 12816
        12931
    """,
    "none": """
        12227 12262 12279 12280 12286 12384 12433 12447 12499 12508 12564 12566 12591 12603 12663 12742 12743
        12744 12769 12794 12795 12819 12887 12896 13241
    """,
}.items() for row in ids.split()}


# ------------------------------------------------------------------------------------------------------------ data


def people_label(row):
    """massive_label, but by what our tools do where MASSIVE's intent says something else."""
    if row["id"] in SCREENS or row["id"] in EVENTS or row["id"] in NARROWER:
        return SCREENS.get(row["id"]) or EVENTS.get(row["id"]) or NARROWER[row["id"]]
    if row["intent"] == "transport_query":
        return TRANSIT.get(row["id"])
    label = FITS.get(row["intent"]) or massive_label(row)
    return "media.control" if label == "music.play" and CONTROL & set(normalize(row["utt"]).split()) else label


def load_written(tests):
    """[(text, tool)] of nlu-data/phrasings, "none" included, without a line that is also a request of a test."""
    with open(WRITTEN / "tools.jsonl", encoding="utf-8") as f:
        lines = [(row["text"], row["tool"]) for row in map(json.loads, f)]
    with open(WRITTEN / "none.txt", encoding="utf-8") as f:
        lines += [(line.strip(), NONE) for line in f if line.strip()]
    return [(text, tool) for text, tool in ((normalize(t), tool) for t, tool in lines) if text not in tests]


def load_accepted(path):
    """{benchmark id: the actions that are right for this request, or ["none"]}."""
    with open(path, encoding="utf-8") as f:
        next(f)
        return {line.split("\t")[0]: line.split("\t")[1].split() for line in f}


def read_fresh(ozer, massive, ids):
    """What the rules read in lines of MASSIVE that are not in nlu-data/benchmark."""
    with tempfile.TemporaryDirectory() as folder:
        with open(massive, encoding="utf-8") as f, open(os.path.join(folder, "f.jsonl"), "w", encoding="utf-8") as out:
            for row in map(json.loads, f):
                name = f"massive-{row['id']}"
                if name in ids:
                    line = {"id": name, "text": row["utt"].strip(), "tool": None, "tags": ["out-of-scope"]}
                    out.write(json.dumps(line, ensure_ascii=False) + "\n")
        return read_rules(ozer, folder)


def load_rows(args, fresh):
    path = os.path.join(args.cache, "rules.json") if args.cache else None
    if path and os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    with ThreadPoolExecutor(len(BENCHMARKS)) as pool:
        rows = dict(zip(BENCHMARKS, pool.map(lambda name: read_rules(args.ozer, name), BENCHMARKS)))
    rows["fresh"] = read_fresh(args.ozer, args.massive, fresh)
    if path:
        with open(path, "w", encoding="utf-8") as f:
            json.dump(rows, f, ensure_ascii=False)
    return rows


def letters(np, texts, size):
    """One row per text: its groups of 2 to 5 letters inside words, hashed with a sign; root of the counts, length 1."""
    out, seen = np.zeros((len(texts), size), np.float32), {}
    for row, text in zip(out, texts):
        words = [f" {word} " for word in text.split()]
        groups = Counter(w[i:i + n] for w in words for n in range(2, 6) for i in range(len(w) - n + 1))
        for group, count in groups.items():
            if group not in seen:
                code = zlib.crc32(group.encode())
                seen[group] = code % size, 1 if code >> 31 else -1
            place, sign = seen[group]
            row[place] += sign * count ** 0.5
        row /= max(float(np.linalg.norm(row)), 1e-9)
    return out


class Data:
    """The three sources, the tests, and one vector for every text in them."""

    def __init__(self, args):
        self.accepted = {name: load_accepted(path) for name, path in TESTS.items() if path.exists()}
        self.packs, _ = load_packs(REPO)
        rows = load_rows(args, self.accepted.get("fresh", {}))
        self.ours = {name: rows[name] for name in ("he", "blind")}
        self.asked = rows["massive"] + rows["fresh"]  # the requests of people
        self.queries = {name: [normalize(r["text"]) for r in rows] for name, rows in self.ours.items()}
        self.queries["people"] = [normalize(r["text"]) for r in self.asked]
        self.examples = [(e, tool) for tool, t in self.packs.items() for e in t["examples"]]
        self.written = load_written({q for lines in self.queries.values() for q in lines})
        people, folds = load_massive(args.massive, people_label)
        self.people, self.writers = [(text, tool) for text, tool, _ in people], [fold for _, _, fold in people]
        self.test_writers = [folds[r["id"]] for r in self.asked]
        every = [t for t, _ in self.examples + self.written + self.people] + sum(self.queries.values(), [])
        self.texts = sorted(set(every))
        self.at = {text: i for i, text in enumerate(self.texts)}

    def vectors(self, np, spec, args):
        """What the head reads: the encoder's vector, standardized by the packs' examples, and the letters."""
        parts = []
        if spec != "letters":
            V = CachedEncoder(parse_model(spec), args.threads, args.cache).embed(self.texts)
            E = V[[self.at[text] for text, _ in self.examples]]
            parts.append((V - E.mean(0)) / E.std(0) / V.shape[1] ** 0.5)
        if args.letters or not parts:
            parts.append(letters(np, self.texts, args.letters or 1024))
        return np.hstack(parts).astype(np.float32)


# ------------------------------------------------------------------------------------------------------------ head


def balanced(np, labels):
    """A weight for each line, so that a tool counts by the root of the number of its lines."""
    weight = {label: max(count, FEW) ** 0.5 / count for label, count in Counter(labels).items()}
    if NONE in weight:
        weight[NONE] *= NONE_TIMES
    return np.array([weight[label] for label in labels])


def fit(np, X, labels, weights):
    from sklearn.linear_model import LogisticRegression

    warnings.filterwarnings("ignore")
    return LogisticRegression(C=LR_C, max_iter=100).fit(X, labels, sample_weight=weights * len(labels) / weights.sum())


def answers(job):
    """(classes, probabilities of the queries) of one head. In its own process."""
    import numpy as np
    from threadpoolctl import threadpool_limits

    X, labels, queries, balance = job
    with threadpool_limits(1):
        model = fit(np, X, labels, balanced(np, labels) if balance else np.ones(len(labels)))
        return list(model.classes_), model.predict_proba(queries).astype(np.float32)


def learn_new(np, X, new, count, others, weights, steps=60):
    """
    The weights and bias of `count` new tools, when those of the tools that are there stay as they are.

    X has a column of ones at its end. new: the new tool's number for each line, -1 for a line of another tool.
    others: log of the sum of exp(score) over the tools that are there, for each line. This is the loss of the whole
    head, so it needs the lines of the other tools, but of their scores only this one number.
    """
    from scipy.optimize import minimize

    weights = weights / weights.sum()
    line, target, decay = np.arange(len(X)), new + 1, 1 / (LR_C * len(X))

    def loss(flat):
        W = flat.reshape(count, -1).astype(np.float32)
        Z = np.hstack([others[:, None], X @ W.T])
        top = Z.max(1, keepdims=True)
        P = np.exp(Z - top)
        total = P.sum(1, keepdims=True)
        value = -(weights * (Z[line, target] - top[:, 0] - np.log(total[:, 0]))).sum()
        P /= total
        P[line, target] -= 1
        free = W.copy()
        free[:, -1] = 0  # the bias is not held back
        gradient = (P[:, 1:] * weights[:, None]).T.astype(np.float32) @ X + decay * free
        return float(value + decay / 2 * (free ** 2).sum()), gradient.ravel().astype(np.float64)

    best = minimize(loss, np.zeros(count * X.shape[1]), jac=True, method="L-BFGS-B", options={"maxiter": steps})
    return best.x.reshape(count, -1).astype(np.float32)


# ----------------------------------------------------------------------------------------------------------- learn


def answer(row, tools, sure, none, asks=False, search=False):
    """
    What happens to a request: (an action was run, the actions that were run or offered).

    asks: when the model is surer of another action than SURER_AT, the action of the rules is offered and not run.
    search: whenever nothing is run, a web search is offered too.
    """
    happened, tool = decide(row, tools, sure, none, "model offers")
    if happened == "run":
        if not (asks and sure >= SURER_AT and tools[0] != tool):
            return True, [tool]
        tool = list(dict.fromkeys([tools[0], tool] + tools[1:]))[:3]
    return False, (tool or []) + [SEARCH] * search


def judge(np, data, test, classes, P, **behaviour):
    """
    On requests of people: for each that needs an action, whether it got an accepted one, run or offered; the share of
    these that got a wrong one run; and of the requests that nothing fits, the shares that ran and that got an offer
    (a web search is not counted there).
    """
    got, wrong, nothing, ran, offered = [], 0, 0, 0, 0
    for row, p in zip(data.asked, P):
        right = data.accepted[test].get(row["id"])
        if right is None:
            continue
        run, actions = answer(row, *ranked(np, classes, p), **behaviour)
        if right == [NONE]:
            nothing += 1
            ran += run
            offered += not run and bool(set(actions) - {SEARCH})
        elif NONE not in right:
            got.append(bool(set(actions) & set(right)))
            wrong += run and not got[-1]
    return np.array(got), wrong / len(got), ran / nothing, offered / nothing


def ours(np, rows, classes, P, **behaviour):
    """On our own benchmark: the share that got the right action, and that is asked although the rules were right."""
    got = asked = total = 0
    for row, p in zip(rows, P):
        if row["group"] == "core":
            run, actions = answer(row, *ranked(np, classes, p), **behaviour)
            total += 1
            got += row["tool"] in actions
            asked += row["executed"] and not run and row["readings"][0]["tool"] == row["tool"]
    return got / total, asked / total


def report(np, data, classes, P, own=None):
    """What the app may do with a head, on each test of people's requests, and on our two benchmarks."""
    for name, behaviour in (("offers", {}), ("and asks when the model is surer", {"asks": True}),
                            ("and offers a web search", {"asks": True, "search": True})):
        cells = []
        for test in data.accepted:
            got, wrong, ran, offered = judge(np, data, test, classes, P, **behaviour)
            cells.append(f"{test}: got it {100 * got.mean():.1f} of {len(got)}, wrong one run {100 * wrong:.1f}, "
                         f"nothing fits: ran {100 * ran:.1f}, offered {100 * offered:.1f}")
        for b in own or ():
            right, asked = ours(np, data.ours[b], classes, own[b], **behaviour)
            cells.append(f"{b}: got it {100 * right:.1f}, right but asked {100 * asked:.1f}")
        print(f"    {name:33} " + " | ".join(cells), flush=True)


def learn(np, data, specs, args):
    """The heads by what they learned from: on requests of people, and on our two benchmarks."""
    by_tool = defaultdict(list)
    for line in random.Random(1).sample(data.written, len(data.written)):
        by_tool[line[1]].append(line)

    def some(count):
        return [line for tool, lines in by_tool.items() if tool != NONE for line in lines[:count]]

    # (name, written lines, with people's lines, balanced)
    plans = [("packs", [], False, False),
             ("+ 10 written for each tool", some(10), False, False),
             ("+ 20", some(20), False, False),
             ("+ 30", some(30), False, False),
             ("+ all the written, with none", data.written, False, False),
             ("+ people", data.written, True, False),
             ("+ people, balanced", data.written, True, True)]
    print("The rules alone, on requests of people:")
    report(np, data, ["no model"], np.zeros((len(data.asked), 1)))
    print("For each head: got it | nothing fits, and was offered something | the model's first choice on he, blind | "
          "against packs, and against the first model, only this : only that")
    own_queries, writers = data.queries["he"] + data.queries["blind"], np.array(data.test_writers)
    he_lines, first = len(data.queries["he"]), {}
    for spec in specs:
        started, V = time.time(), data.vectors(np, spec, args)

        def job(lines, asked, balance):
            return (V[[data.at[text] for text, _ in lines]], [tool for _, tool in lines],
                    V[[data.at[text] for text in asked]], balance)

        jobs = []
        for _, written, people, balance in plans:
            lines = data.examples + written
            if not people:
                jobs.append(job(lines, own_queries + data.queries["people"], balance))
                continue
            for fold in range(FOLDS):  # the requests of a group of writers, by a head that saw none of their lines
                known = [line for line, f in zip(data.people, data.writers) if f != fold]
                mine = [q for q, f in zip(data.queries["people"], writers) if f == fold]
                jobs.append(job(lines + known, mine, balance))
            jobs.append(job(lines + data.people, own_queries, balance))
        with ProcessPoolExecutor(args.threads) as pool:
            done = pool.map(answers, jobs)
            print(title(spec, args))
            base, heads = None, {}
            for name, _, people, _ in plans:
                classes, P = next(done)
                if people:
                    parts = [P] + [next(done)[1] for _ in range(FOLDS - 1)]
                    P = np.zeros((len(writers), len(classes)), np.float32)
                    for fold, part in enumerate(parts):
                        P[writers == fold] = part
                    classes, own = next(done)
                else:
                    own, P = P[:len(own_queries)], P[len(own_queries):]
                own = {"he": own[:he_lines], "blind": own[he_lines:]}
                if name in SHOWN:
                    heads[name] = classes, P, own
                got, _, _, offered = judge(np, data, "test", classes, P)
                he, blind = (alone(np, data.ours[b], classes, own[b])[0] for b in ("he", "blind"))
                base = got if base is None else base
                pairs = [f"{(got & ~old).sum()}:{(old & ~got).sum()}{star(got, old)}"
                         for old in (base, first.setdefault(name, got))]
                print(f"  {name:30} {100 * got.mean():.1f} | {100 * offered:.1f} | {he:.1f}, {blind:.1f} | "
                      f"{', '.join(pairs)}", flush=True)
        for name, head in heads.items():
            print(f"  What the app does with {name!r}:")
            report(np, data, *head)
        print(f"  ({time.time() - started:.0f}s)")


def title(spec, args):
    name = spec.split("=")[0]
    return f"\n== {name}" + (f" and {args.letters} letters" if args.letters and name != "letters" else "")


def star(a, b):
    """* when the difference between two answers to the same requests is more than noise."""
    only_a, only_b = int((a & ~b).sum()), int((b & ~a).sum())
    return "*" if abs(only_a - only_b) > 2 * (only_a + only_b) ** 0.5 else ""


# ----------------------------------------------------------------------------------------------------------- added


def add_part(job):
    """Learns a head without some of the tools, and then these, from 3 own examples, from all, and with written ones."""
    import numpy as np
    from threadpoolctl import threadpool_limits

    X, labels, source, tools, asked = job
    labels, source, new = np.array(labels), np.array(source), {tool: i for i, tool in enumerate(tools)}
    with threadpool_limits(1):
        there = np.array([label not in new for label in labels])
        head = fit(np, X[there], labels[there], balanced(np, labels[there]))
        ready = np.hstack([head.coef_, head.intercept_[:, None]]).astype(np.float32)
        X, asked = (np.hstack([A, np.ones((len(A), 1), np.float32)]) for A in (X, asked))
        few, taken = np.zeros(len(labels), bool), Counter()
        for i in random.Random(1).sample(range(len(labels)), len(labels)):
            if source[i] == "packs" and taken[labels[i]] < 3:
                few[i] = True
                taken[labels[i]] += 1
        own_lines = {"3": few, "own": source == "packs", "own+30": source != "people"}
        names, out = list(head.classes_) + tools, {}
        for size in SIZES:
            use = there | own_lines[size]
            lines, own = X[use], labels[use]
            started = time.perf_counter()
            Z = lines @ ready.T
            top = Z.max(1)
            others = (top + np.log(np.exp(Z - top[:, None]).sum(1))).astype(np.float32)
            numbers = np.array([new.get(label, -1) for label in own])
            W = np.vstack([ready, learn_new(np, lines, numbers, len(tools), others, balanced(np, own))])
            seconds = time.perf_counter() - started
            order = np.argsort(-(asked @ W.T), 1)[:, :4]
            out[size] = [[names[i] for i in row if names[i] != NONE][:3] for row in order], seconds
        return out


def added(np, data, specs, args):
    """A skill that is added to a phone where all the others have everything: how often is it understood?"""
    tools = sorted(data.packs)
    random.Random(7).shuffle(tools)
    parts = [sorted(tools[i::PARTS]) for i in range(PARTS)]
    asked = [(q, [r["tool"]], name) for name, rows in data.ours.items() for q, r in zip(data.queries[name], rows)
             if r["group"] == "core" and r["tool"] in data.packs]
    asked += [(q, right, "people") for q, r in zip(data.queries["people"], data.asked)
              for right in [data.accepted["test"].get(r["id"], [NONE])] if NONE not in right]
    lines = [(*e, "packs") for e in data.examples] + [(*w, "written") for w in data.written]
    lines += [(*p, "people") for p in data.people]
    print(f"{len(tools)} tools, {len(parts[0])} are added at a time. First choice / one of the first three, on the "
          "requests of the added tools (and the first choice on the requests of the others):")
    first = {}
    for spec in specs:
        V = data.vectors(np, spec, args)
        X = V[[data.at[text] for text, _, _ in lines]]
        Q = V[[data.at[text] for text, _, _ in asked]]
        jobs = [(X, [tool for _, tool, _ in lines], [s for _, _, s in lines], part, Q) for part in parts]
        with ProcessPoolExecutor(min(PARTS, args.threads)) as pool:
            done = list(pool.map(add_part, jobs))
        print(title(spec, args))
        for size in SIZES:
            cells = []
            for name in ("he", "blind", "people"):
                hits, rest = [], []
                for part, result in zip(parts, done):
                    for (_, right, where), three in zip(asked, result[size][0]):
                        if where == name:
                            hit = three[0] in right, bool(set(three) & set(right))
                            (hits if right[0] in part else rest).append(hit)
                hits, rest = np.array(hits), np.array(rest)
                mark = star(hits[:, 1], first.setdefault((size, name), hits)[:, 1])
                one, three, others = 100 * hits[:, 0].mean(), 100 * hits[:, 1].mean(), 100 * rest[:, 0].mean()
                cells.append(f"{name} {one:.1f} / {three:.1f}{mark} ({others:.1f})")
            seconds = max(result[size][1] for result in done)
            print(f"  {size:7} " + "   ".join(cells) + f"   learned in {seconds:.1f}s on one core", flush=True)


# ----------------------------------------------------------------------------------------------------------- rules


def rules(np, data, specs, args):
    """What the rules run although another action was asked for."""
    wrong = []
    for row in data.asked:
        right = data.accepted["test"].get(row["id"], [NONE])
        if NONE not in right and row["executed"] and row["readings"][0]["tool"] not in right:
            wrong.append((row["readings"][0]["tool"], right[0], row["text"]))
    print(f"the rules run another action in {len(wrong)} requests (it ran | it should have | the request):")
    for ran, right, text in sorted(wrong):
        print(f"  {ran:20} | {right:20} | {text}")


def main():
    import numpy as np

    modes = {"learn": learn, "added": added, "rules": rules}
    parser = argparse.ArgumentParser(description="What written requests add to the model, and a skill that is added.")
    parser.add_argument("what", choices=modes)
    parser.add_argument("--model", action="append", metavar="NAME=DIR")
    parser.add_argument("--massive", required=True)
    parser.add_argument("--ozer", default=str(REPO / "tools/cli/build/install/ozer/bin/ozer"))
    parser.add_argument("--letters", type=int, default=1024)
    parser.add_argument("--cache")
    parser.add_argument("--threads", type=int, default=4)
    args = parser.parse_args()
    if args.what != "rules" and not args.model:
        parser.error(f"{args.what} needs --model")
    if args.cache:
        os.makedirs(args.cache, exist_ok=True)
    data = Data(args)
    print(f"lines: {len(data.examples)} examples of {len(data.packs)} tools; {len(data.written)} written, "
          f"{sum(tool == NONE for _, tool in data.written)} of them none; {len(data.people)} of people, for "
          f"{len({tool for _, tool in data.people} - {NONE})} tools", flush=True)
    modes[args.what](np, data, args.model, args)


if __name__ == "__main__":
    main()
