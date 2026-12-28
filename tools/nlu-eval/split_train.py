#!/usr/bin/env python3
"""Teaches a small language model to write a request as the separate requests that it is made of, on one GPU.

It learns from the pairs of `split_pairs.py` and from pairs that were written by hand: the request alone goes in, with no
instructions and no examples, and the JSON of `split_models.py` comes out. What is not in the training (`dev-*.jsonl` and
`singles.jsonl` in the same folder) is answered at the end, to see what it learned. The test of docs/research/planner-0.7.md
never comes here.

    python3 tools/nlu-eval/split_train.py smartilm-base --data data/ --out out/ --steps 200     # a short try first
    python3 tools/nlu-eval/split_train.py qwen3.5-0.8b --data data/ --out out/

SmartiLM comes only as GGUF. It is read from its F32 file, and what was learned is written back into a copy of the F32 file
of the chat model, which has the same words and the chat template: nothing is converted. It is under the Gemma terms, and so
is every model that is made of it. Qwen is saved as Transformers saves it, for `convert_hf_to_gguf.py` of llama.cpp.

    python3 -m pip install torch transformers accelerate peft gguf
"""

import argparse
import json
import math
import random
import re
import shutil
import time
from pathlib import Path

import torch

SMARTILM = "EMD123/SmartiLM-Nano-176M"
# Where it comes from, how it is taught ("full": every weight, "lora": small added ones), and how fast. What worked in the
# trainings of December, with a model of this size each.
MODELS = {
    "smartilm-base": {"gguf": (f"{SMARTILM}-Base-GGUF", "SmartiLM-Nano-176M-Base-F32.gguf"), "way": "full", "rate": 1e-4},
    "smartilm-chat": {"gguf": (f"{SMARTILM}-GGUF", "SmartiLM-Nano-176M-F32.gguf"), "way": "full", "rate": 1e-4},
    "qwen3.5-0.8b": {"hub": "Qwen/Qwen3.5-0.8B", "way": "lora", "rate": 2e-4},
}
CHAT = (f"{SMARTILM}-GGUF", "SmartiLM-Nano-176M-F32.gguf")
LORA = r"(?!.*(vision|audio|visual|embed)).*layers\.\d+\..*(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj|out_proj|in_proj\w*)$"
# The names of a layer of Gemma 3, in Transformers and in GGUF.
LAYER = {
    "input_layernorm": "attn_norm", "post_attention_layernorm": "post_attention_norm", "pre_feedforward_layernorm": "ffn_norm",
    "post_feedforward_layernorm": "post_ffw_norm", "self_attn.q_proj": "attn_q", "self_attn.k_proj": "attn_k",
    "self_attn.v_proj": "attn_v", "self_attn.o_proj": "attn_output", "self_attn.q_norm": "attn_q_norm",
    "self_attn.k_norm": "attn_k_norm", "mlp.gate_proj": "ffn_gate", "mlp.up_proj": "ffn_up", "mlp.down_proj": "ffn_down",
}


def local(repo, file):
    from huggingface_hub import hf_hub_download

    return Path(hf_hub_download(repo, file))


def loaded(model, device):
    from transformers import AutoModelForCausalLM, AutoTokenizer

    dtype = torch.float32 if model["way"] == "full" or device == "cpu" else torch.float16
    if "hub" in model:
        words = AutoTokenizer.from_pretrained(model["hub"])
        return words, AutoModelForCausalLM.from_pretrained(model["hub"], dtype=dtype).to(device)
    import gguf

    file, chat = local(*model["gguf"]), local(*CHAT)
    words = AutoTokenizer.from_pretrained(file.parent, gguf_file=file.name)
    # The base model has no template. Its words are those of the chat model, so it learns the chat model's.
    words.chat_template = gguf.GGUFReader(chat).fields["tokenizer.chat_template"].contents()
    return words, AutoModelForCausalLM.from_pretrained(file.parent, gguf_file=file.name, dtype=dtype).to(device)


def gguf_name(name):
    """The GGUF name of a weight of Gemma 3, or None for a weight that GGUF does not hold twice."""
    if name == "model.embed_tokens.weight":
        return "token_embd.weight"
    if name == "model.norm.weight":
        return "output_norm.weight"
    found = re.fullmatch(r"model\.layers\.(\d+)\.(.+)\.weight", name)
    return f"blk.{found[1]}.{LAYER[found[2]]}.weight" if found else None


def write_gguf(model, out):
    """[model] in a copy of the chat model's F32 file."""
    import gguf

    shutil.copy(local(*CHAT), out)
    out.chmod(0o644)
    file = gguf.GGUFReader(out, "r+")
    left = {tensor.name: tensor for tensor in file.tensors}
    for name, weight in model.state_dict().items():
        if gguf_name(name):
            tensor, value = left.pop(gguf_name(name)), weight.detach().float().cpu().numpy()
            # GGUF holds the norms of Gemma as what they multiply by, and Transformers as what is added to 1.
            tensor.data[:] = (value + 1 if "norm" in name else value).reshape(tensor.data.shape)
    if left:
        raise SystemExit(f"weights that were not written: {sorted(left)[:5]}")
    file.data.flush()


def answer(row):
    return json.dumps({"when": row["when"], "parts": row["parts"]}, ensure_ascii=False)


class Pairs:
    """Requests and answers as the numbers of a model's words."""

    def __init__(self, words):
        self.words = words
        shown = self.asked("א", bos=False) + "ב"
        whole = words.apply_chat_template([{"role": "user", "content": "א"}, {"role": "assistant", "content": "ב"}],
                                          tokenize=False, enable_thinking=False)
        self.end = words(whole[whole.rindex("ב") + 1:].strip(), add_special_tokens=False)["input_ids"][0]
        print("asked as", repr(shown), "and ends with", repr(words.decode([self.end])), flush=True)

    def asked(self, text, bos=True):
        said = self.words.apply_chat_template([{"role": "user", "content": text}], tokenize=False, add_generation_prompt=True,
                                              enable_thinking=False)
        # llama.cpp puts the first word of Gemma before the template.
        first = self.words.bos_token if bos and self.words.bos_token and not said.startswith(self.words.bos_token) else ""
        return first + said

    def ids(self, row):
        """The numbers of a request and its answer, and how many of them are the request."""
        asked = self.words(self.asked(row["text"]), add_special_tokens=False)["input_ids"]
        return asked + self.words(answer(row), add_special_tokens=False)["input_ids"] + [self.end], len(asked)


def loss_of(model, batch, device):
    size = max(len(ids) for ids, _ in batch)
    ids, mask = torch.zeros(len(batch), size, dtype=torch.long), torch.zeros(len(batch), size, dtype=torch.long)
    wanted = torch.full((len(batch), size), -100)
    for i, (row, asked) in enumerate(batch):
        ids[i, :len(row)], mask[i, :len(row)] = torch.tensor(row), 1
        wanted[i, asked:len(row)] = torch.tensor(row[asked:])
    out = model(input_ids=ids.to(device), attention_mask=mask.to(device), use_cache=False).logits[:, :-1]
    wanted = wanted[:, 1:].to(device)
    return torch.nn.functional.cross_entropy(out[wanted != -100].float(), wanted[wanted != -100])


def batches(rows, size, rnd):
    """[rows] in a new order, with rows of a like length together."""
    rows = rnd.sample(rows, len(rows))
    found = []
    for start in range(0, len(rows), size * 30):
        near = sorted(rows[start:start + size * 30], key=lambda row: len(row[0]))
        found += [near[i:i + size] for i in range(0, len(near), size)]
    rnd.shuffle(found)
    return found


@torch.no_grad()
def answers(model, pairs, texts, device):
    """What the model writes for each of [texts], always the likeliest word. Requests of one length go together."""
    groups, found = {}, {}
    for text in dict.fromkeys(texts):
        ids = pairs.words(pairs.asked(text), add_special_tokens=False)["input_ids"]
        groups.setdefault(len(ids), []).append((text, ids))
    for size, group in sorted(groups.items()):
        for start in range(0, len(group), 64):
            some = group[start:start + 64]
            ids = torch.tensor([ids for _, ids in some], device=device)
            out = model.generate(input_ids=ids, attention_mask=torch.ones_like(ids), max_new_tokens=200, do_sample=False,
                                 eos_token_id=pairs.end, pad_token_id=pairs.words.pad_token_id or 0)
            for (text, _), row in zip(some, out):
                found[text] = pairs.words.decode(row[size:], skip_special_tokens=True).strip()
    return found


def main():
    args = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    args.add_argument("model", choices=MODELS)
    args.add_argument("--data", type=Path, required=True, help="pairs.jsonl, written.jsonl, dev-*.jsonl and singles.jsonl")
    args.add_argument("--out", type=Path, required=True)
    args.add_argument("--name", help="what to call what comes out, when it is not the model's name")
    args.add_argument("--written", default="written.jsonl", help="the file of the pairs that were written by hand")
    args.add_argument("--times", type=int, default=10, help="how often each of those is seen, next to once for one that was made")
    args.add_argument("--made", type=int, help="learn from only so many of pairs.jsonl")
    args.add_argument("--epochs", type=float, default=2)
    args.add_argument("--batch", type=int, default=16)
    args.add_argument("--steps", type=int, help="stop after so many")
    args.add_argument("--hours", type=float, default=4, help="stop the training after so many, and save")
    args.add_argument("--device", default="cuda")
    args = args.parse_args()
    start, rnd, name_out = time.time(), random.Random(1), args.name or args.model
    torch.manual_seed(1)

    def log(*said):
        print(f"[{name_out} {time.time() - start:.0f}s]", *said, flush=True)

    def read(name):
        file = args.data / name
        return [json.loads(line) for line in file.open(encoding="utf-8")] if file.is_file() else []

    model = MODELS[args.model]
    words, net = loaded(model, args.device)
    pairs = Pairs(words)
    half = model["way"] == "lora" and args.device != "cpu"
    if model["way"] == "lora":
        from peft import LoraConfig, get_peft_model

        net = get_peft_model(net, LoraConfig(r=16, lora_alpha=32, lora_dropout=0.05, target_modules=LORA))
        for weight in net.parameters():
            if weight.requires_grad:
                weight.data = weight.data.float()
        # Qwen3.5 reads a request word by word in some layers, and what every word leaves for the way back fills the GPU.
        net.enable_input_require_grads()
        net.gradient_checkpointing_enable(gradient_checkpointing_kwargs={"use_reentrant": False})
    rows = [pairs.ids(row) for row in read("pairs.jsonl")[:args.made] + read(args.written) * args.times]
    dev = {file.stem: read(file.name) for file in sorted(args.data.glob("dev-*.jsonl"))}
    todo = [batch for _ in range(math.ceil(args.epochs)) for batch in batches(rows, args.batch, rnd)]
    todo = todo[:min(int(len(rows) * args.epochs / args.batch), args.steps or len(todo))]
    log(len(rows), "pairs,", len(todo), "steps, the longest", max(len(ids) for ids, _ in rows))

    weights = [weight for weight in net.parameters() if weight.requires_grad]
    log(sum(w.numel() for w in weights) // 10 ** 6, "M weights to teach")
    teacher = torch.optim.AdamW(weights, lr=model["rate"], weight_decay=0.01)
    slope = torch.optim.lr_scheduler.LambdaLR(teacher, lambda s: min(1, (s + 1) / 50) * max(0.02, 1 - s / len(todo)))
    scale = torch.amp.GradScaler("cuda", enabled=half)

    def dev_loss():
        net.eval()
        with torch.no_grad(), torch.autocast("cuda", dtype=torch.float16, enabled=half):
            said = {name: sum(float(loss_of(net, [pairs.ids(row)], args.device)) for row in some[:100]) / len(some[:100])
                    for name, some in dev.items() if some}
        net.train()
        return {name: round(value, 4) for name, value in said.items()}

    log("loss before", dev_loss())
    mean, skipped, training = None, 0, time.time()
    for step, batch in enumerate(todo):
        with torch.autocast("cuda", dtype=torch.float16, enabled=half):
            loss = loss_of(net, batch, args.device)
        if not torch.isfinite(loss):
            skipped += 1
            teacher.zero_grad()
            continue
        scale.scale(loss).backward()
        scale.unscale_(teacher)
        torch.nn.utils.clip_grad_norm_(weights, 1.0)
        scale.step(teacher)
        scale.update()
        teacher.zero_grad()
        slope.step()
        mean = float(loss.detach()) if mean is None else 0.98 * mean + 0.02 * float(loss.detach())
        if step % 100 == 0:
            log(f"step {step} of {len(todo)}, loss {mean:.4f}, skipped {skipped}")
        if step and step % 1000 == 0:
            log("loss", dev_loss())
        if time.time() - training > args.hours * 3600:
            log(f"stopped at step {step}: no more time")
            break
    log("loss after", dev_loss())

    net.eval()
    if model["way"] == "lora":
        net = net.merge_and_unload()
    args.out.mkdir(parents=True, exist_ok=True)
    if "hub" in model:
        net.half().save_pretrained(args.out / name_out)
        words.save_pretrained(args.out / name_out)
    else:
        write_gguf(net, args.out / f"{name_out}-F32.gguf")
    log("saved")

    for name, some in dev.items():
        said = answers(net, pairs, [row["text"] for row in some], args.device)
        right = {row["text"]: said[row["text"]] == answer(row) for row in some}
        kinds = {kind: [right[row["text"]] for row in some if row["kind"] == kind] for kind in dict.fromkeys(r["kind"] for r in some)}
        log("RESULT", name, f"{sum(right.values())} of {len(some)} word for word",
            {kind: f"{sum(marks)}/{len(marks)}" for kind, marks in kinds.items()})
        rows = [{**row, "said": said[row["text"]]} for row in some]
        (args.out / f"{name_out}.{name}.json").write_text(json.dumps(rows, ensure_ascii=False, indent=1), encoding="utf-8")
    singles = [row["text"] for row in read("singles.jsonl")]
    if singles:
        said = answers(net, pairs, singles, args.device)
        (args.out / f"{name_out}.singles.json").write_text(json.dumps(said, ensure_ascii=False, indent=1), encoding="utf-8")
        alone = sum(text == answer({"when": None, "parts": [ask]}) for ask, text in said.items())
        log("RESULT singles", f"{alone} of {len(said)} stay as they were said")
    log("done")


if __name__ == "__main__":
    main()
