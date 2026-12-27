#!/usr/bin/env python3
"""What an encoder adds to the learned layer as the app has it today (docs/nlu/stage2-model.md §2.4).

The network is the one of core/nlu (NetLearner.kt), written again in Python: the same letters, layers, weights of the
lines and raises. With an encoder, the vector of a request is a second input of the middle layer, next to its letters.
Everything after the guess is the app's own code: the guesses go to `ozer bench --guesses`, and what the assistant does
with each request comes back from Decisions.kt.

The tests are those of learned-layer.md §6: 1,633 requests of people from MASSIVE and 336 fresh ones, each answered by a
network that learned nothing from its writer, and our own he, blind and transit. Every number is the mean over --seeds.

Usage:
    ./gradlew :tools:cli:installDist
    tools/cli/build/install/ozer/bin/ozer learn -o build/learned --lines build/lines.tsv
    python3 -I tools/nlu-eval/net_and_model.py --massive DATA/1.0/data/he-IL.jsonl --cache CACHE \\
        --model letters --model e5-small-he-en=MODELS/e5-small-he-en

    --model letters    the network of the app, with no encoder.
    --model NAME=DIR   as in compare_encoders.py. NAME!=DIR leaves the letters out.
    --added FILE       more requests to answer with the network that learned everything: JSONL as in nlu-data/benchmark.
    --keep DIR         keep the guesses and the decisions of each model and seed. Guesses that are there are judged again.

Deps: pip install onnxruntime "tokenizers<1.0" numpy numba threadpoolctl
"""
import argparse
import json
import math
import os
import re
import subprocess
import sys
import tempfile
import unicodedata
import zlib
from collections import Counter
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import CachedEncoder, parse_model  # noqa: E402

REPO = Path(__file__).resolve().parents[2]
BENCHMARK = REPO / "nlu-data" / "benchmark"
TESTS = {"people": BENCHMARK / "massive" / "accepted.tsv", "fresh": BENCHMARK / "massive" / "fresh.tsv"}
OWN = ("he", "blind", "transit")
NONE, SEARCH = "none", "web.search"
FOLDS = 3

# NetLearner.kt, ToolNet.kt, Letters.kt and LearningLine.kt
SIZE, WIDTH, PASSES, BATCH, RATE, FIRST, LEAST, KEPT, HELD = 16_384, 128, 12, 32, 0.004, 200, 0.02, 0.7, 0.01
FEW, NONE_TIMES, UNHEARD = 40, 2.0, 1.0
AROUND_WORDS = ".,?!:;…-\"'׳״()[]{}<>"


def is_none(tool):
    return tool == NONE or tool.startswith(NONE + "/")


def letters(text):
    """(places, values) of Letters.kt for a normalized text."""
    groups = Counter()
    for word in text.split(" "):
        word = word.strip(AROUND_WORDS)
        if word:
            word = " " + "".join("0" if c.isdigit() else c for c in word) + " "
            groups.update(zlib.crc32(word[i:i + n].encode()) for n in range(2, 6) for i in range(len(word) - n + 1))
    sums = Counter()
    for code, count in groups.items():
        sums[code % SIZE] += math.sqrt(count) if code >> 31 else -math.sqrt(count)
    length = math.sqrt(sum(v * v for v in sums.values())) or 1.0
    return list(sums), [v / length for v in sums.values()]


def normalize(text):
    """HebrewNormalizer.normalize, for the signs that requests have."""
    text = unicodedata.normalize("NFKD", text)
    text = "".join(c for c in text if unicodedata.category(c) not in ("Mn", "Cf"))
    text = re.sub("[־‐-―−]", "-", text)
    text = re.sub("(?<=[א-ת])(\"|''|[“”„])(?=[א-ת])", "״", text)
    text = re.sub("(?<=[א-ת])['’‘`´]", "׳", text)
    return " ".join(text.lower().split())


def weight(count):
    return math.sqrt(max(count, FEW))


def compiled():
    """The loop of NetLearner.kt, as machine code (the first call compiles it, and numba keeps it)."""
    import numba
    import numpy as np

    @numba.njit(fastmath=True, cache=True)
    def move(weights, slopes, means, squares, full_mean, full_square, rate, held):
        for i in range(len(weights)):
            slope = slopes[i] / np.float32(BATCH)
            slopes[i] = 0
            means[i] = np.float32(0.9) * means[i] + np.float32(0.1) * slope
            squares[i] = np.float32(0.999) * squares[i] + np.float32(0.001) * slope * slope
            way = means[i] / full_mean / (np.sqrt(squares[i] / full_square) + np.float32(1e-8))
            weights[i] -= rate * (way + held * weights[i])

    @numba.njit(fastmath=True, cache=True)
    def loop(places, values, ends, vectors, right, drawn, middle, middle_bias, dense, output, output_bias, seed):
        np.random.seed(seed)
        tools, zeros, wide = output.shape[1], np.zeros_like, vectors.shape[1]
        weights = [middle, middle_bias, dense, output, output_bias]
        slopes, means, squares = [[zeros(w) for w in weights] for _ in range(3)]
        total, back, scores = np.zeros(WIDTH, np.float32), np.zeros(WIDTH, np.float32), np.zeros(tools, np.float32)
        touched, known = np.zeros(SIZE, np.bool_), np.zeros(SIZE, np.bool_)
        steps = len(drawn)
        for step in range(1, steps + 1):
            for line in drawn[step - 1]:
                total[:] = middle_bias[0]
                for i in range(ends[line], ends[line + 1]):
                    weight, value = middle[places[i]], values[i]
                    for u in range(WIDTH):
                        total[u] += value * weight[u]
                for d in range(wide):
                    weight, value = dense[d], vectors[line, d]
                    for u in range(WIDTH):
                        total[u] += value * weight[u]
                scores[:] = output_bias[0]
                for u in range(WIDTH):
                    total[u] = total[u] / np.float32(KEPT) if total[u] > 0 and np.random.random() < KEPT else 0
                    if total[u] != 0:
                        weight, value = output[u], total[u]
                        for t in range(tools):
                            scores[t] += value * weight[t]
                top = scores.max()
                for t in range(tools):
                    scores[t] = np.exp(scores[t] - top)
                scores /= scores.sum()
                scores[right[line]] -= 1
                for u in range(WIDTH):
                    slope = np.float32(0)
                    if total[u] != 0:
                        weight, of, value = output[u], slopes[3][u], total[u]
                        for t in range(tools):
                            of[t] += value * scores[t]
                            slope += weight[t] * scores[t]
                    back[u] = slope / np.float32(KEPT)
                slopes[4][0] += scores
                slopes[1][0] += back
                for i in range(ends[line], ends[line + 1]):
                    touched[places[i]] = True
                    of, value = slopes[0][places[i]], values[i]
                    for u in range(WIDTH):
                        of[u] += value * back[u]
                for d in range(wide):
                    of, value = slopes[2][d], vectors[line, d]
                    for u in range(WIDTH):
                        of[u] += value * back[u]
            part = step / FIRST if step < FIRST else max(LEAST, 1 - (step - FIRST) / max(steps - FIRST, 1))
            rate = np.float32(RATE * part)
            full_mean, full_square = np.float32(1 - 0.9 ** step), np.float32(1 - 0.999 ** step)
            for w in range(5):
                held = np.float32(HELD if w in (0, 2, 3) else 0)
                for r in range(len(weights[w])):
                    if w == 0:
                        if not touched[r]:
                            continue
                        touched[r], known[r] = False, True
                    move(weights[w][r], slopes[w][r], means[w][r], squares[w][r], full_mean, full_square, rate, held)
        return known

    return loop


def learn(job):
    """Learns one network, and returns its tools and what it guesses for the asked requests. In its own process."""
    import numpy as np
    from threadpoolctl import threadpool_limits

    texts, tools, heard, vectors, asked, asked_vectors, with_letters, seed = job
    random = np.random.default_rng(seed)
    names = sorted(set(tools))
    row = {tool: i for i, tool in enumerate(names)}
    counts = Counter(tools)
    each = {t: weight(n) / n * (NONE_TIMES if t == NONE else 1) for t, n in counts.items()}
    shares = np.array([each[t] for t in tools])
    if vectors is None:
        vectors, asked_vectors = (np.zeros((len(t), 0), np.float32) for t in (texts, asked))

    def read(texts):
        found = [letters(t) if with_letters else ([], []) for t in texts]
        return (np.array([i for p, _ in found for i in p], np.int64),
                np.array([x for _, v in found for x in v], np.float32), np.cumsum([0] + [len(p) for p, _ in found]))

    def start(rows, columns, std):
        return (random.normal(size=(rows, columns)) * std).astype(np.float32)

    middle, dense, output = (
        start(SIZE, WIDTH, 0.35), start(vectors.shape[1], WIDTH, 0.35), start(WIDTH, len(names), 1 / math.sqrt(WIDTH)))
    middle_bias, output_bias = np.zeros((1, WIDTH), np.float32), np.zeros((1, len(names)), np.float32)
    steps = max(PASSES * len(texts) // BATCH, 1)
    drawn = random.choice(len(texts), size=(steps, BATCH), p=shares / shares.sum())
    right = np.array([row[t] for t in tools])
    known = compiled()(*read(texts), vectors, right, drawn, middle, middle_bias, dense, output, output_bias, seed)
    middle[~known] = 0

    most = max(weight(n) for n in counts.values())
    spoken = {t for t, h in zip(tools, heard) if h}
    raises = [0.0 if is_none(t) else -math.log(weight(counts[t]) / most) + (UNHEARD if t not in spoken else 0.0)
              for t in names]
    places, values, ends = read(asked)
    with threadpool_limits(1):
        total = asked_vectors @ dense + middle_bias
        for i in range(len(asked)):
            total[i] += values[ends[i]:ends[i + 1]] @ middle[places[ends[i]:ends[i + 1]]]
        scores = np.maximum(total, 0) @ output + output_bias + np.array(raises, np.float32)
        P = np.exp(scores - scores.max(1, keepdims=True))
        return names, P / P.sum(1, keepdims=True)


# ----------------------------------------------------------------------------------------------------------- the tests


def read_jsonl(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def load_accepted(path):
    with open(path, encoding="utf-8") as f:
        next(f)
        return {line.split("\t")[0]: line.split("\t")[1].split() for line in f}


def write_tests(folder, massive, fresh, added):
    """All the tests as one folder for `ozer bench`: {id: the name of its test}."""
    where = {}
    files = {"people": [BENCHMARK / "massive" / "massive-he-test.jsonl"]}
    files.update({name: sorted((BENCHMARK / name).glob("*.jsonl")) for name in OWN})
    if added:
        files["added"] = [Path(added)]
    for name, paths in files.items():
        rows = [r for path in paths for r in read_jsonl(path) if not r.get("plan") and r["id"] not in where]
        where.update((r["id"], name) for r in rows)
        write_jsonl(folder / f"{name}.jsonl", rows)
    asked = [{"id": f"massive-{r['id']}", "text": r["utt"].strip(), "tool": None, "tags": ["out-of-scope"]}
             for r in massive if f"massive-{r['id']}" in fresh]
    where.update((r["id"], "fresh") for r in asked)
    write_jsonl(folder / "fresh.jsonl", asked)
    return where


def write_jsonl(path, rows):
    with open(path, "w", encoding="utf-8") as f:
        f.writelines(json.dumps(r, ensure_ascii=False) + "\n" for r in rows)


def bench(ozer, folder, *options):
    run = subprocess.run([ozer, "bench", "--data", str(folder), *options], cwd=REPO, capture_output=True, text=True,
                         check=False)
    if "Wrote" not in run.stdout:
        sys.exit(f"ozer bench failed: {run.stderr or run.stdout}")


def judge(rows, alone, accepted, where):
    """{test: {number: its value}} of what the assistant did, next to what it does with the rules `alone`."""
    out = {}
    for test in ("people", "fresh", *OWN):
        n = Counter()
        for r in rows:
            if where[r["id"]] != test:
                continue
            right = accepted.get(r["id"], [r["tool"] or NONE])
            did, offered = r["does"], [x["tool"] for x in r["readings"]]
            if right == [NONE]:
                n["nothing"] += 1
                n["ran"] += did == "run"
                n["offered"] += did != "run" and bool(set(offered) - {SEARCH})
            elif NONE not in right:
                n["all"] += 1
                hit = bool(set(offered) & set(right))
                n["got"] += hit
                n["first"] += bool(offered) and offered[0] in right
                n["wrong"] += did == "run" and not hit
                was = alone[r["id"]]
                n["vain"] += was["does"] == "run" and was["readings"][0]["tool"] in right and did != "run"
        out[test] = {k: 100 * n[k] / n["all"] for k in ("got", "first", "wrong", "vain")}
        out[test].update({k: 100 * n[k] / max(n["nothing"], 1) for k in ("ran", "offered")})
    return out


def main():
    import numpy as np

    parser = argparse.ArgumentParser(description="What an encoder adds to the learned layer.")
    parser.add_argument("--model", action="append", required=True, metavar="letters|NAME=DIR")
    parser.add_argument("--massive", required=True)
    parser.add_argument("--lines", default=str(REPO / "build/lines.tsv"))
    parser.add_argument("--ozer", default=str(REPO / "tools/cli/build/install/ozer/bin/ozer"))
    parser.add_argument("--added")
    parser.add_argument("--cache")
    parser.add_argument("--keep")
    parser.add_argument("--seeds", type=int, default=3)
    parser.add_argument("--threads", type=int, default=4)
    args = parser.parse_args()
    for folder in (args.cache, args.keep):
        if folder:
            os.makedirs(folder, exist_ok=True)

    with open(args.lines, encoding="utf-8") as f:
        lines = [line.rstrip("\n").split("\t") for line in f]
    massive = read_jsonl(args.massive)
    writers = [w for w, _ in Counter(r["worker_id"] for r in massive).most_common()]
    fold = {w: i % FOLDS for i, w in enumerate(writers)}
    fold_of = {r["id"]: fold[r["worker_id"]] for r in massive}
    accepted = {}
    for path in TESTS.values():
        accepted.update(load_accepted(path))
    fresh = load_accepted(TESTS["fresh"])

    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp) / "tests"
        folder.mkdir()
        where = write_tests(folder, massive, fresh, args.added)
        rows = [r for name in ("people", "fresh", *OWN, "added") if (folder / f"{name}.jsonl").exists()
                for r in read_jsonl(folder / f"{name}.jsonl")]
        normal = {r["text"]: normalize(r["text"]) for r in rows}

        # Which groups of writers said each request of people. The lines have the text, and massive.tsv its number.
        said = {}
        by_text = {}
        for r in massive:
            by_text.setdefault(" ".join(r["utt"].lower().split()), set()).add(fold[r["worker_id"]])
        for tool, source, text in lines:
            if source == "heard":
                said[text] = by_text.get(text) or set()
        lost = sum(not folds for folds in said.values())
        # A line whose writer is not known (its text was normalized) belongs to all of them: it is left out of each fold.
        print(f"{len(lines)} lines, {len(rows)} requests; writers unknown for {lost} lines", flush=True)

        people = [r for r in rows if where[r["id"]] in TESTS]
        groups = [([r["text"] for r in people if fold_of[r["id"].removeprefix("massive-")] == k],
                   [i for i, (_, source, text) in enumerate(lines)
                    if source != "heard" or (said[text] and k not in said[text])]) for k in range(FOLDS)]
        groups.append(([r["text"] for r in rows if where[r["id"]] not in TESTS], list(range(len(lines)))))

        texts = sorted({text for _, _, text in lines} | set(normal.values()))
        at = {text: i for i, text in enumerate(texts)}
        kept = Path(args.keep or tmp)
        guessed = kept / "guesses"
        guessed.mkdir(exist_ok=True)
        names = []
        with ProcessPoolExecutor(args.threads) as pool:
            for spec in args.model:
                V, with_letters = None, True
                if spec != "letters":
                    with_letters = "!=" not in spec
                    V = CachedEncoder(parse_model(spec.replace("!=", "=")), args.threads, args.cache).embed(texts)
                    seen = V[[at[text] for _, _, text in lines]]
                    V = ((V - seen.mean(0)) / seen.std(0) / V.shape[1] ** 0.5).astype(np.float32)

                def job(asked, use, seed):
                    chosen = [lines[i] for i in use]
                    asked = [normal[t] for t in asked]
                    known, wanted = (None, None) if V is None else (
                        V[[at[text] for _, _, text in chosen]], V[[at[text] for text in asked]])
                    return ([text for _, _, text in chosen], [tool for tool, _, _ in chosen],
                            [source == "heard" for _, source, _ in chosen], known, asked, wanted, with_letters, seed)

                jobs = [(seed, asked, job(asked, use, seed)) for seed in range(args.seeds) for asked, use in groups]
                guesses = [{} for _ in range(args.seeds)]
                for (seed, asked, _), (outputs, P) in zip(jobs, pool.map(learn, [j for _, _, j in jobs])):
                    for text, p in zip(asked, P):
                        guesses[seed].setdefault(text, {  # people first: their networks did not see the request
                            "text": text,
                            "tools": {t: float(x) for t, x in zip(outputs, p) if not is_none(t) and x > 1e-4},
                            "none": float(sum(x for t, x in zip(outputs, p) if is_none(t))),
                        })
                names.append(spec.split("=")[0].replace("!", "-only"))
                for seed, guess in enumerate(guesses):
                    write_jsonl(guessed / f"{names[-1]}@{seed}.jsonl", guess.values())
                print(f"learned {names[-1]}", flush=True)
        bench(args.ozer, folder, "--guesses", str(guessed), "--decisions", str(kept / "does"))
        alone = {r["id"]: r for r in read_jsonl(kept / "does" / "alone.jsonl")}
        print_table("the rules alone", [judge(list(alone.values()), alone, accepted, where)])
        for name in names:
            print_table(name, [judge(read_jsonl(kept / "does" / f"{name}@{seed}.jsonl"), alone, accepted, where)
                               for seed in range(args.seeds)])


def print_table(name, found):
    """got: the right action was run or offered. first: it was the first. vain: asked although the rules were right."""
    print(f"== {name}")
    for test in found[0]:
        cells = []
        for key in found[0][test]:
            values = [f[test][key] for f in found]
            mean = sum(values) / len(values)
            cells.append(f"{key} {mean:.1f}" + (f" ({min(values):.1f}-{max(values):.1f})" if key == "got" else ""))
        print(f"  {test:8} " + ", ".join(cells), flush=True)


if __name__ == "__main__":
    main()
