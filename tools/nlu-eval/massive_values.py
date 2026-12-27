#!/usr/bin/env python3
"""The free text in the requests of people (docs/nlu/learned-layer.md §5): writes nlu-data/phrasings/massive-values.tsv.

A request of massive.tsv for one of KINDS says a title, a song, a person or a place, and MASSIVE marks it (annot_utt). Our
tools cut it a little differently: "פגישה עם דני" is one title here, and an event and a person there. So the value goes from
the first word with a mark of the tool's to the last, when they are next to each other or with one word between them. A line whose
marks do not say one such run is left out.

Run it after massive_lines.py, on the same file. A line has the number of the request in MASSIVE, and the value.

    python3 -I tools/nlu-eval/massive_values.py <path to he-IL.jsonl>

With a folder after it, writes there instead the requests of nlu-data/benchmark/massive that say such a value, each with it,
for `ozer bench --data <folder> --learned DIR`: how often the value is found in requests that were not learned from.
"""
import json
import re
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from massive_lines import OUT as REQUESTS, rows  # noqa: E402
from rules_and_model import REPO  # noqa: E402

OUT = REPO / "nlu-data" / "phrasings" / "massive-values.tsv"

EVENT = {"event_name", "person", "relation", "place_name", "meal_type", "business_name"}
MUSIC = {"song_name", "artist_name", "music_genre", "playlist_name", "music_descriptor", "music_album", "podcast_name",
         "podcast_descriptor", "audiobook_name", "audiobook_author"}
KINDS = {
    "calendar.add": EVENT, "calendar.add.weekly": EVENT, "calendar.add.yearly": EVENT, "calendar.add.google": EVENT,
    "reminders.create": EVENT, "reminders.repeat": EVENT, "music.play": MUSIC, "contacts.number": {"person", "relation"},
    "navigate.to": {"place_name", "business_name", "business_type"}, "map.eta": {"place_name", "business_name"},
    "moovidos.route": {"place_name"},
}
MARK = re.compile(r"\[([^:\]]+):([^\]]+)\]")


def marked(annotated):
    """The words of an annot_utt, and the kind that each is marked with, or None."""
    words, kinds, end = [], [], 0
    for m in MARK.finditer(annotated):
        before, inside = annotated[end:m.start()].split(), m.group(2).split()
        words += before + inside
        kinds += [None] * len(before) + [m.group(1).strip()] * len(inside)
        end = m.end()
    rest = annotated[end:].split()
    return words + rest, kinds + [None] * len(rest)


def value(tool, annotated):
    """The words of the one free text of a request for [tool], or None."""
    words, kinds = marked(annotated)
    ours = KINDS[tool]
    at = [i for i, kind in enumerate(kinds) if kind in ours]
    if not at or (ours is EVENT and "event_name" not in kinds):
        return None
    if any(later - one > 2 for one, later in zip(at, at[1:])):
        return None
    if any(kind and kind not in ours for kind in kinds[at[0]:at[-1]]):
        return None
    first = at[0] + (words[at[0]] == "של")  # "[person : של יוסי]"
    return " ".join(words[first:at[-1] + 1]) or None


# The param that the value is of.
PARAMS = {"calendar": "title", "reminders": "text", "music": "query", "contacts": "contact", "navigate": "destination",
          "map": "destination", "moovidos": "destination"}


def write_test(annotated, folder):
    lines = []
    for row in rows(REPO / "nlu-data" / "benchmark" / "massive" / "massive-he-test.jsonl"):
        tool = row["tool"]
        said = value(tool, annotated[row["id"].split("-")[1]]) if tool in KINDS else None
        if said:
            lines.append(json.dumps({**row, "params": {PARAMS[tool.split(".")[0]]: said}}, ensure_ascii=False))
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "values.jsonl").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"{folder / 'values.jsonl'}: {len(lines)} requests")


def main():
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    annotated = {row["id"]: row["annot_utt"] for row in rows(sys.argv[1])}
    if len(sys.argv) == 3:
        write_test(annotated, Path(sys.argv[2]))
        return
    lines = []
    for line in REQUESTS.read_text(encoding="utf-8").splitlines():
        number, tool, text = line.split("\t")
        said = value(tool, annotated[number]) if tool in KINDS else None
        if said and f" {said} " in f" {text} ":
            lines.append((number, tool, said))
    OUT.write_text("".join(f"{number}\t{said}\n" for number, _, said in lines), encoding="utf-8")
    print(f"{OUT.relative_to(REPO)}: {len(lines)} values, {dict(Counter(tool for _, tool, _ in lines))}")


if __name__ == "__main__":
    main()
