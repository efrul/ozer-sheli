> **Research note (planning phase, 2026-12-16).** Written in English by a research agent; claims are tagged as verified/unverified inside. Summarized in Hebrew in the planning docs. Do not treat as final decisions; see `docs/adr/`.

# Hebrew on-device NLU, stage 2 ("understanding model"): models, runtimes, evaluation

Research date 2026-12-16. **Verified** means checked against the Hugging Face API, a model card, Maven metadata or a paper on that date. **Unverified** marks claims I did not check. **Est.** is my own estimate. Sizes are decimal MB/GB.

## TL;DR
- **Encoder to try first:** **EmbeddingGemma 2, text-270M** (Apache-2.0, Sep 2026). Int4 LiteRT-LM file 165 MB; Google measured 27 ms on the S26 Ultra CPU. **multilingual-e5-small int8** (MIT, 118 MB) is the control. **harrier-oss-v1-270m** (MIT) scores best on Hebrew MASSIVE among small models without a training-set flag.
- **Raw embedding kNN is only fair on Hebrew.** My e5-small run on MASSIVE he-IL (60 intents): 58.6% with 10 examples per intent, 76.6% with the full train set, 79.7% with a linear head. Fine-tuned XLM-R reaches 85.9%. So skills need rich example sets, a linear head trained on the phone, and rules for slots.
- **Out-of-scope detection with raw cosine is weak** on near-miss intents (AUROC 0.53–0.77).
- **Planner:** Gemma 4 E2B (Apache-2.0, native tool calling, 2.6 GB), DictaLM-3.0-1.7B (Apache-2.0, Hebrew-native, ~1.1 GB) or Qwen3.5-2B. FunctionGemma-270M only after a Hebrew fine-tune (Gemma Terms of Use).
- **Runtimes:** ONNX Runtime (ORT) or LiteRT for encoders; LiteRT-LM for Gemma planners with tool calling; llama.cpp for any imported GGUF with grammar-constrained JSON. The MediaPipe LLM Inference API and the AI Edge Function Calling SDK are legacy.

## 1. Sentence encoders for few-shot intent classification

**Hebrew evidence:** the MTEB MASSIVE intent and scenario tasks (he). They train a logistic-regression probe on 8 examples per label and average 10 runs ([mteb code](https://raw.githubusercontent.com/embeddings-benchmark/mteb/main/mteb/abstasks/classification.py)). Scores are test accuracy (%) from `mteb/results` (2026-12-15). Belebele is he→he retrieval. Model cards quote older MTEB numbers (the e5-small card says 58.0 for intent, not 50.8).

| Model | Params / dim / max tokens | License | he Intent / Scenario | Belebele he | Android-ready files (verified) | Phone latency, short utterance |
|---|---|---|---|---|---|---|
| intfloat/multilingual-e5-small | 118M / 384 / 512 | MIT | 50.8 / 58.1 | 85.9 | Xenova ONNX int8 118 MB; q4 is *larger* (399 MB: its 250k-token embedding table stays fp32) | 5–15 ms (est.) |
| intfloat/multilingual-e5-base | 278M / 768 / 512 | MIT | 55.3 / 62.5 | 88.5 | int8 279 MB | 15–40 ms (est.) |
| paraphrase-multilingual-MiniLM-L12-v2 | 118M / 384 / 128 | Apache-2.0 | 52.6 / 59.2 | 68.0 | official `model_qint8_arm64.onnx` 118 MB | 5–15 ms (est.) |
| google/embeddinggemma-300m | 308M / 768 (shrinkable to 128) / 2048 | Gemma ToU, gated | 52.6 / 62.3 | 74.0 | ONNX q4 197 MB; LiteRT int4/int8 179–196 MB; MediaPipe `.task` 184 MB | 20–40 ms (est.) |
| **google/embeddinggemma-2**, text part (130M transformer + 140M embeddings) | 270M / 768 (shrinkable to 128) / 8192 | **Apache-2.0** | 53.4 / **67.3** | 79.7 | LiteRT-LM int4 **165 MB**; ONNX q4 174 MB, int8 314 MB | **Google's numbers: 27 ms on S26 Ultra CPU, 8.3 ms on Pixel 11 Pro TPU, 334 MB RSS** (128-token input) |
| **microsoft/harrier-oss-v1-270m** | 268M / 640 / 32k | MIT (Gemma-3 architecture; check provenance) | **57.0 / 68.2** | 78.3 | ONNX q4 205 MB, int8 344 MB | 20–40 ms (est.) |
| sentence-transformers/LaBSE | 471M / 768 / 256 | Apache-2.0 | 56.4 / 63.5 | 68.9 | int8 472 MB | 20–40 ms (est.) |
| BAAI/bge-m3 | 568M / 1024 / 8192 | MIT | **65.2 / 70.0** | **91.1** | int8 570 MB | 60–150 ms (est.) |
| Alibaba-NLP/gte-multilingual-base | 305M / 768 / 8192 | Apache-2.0 (custom code) | no Hebrew result | – | int8 340 MB | 20–40 ms (est.) |
| Snowflake/snowflake-arctic-embed-m-v2.0 | 305M / 768 / 8192 | Apache-2.0 | 49.0 / 57.6 | 78.8 | official ONNX int8 311 MB | 20–40 ms (est.) |
| jinaai/jina-embeddings-v5-text-nano | 239M / 768 / 8192 | **CC BY-NC 4.0** | 82.6 / – (suspiciously high; MASSIVE may be in its training data, unverified) | 84.7 | ONNX q4 138 MB; GGUF 157 MB | 20–40 ms (est.) |
| minishlab/potion-multilingual-128M (Model2Vec, static lookup) | 128M / 256 | MIT | 48.5 / 56.2 | 59.0 | 512 MB fp32 (can be trimmed and quantized) | <1 ms |

jina-embeddings-v3 (68.6 / 78.0) is CC BY-NC. Qwen3-Embedding-0.6B (63.0 / 55.4) is heavy. Ignore codefuse F2LLM: its MASSIVE results are flagged `trained_on`.

**Hebrew-specific encoders** (none has a Hebrew intent benchmark):
- `dicta-il/neodictabert-bilingual-embed`: 363M, 768-d, CC BY 4.0, Feb 2026. Placed #10 in the Hebrew Semantic Retrieval National Challenge (per its card). Custom NeoBERT code; no ONNX export found. **Measured 2026-12-21:** its first 7 layers do as well as all 28 on our requests. Its official code returns NaN under transformers 5.27.1 and works under 4.57.0.
- `imvladikon/sentence-transformers-alephbert`: 126M. Marked WIP; LaBSE distilled on a private corpus. No license tag, no benchmark.
- `alphaedge-ai/embeddinggemma-heb-16384`: EmbeddingGemma with the vocabulary trimmed for Hebrew, 308M → 119M parameters. Gemma ToU, not evaluated. The same trimming works on any 250k-vocab encoder, because that table holds most of the size.
- DictaBERT (184M), DictaBERT-tiny (45M), AlephBERT (126M, Apache-2.0) and HeBERT are fill-in-the-blank (MLM) encoders, not sentence encoders. They need contrastive or SetFit fine-tuning before kNN. **Measured 2026-12-22:** a trained linear head on their vectors needs no fine-tuning at all. DictaBERT cut to its first 4 layers and 40,714 word pieces (60 MB int8) chooses the tool as well as multilingual-e5-small (33 MB), and finds the free text of a request better: exactly right in 61% against 53% ([stage 2, §2.3](../nlu/stage2-model.md#23-ניסוחים-דיקטה-וכישור-שמתווסף)).

**Takeaway:** small encoders sit in a narrow band (about 50–57% intent accuracy on the 8-shot probe). Example quality and quantity per intent, a trained head, and slot rules matter more than which model is picked.

## 2. Fine-tuned joint intent + slot models

| Dataset | Hebrew? | Size / labels | License | Notes |
|---|---|---|---|---|
| Amazon MASSIVE 1.1 | **yes, he-IL** | 11,514 / 2,033 / 2,974 (train/dev/test); 60 intents, 55 slot types | CC BY 4.0 | Localized from SLURP. [S3 tarball](https://amazon-massive-nlu-dataset.s3.amazonaws.com/amazon-massive-dataset-1.1.tar.gz) (40 MB, includes slot spans); mirrors `mteb/amazon_massive_intent`, `SetFit/amazon_massive_intent_he-IL` |
| MTOP | no (de, en, es, fr, hi, th) | – | – | – |
| xSID (up to v0.7) | no | – | – | – |
| `YuvGev/hebrew-toolbench` (Oct 2026) | yes | 800 single-turn items, 52 Israeli-domain tools | CC BY 4.0 | Modeled on BFCL with an AST scorer; covers Hebrew calendar, ₪ amounts, gender. Items drafted by an LLM, native review pending. Results only for large models so far |
| google/mobile-actions (Dec 2025) | no | ~25 MB | CC BY 4.0 | FunctionGemma's fine-tuning set; could be translated into Hebrew |

**Backbones (verified):**
- DistilmBERT 135M (Apache-2.0); Multilingual-MiniLM-L12 118M (MIT); XLM-R base 279M (MIT); mmBERT-small 140M (MIT).
- mDeBERTa-v3-base 276M (MIT). **No small or xsmall mDeBERTa exists** (HF returns 404).
- DictaBERT 184M and **DictaBERT-tiny** 45M (CC BY 4.0).
- `dictabert-tiny-joint` (45M) does Hebrew prefix segmentation, lemmas and NER; useful as a preprocessor.
- For slot types defined at runtime: **GLiNER2.5-multi** (287M, Apache-2.0) extracts spans for labels given at inference. Hebrew quality unverified.

**Expected accuracy, MASSIVE he-IL test** (paper Tables 7–9):

| Setup | Intent acc | Slot F1 | Exact match |
|---|---|---|---|
| XLM-R base, full Hebrew train | 85.9 | 74.0 | 64.5 |
| mT5-base encoder, full Hebrew train | 86.2 | 75.1 | 65.9 |
| XLM-R, trained on English only | 73.2 | 49.3 | 37.8 |
| Frozen e5-small + logistic regression (my run) | 79.7 | – | – |

Distilled backbones are probably a few points lower (unverified). Joint models are the most accurate, but every new skill needs retraining. Use one only as an optional head for core skills.

## 3. Small on-device LLMs for function calling and planning

| Model | int4 file | License | Hebrew | Tool-calling evidence | Runtime / measured perf |
|---|---|---|---|---|---|
| **functiongemma-270m-it** (blog Dec 18 2025) | 253 MB GGUF; 288 MB LiteRT-LM int8 | Gemma ToU | English-only evaluations | BFCL simple 61.6, parallel 39, irrelevance 73.7; Mobile Actions 58% → 85% after fine-tuning. **Built to be fine-tuned, not used as is** | LiteRT-LM, llama.cpp; S25 Ultra CPU 126 tok/s, 551 MB RSS |
| Gemma 3 270M / 1B; Gemma 3n E2B | 253 / 806 MB; 3.66 GB | Gemma ToU | 140+ languages pretrained | prompting only | LiteRT-LM, llama.cpp; superseded by Gemma 4 |
| **Gemma 4 E2B / E4B** (Mar 2026) | 2.58 GB LiteRT-LM (E2B) | **Apache-2.0** | pretrained on 140+ languages, "35+ out of the box"; whether Hebrew is among the 35 is unverified | native function calling; Tau2 24.5 / 42.2 | LiteRT-LM on S26 Ultra GPU: 0.3 s to first token (1k-token prompt), 52 tok/s; CPU 1.8 s, 1.7 GB RSS |
| Qwen3-0.6B / 1.7B | 397 MB / 1.11 GB | Apache-2.0 | **Hebrew listed** (119 languages) | Hermes-format tool calls | llama.cpp, LiteRT-LM, MLC |
| Qwen3.5-0.8B / 2B (Feb 2026; newest small Qwen) | 533 MB / 1.28 GB | Apache-2.0 | 201 languages | BFCL-V4 25.3 / 43.6 | LiteRT-LM, llama.cpp |
| **DictaLM-3.0-1.7B-Instruct** (Dec 2025, built on Qwen3-1.7B) | ~1.1 GB; community LiteRT-LM int4 0.89 GB | Apache-2.0 | **Hebrew-native** | card says tool calling works (Hermes format); no benchmark | llama.cpp |
| Llama 3.2 1B | 808 MB | Llama 3.2 license | not an official language | basic | llama.cpp, ExecuTorch |
| SmolLM3-3B / Phi-4-mini 3.8B | 1.92 / 2.49 GB | Apache-2.0 / MIT | no / yes (in Phi's 24 languages) | yes | llama.cpp |
| Hammer2.1-0.5b/1.5b; xLAM-2-1b-fc-r | ~0.4–1.0 GB | **CC BY-NC 4.0** | unverified | function-calling specialists | llama.cpp |

**Using a planner:** call it only for compound or low-confidence requests. Pass just the router's top 5–10 tools (about 300–800 prompt tokens). Constrain the output to JSON and validate it against the skill schemas.

## 4. Android runtimes

Native-library sizes are the arm64 `.so`: uncompressed (≈ APK cost with uncompressed native libraries), then zipped (≈ Play download).

| Runtime (latest, verified) | arm64 `.so` | Acceleration | Loads a user-chosen file? | Role |
|---|---|---|---|---|
| ONNX Runtime 1.32.0 (AAR 59 MB, 4 ABIs) | 36.3 MB (13.7) | CPU, XNNPACK, NNAPI (NNAPI deprecated in Android 15); QNN in a separate package | yes | Encoders. A minimal custom build cuts the library a lot (exact size unverified) |
| LiteRT 2.4.2 | 5.9 MB (2.5) + GPU add-on | CPU, GPU; NPU support for Tensor, MediaTek, Qualcomm | yes | `.tflite` encoders |
| **LiteRT-LM 0.20.1** | 10.9 MB (4.8) | CPU, GPU, NPU | yes: `EngineConfig(modelPath=…)` | `.litertlm` files include the tokenizer. Tool use through Kotlin `@Tool`, or **`OpenApiTool` with JSON schemas supplied at runtime**, which fits user-added skills |
| MediaPipe Tasks 1.4.0 (Dec 2026) | text 17.3 MB (8.0); decision 14.1 MB (6.5) | CPU, GPU | yes | **TextEmbedder** takes `.task` bundles. **TextClassifier** has a fixed label set (cannot add labels at runtime). **Decision Maker** (new in 2026) picks among options supplied at runtime, from labeled examples or a fitted 34 KB `.head`; supports EmbeddingGemma 1/2 and Gemma 4 E2B/E4B |
| MediaPipe LLM Inference (last release 0.10.35, Apr 2026) | AAR 42 MB | – | – | **Legacy**: its docs now redirect to LiteRT-LM |
| AI Edge Function Calling SDK (0.1.0, May 2025) | – | – | – | **Stale**: built on LLM Inference 0.10.24. Use LiteRT-LM tools |
| llama.cpp (`examples/llama.android`, Kotlin) | built from source (5–15 MB, est.) | CPU up to SME2 | **yes, any GGUF** (Uri or file) | Most architectures; GGUF holds tokenizer and chat template; grammar-constrained output |
| MLC LLM | model code compiled into the APK | needs GPU | weights only | Poor fit |
| ExecuTorch 1.5.1 | AAR 7.6 MB | XNNPACK, Vulkan, QNN (unverified list) | yes (`.pte`) | one export per model |

**Tokenizers on Android:**
- HF `tokenizers` (Rust) through JNI: DJL `ai.djl.android:tokenizer-native` 0.33.0 (AAR 11.5 MB), or `io.gitlab.shubham0204:sentence-embeddings`, which loads `model.onnx` and `tokenizer.json` from files.
- SentencePiece built with the NDK (LiteRT-LM and MediaPipe already bundle it).
- ORT-Extensions puts the tokenizer inside the ONNX graph, but its last release was Oct 2024.
- I found **no mature pure-Kotlin library** for `tokenizer.json` (Unigram/BPE).
- Whichever is used, test that it matches Python output on Hebrew text with niqqud, gershayim and mixed RTL/LTR.

## 5. Evaluation methodology

**Benchmark ("he-assistant-v1"):** MASSIVE he-IL mapped onto our skills, plus 30–100 native-written utterances per intent from 2+ writers, split by writer rather than at random. Add noisy versions of the test set:
- **Typos:** neighbouring Hebrew keys; final letters (ך/כ, ם/מ…); spacing; text typed in the wrong keyboard layout.
- **ASR errors:** confusable letters (א/ע, כ/ח, ט/ת, ק/כ); digits vs words.
- **Gender and number:** תדליק / תדליקי / תדליקו / הדלק.
- **Prefix clusters:** e.g. "וכשמגיעים".
- **English app names in Hebrew letters:** וואטסאפ / ווטסאפ.
- **Code-switching and Hebrew dates and times:** "רבע לשמונה", "י״ט בכסלו".
- **Compound requests:** "…ואז…", "אם…אז…", "כש…", "בכל פעם ש…", negation.
- **Out-of-scope:** near-miss sibling intents and chit-chat.

**Metrics:**
- **Intent:** accuracy and per-skill macro-F1.
- **Slots:** span micro-F1 (MASSIVE's evaluation) and value accuracy after normalization.
- **Exact match:** the whole frame (intent plus all slots).
- **Out-of-scope:** AUROC; false-positive rate at 95% in-scope recall; accuracy at the shipped threshold.
- **Calibration error (ECE).**
- **Planner:** call accuracy and wrong-call rate on Hebrew ToolBench; plan exact match on our compound set.
- **Accuracy drop per noise type.**

**On-device measurement:** test a 4 GB-RAM phone and a flagship. Record:
- cold load time;
- warm p50/p95 latency for a single request;
- peak memory (`dumpsys meminfo`);
- APK size change;
- heat and battery use over 500 queries.

Tools: `onnxruntime_perf_test`, LiteRT `benchmark_model`, `llama-bench`, Perfetto. Try 1, 2 and 4 threads.

**Offline CPU recipe (tested):** the script is `tools/nlu-eval/knn_eval.py`.
- Needs `onnxruntime`, `tokenizers<1.0` (version 1.0 changed the API), `numpy` and `scikit-learn`.
- Inputs: MASSIVE `he-IL.jsonl` and a folder with the ONNX model and `tokenizer.json`.
- Reports: accuracy at 1/5/10 examples per intent and with all data, out-of-scope AUROC (10 intents held out as "unknown"), accuracy under typos, and single-request latency.
- To test another model, swap the folder and the text prefix (EmbeddingGemma 2 uses `"task: classification | query: "`).

Results for e5-small int8 on 4 vCPUs in this container:

| Measurement | Result |
|---|---|
| Accuracy, 1 / 5 / 10 examples per intent | 25.2 / 50.6 / 58.6% |
| Accuracy, full train set | kNN 76.6%; linear head 79.7% |
| Out-of-scope AUROC | 0.53–0.61 with 10 examples per intent; 0.64–0.77 with all data |
| Typos (5% / 10% of characters edited) | −7.7 / −13.7 points |
| Latency, single request | p50 3.3 ms on 1 thread (5.6 ms on 4 threads) |
| Tokens per utterance | 14 |

**Implications:**
1. Skill packs need about 20–50 varied examples per intent.
2. Add noisy copies of examples when a skill is installed.
3. Out-of-scope handling needs negative examples, a margin rule and a "did you mean…?" band.

## 6. Recommendation

**Architecture:**
1. **Normalize, then rules (stage 1, exists).**
   - Normalize: NFC, strip niqqud, gershayim, number words, prefix-stripping candidates.
   - Rules for high-precision commands, and extractors for time, date and numbers.
   - Contact and app gazetteers with a Hebrew↔Latin transliteration table.
2. **Embedding router (stage 2, importable encoder).**
   - Each skill pack ships Hebrew examples, including gender variants and negative examples, plus slot and tool JSON schemas.
   - On install, the app embeds the examples and caches them under the model's `embedding_space_id`.
   - Weighted kNN plus a linear head retrained on the phone over all installed skills. This takes under a second (est.), and is the same idea as MediaPipe's `.head`.
   - Accept when confidence and margin are high enough; in a middle band, ask the user; otherwise escalate to the planner.
   - Slots come from rules first, with GLiNER2.5-multi as an option.
   - Compound requests: split on Hebrew connectives, route each clause, and assemble a `{trigger, conditions, actions[]}` plan.
3. **LLM planner (stage 3, optional download).** Handles compound, conditional and low-confidence requests. Constrained JSON output, schema validation, and user confirmation before any automation is saved.

**First 3 encoders to evaluate:**
1. **EmbeddingGemma 2 text-270M:** Apache-2.0 and built for phones (165 MB, 27 ms on a flagship CPU). Its embeddings can be cut to 256 dimensions. Supported by LiteRT-LM and by MediaPipe TextEmbedder and Decision Maker. Hebrew scenario score 67.3.
2. **multilingual-e5-small int8:** MIT, 118 MB, the fastest, and already measured on Hebrew. Use it as the control and the ORT reference path.
3. **harrier-oss-v1-270m:** MIT, lists Hebrew explicitly, and has the best Hebrew MASSIVE scores among clean models of 300M parameters or less (57.0 / 68.2). Check whether it was built from Gemma 3 weights, which would bring Gemma's terms.

Use bge-m3 (570 MB) as an accuracy ceiling. **Planner bake-off:** Gemma 4 E2B vs DictaLM-3.0-1.7B vs Qwen3.5-2B on Hebrew ToolBench and our compound set, plus FunctionGemma after fine-tuning on a Hebrew translation of Mobile Actions.

**Package format (`.nlupkg`, a zip):**
- `manifest.json`;
- the model file: `model.onnx` (+ `.onnx_data`), `.tflite`, `.task`, `.litertlm` or `.gguf`;
- `tokenizer.json` or `sentencepiece.model`, unless the model file embeds the tokenizer;
- `labels.json` and `slots.json` for heads;
- `eval.json` with Hebrew scores and device latency;
- `LICENSE` and `NOTICE`.

```json
{
  "format": "he-nlu-model/1", "id": "embeddinggemma2-text-270m-int4", "version": "1.0.0",
  "role": "encoder",
  "runtime": {"engine": "litert-lm", "min_version": "0.20.0", "backends": ["cpu", "gpu"]},
  "files": [{"path": "model.litertlm", "sha256": "<hex>", "bytes": 165000000}],
  "tokenizer": {"type": "embedded", "max_tokens": 128},
  "io": {"inputs": [{"name": "text", "dtype": "string"}],
         "outputs": [{"name": "embedding", "dtype": "float32", "shape": [768]}]},
  "preprocess": {"template": "task: classification | query: {text}", "normalize": ["nfc", "strip_niqqud"]},
  "postprocess": {"pooling": "mean", "l2_normalize": true, "truncate_dim": 256},
  "embedding_space_id": "<sha256(model+preprocess+truncate_dim)>",
  "calibration": {"temperature": 0.05, "accept": 0.55, "margin": 0.08},
  "license": {"spdx": "Apache-2.0", "source": "https://huggingface.co/google/embeddinggemma-2", "restrictions": "Gemma Prohibited Use Policy"},
  "languages": ["he", "en"], "requirements": {"ram_mb": 350, "disk_mb": 170, "min_sdk": 26},
  "provenance": {"base": "google/embeddinggemma-2@<rev>", "converter": "<tool@version>"},
  "signature": {"alg": "ed25519", "key_id": "<id>", "sig": "<b64>"}
}
```

The calibration numbers are placeholders. Loader rules:
- Check every `sha256` and the signature before loading.
- Refuse an unknown `engine` or an app below `min_version`.
- ONNX packages must spell out tensor names, types and shapes in `io`.
- Re-embed skill examples whenever `embedding_space_id` changes.
- Show the license on import, and block non-commercial (NC) licenses in commercial builds.
- `role: "planner"` packages also carry `chat_template`, `tool_format` (`hermes`/`gemma`/`functiongemma`) and an optional `grammar.gbnf`.

## Sources
- MTEB: huggingface.co/datasets/mteb/results; MASSIVE task code (raw.githubusercontent.com/embeddings-benchmark/mteb/main/mteb/tasks/classification/multilingual/massive_intent_classification.py)
- Datasets: huggingface.co/datasets/AmazonScience/massive; arxiv.org/abs/2204.08582; huggingface.co/datasets/mteb/mtop_intent; raw.githubusercontent.com/mainlp/xsid/main/README.md; huggingface.co/datasets/YuvGev/hebrew-toolbench; huggingface.co/datasets/google/mobile-actions
- Model cards and file lists on huggingface.co: intfloat/multilingual-e5-small, Xenova/multilingual-e5-small, sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2, google/embeddinggemma-300m, onnx-community/embeddinggemma-300m-ONNX, google/embeddinggemma-2, litert-community/embeddinggemma-2-text-270m-litert-lm, onnx-community/embeddinggemma-2-ONNX, microsoft/harrier-oss-v1-270m, BAAI/bge-m3, Alibaba-NLP/gte-multilingual-base, Snowflake/snowflake-arctic-embed-m-v2.0, jinaai/jina-embeddings-v5-text-nano, minishlab/potion-multilingual-128M, dicta-il/neodictabert-bilingual-embed (arxiv.org/abs/2510.20386), imvladikon/sentence-transformers-alephbert, alphaedge-ai/embeddinggemma-heb-16384, dicta-il/dictabert-tiny-joint, fastino/gliner2.5-multi-v1
- LLMs: huggingface.co/google/functiongemma-270m-it; blog.google/technology/developers/functiongemma/; huggingface.co/google/gemma-4-E2B-it; huggingface.co/litert-community/gemma-4-E2B-it-litert-lm; huggingface.co/Qwen/Qwen3.5-0.8B; qwenlm.github.io/blog/qwen3/; huggingface.co/dicta-il/DictaLM-3.0-1.7B-Instruct; huggingface.co/barakplasma/dictalm-3.0-1.7b-thinking-android; GGUF sizes from the unsloth/* repos
- Runtimes: developers.google.com/edge/litert-lm/android; developers.google.com/edge/mediapipe/solutions/decision/decision_maker; huggingface.co/litert-community/MediaPipe-TextEmbedder-EmbeddingGemma-300M; Maven metadata (dl.google.com/android/maven2: litertlm, litert, mediapipe, localagents; repo1.maven.org: onnxruntime-android, executorch-android, ai.djl.android); developer.android.com/ndk/guides/neuralnetworks/migration-guide; onnxruntime.ai/docs/build/custom.html; raw.githubusercontent.com/ggml-org/llama.cpp/master/docs/android.md; llm.mlc.ai/docs/deploy/android.html; raw.githubusercontent.com/shubham0204/Sentence-Embeddings-Android/main/README.md
