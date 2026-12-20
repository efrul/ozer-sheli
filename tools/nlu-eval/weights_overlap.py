#!/usr/bin/env python3
"""Was one checkpoint trained from another? Compare matching weight rows of two safetensors files over HTTP.

docs/nlu/stage2-model.md §3 asks whether harrier-oss-v1-270m (MIT) was built from Gemma 3 270M weights (Gemma terms).
Two models trained apart have unrelated rows (cosine near 0); a model fine-tuned from the other keeps them close.
Only the header and a few rows of each tensor are read (HTTP range requests), not the whole files.

Usage:
    python3 -I tools/nlu-eval/weights_overlap.py URL_A URL_B

    URL_A, URL_B   .../resolve/<revision>/model.safetensors on Hugging Face, e.g.
                   https://huggingface.co/microsoft/harrier-oss-v1-270m/resolve/31de22b673913c7d658c0f03f792d77c2dcf8ebd/model.safetensors
                   https://huggingface.co/unsloth/gemma-3-270m/resolve/edcf1fe394ee1168e7c5538afd104cfb1f7947e6/model.safetensors
                   (unsloth/gemma-3-270m is an ungated copy of google/gemma-3-270m)

Prints, for the token embeddings and two layers, the mean cosine of the same rows in both files, and a control: each
row against the next row of the other file. Deps: numpy. Network: huggingface.co.
"""
import json
import struct
import sys
import urllib.request

import numpy as np

ROWS = 64
PROBES = [("embed_tokens.weight", 1000), ("embed_tokens.weight", 50000), ("embed_tokens.weight", 200000),
          ("layers.0.self_attn.q_proj.weight", 0), ("layers.17.mlp.down_proj.weight", 0)]
DTYPES = {"BF16": 2, "F16": 2, "F32": 4}


def fetch(url, start, end):
    req = urllib.request.Request(url, headers={"Range": f"bytes={start}-{end}"})
    with urllib.request.urlopen(req, timeout=60) as r:
        data = r.read()
    if len(data) != end - start + 1:
        sys.exit(f"{url}: asked for {end - start + 1} bytes, got {len(data)} (no range support?)")
    return data


def header(url):
    n = struct.unpack("<Q", fetch(url, 0, 7))[0]
    return 8 + n, json.loads(fetch(url, 8, 8 + n - 1))


def rows(url, base, head, suffix, first):
    names = [k for k in head if k.endswith(suffix)]
    if len(names) != 1:
        sys.exit(f"{url}: {len(names)} tensors end with {suffix}")
    t = head[names[0]]
    size, cols = DTYPES[t["dtype"]], t["shape"][1]
    start = base + t["data_offsets"][0] + first * cols * size
    raw = fetch(url, start, start + ROWS * cols * size - 1)
    if t["dtype"] == "BF16":
        return (np.frombuffer(raw, dtype=np.uint16).astype(np.uint32) << 16).view(np.float32).reshape(ROWS, cols)
    return np.frombuffer(raw, dtype=np.float16 if size == 2 else np.float32).astype(np.float32).reshape(ROWS, cols)


def cosines(a, b):
    return (a * b).sum(1) / (np.linalg.norm(a, axis=1) * np.linalg.norm(b, axis=1) + 1e-12)


def main(url_a, url_b):
    (base_a, head_a), (base_b, head_b) = header(url_a), header(url_b)
    print(f"tensors: {len(head_a) - ('__metadata__' in head_a)} and {len(head_b) - ('__metadata__' in head_b)}")
    for suffix, first in PROBES:
        a, b = rows(url_a, base_a, head_a, suffix, first), rows(url_b, base_b, head_b, suffix, first)
        same, control = cosines(a, b), cosines(a[1:], b[:-1])
        print(f"{suffix} rows {first}-{first + ROWS}: same rows {same.mean():.3f} (min {same.min():.3f}), "
              f"control {control.mean():.3f}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
