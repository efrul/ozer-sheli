#!/usr/bin/env python3
"""What a model adds to the rules, measured before it is built into the app (docs/nlu/stage2-model.md §2.2).

compare_encoders.py ranks encoders alone. Here the rules answer first, as in the app, and the model gets what they are
not sure about. `ozer bench --rows` gives what the rules read in every line of the three benchmarks, a linear head on
the encoder's vectors gives the model's answer, and a policy puts the two together.

The head is a logistic regression over standardized vectors (mean and deviation of the packs' examples):
  packs          trained on the examples of every action/query tool, as a phone would after installing the packs
  packs+massive  also on the train part of MASSIVE he-IL, mapped to our tools as in massive.py. Its lines that no tool
                 of ours answers are one more class, "none". It is never an answer; its probability says how far a
                 request is from everything we do.

MASSIVE he-IL was written by 32 people, and each wrote both train and test lines. To measure new phrasings and not
known writers, the writers are split into three groups, and the test lines of a group are answered by a head that saw
no line of that group. The other benchmarks (he, blind) are ours, so there the head trains on the whole train part.

Policies (what happens to a request):
  rules          the rules alone, as today: run, or "did you mean" from 0.6 up
  model offers   what the rules run is run; for the rest, up to three offers: the model's and the rules'
  + holds back   and what the rules would run is only offered when P(none) is 0.7 or more
  model runs     the model also runs a request by itself at 0.9 or more

Usage:
    ./gradlew :tools:cli:installDist
    python3 -I tools/nlu-eval/rules_and_model.py --model e5-small-he-en=MODELS/e5-small-he-en \\
        --massive DATA/1.1/data/he-IL.jsonl --cache CACHE

    --model NAME=DIR   as in compare_encoders.py; more than one compares encoders on the same protocol.
    --massive FILE     MASSIVE 1.1 he-IL.jsonl (CC BY 4.0; the download is in compare_encoders.py).
    --ozer FILE        the ozer CLI (default: tools/cli/build/install/ozer/bin/ozer).
    --cache DIR        keep the vectors between runs.

Deps: pip install onnxruntime "tokenizers<1.0" numpy scikit-learn pyyaml threadpoolctl
"""
import argparse
import json
import os
import subprocess
import sys
import tempfile
import warnings
from collections import Counter
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import CachedEncoder, load_packs, normalize, parse_model  # noqa: E402
from massive import INTENTS, OUT_OF_SCOPE  # noqa: E402

REPO = Path(__file__).resolve().parents[2]
BENCHMARKS = ("he", "blind", "massive")
FOLDS = 3
LR_C = 30
SUGGEST_AT = 0.6  # NluConfig.suggestThreshold
OFFER_AT = 0.2  # below it the model has no answer
HOLD_AT = 0.7
RUN_AT = 0.9
NONE = "none"
# Some lines of these out-of-scope intents are ours (massive.LATER, read one by one for the test part only).
MIXED = {"recommendation_locations", "transport_traffic", "transport_taxi"}


def massive_label(row):
    """Our tool for a MASSIVE line, "none" when it is out of scope, None when the line is left out."""
    intent, text = row["intent"], row["utt"].strip()
    if intent in OUT_OF_SCOPE:
        return None if intent in MIXED else NONE
    if intent not in INTENTS:
        return None
    tool = INTENTS[intent][0]
    return tool(text) if callable(tool) else tool


def load_massive(path, label=massive_label):
    """The train lines as (text, label, fold), and the fold of every line by its benchmark id."""
    with open(path, encoding="utf-8") as f:
        rows = [json.loads(line) for line in f if line.strip()]
    writers = [w for w, _ in Counter(r["worker_id"] for r in rows).most_common()]
    fold = {w: i % FOLDS for i, w in enumerate(writers)}  # by size, so that the groups are close in size
    train = [(normalize(r["utt"]), label(r), fold[r["worker_id"]]) for r in rows if r["partition"] == "train"]
    return [t for t in train if t[1]], {f"massive-{r['id']}": fold[r["worker_id"]] for r in rows}


def read_rules(ozer, name):
    """What the rules read in every single request of nlu-data/benchmark/<name>, or of a folder by its full path."""
    with tempfile.TemporaryDirectory() as tmp:
        rows = os.path.join(tmp, "rows.jsonl")
        folder = os.path.join(REPO, "nlu-data", "benchmark", name)
        run = subprocess.run([ozer, "bench", "--data", folder, "--rows", rows], cwd=REPO, capture_output=True,
                             text=True, check=False)  # exit code 1 is a drop against the baseline
        if not os.path.exists(rows):
            sys.exit(f"ozer bench wrote no rows for {name}: {run.stderr or run.stdout}")
        with open(rows, encoding="utf-8") as f:
            return [json.loads(line) for line in f]


# ------------------------------------------------------------------------------------------------------------ head


def answers(job):
    """Trains one head and returns (classes, probabilities of the queries). Runs in its own process."""
    from sklearn.linear_model import LogisticRegression
    from threadpoolctl import threadpool_limits

    X, y, queries = job
    warnings.filterwarnings("ignore")
    with threadpool_limits(1):
        model = LogisticRegression(C=LR_C, max_iter=120).fit(X, y)
        return list(model.classes_), model.predict_proba(queries)


def heads(np, embed, packs, train, folds, rows):
    """{head: {benchmark: (classes, probabilities by line)}}."""
    examples = [e for t in packs.values() for e in t["examples"]]
    labels = np.array([tool for tool, t in packs.items() for _ in t["examples"]])
    E = embed(examples)
    mean, deviation = E.mean(0), E.std(0)

    def standard(vectors):
        return (vectors - mean) / deviation / vectors.shape[1] ** 0.5  # stays float32, which trains faster

    P, M = standard(E), standard(embed([t for t, _, _ in train]))
    ours, group = np.array([label for _, label, _ in train]), np.array([f for _, _, f in train])
    Q = {name: standard(embed([normalize(r["text"]) for r in rows[name]])) for name in BENCHMARKS}
    test_group = np.array([folds[r["id"]] for r in rows["massive"]])

    both = np.vstack([Q[name] for name in BENCHMARKS])
    jobs = [(P, labels, both), (np.vstack([P, M]), np.concatenate([labels, ours]), np.vstack([Q["he"], Q["blind"]]))]
    for f in range(FOLDS):
        known = group != f
        jobs.append((np.vstack([P, M[known]]), np.concatenate([labels, ours[known]]), Q["massive"][test_group == f]))
    with ProcessPoolExecutor(min(len(jobs), os.cpu_count() or 1)) as pool:
        (pack_classes, pack_p), (classes, own_p), *by_fold = pool.map(answers, jobs)

    n, m = len(rows["he"]), len(rows["blind"])
    massive_p = np.zeros((len(rows["massive"]), len(classes)))
    for f, (fold_classes, p) in enumerate(by_fold):
        assert fold_classes == classes, "a group of writers left a tool without any line"
        massive_p[test_group == f] = p
    return {
        "packs": {"he": (pack_classes, pack_p[:n]), "blind": (pack_classes, pack_p[n:n + m]),
                  "massive": (pack_classes, pack_p[n + m:])},
        "packs+massive": {"he": (classes, own_p[:n]), "blind": (classes, own_p[n:]), "massive": (classes, massive_p)},
    }


def ranked(np, classes, p):
    """The tools by probability, without "none", and P(none)."""
    order = [i for i in np.argsort(-p) if classes[i] != NONE]
    return [classes[i] for i in order[:3]], p[order[0]], p[classes.index(NONE)] if NONE in classes else 0.0


def alone(np, rows, classes, P):
    """The model without the rules: top 1, top 3, and AUROC of its probability against out-of-scope lines."""
    first = third = 0
    inside, outside = [], []
    for row, p in zip(rows, P):
        tools, sure, _ = ranked(np, classes, p)
        if row["group"] == "outOfScope":
            outside.append(sure)
        elif row["group"] == "core":
            inside.append(sure)
            first += tools[0] == row["tool"]
            third += row["tool"] in tools
    inside = np.array(inside)
    auroc = np.mean([(inside > s).mean() + (inside == s).mean() / 2 for s in outside])
    return 100 * first / len(inside), 100 * third / len(inside), auroc


# ---------------------------------------------------------------------------------------------------------- policy


def decide(row, tools, sure, none, policy):
    """What happens to a request: ("run", tool), ("offer", tools) or ("nothing", None)."""
    hints = [r["tool"] for r in row["readings"] if r["score"] >= SUGGEST_AT][:3]
    if policy == "rules":
        tools, sure = [], 0.0
    offers = list(dict.fromkeys(tools[:1] + hints[:1] + tools[1:] + hints if sure >= OFFER_AT else hints))[:3]
    if row["executed"]:
        rules = row["readings"][0]["tool"]
        if policy == "+ holds back" and none >= HOLD_AT:
            return "offer", list(dict.fromkeys([rules] + offers))[:3]
        return "run", rules
    # A part of the request that no reading took is a reason to ask (U12), so the model does not run such a line.
    partial = bool(row["readings"]) and bool(row["readings"][0]["unparsed"])
    if policy == "model runs" and sure >= RUN_AT and not partial:
        return "run", tools[0]
    return ("offer", offers) if offers else ("nothing", None)


POLICIES = ("rules", "model offers", "+ holds back", "model runs")


def score(np, rows, classes, P, policy):
    """Shares in percent: of the lines in scope, and of the lines out of scope."""
    count = Counter()
    for row, p in zip(rows, P):
        if row["group"] not in ("core", "outOfScope"):
            continue
        happened, tool = decide(row, *ranked(np, classes, p), policy)
        right = tool == row["tool"] if happened == "run" else row["tool"] in (tool or [])
        count[row["group"], happened, right and row["group"] == "core"] += 1
    inside = sum(n for (group, _, _), n in count.items() if group == "core")
    outside = sum(n for (group, _, _), n in count.items() if group == "outOfScope")

    def share(happened, right):
        return 100 * count["core", happened, right] / inside

    return {
        "run, right": share("run", True), "offered, right": share("offer", True),
        "right": share("run", True) + share("offer", True), "run, wrong": share("run", False),
        "offered, wrong": share("offer", False), "nothing": share("nothing", False),
        "out: run": 100 * count["outOfScope", "run", False] / outside,
        "out: offered": 100 * count["outOfScope", "offer", False] / outside,
    }


def main():
    import numpy as np

    parser = argparse.ArgumentParser(description="What a model adds to the rules.")
    parser.add_argument("--model", action="append", required=True, metavar="NAME=DIR")
    parser.add_argument("--massive", required=True)
    parser.add_argument("--ozer", default=str(REPO / "tools/cli/build/install/ozer/bin/ozer"))
    parser.add_argument("--cache")
    parser.add_argument("--threads", type=int, default=4)
    args = parser.parse_args()
    if args.cache:
        os.makedirs(args.cache, exist_ok=True)
    packs, _ = load_packs(REPO)
    train, folds = load_massive(args.massive)
    with ThreadPoolExecutor(len(BENCHMARKS)) as pool:  # the blind benchmark alone takes most of a minute
        rows = dict(zip(BENCHMARKS, pool.map(lambda name: read_rules(args.ozer, name), BENCHMARKS)))
    lines = {name: Counter(r["group"] for r in rows[name]) for name in BENCHMARKS}
    print(f"examples: {sum(len(t['examples']) for t in packs.values())} of {len(packs)} tools; MASSIVE train: "
          f"{len(train)} lines, {sum(label == NONE for _, label, _ in train)} of them out of scope")
    for spec in args.model:
        encoder = CachedEncoder(parse_model(spec), args.threads, args.cache)
        trained = heads(np, encoder.embed, packs, train, folds, rows)
        print(f"\n== {spec.split('=')[0]}\n\nThe model alone (top 1 / top 3 / AUROC out of scope):")
        for head, by_benchmark in trained.items():
            cells = []
            for name in BENCHMARKS:
                first, third, auroc = alone(np, rows[name], *by_benchmark[name])
                cells.append(f"{name} {first:.1f} / {third:.1f} / {auroc:.2f}")
            print(f"  {head:14} " + "   ".join(cells))
        for name in BENCHMARKS:
            print(f"\nRules and model on {name} ({lines[name]['core']} lines in scope, "
                  f"{lines[name]['outOfScope']} out of scope), percent:")
            for head, policies in (("packs", POLICIES[:2]), ("packs+massive", POLICIES[1:])):
                for policy in policies:
                    result = score(np, rows[name], *trained[head][name], policy)
                    label = policy if policy == "rules" else f"{policy} ({head})"
                    print(f"  {label:30} " + " | ".join(f"{k} {v:.1f}" for k, v in result.items()))


if __name__ == "__main__":
    main()
