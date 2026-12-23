#!/usr/bin/env python3
"""Finding the free text of a request with the encoder we already have (docs/nlu/stage2-model.md §2.2).

When a model picks a tool for a phrasing the rules do not know, no template says which words are the song, the item for
the list or the name of the event. This script measures a small layer for that, on the vectors the encoder computes
anyway: a linear score for every word (does it belong to the value?), and then the one run of neighbouring words with
the highest sum. Nothing is added to the download but the weights of that layer.

A word is described by its first and last piece and by the mean of the sentence, and by the first and last piece of
the words next to it. The layer trains on the spans that MASSIVE he-IL marks (annot_utt) for the tools that take free
text, on the examples of our packs that say their params, and on the marked values of nlu-data/phrasings. Writers are
split into three groups as in rules_and_model.py: the test lines of a group are read by a layer that saw no line of that
group.

Usage:
    python3 -I tools/nlu-eval/find_values.py --model e5-small-he-en=MODELS/e5-small-he-en \\
        --massive DATA/1.1/data/he-IL.jsonl

    --model   more than once compares encoders, request by request: a difference counts (*) when
              |only A - only B| > 2 * sqrt(only A + only B). Each is measured with and without the written lines.

Deps: pip install onnxruntime "tokenizers<1.0" numpy scikit-learn pyyaml threadpoolctl
"""
import argparse
import glob
import json
import os
import random
import re
import sys
import warnings
from collections import Counter
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import Encoder, normalize, parse_model  # noqa: E402
from phrasings import star  # noqa: E402
from rules_and_model import FOLDS, REPO, load_massive, massive_label, read_rules  # noqa: E402

# The MASSIVE slots that hold the free text of our tools. Dates, times and numbers are not here: the rules parse them.
FREE = {
    "music.play": {"song_name", "artist_name", "music_genre", "playlist_name", "music_descriptor", "music_album",
                   "podcast_name", "podcast_descriptor", "audiobook_name", "audiobook_author"},
    "calendar.add": {"event_name"},
    "reminders.create": {"event_name"},
    "lists.add": {"list_name", "item_name"},
    "lists.remove": {"list_name", "item_name"},
}
FREE_TYPES = {"text", "contact", "app", "place"}
SPAN = re.compile(r"\[([^:\]]+):([^\]]+)\]")
LR_C = 0.002
OUTCOMES = ("exact", "1-2 words more", "more words", "part of it", "missed")


def annotated(text, slots):
    """The words of an annot_utt ("תנגן את [song_name : בואי]") and, for each, whether it is in one of the slots."""
    words, inside, end = [], [], 0
    for m in SPAN.finditer(text):
        for part, flag in ((text[end:m.start()], 0), (m.group(2), int(m.group(1).strip() in slots))):
            words += part.split()
            inside += [flag] * len(part.split())
        end = m.end()
    rest = text[end:].split()
    return words + rest, inside + [0] * len(rest)


def massive_lines(path, folds):
    """(part, fold, benchmark id, tool, words, inside) of the MASSIVE lines that have a free text."""
    lines = []
    with open(path, encoding="utf-8") as f:
        for row in map(json.loads, f):
            tool = massive_label(row)
            if tool not in FREE:
                continue
            words, inside = annotated(row["annot_utt"], FREE[tool])
            if any(inside):
                name = f"massive-{row['id']}"
                lines.append((row["partition"], folds[name], name, tool, words, inside))
    return lines


def value_at(words, value):
    """The place of a value in a request. Its first word may carry a prefix there ("לסבתא" for "סבתא")."""
    for start in range(len(words) - len(value) + 1):
        said = words[start:start + len(value)]
        if said[1:] == value[1:] and said[0].endswith(value[0]) and len(said[0]) - len(value[0]) <= 2:
            return range(start, start + len(value))
    return range(0)


def pack_tools():
    """Every tool of the packs, with the names of its params that take free text."""
    import yaml

    for path in sorted(glob.glob(str(REPO / "skills" / "*" / "pack.yaml"))):
        with open(path, encoding="utf-8") as f:
            for tool in yaml.safe_load(f).get("tools") or []:
                params = (tool.get("params") or {}).items()
                yield tool, [name for name, spec in params if spec.get("type") in FREE_TYPES]


def flagged(text, values):
    """(words, inside) of a request and the free texts that are said in it."""
    words = normalize(text).split()
    inside = [0] * len(words)
    for value in values:
        if isinstance(value, str) and value:
            for i in value_at(words, normalize(value).split()):
                inside[i] = 1
    return words, inside


def pack_lines():
    """(words, inside) of the packs' examples that say their free-text params."""
    lines = []
    for tool, free in pack_tools():
        for example in tool.get("examples") or []:
            if isinstance(example, dict):
                values = [(example.get("params") or {}).get(name) for name in free]
                lines.append(flagged(example["text"], [v.get("query") if isinstance(v, dict) else v for v in values]))
    return [line for line in lines if any(line[1])]


def written_lines():
    """The same for nlu-data/phrasings, where a param that was said more than once has a list."""
    free, lines = {tool["id"]: names for tool, names in pack_tools()}, []
    with open(REPO / "nlu-data" / "phrasings" / "tools.jsonl", encoding="utf-8") as f:
        for row in map(json.loads, f):
            said = [v for name, v in row.get("values", {}).items() if name in free[row["tool"]]]
            lines.append(flagged(row["text"], [x for v in said for x in (v if isinstance(v, list) else [v])]))
    return [line for line in lines if any(line[1])]


def word_vectors(np, encoder, words):
    """One row per word: its first and last piece, the mean of the sentence, and the neighbours' pieces."""
    start, end = encoder.tok.encode("").ids
    unknown = encoder.tok.token_to_id("<unk>") or encoder.tok.token_to_id("[UNK]")
    ids = [start] + encoder.tok.encode(encoder.prompt.strip(), add_special_tokens=False).ids
    first, last = [], []
    for word in words:
        pieces = encoder.tok.encode(word, add_special_tokens=False).ids or [unknown]
        first.append(len(ids))
        ids += pieces
        last.append(len(ids) - 1)
    ids = np.array([ids + [end]], dtype=np.int64)
    feed = {"input_ids": ids, "attention_mask": np.ones_like(ids)}
    if "token_type_ids" in encoder.inputs:
        feed["token_type_ids"] = np.zeros_like(ids)
    hidden = encoder.sess.run(["last_hidden_state"], feed)[0][0]
    own = np.hstack([hidden[first], hidden[last]])
    edge = np.zeros((1, own.shape[1]), own.dtype)
    mean = np.repeat(hidden.mean(0)[None], len(words), 0)
    return np.hstack([own, mean, np.vstack([edge, own[:-1]]), np.vstack([own[1:], edge])])


def best_run(scores):
    """The run of neighbouring words with the highest sum of scores: (first, last)."""
    best, at = -float("inf"), (0, 0)
    for i in range(len(scores)):
        total = 0.0
        for j in range(i, len(scores)):
            total += scores[j]
            if total > best:
                best, at = total, (i, j)
    return at


def outcome(inside, first, last):
    marked = [i for i, flag in enumerate(inside) if flag]
    low, high = marked[0], marked[-1]
    if (first, last) == (low, high):
        return "exact"
    if first <= low and last >= high:
        return "1-2 words more" if (low - first) + (last - high) <= 2 else "more words"
    return "part of it" if first <= high and last >= low else "missed"


def read_fold(job):
    """Trains the layer without one group of writers, and reads that group's test lines. In its own process."""
    import numpy as np
    from sklearn.linear_model import LogisticRegression
    from threadpoolctl import threadpool_limits

    X, y, test = job
    warnings.filterwarnings("ignore")
    with threadpool_limits(1):
        mean, deviation = X.mean(0), X.std(0) + 1e-6
        layer = LogisticRegression(C=LR_C, max_iter=60).fit((X - mean) / deviation, y)
        return [best_run(layer.decision_function((V - mean) / deviation)) for V in test], np.float32(layer.coef_).nbytes


def found(np, spec, train, ours, packs, test):
    """
    How the layer over one encoder does on every test line: {"packs" or "packs and written": [(outcome, words found)]}.

    ours: the lines of the packs and then the written ones; packs: how many of them are the packs'.
    """
    encoder = Encoder(parse_model(spec), threads=1)
    with ThreadPoolExecutor(os.cpu_count() or 1) as pool:
        def vectors(lines):
            return list(pool.map(lambda words: word_vectors(np, encoder, words).astype(np.float32), lines))

        T, O, Q = vectors(m[4] for m in train), vectors(w for w, _ in ours), vectors(m[4] for m in test)
    jobs, plans = [], {"packs": packs, "packs and written": len(ours)}
    groups = [[i for i, m in enumerate(test) if m[1] == fold] for fold in range(FOLDS)]
    for size in plans.values():
        for fold, group in enumerate(groups):
            known = [i for i, m in enumerate(train) if m[1] != fold]
            X = np.vstack([T[i] for i in known] + O[:size])
            y = np.concatenate([train[i][5] for i in known] + [flags for _, flags in ours[:size]])
            jobs.append((X, y, [Q[i] for i in group]))
    out = {}
    with ProcessPoolExecutor(min(4, os.cpu_count() or 1)) as pool:
        done = pool.map(read_fold, jobs)
        for name in plans:
            out[name] = [None] * len(test)
            for group, (runs, _) in zip(groups, [next(done) for _ in groups]):
                for i, (first, last) in zip(group, runs):
                    _, _, _, _, words, inside = test[i]
                    out[name][i] = outcome(inside, first, last), " ".join(words[first:last + 1])
    return out


def main():
    import numpy as np

    parser = argparse.ArgumentParser(description="Find the free text of a request with a small layer on the encoder.")
    parser.add_argument("--model", action="append", required=True, metavar="NAME=DIR")
    parser.add_argument("--massive", required=True)
    parser.add_argument("--ozer", default=str(REPO / "tools/cli/build/install/ozer/bin/ozer"))
    args = parser.parse_args()
    _, folds = load_massive(args.massive)
    marked = massive_lines(args.massive, folds)
    train = [m for m in marked if m[0] == "train"]
    test = [m for m in marked if m[0] == "test"]
    packs, written = pack_lines(), written_lines()
    executed = {r["id"]: r["executed"] for r in read_rules(args.ozer, "massive")}
    groups = {"all": list(range(len(test)))}
    groups["the rules did not run it"] = [i for i, m in enumerate(test) if not executed.get(m[2], True)]
    for i, m in enumerate(test):
        groups.setdefault(m[3], []).append(i)
    print(f"train: {len(train)} lines of MASSIVE, {len(packs)} of the packs and {len(written)} written")
    base = None
    for spec in args.model:
        for plan, got in found(np, spec, train, packs + written, len(packs), test).items():
            print(f"\n== {spec.split('=')[0]}, {plan}")
            exact = np.array([how == "exact" for how, _ in got])
            base = exact if base is None else base
            for name, group in groups.items():
                share = Counter(got[i][0] for i in group)
                a, b = exact[group], base[group]
                print(f"  {name:26} {len(group):4} lines: "
                      + ", ".join(f"{o} {100 * share[o] / len(group):.0f}%" for o in OUTCOMES)
                      + f" | exact in this only {(a & ~b).sum()}, in the first only {(b & ~a).sum()}{star(a, b)}")
    print("\na sample of the wrong ones of the last (request | marked value | found):")
    wrong = [i for i, (how, _) in enumerate(got) if how in ("part of it", "missed")]
    for i in random.Random(2).sample(wrong, min(10, len(wrong))):
        value = " ".join(w for w, flag in zip(*test[i][4:]) if flag)
        print(f"  {' '.join(test[i][4])}  | {value}  | {got[i][1]}")


if __name__ == "__main__":
    main()
