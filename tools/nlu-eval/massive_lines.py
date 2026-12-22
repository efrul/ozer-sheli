#!/usr/bin/env python3
"""Requests of people for the learned layer (docs/nlu/learned-layer.md §3): writes nlu-data/phrasings/massive.tsv.

They are the train part of MASSIVE he-IL (Amazon, CC BY 4.0; release 1.1, amazon-massive-dataset-1.1.tar.gz,
1.1/data/he-IL.jsonl). Each line gets the tool that answers it: MASSIVE's intents mapped to our tools as in massive.py,
with the corrections of phrasings.py (people_label). Lines that no tool answers are "none", and those that cannot be told
from the intent are left out. So is a request that is also in nlu-data/benchmark: the layer is tested on those.

Run it again when a tool is added that answers requests which are "none" today, after its intents are mapped there.

    python3 -I tools/nlu-eval/massive_lines.py <path to he-IL.jsonl>
"""
import json
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import normalize  # noqa: E402
from phrasings import people_label  # noqa: E402
from rules_and_model import NONE, REPO  # noqa: E402

OUT = REPO / "nlu-data" / "phrasings" / "massive.tsv"


def rows(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    tests = {normalize(row["text"]) for path in (REPO / "nlu-data" / "benchmark").glob("*/*.jsonl")
             for row in rows(path) if "text" in row}
    lines, left = [], 0
    for row in rows(sys.argv[1]):
        tool, text = people_label(row), " ".join(row["utt"].split())
        if row["partition"] != "train" or not tool:
            continue
        if normalize(text) in tests:
            left += 1
        else:
            lines.append((row["id"], tool, text))
    lines.sort(key=lambda line: int(line[0]))
    with open(OUT, "w", encoding="utf-8") as f:
        f.writelines("\t".join(line) + "\n" for line in lines)
    tools = Counter(tool for _, tool, _ in lines)
    print(f"{OUT.relative_to(REPO)}: {len(lines)} requests for {len(tools) - 1} tools, {tools[NONE]} of them for none; "
          f"{left} left out, which a benchmark has")


if __name__ == "__main__":
    main()
