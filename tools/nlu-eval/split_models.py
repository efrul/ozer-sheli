#!/usr/bin/env python3
"""Small language models on requests of several steps, two ways (docs/research/planner-0.7.md):

  split   the model writes the request as separate simple requests, and the assistant's own engine reads each of them
  plan    the model gets the ten likeliest tools ("tools" in the file) and writes the plan itself: tools and values

Both get JSON that llama.cpp holds to a schema, the same examples for every model, and temperature 0. `ask` runs a model
on the CPU with `llama-server` and saves its answers, with the time of each and the memory at its peak. `mark` compares
them with the plans of the file, by what the engine makes of each part (split) or by the tools and values (plan). Split is
marked twice: the parts as the model wrote them, and only when the engine finds all of them clear or has no plan of its own.

    python3 tools/nlu-eval/split_models.py ask smartilm --requests requests-0.7.jsonl --out answers/
    python3 tools/nlu-eval/split_models.py ask my.gguf --requests requests-0.7.jsonl --out answers/ --threads 4
    python3 tools/nlu-eval/split_models.py mark answers/ --requests requests-0.7.jsonl --learned build/learned

`ask` needs llama.cpp (`llama-server`), pyyaml, and huggingface.co for the models of MODELS. `mark` needs the `ozer` CLI and
`ozer learn`. Weights and answers stay outside the repository.
"""

import argparse
import json
import re
import statistics
import subprocess
import time
import urllib.request
from collections import Counter
from pathlib import Path

from split_requests import ANSWER, ROOT, accepted, mark_automation, mark_parts, mark_whole, readings, table, whole

# As `llama-server -hf` takes them. SmartiLM is under the Gemma terms, the others are Apache 2.0. Dicta publishes GGUF files
# of the 1.7B that thinks, and not of the one that follows instructions, so its file is one that somebody else made.
MODELS = {
    "smartilm": "EMD123/SmartiLM-Nano-176M-GGUF:Q8_0",
    "qwen3.5-0.8b": "unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M",
    "dictalm-1.7b": "EMD123/DictaLM-3.0-1.7B-Instruct-Q4_K_M-GGUF",
    "gemma4-e2b": "google/gemma-4-E2B-it-qat-q4_0-gguf",
}
PORT = 8177
WAIT = 1800  # seconds for a model to come down and load

SPLIT = f"""You rewrite a Hebrew request to a phone assistant as the separate simple requests that it is made of.
- "parts": every request on its own, in the order that they should be done, in Hebrew, with the user's words. Each must be clear when it is read alone: instead of "אותו", "לה" or "לשם" write what they speak of.
- When a part uses the answer of the part before it, write {ANSWER} in its place.
- "when": the words that say when it should happen by itself ("כשאני מגיע הביתה", "כל בוקר בשבע"), with their conditions. null when it should be done now.
- One request stays one part, as it was said, also when it has "ו" inside a message, a list or a name.
Add nothing and leave nothing out."""
SPLIT_EXAMPLES = [
    ("תכבי את הרדיו ותגידי לי מתי שקיעה", None, ["תכבי את הרדיו", "תגידי לי מתי שקיעה"]),
    ("תזכיר לי לקנות עגבניות ומלפפונים", None, ["תזכיר לי לקנות עגבניות ומלפפונים"]),
    ("תפתח את היומן אבל קודם תשתיק את הטלפון", None, ["תשתיק את הטלפון", "תפתח את היומן"]),
    ("תתקשרי ליוסי ואם הוא לא עונה תכתבי לו שאני בדרך", None, ["תתקשרי ליוסי", "תכתבי ליוסי שאני בדרך"]),
    ("תכתוב לרינה מתי יוצאת שבת", None, ["מתי יוצאת שבת", f"תכתוב לרינה הודעה {ANSWER}"]),
    ("כשאני נכנס לבית הכנסת תעביר לשקט ותוריד בהירות", "כשאני נכנס לבית הכנסת", ["תעביר לשקט", "תוריד בהירות"]),
]
SPLIT_SCHEMA = {
    "type": "object",
    "properties": {
        "when": {"anyOf": [{"type": "null"}, {"type": "string"}]},
        "parts": {"type": "array", "items": {"type": "string"}, "minItems": 1, "maxItems": 5},
    },
    "required": ["when", "parts"],
    "additionalProperties": False,
}

PLAN = """You turn a Hebrew request to a phone assistant into a plan: the tools to run, in order, with their values.
Use only the tools that are listed. Copy texts and names in Hebrew as they were said. Times are HH:MM, dates YYYY-MM-DD, a day with an hour YYYY-MM-DD HH:MM, durations are seconds, and it is now Wednesday 2026-12-16 18:00. Leave out a value that was not said. When a step uses the answer of an earlier step, write "$1" for the first.
When no tool can do a part, leave the part out. When no tool can do any of it, return no steps."""
PLAN_EXAMPLES = [
    ("תכבי את הפנס ותעירי אותי בשבע", ["torch.set", "alarm.set", "timer.set"],
     [("torch.set", {"state": "off"}), ("alarm.set", {"time": "07:00"})]),
    ("תזמיני לי פרחים לאמא", ["lists.add", "phone.call"], []),
]
SKIPPED = ("auto",)  # Triggers are not in the learned layer, so there is no short list of them for `plan`.


# ---- ask ------------------------------------------------------------------------------------------------------------

def tools():
    """Every tool of the packs: its line in the prompt, and the schema of a step that calls it."""
    import yaml  # BaseLoader: "on" and "off" are ids here, not true and false.

    found = {}
    for pack in sorted((ROOT / "skills").glob("*/pack.yaml")):
        for tool in yaml.load(pack.read_text(encoding="utf-8"), yaml.BaseLoader).get("tools", []):
            params = tool.get("params") or {}
            args = {name: {"type": ["string", "number"]} for name in params}
            for name, param in params.items():
                ids = param.get("values")
                if isinstance(ids, dict):
                    ids = list(ids)
                elif isinstance(ids, list):
                    ids = [value.get("id") if isinstance(value, dict) else value for value in ids]
                if ids and all(isinstance(value, str) for value in ids):
                    args[name] = {"enum": ids}
            shown = ", ".join(name + (f"={'|'.join(a['enum'][:12])}" if "enum" in a else "") for name, a in args.items())
            found[tool["id"]] = (
                f"{tool['id']}({shown}): {tool['name']['he']}. {tool['description']['he'].split('. ')[0]}",
                {"type": "object", "properties": {
                    "tool": {"const": tool["id"]},
                    "args": {"type": "object", "properties": args, "additionalProperties": False},
                }, "required": ["tool", "args"], "additionalProperties": False},
            )
    return found


def split_messages(line, taught=False):
    """The instructions, the examples and the request. A model that `split_train.py` taught gets the request alone."""
    if taught:
        return [{"role": "user", "content": line["text"]}], SPLIT_SCHEMA
    messages = [{"role": "system", "content": SPLIT}]
    for text, when, parts in SPLIT_EXAMPLES:
        messages += [{"role": "user", "content": text},
                     {"role": "assistant", "content": json.dumps({"when": when, "parts": parts}, ensure_ascii=False)}]
    return messages + [{"role": "user", "content": line["text"]}], SPLIT_SCHEMA


def plan_messages(line, known):
    def asked(text, ids):
        return "Tools:\n" + "\n".join(known[i][0] for i in ids) + f"\nRequest: {text}"

    messages = [{"role": "system", "content": PLAN}]
    for text, ids, steps in PLAN_EXAMPLES:
        answer = {"steps": [{"tool": tool, "args": args} for tool, args in steps]}
        messages += [{"role": "user", "content": asked(text, ids)},
                     {"role": "assistant", "content": json.dumps(answer, ensure_ascii=False)}]
    ids = [tool for tool in line["tools"] if tool in known]
    schema = {"type": "object", "properties": {"steps": {
        "type": "array", "items": {"anyOf": [known[tool][1] for tool in ids]}, "maxItems": 5}},
        "required": ["steps"], "additionalProperties": False}
    return messages + [{"role": "user", "content": asked(line["text"], ids)}], schema


def post(path, body, timeout=600):
    request = urllib.request.Request(f"http://127.0.0.1:{PORT}{path}", json.dumps(body).encode(),
                                     {"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(request, timeout=timeout))


def answer(messages, schema):
    start = time.time()
    out = post("/v1/chat/completions", {
        "messages": messages, "temperature": 0, "max_tokens": 400, "cache_prompt": True,
        "chat_template_kwargs": {"enable_thinking": False},
        "response_format": {"type": "json_schema", "json_schema": {"name": "answer", "schema": schema, "strict": True}},
    })
    return out["choices"][0]["message"]["content"], time.time() - start, out.get("usage", {})


def ask(args):
    model = MODELS.get(args.model, args.model)
    source = ["-m", model] if Path(model).is_file() else ["-hf", model]
    name = args.name or (args.model if args.model in MODELS else Path(model).stem)
    lines = [json.loads(line) for line in args.requests.open(encoding="utf-8") if line.strip()]
    known = tools()
    args.out.mkdir(parents=True, exist_ok=True)
    server = None
    if not args.no_server:
        # Without --no-mmproj, the part that reads pictures comes down too, and counts in the memory. Without --cache-ram 0,
        # the server keeps every request that it answered, and the memory grows with their number. What the requests of one
        # run share is still read once.
        command = [args.server, *source, "--no-mmproj", "--cache-ram", "0", "--jinja", "-c", "4096", "-np", "1",
                   "-t", str(args.threads), "--port", str(PORT)]
        server = subprocess.Popen(command, stdout=subprocess.DEVNULL, stderr=(args.out / f"{name}.log").open("w"))
    try:
        ready(server)
        for way in ["split"] if args.taught else args.ways.split(","):
            rows = []
            for line in lines:
                if way == "plan" and line["cat"] in SKIPPED:
                    continue
                messages, schema = split_messages(line, args.taught) if way == "split" else plan_messages(line, known)
                try:
                    text, seconds, usage = answer(messages, schema)
                except OSError as error:
                    text, seconds, usage = f"error: {error}", 0.0, {}
                rows.append({"id": line["id"], "answer": text, "seconds": round(seconds, 3), "tokens": usage})
            result = {"model": model, "name": name, "way": way, "threads": args.threads, "peak_mb": peak(server), "rows": rows}
            (args.out / f"{name}.{way}.json").write_text(json.dumps(result, ensure_ascii=False, indent=1), encoding="utf-8")
            times = [row["seconds"] for row in rows]
            print(f"{name} {way}: {len(rows)} answers, median {statistics.median(times):.2f} s, peak {result['peak_mb']} MB")
    finally:
        if server:
            server.terminate()
            server.wait()


def ready(server):
    for _ in range(WAIT):
        if server and server.poll() is not None:
            raise SystemExit("llama-server stopped: see its log in the --out folder")
        try:
            urllib.request.urlopen(f"http://127.0.0.1:{PORT}/health", timeout=2)
            return
        except OSError:
            time.sleep(1)
    raise SystemExit("llama-server is not ready")


def peak(server):
    """The most memory that the server held, in MB. The weights are mapped from the file, and count once they are read."""
    if not server:
        return None
    found = re.search(r"VmHWM:\s+(\d+)", Path(f"/proc/{server.pid}/status").read_text())
    return int(found[1]) // 1024 if found else None


# ---- mark -----------------------------------------------------------------------------------------------------------

def parsed(text):
    try:
        return json.loads(text)
    except ValueError:
        return None


def mark_split(line, said, read, learned):
    """One part means that the model leaves the request to the assistant, as it was said."""
    if not said or not said.get("parts"):
        return "nothing"
    if said.get("when"):
        if line["cat"] != "auto":
            return "wrong"
        if len(said["parts"]) != len(line["plan"]["steps"]):
            return "wrong"
        return mark_automation({**line, "when": said["when"]}, said["parts"], learned)
    if line["cat"] == "auto" or len(said["parts"]) == 1:
        return mark_whole(line, *whole(line["text"], learned))
    return mark_parts(line, [read[part] for part in said["parts"]])


def clear(said, read, learned):
    """Whether the engine knows what to do with every part, so that nothing would be asked."""
    if said.get("when"):
        return all(whole(f"{said['when']} {part}", learned)[0] for part in said["parts"])
    return all(read[part][0] == "does" for part in said["parts"])


def mark_checked(line, said, read, learned):
    """By the rule of the splitter (`choose` in split_requests.py): the parts count when all of them are clear, or when the
    assistant has no plan of its own for the whole request."""
    plans, understood = whole(line["text"], learned)
    if not said or not said.get("parts") or len(said["parts"]) == 1 and not said.get("when"):
        return mark_whole(line, plans, understood)
    use = clear(said, read, learned) or not plans
    return mark_split(line, said, read, learned) if use else mark_whole(line, plans, understood)


def same(a, b):
    def bare(value):
        return re.sub(r"^(?:את |ה|ל|ב)", "", re.sub(r"[^\w: -]", "", str(value))).strip().lower()

    return bare(a) == bare(b)


def mark_plan(line, said):
    """The tools alone, and the tools with every value that the file has for them."""
    if not said:
        return "nothing", False
    steps = said.get("steps", [])
    ids = tuple(step["tool"] for step in steps)
    if line["cat"] == "none":
        return ("wrong", False) if ids else ("right", True)
    if not ids:
        return "nothing", False
    if ids not in [steps for _, _, steps in accepted(line)]:
        return "wrong", False
    main = ids == tuple(line["plan"]["steps"])
    values = main and all(same(step["args"].get(name), value) for step, args in zip(steps, line["args"])
                          for name, value in args.items())
    return "right", values


def mark(args):
    lines = {line["id"]: line for line in map(json.loads, args.requests.open(encoding="utf-8"))}
    for file in sorted(args.answers.glob("*.json")):
        result = json.loads(file.read_text(encoding="utf-8"))
        said = {row["id"]: parsed(row["answer"]) for row in result["rows"]}
        seconds = sorted(row["seconds"] for row in result["rows"])
        title = (f"{result['name']}, {result['way']}: median {statistics.median(seconds):.2f} s, 95% under "
                 f"{seconds[int(len(seconds) * 0.95)]:.2f} s, peak {result['peak_mb']} MB, "
                 f"{sum(value is None for value in said.values())} answers are not JSON")
        marks, values = {}, Counter()
        if result["way"] == "split":
            read = readings([part for row in said.values() if row for part in row.get("parts") or []] or ["שלום"], args.learned)
            marks = {i: mark_split(lines[i], row, read, args.learned) for i, row in said.items()}
        else:
            for i, row in said.items():
                marks[i], exact = mark_plan(lines[i], row)
                values[exact] += 1
        table(title, [(lines[i]["cat"], how) for i, how in marks.items()])
        if result["way"] == "split":
            table("with the engine's check of the parts, as the splitter has",
                  [(lines[i]["cat"], mark_checked(lines[i], row, read, args.learned)) for i, row in said.items()])
        if values:
            print(f"  with the values too, in the main plan: {values[True]}")
        if args.show:
            for i, how in marks.items():
                if how != "right":
                    print("  ", i, how, lines[i]["text"], "->", json.dumps(said[i], ensure_ascii=False))


def main():
    args = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    commands = args.add_subparsers(dest="command", required=True)
    one = commands.add_parser("ask", help="run a model on the requests")
    one.add_argument("model", help=f"one of {', '.join(MODELS)}, a Hugging Face repository, or a GGUF file")
    one.add_argument("--requests", type=Path, required=True)
    one.add_argument("--out", type=Path, required=True)
    one.add_argument("--name", help="what to call its answers")
    one.add_argument("--ways", default="split,plan")
    one.add_argument("--taught", action="store_true", help="a model of split_train.py: only split, and only the request")
    one.add_argument("--threads", type=int, default=4)
    one.add_argument("--server", default="llama-server", help="the llama-server program")
    one.add_argument("--no-server", action="store_true", help=f"one already listens on port {PORT}")
    two = commands.add_parser("mark", help="mark the answers of `ask`")
    two.add_argument("answers", type=Path)
    two.add_argument("--requests", type=Path, required=True)
    two.add_argument("--learned", required=True, help="the folder that `ozer learn` wrote")
    two.add_argument("--show", action="store_true", help="print every answer that is not right")
    args = args.parse_args()
    (ask if args.command == "ask" else mark)(args)


if __name__ == "__main__":
    main()
