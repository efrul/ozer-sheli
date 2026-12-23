#!/usr/bin/env python3
"""Writes nlu-data/he/words.yaml: the words that people say, which the rules never take for a misspelling of another word.

They are the words of at least MIN_REQUESTS of the requests in nlu-data/phrasings (docs/nlu/stage1-rules.md §3.1). Run it
after requests are added there:

    python3 tools/nlu-eval/words.py
"""

import json
import re
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PHRASINGS = ROOT / "nlu-data" / "phrasings"
TARGET = ROOT / "nlu-data" / "he" / "words.yaml"

MIN_REQUESTS = 4
MIN_LETTERS = 4  # A shorter word is compared by its sound alone anyway.
WIDTH = 118

# Words that people say, and that mean the word of a sentence which they resemble: another form of the verb that no
# sentence has ("לראות" for "להראות"), or a word that speech recognition writes for it ("להקליד" for "להקליט").
SAME_AS_ANOTHER = set("דולק לראות להציץ תקשר תגובה נפתח משמיע ששמור להקליד תקליד חשבון קיצור נדבר תעתיק סירי".split())

# Words that people say too, though fewer of the requests have them, and that were read as a name which they resemble:
# "תנאי מזג האוויר" opened the book "תניא".
ALSO_SAID = set("תנאי".split())

FINALS = str.maketrans("ךםןףץ", "כמנפצ")
HEADER = """\
# Words that people say. One of them is what it is, and never a misspelling of a word of some sentence that it resembles:
# "קניון" is not "קנינו", and "חתונה" is not "תחנה". Another form of the same word is still read ("קטנים", "קטנות").
# Written by tools/nlu-eval/words.py from the requests in nlu-data/phrasings: do not edit it by hand.
# Spec: docs/nlu/stage1-rules.md §3.1.

words: >-
"""


def requests():
    """Every request of the learning material, once."""
    seen = set()
    for path in sorted(PHRASINGS.iterdir()):
        if path.suffix not in (".tsv", ".txt", ".jsonl"):
            continue
        for line in path.read_text(encoding="utf-8").splitlines():
            if not line.strip() or line.startswith("#"):
                continue
            seen.add(json.loads(line)["text"] if path.suffix == ".jsonl" else line.split("\t")[-1].strip())
    return seen


def main():
    said = Counter()
    spellings = defaultdict(Counter)
    for text in requests():
        for word in set(re.findall(r"[א-ת]+", text)):
            key = word.translate(FINALS)
            said[key] += 1
            spellings[key][word] += 1
    left_out = {word.translate(FINALS) for word in SAME_AS_ANOTHER}
    also = {word.translate(FINALS) for word in ALSO_SAID}
    often = {k for k, n in said.items() if n >= MIN_REQUESTS or k in also}
    keys = [k for k in often if len(k) >= MIN_LETTERS and k not in left_out]
    words = sorted(max(sorted(spellings[k]), key=spellings[k].get) for k in keys)

    lines = [""]
    for word in words:
        if len(lines[-1]) + len(word) + 1 > WIDTH:
            lines.append("")
        lines[-1] += (" " if lines[-1] else "") + word
    TARGET.write_text(HEADER + "".join(f"  {line}\n" for line in lines), encoding="utf-8")
    print(f"{TARGET.relative_to(ROOT)}: {len(words)} words")


if __name__ == "__main__":
    main()
