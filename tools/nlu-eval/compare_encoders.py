#!/usr/bin/env python3
"""Compare sentence encoders for stage 2 on our packs and on MASSIVE he-IL (docs/nlu/stage2-model.md §6, step 2.1).

Every encoder given with --model is run on the same protocol:

1. Our task. The index is the examples of every action/query tool in skills/*/pack.yaml (label: the tool id; trigger
   and condition tools are parts of compound requests, and the engine never matches them alone either). The queries
   are nlu-data/benchmark/he: core.jsonl and the one-tool rows of from-log.jsonl are in scope; oos.jsonl and the
   null rows of from-log.jsonl are out of scope; compound rows (compound.jsonl, the plan rows of from-log.jsonl) are
   not one intent, so they are only a shortlist check: are all the plan's steps among the top 5 / 10 tools that the
   planner of stage 3 would get?
   - Intent accuracy: kNN (5 neighbours, votes weighted by cosine) and a logistic-regression head trained on the
     examples (C=10), as in knn_eval.py.
   - Out of scope: AUROC of the in-scope score (kNN: top-1 cosine; LR: top probability), and the false acceptance at
     the strictest threshold that keeps in-scope accuracy within 2 points of its best (chosen on the same queries).
     The "+neg" variants add the pack negatives as out-of-scope material: kNN subtracts the cosine of the nearest
     such negative, LR gets an extra "none" class. Most negatives are near misses that belong to another tool ("must
     not be this tool"), so only the negatives that are no example and that the rules engine does not execute
     (--ozer) are used.
   - Noise: the same seeded character edits as knn_eval.py (delete, swap, insert a Hebrew letter; 5% and 10% of the
     characters, at least one), seeded per row, so every model gets the same noisy text.
   - nlu-data/benchmark/massive/massive-he-test.jsonl (MASSIVE test mapped to our tools) against the same index.
2. MASSIVE he-IL (--massive) with the protocol of knn_eval.py, so the numbers compare with §2: k-shot centroid and
   kNN accuracy (1/5/10 per intent, 3 seeds, and all of train), the LR head (10 per intent and all), OOS AUROC with
   10 held-out intents, and typo robustness of the 10-shot centroid classifier. The dev split is not used.
3. Latency: one request at a time (batch 1), one thread, after 20 warm-up requests, p50/p95 of tokenizing, running
   and pooling, over the in-scope queries; in a fresh process per model, which also reports its peak RSS. Size on
   disk is the ONNX file(s); the tokenizer.json is listed apart.

Usage:
    python3 -I tools/nlu-eval/compare_encoders.py --model e5-small=MODELS/e5-small \\
        --model embeddinggemma2=MODELS/embeddinggemma2 --model harrier=MODELS/harrier \\
        --massive DATA/1.1/data/he-IL.jsonl --ozer tools/cli/build/install/ozer/bin/ozer \\
        --threads 2 --cache CACHE --out results.json

    --model NAME=DIR[@ONNX]  NAME starts with a family below, which gives the prompt, the pooling and the default ONNX
                             file; another file of the same export measures another precision, e.g.
                             embeddinggemma2-fp32=DIR@onnx/model.onnx.
    --massive FILE           MASSIVE 1.1 he-IL.jsonl; without it, step 2 is skipped.
    --ozer FILE              the ozer CLI (./gradlew :tools:cli:installDist); labels the negatives with the rules
                             engine. Without it, only negatives that are another tool's example are left out.
    --threads N              threads for bulk embedding and for numpy/scikit-learn (default 2).
    --cache DIR              keep embeddings as .npy files between runs (keyed by model, prompt and texts).
    --sections LIST          what to run, of ours,massive,latency (default: all three).
    --prompt NAME=TEXT       another prompt for one model (a sensitivity check; the default is the model card's).

Deps: pip install onnxruntime "tokenizers<1.0" numpy scikit-learn pyyaml   (tokenizers 1.0 changed the API)
Models (each in its own new directory, with onnx/... and tokenizer.json laid out as in the repository; the revisions
measured on 2026-12-20 in brackets):
    e5-small         https://huggingface.co/Xenova/multilingual-e5-small (761b726)        onnx/model_quantized.onnx (int8)
    embeddinggemma2  https://huggingface.co/onnx-community/embeddinggemma-2-ONNX (daa72c5)  onnx/model_q4.onnx + _data
    harrier          https://huggingface.co/onnx-community/harrier-oss-v1-270m-ONNX (d59c919)  onnx/model_q4.onnx + _data
    bge-m3           https://huggingface.co/Xenova/bge-m3 (4de1325)                       onnx/model_quantized.onnx (int8)
    e.g. curl -L -o DIR/onnx/model_q4.onnx https://huggingface.co/onnx-community/embeddinggemma-2-ONNX/resolve/daa72c5/onnx/model_q4.onnx
Data: curl -LO https://amazon-massive-nlu-dataset.s3.amazonaws.com/amazon-massive-dataset-1.1.tar.gz
      tar -xzf amazon-massive-dataset-1.1.tar.gz --wildcards '*he-IL.jsonl'      (MASSIVE 1.1, CC BY 4.0)
Downloads are untrusted data: keep them outside the repository, and run Python that reads them with -I.
"""
import argparse
import glob
import hashlib
import json
import os
import random
import re
import resource
import statistics
import subprocess
import sys
import tempfile
import time
import unicodedata
from pathlib import Path

# Family -> how to run it. Prompts are the ones on each model card for classification; the index and the queries get
# the same prompt (a symmetric task). "sentence_embedding" uses the pooled output that the ONNX export already has.
# "batch": the int8 exports quantize activations per batch (DynamicQuantizeLinear), so a text's vector depends on the
# other texts in its batch; they are embedded one text at a time, as on the phone. The q4 exports (weight-only
# MatMulNBits) give the same vector alone or in a batch, so they are batched.
FAMILIES = {
    "e5-small": {
        "onnx": "onnx/model_quantized.onnx",
        "prompt": "query: ",
        "pooling": "mean",
        "batch": 1,
        "source": "Xenova/multilingual-e5-small (intfloat/multilingual-e5-small, MIT)",
    },
    "embeddinggemma2": {
        "onnx": "onnx/model_q4.onnx",
        "prompt": "task: classification | query: ",
        "pooling": "sentence_embedding",  # mean pooling of the projected tokens, L2-normalized
        "batch": 32,
        "mrl": [256],  # Matryoshka: the 0.5 manifest example truncates to 256
        "source": "onnx-community/embeddinggemma-2-ONNX (google/embeddinggemma-2, Apache-2.0), text model",
    },
    "harrier": {
        "onnx": "onnx/model_q4.onnx",
        # The card wants a one-sentence instruction; this one is its MTEB prompt for MassiveIntentClassification.
        "prompt": "Instruct: Given a user utterance as query, find the user intents\nQuery: ",
        "pooling": "sentence_embedding",  # last-token pooling inside the export
        "batch": 32,
        "source": "onnx-community/harrier-oss-v1-270m-ONNX (microsoft/harrier-oss-v1-270m, MIT)",
    },
    "bge-m3": {
        "onnx": "onnx/model_quantized.onnx",
        "prompt": "",
        "pooling": "cls",
        "batch": 1,
        "source": "Xenova/bge-m3 (BAAI/bge-m3, MIT)",
    },
    "dictabert": {
        "onnx": "onnx/model_quantized.onnx",
        "prompt": "",
        "pooling": "mean",
        "batch": 1,
        "source": "cut_dicta.py, from dicta-il/dictabert or dictabert-tiny (CC BY 4.0)",
    },
}

MAX_TOKENS = 128  # as knn_eval.py; requests are far shorter
KNN = 5
LR_C = 10
FA_SLACK = 0.02  # in-scope accuracy may drop this much below its best when the threshold is chosen
WARMUP = 20
HEBREW = "אבגדהוזחטיכלמנסעפצקרשת"
NIQQUD = re.compile(r"[\u0591-\u05BD\u05BF\u05C1\u05C2\u05C4\u05C5\u05C7]")


def normalize(text):
    """NFC, no niqqud, single spaces: the `preprocess.normalize` of the .ozmodel manifest (stage2-model.md §5)."""
    return " ".join(NIQQUD.sub("", unicodedata.normalize("NFC", text)).split())


def typo(s, rate, rnd):
    """Random character edits, exactly as knn_eval.py: delete, swap with the next, or insert a Hebrew letter."""
    s = list(s)
    for _ in range(max(1, int(len(s) * rate))):
        i = rnd.randrange(len(s))
        op = rnd.random()
        if op < 0.33 and len(s) > 1:
            del s[i]
        elif op < 0.66 and i + 1 < len(s):
            s[i], s[i + 1] = s[i + 1], s[i]
        else:
            s.insert(i, rnd.choice(HEBREW))
    return "".join(s)


# ---------------------------------------------------------------------------------------------------------- models


def parse_model(spec, prompts=None):
    """NAME=DIR[@ONNX] -> dict with the family's settings; prompts: {NAME: prompt} overrides from --prompt."""
    if "=" not in spec:
        sys.exit(f"--model wants NAME=DIR, got {spec!r}")
    name, path = spec.split("=", 1)
    onnx = None
    if "@" in path:
        path, onnx = path.split("@", 1)
    family = max((f for f in FAMILIES if name.startswith(f)), key=len, default=None)
    if family is None:
        sys.exit(f"unknown model family in {name!r}; known: {', '.join(FAMILIES)}")
    cfg = dict(FAMILIES[family], name=name, family=family, dir=path)
    cfg["onnx"] = onnx or cfg["onnx"]
    if re.search(r"quantized|int8|uint8", cfg["onnx"]):  # dynamic int8: one text at a time (see FAMILIES)
        cfg["batch"] = 1
    if prompts and name in prompts:
        cfg["prompt"] = prompts[name]
    return cfg


def model_files(cfg):
    onnx = os.path.join(cfg["dir"], cfg["onnx"])
    data = sorted(glob.glob(onnx + "_data*"))
    return [onnx] + data


class Encoder:
    """An ONNX sentence encoder with its tokenizer.json: tokenize, run, pool, L2-normalize."""

    def __init__(self, cfg, threads):
        import numpy as np
        import onnxruntime as ort
        from tokenizers import Tokenizer

        self.np = np
        self.cfg = cfg
        self.prompt = cfg["prompt"]
        self.tok = Tokenizer.from_file(os.path.join(cfg["dir"], "tokenizer.json"))
        self.tok.no_padding()
        self.tok.enable_truncation(max_length=MAX_TOKENS)
        self.pad = self.tok.token_to_id("<pad>") or self.tok.token_to_id("[PAD]") or 0
        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        so.inter_op_num_threads = 1
        self.sess = ort.InferenceSession(model_files(cfg)[0], so, providers=["CPUExecutionProvider"])
        self.inputs = {i.name: i for i in self.sess.get_inputs()}
        self.outputs = [o.name for o in self.sess.get_outputs()]

    def tokens(self, text):
        return len(self.tok.encode(self.prompt + text).ids)

    def _run(self, encs):
        np = self.np
        width = max(len(e.ids) for e in encs)
        ids = np.array([e.ids + [self.pad] * (width - len(e.ids)) for e in encs], dtype=np.int64)
        mask = np.array([[1] * len(e.ids) + [0] * (width - len(e.ids)) for e in encs], dtype=np.int64)
        feed = {"input_ids": ids, "attention_mask": mask}
        for name, inp in self.inputs.items():
            if name == "token_type_ids":
                feed[name] = np.zeros_like(ids)
            elif name.endswith("_features"):  # EmbeddingGemma 2: no image, video or audio
                feed[name] = np.zeros((0, inp.shape[-1]), dtype=np.float32)
        outs = dict(zip(self.outputs, self.sess.run(None, feed)))
        pooling = self.cfg["pooling"]
        if pooling == "sentence_embedding":
            v = outs["sentence_embedding"]
        else:
            h = outs["last_hidden_state"]
            if pooling == "cls":
                v = h[:, 0]
            else:
                m = mask[..., None].astype(np.float32)
                v = (h * m).sum(1) / m.sum(1)
        return v / np.linalg.norm(v, axis=1, keepdims=True)

    def embed(self, texts, batch=32):
        """Embeddings of texts (prompt added), shape [n, dim]. Batches of similar length, then the original order."""
        np = self.np
        order = sorted(range(len(texts)), key=lambda i: len(texts[i]))
        out = [None] * len(texts)
        for start in range(0, len(order), batch):
            chunk = order[start:start + batch]
            encs = self.tok.encode_batch([self.prompt + texts[i] for i in chunk])
            for i, v in zip(chunk, self._run(encs)):
                out[i] = v
        return np.vstack(out) if out else np.zeros((0, 1), dtype=np.float32)

    def embed_one(self, text):
        return self._run([self.tok.encode(self.prompt + text)])[0]


class CachedEncoder:
    """Embeddings kept on disk by model file, prompt and texts, so a rerun only re-scores."""

    def __init__(self, cfg, threads, cache_dir):
        self.cfg, self.threads, self.cache_dir = cfg, threads, cache_dir
        self._enc = None

    def _encoder(self):
        if self._enc is None:
            self._enc = Encoder(self.cfg, self.threads)
        return self._enc

    def embed(self, texts):
        import numpy as np

        batch = self.cfg["batch"]
        if not self.cache_dir:
            return self._encoder().embed(texts, batch)
        key = hashlib.sha256()
        for f in model_files(self.cfg):
            key.update(f"{os.path.basename(f)}:{os.path.getsize(f)}\n".encode())
        key.update(f"{self.cfg['prompt']}\0{self.cfg['pooling']}\0{batch}\0".encode())
        key.update("\n".join(texts).encode())
        path = os.path.join(self.cache_dir, f"{self.cfg['name']}-{key.hexdigest()[:20]}.npy")
        if os.path.exists(path):
            return np.load(path)
        t0 = time.time()
        e = self._encoder().embed(texts, batch)
        np.save(path, e)
        print(f"    [{self.cfg['name']}] embedded {len(texts)} texts in {time.time() - t0:.0f}s", flush=True)
        return e


# ------------------------------------------------------------------------------------------------------------ data


def load_jsonl(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def load_packs(repo):
    """Action/query tools with their examples and negatives, and all example texts (any kind)."""
    import yaml

    tools, all_examples = {}, set()
    for path in sorted(glob.glob(os.path.join(repo, "skills", "*", "pack.yaml"))):
        with open(path, encoding="utf-8") as f:
            pack = yaml.safe_load(f)
        for tool in pack.get("tools") or []:
            examples = [normalize(e if isinstance(e, str) else e["text"]) for e in tool.get("examples") or []]
            all_examples.update(examples)
            if tool.get("kind", "action") not in ("action", "query") or not examples:
                continue
            negatives = [normalize(n if isinstance(n, str) else n["text"]) for n in tool.get("negatives") or []]
            tools[tool["id"]] = {"examples": examples, "negatives": negatives}
    return tools, all_examples


def oos_negatives(repo, tools, all_examples, ozer):
    """The pack negatives that may stand for 'no tool': no tool's example, and (with ozer) not executed by the rules."""
    negs = []
    for tool in tools.values():
        for n in tool["negatives"]:
            if n not in all_examples and n not in negs:
                negs.append(n)
    info = {"unique_negatives": len({n for t in tools.values() for n in t["negatives"]}),
            "not_an_example": len(negs)}
    if not ozer:
        info["rules_engine"] = "not used"
        return negs, info
    with tempfile.TemporaryDirectory() as tmp:
        with open(os.path.join(tmp, "oos.jsonl"), "w", encoding="utf-8") as f:
            for i, n in enumerate(negs):
                f.write(json.dumps({"id": f"neg-{i:04d}", "text": n, "tool": None, "tags": ["out-of-scope"]},
                                   ensure_ascii=False) + "\n")
        out = os.path.join(tmp, "result.json")
        subprocess.run(
            [ozer, "bench", "--data", tmp, "--out", out, "--packs", os.path.join(repo, "skills"),
             "--categories", os.path.join(repo, "skills", "categories.yaml"),
             "--lexicon", os.path.join(repo, "nlu-data", "he")],
            cwd=repo, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
        if not os.path.exists(out):
            sys.exit("ozer bench wrote no result; check --ozer")
        with open(out, encoding="utf-8") as f:
            executed = {r["text"] for r in json.load(f)["failures"]}
    kept = [n for n in negs if n not in executed]
    info.update(rules_engine="ozer bench", executed_by_rules=len(negs) - len(kept), used=len(kept))
    return kept, info


def load_benchmark(repo):
    bench = os.path.join(repo, "nlu-data", "benchmark", "he")
    rows = []
    for name in ("core", "from-log", "oos", "compound"):
        path = os.path.join(bench, f"{name}.jsonl")
        if os.path.exists(path):
            rows += load_jsonl(path)
    in_scope = [r for r in rows if r.get("tool")]
    oos = [r for r in rows if "tool" in r and r["tool"] is None]
    compound = [r for r in rows if "plan" in r]
    for r in rows:
        r["text"] = normalize(r["text"])
    return in_scope, oos, compound


# --------------------------------------------------------------------------------------------------------- scoring


def knn_predict(np, S, labels, k=KNN):
    """Similarity-weighted vote of the k nearest; confidence = top-1 cosine (knn_eval.py's knn mode)."""
    top = np.argsort(-S, 1)[:, :k]
    preds = []
    for r, row in enumerate(top):
        votes = {}
        for j in row:
            votes[labels[j]] = votes.get(labels[j], 0.0) + S[r, j]
        preds.append(max(votes, key=votes.get))
    return preds, S[np.arange(len(S)), top[:, 0]]


def tool_ranking(np, S, labels):
    """Tools ordered by their best example's cosine, per query."""
    tools = sorted(set(labels))
    col = {t: i for i, t in enumerate(tools)}
    best = np.full((S.shape[0], len(tools)), -2.0, dtype=np.float32)
    lab = np.array([col[y] for y in labels])
    for t, i in col.items():
        best[:, i] = S[:, lab == i].max(1)
    order = np.argsort(-best, 1)
    return [[tools[i] for i in row] for row in order]


def operating_point(np, roc_auc_score, preds, gold, score_in, score_out):
    """AUROC, best in-scope accuracy, and the false acceptance at the strictest threshold within FA_SLACK of it."""
    correct = np.array([p == g for p, g in zip(preds, gold)])
    best = correct.mean()
    thr = -np.inf
    for t in np.unique(score_in):  # ascending: keep raising while accuracy holds
        if (correct & (score_in >= t)).mean() >= best - FA_SLACK - 1e-12:
            thr = t
        else:
            break
    y = np.r_[np.ones(len(score_in)), np.zeros(len(score_out))]
    return {
        "auroc": float(roc_auc_score(y, np.r_[score_in, score_out])),
        "accuracy": float(best),
        "accuracy_at_threshold": float((correct & (score_in >= thr)).mean()),
        "false_acceptance": float((score_out >= thr).mean()),
        "threshold": float(thr),
    }


def fit_lr(X, Y):
    """The head of knn_eval.py: multinomial logistic regression, C=10 (scikit-learn 1.10 renames C to alpha=1/C)."""
    import warnings

    from sklearn.linear_model import LogisticRegression

    with warnings.catch_warnings():
        warnings.simplefilter("ignore", FutureWarning)
        return LogisticRegression(max_iter=1000, C=LR_C).fit(X, Y)


def truncate(np, E, dim):
    if dim is None:
        return E
    T = E[:, :dim]
    return T / np.linalg.norm(T, axis=1, keepdims=True)


def our_task(enc, repo, ozer, dims):
    """Section 1: our packs as the index, our benchmark as the queries."""
    import numpy as np
    from sklearn.metrics import roc_auc_score

    tools, all_examples = load_packs(repo)
    in_scope, oos, compound = load_benchmark(repo)
    negs, neg_info = oos_negatives(repo, tools, all_examples, ozer)
    ex_txt = [e for t in tools.values() for e in t["examples"]]
    ex_lab = [tid for tid, t in tools.items() for _ in t["examples"]]
    q_txt = [r["text"] for r in in_scope]
    q_lab = [r["tool"] for r in in_scope]
    ex_set = set(ex_txt)
    verbatim = np.array([t in ex_set for t in q_txt])
    o_txt = [r["text"] for r in oos]
    c_txt = [r["text"] for r in compound]
    noisy = {rate: [typo(r["text"], rate, random.Random(f"noise-{rate}-{r['id']}")) for r in in_scope]
             for rate in (0.05, 0.10)}
    massive = load_jsonl(os.path.join(repo, "nlu-data", "benchmark", "massive", "massive-he-test.jsonl"))
    m_in = [r for r in massive if r.get("tool")]
    m_out = [r for r in massive if r.get("tool") is None]

    E_all = {
        "examples": enc.embed(ex_txt), "negatives": enc.embed(negs), "in": enc.embed(q_txt), "oos": enc.embed(o_txt),
        "compound": enc.embed(c_txt), "noise5": enc.embed(noisy[0.05]), "noise10": enc.embed(noisy[0.10]),
        "m_in": enc.embed([normalize(r["text"]) for r in m_in]),
        "m_out": enc.embed([normalize(r["text"]) for r in m_out]),
    }
    results = {}
    for dim in dims:
        E = {k: truncate(np, v, dim) for k, v in E_all.items()}
        X = E["examples"]
        lr = fit_lr(X, ex_lab)
        lr_neg = fit_lr(np.vstack([X, E["negatives"]]), ex_lab + ["__none__"] * len(negs)) if negs else None

        def classify(Q):
            S = Q @ X.T
            kp, ks = knn_predict(np, S, ex_lab)
            P = lr.predict_proba(Q)
            lp = [lr.classes_[i] for i in P.argmax(1)]
            out = {"knn": kp, "knn_score": ks, "lr": lp, "lr_score": P.max(1)}
            if negs:
                out["knn_neg_score"] = ks - (Q @ E["negatives"].T).max(1)
                Pn = lr_neg.predict_proba(Q)
                tool_cols = np.array([i for i, c in enumerate(lr_neg.classes_) if c != "__none__"])
                best = Pn[:, tool_cols].argmax(1)
                out["lr_neg"] = [lr_neg.classes_[tool_cols[i]] for i in best]
                out["lr_neg_score"] = Pn[np.arange(len(Q)), tool_cols[best]]
            return out

        def acc(preds, gold):
            return float(np.mean([p == g for p, g in zip(preds, gold)]))

        qi, qo = classify(E["in"]), classify(E["oos"])
        res = {
            "index": {"tools": len(tools), "examples": len(ex_txt), "oos_negatives": len(negs), **neg_info},
            "queries": {"in_scope": len(q_txt), "oos": len(o_txt), "compound": len(c_txt),
                        "verbatim_in_examples": int(verbatim.sum())},
            "knn_accuracy": acc(qi["knn"], q_lab),
            "lr_accuracy": acc(qi["lr"], q_lab),
            "knn_accuracy_not_verbatim": acc([p for p, v in zip(qi["knn"], verbatim) if not v],
                                             [g for g, v in zip(q_lab, verbatim) if not v]),
            "lr_accuracy_not_verbatim": acc([p for p, v in zip(qi["lr"], verbatim) if not v],
                                            [g for g, v in zip(q_lab, verbatim) if not v]),
            "oos": {
                "knn": operating_point(np, roc_auc_score, qi["knn"], q_lab, qi["knn_score"], qo["knn_score"]),
                "lr": operating_point(np, roc_auc_score, qi["lr"], q_lab, qi["lr_score"], qo["lr_score"]),
            },
        }
        if negs:
            res["oos"]["knn+neg"] = operating_point(np, roc_auc_score, qi["knn"], q_lab, qi["knn_neg_score"],
                                                    qo["knn_neg_score"])
            res["oos"]["lr+neg"] = operating_point(np, roc_auc_score, qi["lr_neg"], q_lab, qi["lr_neg_score"],
                                                   qo["lr_neg_score"])
        for rate, key in ((0.05, "noise5"), (0.10, "noise10")):
            qn = classify(E[key])
            res[f"knn_accuracy_{key}"] = acc(qn["knn"], q_lab)
            res[f"lr_accuracy_{key}"] = acc(qn["lr"], q_lab)
        # Compound: are all the plan's steps among the first 5 / 10 tools (the planner's shortlist)?
        ranking = tool_ranking(np, E["compound"] @ X.T, ex_lab)
        steps = [set(r["plan"].get("steps", [])) for r in compound]
        for n in (5, 10):
            res[f"compound_all_steps_top{n}"] = float(np.mean([s <= set(rk[:n]) for s, rk in zip(steps, ranking)]))
        # MASSIVE test mapped to our tools, against our index.
        mi, mo = classify(E["m_in"]), classify(E["m_out"])
        m_lab = [r["tool"] for r in m_in]
        res["massive_mapped"] = {
            "in_scope": len(m_in), "oos": len(m_out),
            "knn": operating_point(np, roc_auc_score, mi["knn"], m_lab, mi["knn_score"], mo["knn_score"]),
            "lr": operating_point(np, roc_auc_score, mi["lr"], m_lab, mi["lr_score"], mo["lr_score"]),
        }
        if negs:
            res["massive_mapped"]["lr+neg"] = operating_point(np, roc_auc_score, mi["lr_neg"], m_lab,
                                                              mi["lr_neg_score"], mo["lr_neg_score"])
        results[str(dim or "full")] = res
    return results


def massive_protocol(enc, massive_path, dims):
    """Section 2: knn_eval.py's protocol on MASSIVE he-IL (train as the index, test as the queries)."""
    import numpy as np
    from sklearn.metrics import f1_score, roc_auc_score

    rows = load_jsonl(massive_path)
    split = {p: [r for r in rows if r["partition"] == p] for p in ("train", "test")}
    tr_txt = [r["utt"] for r in split["train"]]
    tr_y = [r["intent"] for r in split["train"]]
    te_txt = [r["utt"] for r in split["test"]]
    te_y = [r["intent"] for r in split["test"]]
    noisy = {}
    for rate in (0.05, 0.10):
        rnd = random.Random(1)
        noisy[rate] = [typo(t, rate, rnd) for t in te_txt]
    E_all = {"tr": enc.embed(tr_txt), "te": enc.embed(te_txt),
             0.05: enc.embed(noisy[0.05]), 0.10: enc.embed(noisy[0.10])}

    results = {}
    for dim in dims:
        E = {k: truncate(np, v, dim) for k, v in E_all.items()}
        E_tr, E_te = E["tr"], E["te"]

        def few_shot_index(k, seed, exclude=()):
            rnd = random.Random(seed)
            by = {}
            for i, y in enumerate(tr_y):
                if y not in exclude:
                    by.setdefault(y, []).append(i)
            idx = [j for y, ix in by.items() for j in (rnd.sample(ix, min(k, len(ix))) if k else ix)]
            return E_tr[idx], [tr_y[j] for j in idx]

        def centroids(X, Y):
            labs = sorted(set(Y))
            C = np.vstack([X[[i for i, y in enumerate(Y) if y == lab]].mean(0) for lab in labs])
            return labs, C / np.linalg.norm(C, axis=1, keepdims=True)

        def predict(Q, X, Y, mode):
            if mode == "centroid":
                labs, C = centroids(X, Y)
                S = Q @ C.T
                return [labs[i] for i in S.argmax(1)]
            return knn_predict(np, Q @ X.T, Y)[0]

        res = {"train": len(tr_txt), "test": len(te_txt), "intents": len(set(tr_y)), "kshot": {}}
        for k in (1, 5, 10, 0):
            for mode in ("centroid", "knn"):
                accs, f1s = [], []
                for seed in range(3 if k else 1):
                    X, Y = few_shot_index(k, seed)
                    p = predict(E_te, X, Y, mode)
                    accs.append(np.mean([a == b for a, b in zip(p, te_y)]))
                    f1s.append(f1_score(te_y, p, average="macro"))
                res["kshot"][f"{k or 'all'}/{mode}"] = {"accuracy": float(np.mean(accs)),
                                                        "macro_f1": float(np.mean(f1s))}
        for k in (10, 0):
            X, Y = few_shot_index(k, 0)
            p = fit_lr(X, Y).predict(E_te)
            res["kshot"][f"{k or 'all'}/lr"] = {"accuracy": float(np.mean([a == b for a, b in zip(p, te_y)])),
                                                "macro_f1": float(f1_score(te_y, p, average="macro"))}
        held = set(random.Random(0).sample(sorted(set(tr_y)), 10))
        is_oos = np.array([y in held for y in te_y])
        res["oos_auroc"] = {}
        for k in (10, 0):
            X, Y = few_shot_index(k, 0, exclude=held)
            top1 = (E_te @ X.T).max(1)
            _, C = centroids(X, Y)
            SC = -np.sort(-(E_te @ C.T), 1)[:, :2]
            P = fit_lr(X, Y).predict_proba(E_te).max(1)
            res["oos_auroc"][str(k or "all")] = {
                "1nn_maxsim": float(roc_auc_score(is_oos, -top1)),
                "centroid_margin": float(roc_auc_score(is_oos, -(SC[:, 0] - SC[:, 1]))),
                "lr_maxprob": float(roc_auc_score(is_oos, -P)),
            }
        X, Y = few_shot_index(10, 0)
        res["noise_10shot_centroid"] = {}
        for rate, Q in ((0.0, E_te), (0.05, E[0.05]), (0.10, E[0.10])):
            p = predict(Q, X, Y, "centroid")
            res["noise_10shot_centroid"][str(rate)] = float(np.mean([a == b for a, b in zip(p, te_y)]))
        results[str(dim or "full")] = res
    return results


# --------------------------------------------------------------------------------------------------------- latency


def peak_rss_mb():
    """Peak RSS of this process. VmHWM starts afresh at exec; ru_maxrss would carry the parent's RSS from the fork."""
    try:
        with open("/proc/self/status", encoding="ascii") as f:
            for line in f:
                if line.startswith("VmHWM:"):
                    return int(line.split()[1]) / 1024
    except OSError:
        pass
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024


def latency_child(spec, repo, prompts):
    """Runs in its own process: load one model with one thread, time batch-1 requests, report peak RSS."""
    import numpy as np

    cfg = parse_model(spec, prompts)
    in_scope, _, _ = load_benchmark(repo)
    texts = [r["text"] for r in in_scope]
    rss_before = peak_rss_mb()
    t0 = time.perf_counter()
    enc = Encoder(cfg, threads=1)
    load_s = time.perf_counter() - t0
    for t in texts[:WARMUP]:
        enc.embed_one(t)
    lat = []
    for t in texts:
        t1 = time.perf_counter()
        enc.embed_one(t)
        lat.append((time.perf_counter() - t1) * 1000)
    print(json.dumps({
        "p50_ms": float(np.percentile(lat, 50)), "p95_ms": float(np.percentile(lat, 95)), "requests": len(lat),
        "tokens_mean": statistics.mean(enc.tokens(t) for t in texts), "load_s": load_s,
        "peak_rss_mb": peak_rss_mb(), "rss_before_model_mb": rss_before, "loadavg": os.getloadavg()[0],
    }))


def latency(spec, repo, prompt_args):
    cmd = [sys.executable, "-I", os.path.abspath(__file__), "--latency-child", spec, "--repo", repo]
    for p in prompt_args:
        cmd += ["--prompt", p]
    proc = subprocess.run(cmd, capture_output=True, text=True, check=True)
    return json.loads(proc.stdout.strip().splitlines()[-1])


def sizes(cfg):
    files = model_files(cfg)
    tok = os.path.join(cfg["dir"], "tokenizer.json")
    return {"onnx_mb": sum(os.path.getsize(f) for f in files) / 1e6, "tokenizer_mb": os.path.getsize(tok) / 1e6}


# ----------------------------------------------------------------------------------------------------------- report


def pct(x):
    return f"{100 * x:.1f}"


def print_report(results):
    names = list(results)
    rows = []
    for name in names:
        r = results[name]
        for dim, o in r["ours"].items():
            label = name if dim == "full" else f"{name}@{dim}"
            m = r.get("massive", {}).get(dim)
            lat = r.get("latency") or {}
            rows.append([
                label,
                pct(o["knn_accuracy"]), pct(o["lr_accuracy"]),
                f"{o['oos']['knn']['auroc']:.2f}/{o['oos']['lr']['auroc']:.2f}",
                pct(o["oos"]["lr"]["false_acceptance"]),
                f"{pct(o['lr_accuracy_noise5'])}/{pct(o['lr_accuracy_noise10'])}",
                pct(o["massive_mapped"]["lr"]["accuracy"]),
                (f"{pct(m['kshot']['all/knn']['accuracy'])}/{pct(m['kshot']['all/lr']['accuracy'])}" if m else "-"),
                (f"{lat['p50_ms']:.1f}/{lat['p95_ms']:.1f}" if lat and dim == "full" else "-"),
                f"{r['size']['onnx_mb']:.0f}",
            ])
    head = ["model", "kNN", "LR", "AUROC kNN/LR", "FA (LR)", "LR noise 5/10", "MASSIVE->ours LR",
            "MASSIVE kNN/LR", "ms p50/p95", "MB"]
    widths = [max(len(str(x)) for x in col) for col in zip(head, *rows)]
    print("\n== summary (our benchmark unless marked; accuracy in %)")
    for row in [head] + rows:
        print("  " + "  ".join(str(x).ljust(w) for x, w in zip(row, widths)))


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    ap.add_argument("--model", action="append", default=[], help="NAME=DIR[@ONNX]")
    ap.add_argument("--massive", help="MASSIVE 1.1 he-IL.jsonl")
    ap.add_argument("--ozer", help="the ozer CLI, to label the pack negatives with the rules engine")
    ap.add_argument("--repo", default=str(Path(__file__).resolve().parents[2]))
    ap.add_argument("--threads", type=int, default=2)
    ap.add_argument("--cache")
    ap.add_argument("--out")
    ap.add_argument("--sections", default="ours,massive,latency")
    ap.add_argument("--prompt", action="append", default=[], help="NAME=TEXT: another prompt for that model")
    ap.add_argument("--latency-child", help=argparse.SUPPRESS)
    args = ap.parse_args()
    prompts = dict(p.split("=", 1) for p in args.prompt)
    for var in ("OMP_NUM_THREADS", "OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS"):
        os.environ[var] = "1" if args.latency_child else str(args.threads)
    if args.latency_child:
        latency_child(args.latency_child, args.repo, prompts)
        return
    if not args.model:
        sys.exit(__doc__)
    from threadpoolctl import threadpool_limits

    threadpool_limits(args.threads)
    sections = set(args.sections.split(","))
    if args.cache:
        os.makedirs(args.cache, exist_ok=True)
    results = {}
    for spec in args.model:
        cfg = parse_model(spec, prompts)
        dims = [None] + cfg.get("mrl", [])
        enc = CachedEncoder(cfg, args.threads, args.cache)
        print(f"== {cfg['name']}: {cfg['source']}, {cfg['onnx']}, prompt {cfg['prompt']!r}", flush=True)
        r = results[cfg["name"]] = {"source": cfg["source"], "onnx": cfg["onnx"], "prompt": cfg["prompt"],
                                    "pooling": cfg["pooling"], "size": sizes(cfg)}
        if "ours" in sections:
            r["ours"] = our_task(enc, args.repo, args.ozer, dims)
        if "massive" in sections and args.massive:
            r["massive"] = massive_protocol(enc, args.massive, dims)
    if "latency" in sections:  # back to back, so every model runs under the same load
        for spec in args.model:
            cfg = parse_model(spec, prompts)
            results[cfg["name"]]["latency"] = latency(spec, args.repo, args.prompt)
    print(json.dumps(results, ensure_ascii=False, indent=1))
    if "ours" in sections:
        print_report(results)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump({"date": time.strftime("%Y-%m-%d"), "models": results}, f, ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
