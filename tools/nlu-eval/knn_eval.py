"""Few-shot kNN intent evaluation on MASSIVE he-IL with an ONNX sentence encoder.

Usage: python -I knn_eval.py MASSIVE_HE_JSONL MODEL_DIR [PREFIX]
MODEL_DIR holds model*.onnx + tokenizer.json (e.g. Xenova/multilingual-e5-small).
PREFIX: text prepended to every utterance (e5: "query: ").
Deps: pip install onnxruntime "tokenizers<1.0" numpy scikit-learn   (tokenizers 1.0 changed the API)
Data: curl -LO https://amazon-massive-nlu-dataset.s3.amazonaws.com/amazon-massive-dataset-1.1.tar.gz
      tar -xzf amazon-massive-dataset-1.1.tar.gz --wildcards '*he-IL.jsonl'
Model: https://huggingface.co/Xenova/multilingual-e5-small -> onnx/model_quantized.onnx + tokenizer.json
Prints: k-shot centroid/kNN/LR accuracy, OOS AUROC (10 held-out intents), typo robustness, batch-1 CPU latency.
"""
import json, sys, time, random, glob, os
import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer
from sklearn.metrics import f1_score, roc_auc_score

data_path, model_dir = sys.argv[1], sys.argv[2]
prefix = sys.argv[3] if len(sys.argv) > 3 else ""
rows = [json.loads(l) for l in open(data_path, encoding="utf-8")]
split = {p: [r for r in rows if r["partition"] == p] for p in ("train", "dev", "test")}

tok = Tokenizer.from_file(os.path.join(model_dir, "tokenizer.json"))
tok.enable_truncation(max_length=128)
onnx_path = sorted(glob.glob(os.path.join(model_dir, "*.onnx")))[0]

def session(threads):
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    return ort.InferenceSession(onnx_path, so, providers=["CPUExecutionProvider"])

sess = session(4)
input_names = [i.name for i in sess.get_inputs()]

def embed(texts, s=None, bs=64):
    s = s or sess
    out = []
    for i in range(0, len(texts), bs):
        enc = tok.encode_batch([prefix + t for t in texts[i:i + bs]])
        L = max(len(e.ids) for e in enc)
        ids = np.array([e.ids + [tok.token_to_id("<pad>") or 0] * (L - len(e.ids)) for e in enc], dtype=np.int64)
        mask = np.array([[1] * len(e.ids) + [0] * (L - len(e.ids)) for e in enc], dtype=np.int64)
        feed = {"input_ids": ids, "attention_mask": mask}
        if "token_type_ids" in input_names:
            feed["token_type_ids"] = np.zeros_like(ids)
        h = s.run(None, feed)[0]                      # [B, L, H] last hidden state
        m = mask[..., None].astype(np.float32)
        v = (h * m).sum(1) / m.sum(1)                 # mean pooling
        out.append(v / np.linalg.norm(v, axis=1, keepdims=True))
    return np.vstack(out)

t0 = time.time()
tr_txt = [r["utt"] for r in split["train"]]; tr_y = [r["intent"] for r in split["train"]]
te_txt = [r["utt"] for r in split["test"]];  te_y = [r["intent"] for r in split["test"]]
dv_txt = [r["utt"] for r in split["dev"]];   dv_y = [r["intent"] for r in split["dev"]]
E_tr, E_te, E_dv = embed(tr_txt), embed(te_txt), embed(dv_txt)
print(f"embedded {len(tr_txt)+len(te_txt)+len(dv_txt)} utts in {time.time()-t0:.1f}s")

def few_shot_index(k, seed, exclude=()):
    rnd = random.Random(seed); by = {}
    for i, y in enumerate(tr_y):
        if y not in exclude: by.setdefault(y, []).append(i)
    idx = [j for y, ix in by.items() for j in (rnd.sample(ix, min(k, len(ix))) if k else ix)]
    return E_tr[idx], [tr_y[j] for j in idx]

def predict(E, X, Y, mode="centroid", knn=5):
    if mode == "centroid":
        labs = sorted(set(Y)); C = np.vstack([X[[i for i, y in enumerate(Y) if y == l]].mean(0) for l in labs])
        C /= np.linalg.norm(C, axis=1, keepdims=True); S = E @ C.T
        return [labs[i] for i in S.argmax(1)], S.max(1)
    S = E @ X.T; top = np.argsort(-S, 1)[:, :knn]; preds, conf = [], []
    for r, t in enumerate(top):
        votes = {}
        for j in t: votes[Y[j]] = votes.get(Y[j], 0) + S[r, j]
        p = max(votes, key=votes.get); preds.append(p); conf.append(S[r, t[0]])
    return preds, np.array(conf)

print("\n== in-scope intent accuracy (60 intents, test n=%d)" % len(te_y))
for k in (1, 5, 10, 0):
    for mode in ("centroid", "knn"):
        accs, f1s = [], []
        for seed in range(3 if k else 1):
            X, Y = few_shot_index(k, seed)
            p, _ = predict(E_te, X, Y, mode)
            accs.append(np.mean([a == b for a, b in zip(p, te_y)])); f1s.append(f1_score(te_y, p, average="macro"))
        print(f"  k={k or 'all':>3} {mode:8s} acc={np.mean(accs):.3f} macroF1={np.mean(f1s):.3f}")

from sklearn.linear_model import LogisticRegression
print("\n== frozen encoder + logistic-regression head (what an on-device 'fitted head' would do)")
for k in (10, 0):
    X, Y = few_shot_index(k, 0)
    clf = LogisticRegression(max_iter=1000, C=10).fit(X, Y)
    p = clf.predict(E_te)
    print(f"  k={k or 'all':>3} LR acc={np.mean([a == b for a, b in zip(p, te_y)]):.3f} macroF1={f1_score(te_y, p, average='macro'):.3f}")

print("\n== OOS score variants (10 held-out intents), AUROC on test")
labels0 = sorted(set(tr_y)); held0 = set(random.Random(0).sample(labels0, 10))
is_oos = np.array([y in held0 for y in te_y])
for k in (10, 0):
    X, Y = few_shot_index(k, 0, exclude=held0)
    S = E_te @ X.T
    top2 = -np.sort(-S, 1)[:, :2]
    labs = sorted(set(Y)); C = np.vstack([X[[i for i, y in enumerate(Y) if y == l]].mean(0) for l in labs]); C /= np.linalg.norm(C, axis=1, keepdims=True)
    SC = -np.sort(-(E_te @ C.T), 1)[:, :2]
    clf = LogisticRegression(max_iter=1000, C=10).fit(X, Y); P = clf.predict_proba(E_te).max(1)
    print(f"  k={k or 'all':>3} 1-NN maxsim AUROC={roc_auc_score(is_oos, -top2[:,0]):.3f} | centroid margin AUROC={roc_auc_score(is_oos, -(SC[:,0]-SC[:,1])):.3f} | LR max-prob AUROC={roc_auc_score(is_oos, -P):.3f}")

print("\n== out-of-scope: hold out 10 random intents as 'unknown', k=10, centroid")
labels = sorted(set(tr_y)); held = set(random.Random(0).sample(labels, 10))
X, Y = few_shot_index(10, 0, exclude=held)
def oos_eval(E, ys, thr=None):
    p, conf = predict(E, X, Y, "centroid"); is_oos = np.array([y in held for y in ys])
    auc = roc_auc_score(is_oos, -conf)
    if thr is None:  # pick threshold on this split maximising overall accuracy (incl. 'reject')
        best = max(np.unique(np.round(conf, 3)), key=lambda t: np.mean([(c < t) if o else (c >= t and pp == y) for c, o, pp, y in zip(conf, is_oos, p, ys)]))
        return auc, best
    acc = np.mean([(c < thr) if o else (c >= thr and pp == y) for c, o, pp, y in zip(conf, is_oos, p, ys)])
    ins = np.mean([(c >= thr and pp == y) for c, o, pp, y in zip(conf, is_oos, p, ys) if not o])
    rej = np.mean([(c < thr) for c, o in zip(conf, is_oos) if o])
    return auc, acc, ins, rej
_, thr = oos_eval(E_dv, dv_y)
auc, acc, ins, rej = oos_eval(E_te, te_y, thr)
print(f"  AUROC={auc:.3f} thr(dev)={thr:.3f} overall acc={acc:.3f} in-scope acc={ins:.3f} OOS recall={rej:.3f}")

print("\n== noise robustness (k=10 centroid): random char edits on test")
def typo(s, rate, rnd):
    s = list(s)
    for _ in range(max(1, int(len(s) * rate))):
        i = rnd.randrange(len(s)); op = rnd.random()
        if op < 0.33 and len(s) > 1: del s[i]
        elif op < 0.66 and i + 1 < len(s): s[i], s[i + 1] = s[i + 1], s[i]
        else: s.insert(i, rnd.choice("אבגדהוזחטיכלמנסעפצקרשת"))
    return "".join(s)
X, Y = few_shot_index(10, 0)
for rate in (0.0, 0.05, 0.10):
    rnd = random.Random(1); noisy = [typo(t, rate, rnd) if rate else t for t in te_txt]
    p, _ = predict(embed(noisy), X, Y, "centroid")
    print(f"  edit rate {rate:.2f}: acc={np.mean([a == b for a, b in zip(p, te_y)]):.3f}")

print("\n== latency, batch=1, CPU (this container), 200 test utterances")
for th in (1, 4):
    s1 = session(th); lat = []
    for t in te_txt[:200]:
        t1 = time.perf_counter(); embed([t], s1, bs=1); lat.append((time.perf_counter() - t1) * 1000)
    print(f"  threads={th}: p50={np.percentile(lat,50):.1f} ms p95={np.percentile(lat,95):.1f} ms")
lens = [len(tok.encode(prefix + t).ids) for t in te_txt]
print(f"  tokens/utt (incl. prefix+special): mean={np.mean(lens):.1f} p95={np.percentile(lens,95):.0f}")
