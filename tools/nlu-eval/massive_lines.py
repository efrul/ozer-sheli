#!/usr/bin/env python3
"""Requests of people for the learned layer (docs/nlu/learned-layer.md §3): writes nlu-data/phrasings/massive.tsv.

They are the train part of MASSIVE he-IL (Amazon, CC BY 4.0; release 1.1, amazon-massive-dataset-1.1.tar.gz,
1.1/data/he-IL.jsonl). Each line gets the tool that answers it: MASSIVE's intents mapped to our tools as in massive.py,
with the corrections of phrasings.py (people_label). Lines that no tool answers are "none", or "none/" and their topic when
someone may add a skill for it (TOPICS), and those that cannot be told from the intent are left out. So is a request that
is also in nlu-data/benchmark: the layer is tested on those.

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

# What people ask for, and no tool of ours does. A skill for it that is added to the phone starts from these requests.
TOPICS = {
    "email_query": "email_read", "email_sendemail": "email_send", "social_post": "post", "social_query": "feed",
    "general_joke": "joke", "play_game": "game", "music_likeness": "like", "music_dislikeness": "dislike",
    "iot_coffee": "coffee", "iot_cleaning": "vacuum", "iot_wemo_on": "plug_on", "iot_wemo_off": "plug_off",
    "iot_hue_lightchange": "light_color", "takeaway_order": "takeaway", "takeaway_query": "takeaway_status",
    "transport_ticket": "ticket", "transport_query": "ticket", "transport_taxi": "taxi",
}
# Of the taxi requests, read one by one, those that are not: an app, a phone number, a way to a town.
NOT_TAXI = {"12804", "12805", "12545"}


def label(row):
    """The tool of a line, "none" with its topic when it has one, or None when the line is left out."""
    topic = TOPICS.get(row["intent"])
    if row["intent"] == "transport_taxi":
        return None if row["id"] in NOT_TAXI else f"{NONE}/{topic}"
    tool = people_label(row)
    return f"{NONE}/{topic}" if tool == NONE and topic else tool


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
        tool, text = label(row), " ".join(row["utt"].split())
        if row["partition"] != "train" or not tool:
            continue
        if normalize(text) in tests:
            left += 1
        else:
            lines.append((row["id"], tool, text))
    lines.sort(key=lambda line: int(line[0]))
    with open(OUT, "w", encoding="utf-8") as f:
        f.writelines("\t".join(line) + "\n" for line in lines)
    tools = Counter(tool.split("/")[0] for _, tool, _ in lines)
    topics = Counter(tool for _, tool, _ in lines if "/" in tool)
    print(f"{OUT.relative_to(REPO)}: {len(lines)} requests for {len(tools) - 1} tools, {tools[NONE]} of them for none, of "
          f"which {sum(topics.values())} are of {len(topics)} topics; {left} left out, which a benchmark has")


if __name__ == "__main__":
    main()
