#!/usr/bin/env python3
"""Convert the trimmed multilingual-e5-small to LiteRT, int8 (docs/nlu/stage2-model.md §2.2, roadmap 0.6).

LiteRT's library for arm64 is about 6MB and ONNX Runtime's about 36MB (docs/nlu/stage2-model.md §4), so the same model
in the .tflite format makes a much smaller add-on. The file takes the numbers of the pieces and their mask, both at a
fixed length (--tokens; a request is 13 pieces at the median), and gives two outputs:
  1. the vector of the request: mean of the pieces, L2-normalized, as compare_encoders.py computes it.
  2. the vector of every piece, for find_values.py.

Usage:
    python3 -I tools/nlu-eval/to_litert.py CHECKPOINT MODELS/e5-small-he-en OUT.tflite \\
        --check nlu-data/benchmark/he

    CHECKPOINT  a new directory with config.json and model.safetensors of intfloat/multilingual-e5-small (MIT;
                614241f was measured on 2026-12-21).
    TRIMMED     the output of trim_vocab.py: kept.json says which rows of the original table to take.

--check compares OUT.tflite with the trimmed ONNX model on a benchmark folder: the cosine between their vectors, the
accuracy of a head trained on the packs' examples with each of them, and the time of one request on one thread. The
exit code is 1 when the converted model is more than a point less accurate.

Deps: pip install torch transformers safetensors litert-torch litert-quantizer ai-edge-litert onnxruntime
      "tokenizers<1.0" numpy scikit-learn pyyaml
"""
import argparse
import json
import os
import sys
import tempfile
import time
import warnings
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's own directory out
from compare_encoders import Encoder, load_jsonl, load_packs, normalize, parse_model  # noqa: E402

REPO = Path(__file__).resolve().parents[2]
PAD = 1
ALLOWED_DROP = 1.0  # points of accuracy, as in `ozer bench`


def convert(checkpoint, trimmed, out, tokens):
    import litert_torch
    import torch
    from litert_quantizer import quantizer, recipe
    from transformers import AutoModel

    model = AutoModel.from_pretrained(checkpoint, attn_implementation="eager", dtype=torch.float32).eval()
    with open(os.path.join(trimmed, "kept.json"), encoding="utf-8") as f:
        kept = json.load(f)
    rows = model.embeddings.word_embeddings.weight.data[kept].clone()
    model.embeddings.word_embeddings = torch.nn.Embedding(len(rows), rows.shape[1], _weight=rows)

    class Request(torch.nn.Module):
        def __init__(self):
            super().__init__()
            self.model = model

        def forward(self, ids, mask):
            pieces = self.model(input_ids=ids, attention_mask=mask,
                                token_type_ids=torch.zeros_like(ids)).last_hidden_state
            weight = mask.unsqueeze(-1).to(pieces.dtype)
            mean = (pieces * weight).sum(1) / weight.sum(1)
            return mean / torch.sqrt((mean * mean).sum(-1, keepdim=True)), pieces

    # Two tensors: torch.export makes one input of a tensor that is given twice, and the mask is lost.
    sample = tuple(torch.ones(1, tokens, dtype=torch.long) for _ in range(2))
    with tempfile.TemporaryDirectory() as tmp:
        full = os.path.join(tmp, "fp32.tflite")
        litert_torch.convert(Request().eval(), sample).export(full)
        small = quantizer.Quantizer(full)
        small.load_quantization_recipe(recipe.dynamic_wi8_afp32())
        small.quantize().export_model(out, overwrite=True)
        print(f"{len(rows):,} pieces, {tokens} tokens: {os.path.getsize(full) / 1e6:.1f}MB -> "
              f"{os.path.getsize(out) / 1e6:.1f}MB in int8")


class LiteRt:
    """OUT.tflite with the tokenizer of the trimmed model, one request at a time on one thread."""

    def __init__(self, path, encoder):
        import numpy as np
        from ai_edge_litert.interpreter import Interpreter

        self.np, self.encoder = np, encoder
        self.model = Interpreter(path, num_threads=1)
        self.model.allocate_tensors()
        self.ids, self.mask = sorted(self.model.get_input_details(), key=lambda i: i["name"])
        # The request's vector is the output of two dimensions: [1, 384], next to [1, tokens, 384].
        self.vector = min(self.model.get_output_details(), key=lambda o: len(o["shape"]))["index"]
        self.tokens = int(self.ids["shape"][1])

    def embed_one(self, text):
        np = self.np
        ids = self.encoder.tok.encode(self.encoder.prompt + text).ids[:self.tokens]
        x = np.full((1, self.tokens), PAD, self.ids["dtype"])
        mask = np.zeros((1, self.tokens), self.mask["dtype"])
        x[0, :len(ids)], mask[0, :len(ids)] = ids, 1
        self.model.set_tensor(self.ids["index"], x)
        self.model.set_tensor(self.mask["index"], mask)
        self.model.invoke()
        return self.model.get_tensor(self.vector)[0].copy()


def check(path, trimmed, folder):
    import numpy as np
    from sklearn.linear_model import LogisticRegression

    warnings.filterwarnings("ignore")
    onnx = Encoder(parse_model(f"e5-small={trimmed}"), threads=1)
    lite = LiteRt(path, onnx)
    packs, _ = load_packs(REPO)
    examples = [(e, tool) for tool, t in packs.items() for e in t["examples"]]
    rows = [r for f in sorted(Path(folder).glob("*.jsonl")) for r in load_jsonl(f) if r.get("tool")]
    vectors, times = {}, {}
    for name, model in (("onnx", onnx), ("litert", lite)):
        train = np.vstack([model.embed_one(e) for e, _ in examples])
        took, test = [], []
        for r in rows:
            start = time.perf_counter()
            test.append(model.embed_one(normalize(r["text"])))
            took.append((time.perf_counter() - start) * 1e3)
        vectors[name], times[name] = (train, np.vstack(test)), np.percentile(took[20:], [50, 95])
    cosine = (vectors["onnx"][1] * vectors["litert"][1]).sum(1)
    print(f"{folder}, {len(rows)} requests: cosine between the two, mean {cosine.mean():.4f}, min {cosine.min():.4f}")
    accuracy = {}
    for name, (train, test) in vectors.items():
        mean, deviation = train.mean(0), train.std(0)
        scale = train.shape[1] ** 0.5
        head = LogisticRegression(C=30, max_iter=120).fit((train - mean) / deviation / scale, [t for _, t in examples])
        right = head.predict((test - mean) / deviation / scale) == np.array([r["tool"] for r in rows])
        accuracy[name] = 100 * right.mean()
        p50, p95 = times[name]
        print(f"  {name:7} the right tool first: {accuracy[name]:.1f}%; a request, tokenizer included: p50 {p50:.1f}ms, "
              f"p95 {p95:.1f}ms")
    if accuracy["onnx"] - accuracy["litert"] > ALLOWED_DROP:
        sys.exit("the converted model is less accurate than the original: do not use it")


def main():
    parser = argparse.ArgumentParser(description="Convert the trimmed multilingual-e5-small to LiteRT, int8.")
    parser.add_argument("checkpoint")
    parser.add_argument("trimmed")
    parser.add_argument("out")
    parser.add_argument("--tokens", type=int, default=32)
    parser.add_argument("--check", metavar="DIR", help="a benchmark folder")
    args = parser.parse_args()
    convert(args.checkpoint, args.trimmed, args.out, args.tokens)
    if args.check:
        check(args.out, args.trimmed, args.check)


if __name__ == "__main__":
    main()
