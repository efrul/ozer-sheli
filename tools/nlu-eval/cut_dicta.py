#!/usr/bin/env python3
"""Cut DictaBERT to its first layers and to the common words, as an int8 ONNX file (docs/nlu/stage2-model.md §2.3).

DictaBERT (Dicta, CC BY 4.0) is a language model of modern Hebrew. Nothing is trained here: a request is the mean of
its pieces after a few layers. Its vocabulary has 128,000 entries, most of them whole words, and that table is most of
the file. The words that stay are chosen from word lists, never from the benchmark; a word that was dropped is split
into pieces that stayed.

Usage:
    python3 -I tools/nlu-eval/cut_dicta.py CHECKPOINT MODELS/dictabert-4 --layers 4 --hebrew 20000 --english 10000

    CHECKPOINT  a new directory with config.json, model.safetensors and tokenizer.json of dicta-il/dictabert
                (8884c6d was measured on 2026-12-21) or dicta-il/dictabert-tiny (2034285).
    OUT         a new directory in the layout that every script here reads (--model dictabert-4=OUT):
                onnx/model_quantized.onnx, tokenizer.json, and kept.json with the old number of every piece.

Deps: pip install torch transformers safetensors onnx onnxruntime "tokenizers<1.0" numpy wordfreq
"""
import argparse
import json
import os
import tempfile

PREFIXES = "הובלמשכ"


def choose(tokenizer, vocab, hebrew, english):
    """The numbers of the pieces to keep, sorted: common words, also after a joining letter, and all short pieces."""
    from wordfreq import top_n_list

    he, en = top_n_list("he", hebrew), top_n_list("en", english)
    words = he + [p + w for w in he[: hebrew // 4] for p in PREFIXES] + en
    keep = {i for piece, i in vocab.items() if len(piece.removeprefix("##")) <= 2 or piece.startswith("[")}
    for start in range(0, len(words), 5000):
        for e in tokenizer.encode_batch(words[start:start + 5000], add_special_tokens=False):
            keep.update(e.ids)
    return sorted(keep)


def small_tokenizer(source, old):
    """tokenizer.json with the kept pieces only, renumbered."""
    with open(source, encoding="utf-8") as f:
        spec = json.load(f)
    piece = {i: p for p, i in spec["model"]["vocab"].items()}
    new = {piece[i]: k for k, i in enumerate(old)}
    spec["model"]["vocab"] = new
    for token in spec["added_tokens"]:
        token["id"] = new[token["content"]]
    for name, token in ((spec.get("post_processor") or {}).get("special_tokens") or {}).items():
        token["ids"] = [new[name]]
    for name in ("sep", "cls"):
        pair = (spec.get("post_processor") or {}).get(name)
        if pair:
            pair[1] = new[pair[0]]
    spec["padding"] = spec["truncation"] = None
    return spec


def export(checkpoint, old, layers, out):
    import torch
    from onnxruntime.quantization import QuantType, quantize_dynamic
    from safetensors.torch import load_file
    from transformers import BertConfig, BertModel

    with open(os.path.join(checkpoint, "config.json"), encoding="utf-8") as f:
        config = json.load(f)
    names = ("hidden_size", "num_attention_heads", "intermediate_size", "hidden_act", "layer_norm_eps",
             "max_position_embeddings", "type_vocab_size", "vocab_size", "pad_token_id")
    small = BertConfig(**{n: config[n] for n in names}, num_hidden_layers=layers, attn_implementation="eager")
    model = BertModel(small, add_pooling_layer=False)
    state = load_file(os.path.join(checkpoint, "model.safetensors"))
    missing, _ = model.load_state_dict({k.removeprefix("bert."): v.float() for k, v in state.items()}, strict=False)
    missing = [name for name in missing if "position_ids" not in name and "token_type_ids" not in name]
    if missing:
        raise SystemExit(f"not in the checkpoint: {missing[:3]}")
    rows = model.embeddings.word_embeddings.weight.data[old].clone()
    model.embeddings.word_embeddings = torch.nn.Embedding(len(rows), rows.shape[1], _weight=rows)

    class Pieces(torch.nn.Module):
        def __init__(self):
            super().__init__()
            self.model = model

        def forward(self, input_ids, attention_mask):
            return self.model(input_ids=input_ids, attention_mask=attention_mask).last_hidden_state

    sample = torch.ones(2, 7, dtype=torch.long), torch.ones(2, 7, dtype=torch.long)
    axes = {0: "batch", 1: "pieces"}
    os.makedirs(os.path.join(out, "onnx"), exist_ok=True)
    target = os.path.join(out, "onnx", "model_quantized.onnx")
    with tempfile.TemporaryDirectory() as tmp:
        full = os.path.join(tmp, "model.onnx")
        torch.onnx.export(Pieces().eval(), sample, full, input_names=["input_ids", "attention_mask"],
                          output_names=["last_hidden_state"], opset_version=17, dynamo=False,
                          dynamic_axes={"input_ids": axes, "attention_mask": axes, "last_hidden_state": axes})
        quantize_dynamic(full, target, weight_type=QuantType.QInt8, per_channel=True,
                         op_types_to_quantize=["MatMul", "Gather"])
        print(f"{len(rows):,} pieces, {layers} layers: {os.path.getsize(full) / 1e6:.1f}MB -> "
              f"{os.path.getsize(target) / 1e6:.1f}MB in int8")


def main():
    from tokenizers import Tokenizer

    parser = argparse.ArgumentParser(description="Cut DictaBERT to its first layers and the common words.")
    parser.add_argument("checkpoint")
    parser.add_argument("out")
    parser.add_argument("--layers", type=int, default=4)
    parser.add_argument("--hebrew", type=int, default=20_000, help="common Hebrew words")
    parser.add_argument("--english", type=int, default=10_000, help="common English words")
    args = parser.parse_args()
    source = os.path.join(args.checkpoint, "tokenizer.json")
    tokenizer = Tokenizer.from_file(source)
    tokenizer.no_padding()
    old = choose(tokenizer, tokenizer.get_vocab(), args.hebrew, args.english)
    export(args.checkpoint, old, args.layers, args.out)
    with open(os.path.join(args.out, "tokenizer.json"), "w", encoding="utf-8") as f:
        json.dump(small_tokenizer(source, old), f, ensure_ascii=False)
    with open(os.path.join(args.out, "kept.json"), "w", encoding="utf-8") as f:
        json.dump(old, f)


if __name__ == "__main__":
    main()
