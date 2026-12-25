#!/usr/bin/env python3
"""Keep only the Hebrew and English pieces of multilingual-e5-small (docs/nlu/stage2-model.md §2.2, roadmap 0.6).

The model reads about a hundred languages, and most of its file is a table with one vector for each of its 250,002
word pieces. This script keeps the rows that Hebrew and English need and renumbers the tokenizer. Nothing is trained:
a request whose pieces were all kept gets the same vector as before.

What is kept, chosen from word lists and never from the benchmark:
1. The pieces of the most common words of wordfreq: Hebrew (--hebrew), also with ב ל מ ה ו כ ש before the first
   20,000 of them, and English (--english), also capitalized.
2. Every piece made of Hebrew letters, of one or two symbols, or of up to four digits.
3. The special pieces (<s>, <pad>, </s>, <unk>, <mask>).

Usage:
    python3 -I tools/nlu-eval/trim_vocab.py MODELS/e5-small MODELS/e5-small-he-en \\
        --check nlu-data/benchmark/he nlu-data/benchmark/blind nlu-data/benchmark/massive

    SRC  the model as compare_encoders.py wants it: onnx/model_quantized.onnx (int8) and tokenizer.json.
    OUT  a new directory in the same layout, so that every script here reads it (--model e5-small-he-en=OUT), and
         kept.json: the old number of every piece, in the new order (to_litert.py cuts the original weights with it).

--check compares the two models on the requests of a benchmark folder: how many are split into the same pieces, which
pieces were lost, and how far apart the vectors are.

Deps: pip install onnx onnxruntime "tokenizers<1.0" numpy wordfreq
"""
import argparse
import glob
import json
import os
import re
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import Encoder, normalize, parse_model  # noqa: E402

ONNX = os.path.join("onnx", "model_quantized.onnx")
PREFIXES = "בלמהוכש"
PREFIXED = 20_000
HEBREW_PIECE = re.compile(r"^▁?[\u05d0-\u05ea\u05f3\u05f4\"'־-]+$")
SYMBOL_PIECE = re.compile(r"^▁?[\x21-\x7e\u05b0-\u05f4\u2010-\u2026\u20aa\u20ac°×÷]{1,2}$")
NUMBER_PIECE = re.compile(r"^▁?[0-9.,:/%-]{1,4}$")


def words(hebrew, english):
    from wordfreq import top_n_list

    he, en = top_n_list("he", hebrew), top_n_list("en", english)
    return he + [p + w for w in he[:PREFIXED] for p in PREFIXES] + en + [w.capitalize() for w in en]


def choose(tokenizer, spec, hebrew, english):
    """The numbers of the pieces to keep, sorted."""
    vocab = spec["model"]["vocab"]
    keep = {i for i in range(4)} | {a["id"] for a in spec["added_tokens"]}
    texts = words(hebrew, english)
    for start in range(0, len(texts), 5000):
        for e in tokenizer.encode_batch(texts[start:start + 5000], add_special_tokens=False):
            keep.update(e.ids)
    for i, (piece, _) in enumerate(vocab):
        if piece == "▁" or any(p.match(piece) for p in (HEBREW_PIECE, SYMBOL_PIECE, NUMBER_PIECE)):
            keep.add(i)
    return sorted(keep)


def renumber(node, new):
    """The `ids` lists of the tokenizer's post-processor (the special pieces around a text)."""
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "ids" and isinstance(value, list):
                node[key] = [new[i] for i in value]
            else:
                renumber(value, new)
    elif isinstance(node, list):
        for value in node:
            renumber(value, new)


def write_tokenizer(spec, keep, path):
    new = {old: i for i, old in enumerate(keep)}
    vocab = spec["model"]["vocab"]
    spec["model"]["vocab"] = [vocab[i] for i in keep if i < len(vocab)]
    spec["model"]["unk_id"] = new[spec["model"]["unk_id"]]
    for added in spec["added_tokens"]:
        added["id"] = new[added["id"]]
    renumber(spec.get("post_processor"), new)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(spec, f, ensure_ascii=False)


def write_model(source, keep, path):
    import onnx
    from onnx import numpy_helper

    model = onnx.load(source)
    tables = [t for t in model.graph.initializer if len(t.dims) == 2 and t.dims[0] >= 250_000]
    if len(tables) != 1:
        sys.exit(f"expected one table of word pieces in {source}, found {len(tables)}")
    rows = numpy_helper.to_array(tables[0])
    tables[0].CopyFrom(numpy_helper.from_array(rows[keep].copy(), tables[0].name))
    onnx.save(model, path)


def requests(folder):
    """The texts of a benchmark folder, or of a folder of folders of one."""
    files = sorted(glob.glob(os.path.join(folder, "*.jsonl")))
    if not files:
        sys.exit(f"no *.jsonl in {folder}")
    return [normalize(json.loads(line)["text"]) for f in files for line in open(f, encoding="utf-8") if line.strip()]


def check(source, out, folder):
    import numpy as np

    old, new = (Encoder(parse_model(f"e5-small={d}"), threads=2) for d in (source, out))
    kept = set(new.tok.get_vocab())
    texts = requests(folder)
    pairs = [(old.tok.encode(old.prompt + t).tokens, new.tok.encode(new.prompt + t).tokens) for t in texts]
    same = [t for t, (a, b) in zip(texts, pairs) if a == b]
    lost = Counter(p for a, _ in pairs for p in a if p not in kept)
    print(f"{folder}: {len(same)} of {len(texts)} requests split into the same pieces "
          f"({100 * len(same) / len(texts):.1f}%); pieces lost: {dict(lost.most_common(12))}")
    apart = max(float(np.abs(old.embed_one(t) - new.embed_one(t)).max()) for t in same[:400])
    print(f"  the same pieces, {min(400, len(same))} requests: largest difference in a vector {apart:.6f}")


def main():
    parser = argparse.ArgumentParser(description="Keep only the Hebrew and English pieces of multilingual-e5-small.")
    parser.add_argument("source")
    parser.add_argument("out")
    parser.add_argument("--hebrew", type=int, default=60_000, help="Hebrew words from wordfreq")
    parser.add_argument("--english", type=int, default=30_000, help="English words from wordfreq")
    parser.add_argument("--check", nargs="*", default=[], metavar="DIR", help="benchmark folders")
    args = parser.parse_args()
    from tokenizers import Tokenizer

    tokenizer = Tokenizer.from_file(os.path.join(args.source, "tokenizer.json"))
    tokenizer.no_padding()
    tokenizer.no_truncation()
    with open(os.path.join(args.source, "tokenizer.json"), encoding="utf-8") as f:
        spec = json.load(f)
    before = len(spec["model"]["vocab"])
    keep = choose(tokenizer, spec, args.hebrew, args.english)
    os.makedirs(os.path.join(args.out, "onnx"), exist_ok=True)
    write_tokenizer(spec, keep, os.path.join(args.out, "tokenizer.json"))
    write_model(os.path.join(args.source, ONNX), keep, os.path.join(args.out, ONNX))
    with open(os.path.join(args.out, "kept.json"), "w", encoding="utf-8") as f:
        json.dump(keep, f)
    print(f"pieces: {before:,} -> {len(spec['model']['vocab']):,}")
    for name in (ONNX, "tokenizer.json"):
        a, b = (os.path.getsize(os.path.join(d, name)) / 1e6 for d in (args.source, args.out))
        print(f"{name}: {a:.1f}MB -> {b:.1f}MB")
    for folder in args.check:
        check(args.source, args.out, folder)


if __name__ == "__main__":
    main()
