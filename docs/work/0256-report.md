# Report 0256: training the word labeller (first model trained)

Date: 2026-12-06
Branch: `feature/0256-labeller-train`, from `feature/0226-labeller-data` `4e44f043` (which holds the design). Not merged (the owner merges).
Asked by: the owner, 09:09 (design chat 09:11, QUEUE-A): start training the labeller today, on the laptop, whenever the GPU is free.

## Done so far
- **Step (1), pages:** `test-tools/labeller-train/varied_pages.py` builds on 0226's generator (`labeller_pages`: values, tags, label files). 0226's six fixed forms stay for the print pack. Training on six layouts would teach the layouts, so training pages are varied:
  - many wordings per label (12 kinds), plus look-alikes (`OTHER_ID`, `OTHER_DATE`) and plain fields (names, phones, ZIPs, amounts: `O`);
  - five layouts: label left, label above, a header row with its values on the row below (v6e-09's card row), tables, and a label in a sentence;
  - simulated mess: skew up to 4°, small shifts, misread characters at a page rate, split and glued words, and lower confidence on changed words.
- **Held out (§6.2):**
  - three seed ranges (train, check, held-out);
  - `guard` refuses a training or checking page that shares a seed or a page hash with a held-out page, or a training seed in the held-out range. `prepare` and `train` both run it;
  - the product's sets (v6, v6d, v6e, traps, the owner's documents) are never an input.
- **Step (3), the trainer:** `train_labeller.py`, with three commands:
  - `prepare`: the three sets;
  - `train`: the base model read offline, plus our own layout embeddings (box, line, place in line, confidence; §5) and a tag head. bf16 on the GPU. A checkpoint every 200 steps; `WORK/STOP` or Ctrl+C saves and exits, and `--resume` continues;
  - `score`: per-class span recall and precision (§8.1).
- **Prepared** in `C:\dev\lexavault\labeller-work` (outside the repo): 6,000 training, 1,000 checking and 1,000 held-out pages. Guard passed; 31 s on the CPU.
- **Training venv:** `C:\dev\lexavault\labeller-venv`, separate from the reading service's. Contents:
  - torch 2.15.0+cu132, the reading service's pinned version as a CUDA build;
  - transformers 5.26.0, safetensors 0.8.0, accelerate 1.16.0, onnxruntime 1.32.0 (approved); transformers also pulled in `kernels` 0.19.1 (a requirement of transformers), kept switched off.

- **Step (2), base model (design chat yes, 09:49):**
  - **ModernBERT-base**, made by Answer.AI (US) and LightOn (France);
  - licence **Apache-2.0**: the model card's metadata says `license: apache-2.0`. The model repository has no LICENSE file, so the Apache-2.0 LICENSE from the makers' code repository is kept beside it;
  - revision `8949b909ec900327062f0ebf497f51aef5e6f0c8`, 149 M parameters;
  - weights `model.safetensors`: 598,635,032 bytes, SHA-256 `340ac08b74eef0d7bdec2d7981a6a3d4249bf0e6aab60634b72ad02c2b8023a9`.
  - Fetched once (weights, config, tokenizer, card) into `C:\dev\lexavault\labeller-models\ModernBERT-base`, outside the repo. Every file is pinned in `test-tools/labeller-train/base-model.json`;
  - `train` checks each pinned file's size and SHA-256 first, and refuses on any difference (`BaseNotPinned`). It then loads offline: 151 M parameters with our layer, about 2.4 tokens per word.
  - **Licence list (0231):** C's tool reads `base-model.json` itself (`feature/0231-licence-list` `e4e8cd50`, C 09:54): one `model` row, Apache-2.0, no flag. The release list is regenerated once 0256 and 0231 are both in.

## First training (6 Dec, 12:05–12:31, laptop GPU, B's slot 11:59)
- `train` on the 6,000 training pages, 3 passes (1,138 steps), batches of 8,192 padded tokens (the AI server's model kept about 8 GB of the GPU). About 0.2 s a step when memory fit, about 4.6 s a step while GPU memory was full; 20 minutes in all.
- **First start stopped at the end of pass 1:** switching the model between checking and training made transformers try to download code from the Hub ("hub kernels", the `kernels` package, which transformers requires and installs). It was refused (untrusted) and nothing ran. Fixed in `df9b4fa6`: the trainer sets the Hub offline and hub kernels off before transformers loads, and loads with `use_kernels=False` (test `Offline`). Resumed from the pass 1 checkpoint (step 380).
- Checking pages: lowest value recall 98.81 % after pass 2, 98.75 % after pass 3.
- **Held-out pages (1,000, never trained on; scored once; exact spans):**

| Class | True spans | Recall | Precision |
|---|---|---|---|
| ACCOUNT-LABEL | 1614 | 99.50 % | 99.44 % |
| ACCOUNT-VALUE | 1884 | 99.10 % | 99.31 % |
| CARD-LABEL | 1624 | 99.75 % | 99.63 % |
| CARD-VALUE | 1914 | 99.06 % | 99.16 % |
| CVV-LABEL | 1433 | 99.72 % | 99.79 % |
| CVV-VALUE | 1720 | 99.19 % | 99.36 % |
| DL-LABEL | 1491 | 99.73 % | 99.73 % |
| DL-VALUE | 1753 | 99.49 % | 99.43 % |
| DOB-LABEL | 1698 | 99.35 % | 99.35 % |
| DOB-VALUE | 1952 | 99.59 % | 99.74 % |
| EIN-LABEL | 1501 | 99.67 % | 99.73 % |
| EIN-VALUE | 1789 | 99.44 % | 99.50 % |
| ITIN-LABEL | 1570 | 99.62 % | 99.55 % |
| ITIN-VALUE | 1906 | 99.74 % | 99.84 % |
| OTHER_DATE-VALUE | 4652 | 99.91 % | 99.85 % |
| OTHER_ID-VALUE | 5845 | 99.06 % | 99.16 % |
| PASSPORT-LABEL | 1538 | 99.74 % | 99.87 % |
| PASSPORT-VALUE | 1834 | 99.40 % | 98.75 % |
| PIN-LABEL | 1521 | 99.41 % | 99.34 % |
| PIN-VALUE | 1842 | 99.40 % | 99.24 % |
| ROUTING-LABEL | 1459 | 99.45 % | 99.45 % |
| ROUTING-VALUE | 1761 | 99.55 % | 99.10 % |
| SCORE-LABEL | 1644 | 99.57 % | 99.39 % |
| SCORE-VALUE | 1881 | 99.68 % | 99.84 % |
| SSN-LABEL | 1629 | 99.63 % | 99.63 % |
| SSN-VALUE | 1918 | 98.70 % | 99.06 % |

- **Below section 8.1's bar** (recall ≥ 99.9 % on every value class): lowest SSN 98.70 %, card 99.06 %, look-alike ids 99.06 %, account 99.10 %. Not wired in (step 4), as planned.
- These are made-up pages read by simulated mess only (no real OCR of rendered pages yet, section 6.1 step 4), so they say how well it learns our layouts, not yet how it does on v6e.
- Model: `C:\dev\lexavault\labeller-work\model` (outside the repo); scores `score-held-out.json`, `score-check-epoch2.json`, `score-check-epoch3.json`.

## Training 2: preparation (6 Dec afternoon, CPU)
Asked in the queue 12:38 (where the first model misses; the CPU parts go ahead, the layout feature waits for a yes).
- **Layout mix v2** (`prepare --mix v2`): more header rows (25 %) and tables (25 %), where the first model mixed up same-shaped 9-digit values. Checking and held-out pages stay v1, so the scores compare with training 1. Prepared in `C:\dev\lexavault\labeller-work2`: 12,000 training pages (v2); the checking and held-out manifests are the same as training 1's.
- **Pages read with real OCR** (`read_pages.py`, §6.1 step 4): made-up pages drawn in Courier at 200 dpi with light mess (a turn up to 2.5°, blur, noise), read by A's CPU docTR service (8785, B's go 12:54), each word as read tagged from the made-up word it covers most.
  - 3-page try: every value span was read (96 of 96); 142 of 150 spans came back word for word. The others are the real mistakes we want it to learn: a full stop read onto a card number at the end of a sentence, a label read wrongly or glued to its neighbour.
  - About 1.2 s a page on the CPU.
  - **The run (B's go 12:57, normal priority while B ran nothing):** 2,000 pages in two parts (600, then 1,400 from the next seeds; page codes follow the seed, so none repeats), about 1.1 s a page, 12:57-13:32. Joined into `ocr.jsonl.gz`; the guard passes against the held-out and the checking pages. On the first 600: 97,343 words drawn, 96,856 read; value spans 22,816, 97.5 % word for word, 16 not found at all; label spans 11,176, 96.1 % word for word, 35 not found.
- **Not yet built:** the column-header layout feature (a model change; waits for the design chat's yes).

## Training 2 (6 Dec, 13:35-13:55, laptop GPU idle, B's slot 13:33)
- 12,000 made-up pages (mix v2) + 2,000 read with real OCR, 5 passes, 2,383 steps, about 19.5 min. No model change.
- Checking pages, lowest value recall per pass: 99.06 %, 99.47 %, 99.52 %, 99.52 %, 99.52 % (no gain after pass 3).
- **Held-out** (`score-held-out.json`, value recall, training 1 in brackets): SSN 99.84 % (98.70), account 99.84 % (99.10), look-alike ids 99.88 % (99.06), card 99.43 % (99.06), PIN 99.78 %, ITIN 99.84 %, EIN 99.89 %, DOB 99.90 %, CVV 99.88 %, score 99.89 %, DL 99.94 %, routing 99.94 %, other dates 99.91 %, passport 100 %. Precision 99.5 % or better on every value class.
- **Still below §8.1's bar** on 10 of 14 value classes. Where it misses (checking pages only): card numbers found but not all their words (10; groups glued or misread), same-shaped 9-digit values taken for each other (SSN, ITIN, look-alike ids, account), short values (PIN, CVV, score) under nearby labels.
- Model: `C:\dev\lexavault\labeller-work2\model` (outside the repo).
- **What a redaction would do with the tags** (`cover_score`, new in `score`; `score-held-out-cover.json`): the span score counts a value missed when its edges or kind differ, but most such values are still covered (a card split in two, its tail called PIN). Held-out, a whole value tagged as some sensitive kind: ITIN 99.84 % (3 of 1,906), card 99.90 % (2 of 1,914), the other 12 sensitive classes 99.94-100 %. Over-redaction side: look-alike words tagged sensitive 5 of 13,868 (ids 3, dates 2). The remaining gap is the same-shaped 9- to 12-digit mix-up with look-alike ids.

## Training 3: the column label feature (6 Dec, 14:59-15:21, GPU, B's slot 14:35; design chat 14:38 yes)
- Each word also carries its column label (`column_headers`: the nearest word above in its column that holds no digit, values in between skipped) as that label's line and place, through the line and place embeddings the label word itself has, a learned map and a present flag (`build_model(column_header=True)`, `train --column-header`; `labeller.json` records it, so the models of trainings 1 and 2 load as before).
- Same pages and passes as training 2. Checking pages, lowest value recall per pass: 99.22 %, 99.52 %, 99.61 %, 99.62 %, 99.56 %.
- **Held-out span recall** (training 2 in brackets): SSN 100 % (99.84), DL 100 % (99.94), routing 100 % (99.94), EIN 99.94 % (99.89), PIN 99.89 % (99.78), account 99.89 % (99.84), ITIN 99.79 % (99.84), card 99.32 % (99.43). At or above 99.9 %: 6 value classes (training 2: 4).
- **Covered:** SSN, CVV, DL, passport, routing, score 100 %; account, EIN, PIN 99.94-99.95 %; DOB 99.90 %; card 99.84 %; ITIN 99.79 %. Look-alike words tagged sensitive 8 of 13,868 (training 2: 5).
- Every difference from training 2 is 1-3 values in about 1,900: on the held-out set the feature is about neutral. Neither model meets §8.1's bar on every class yet.
- Model: `C:\dev\lexavault\labeller-work3\model` (outside the repo).

## Waiting
- **The GPU slot:** B's round is using it. Training must also stay off it during the owner's windows (11:50–13:00, 18:50–20:15).
- **Step (4):** not wired into the product.

## §14 defaults used (for the owner)
- Labels: the 12 kinds plus `OTHER_ID` / `OTHER_DATE`, value and label (§3). Names and addresses stay with the rules and the AI.
- Cover line, schema column, and where it sits in Find: not needed for training; left open.

## Commands run
- `python -I test_labeller_train.py` (labeller venv, below-normal priority): 19 run, 0 failed (with the base pin's 2 and the offline check). The first run had 1 failure: the cut-off of a long page stopped only the current line. Fixed in the encoder.
- `python -I ../labeller-data/test_labeller_pages.py`: 13 run, 0 failed.
- `python -I train_labeller.py prepare C:\dev\lexavault\labeller-work`: 6,000 / 1,000 / 1,000 pages, guard passed.
- **CPU dry run** of the whole path, with a tiny untrained model and tokenizer built offline in the scratchpad (nothing downloaded):
  - `prepare` (120 / 30 / 30), then `train`, a stop through `WORK/STOP` at the end of epoch 1 and again mid-epoch, then `--resume`, the model written, and `score --set held-out`. All ran;
  - it found one flaw, now fixed: the learning-rate schedule's step total counted batches in unshuffled order (87 steps run against 88 counted). It now counts each epoch's real order.

- **Training 2 preparation:**
  - `python -I test_labeller_train.py`: 26 run, 0 failed in the labeller venv (1 skipped: the drawing test, no Pillow there) and in the reading venv (2 skipped: the model tests, no torch there). New: `ReadPages` (6: tags come back unchanged on a straight page and turned ±2.4°; a word read in two pieces continues its span; a word over nothing is O and a missing confidence is unknown; a continuation read without its start begins a span; seed ranges; the drawn page's size).
  - `python -I train_labeller.py prepare C:\dev\lexavault\labeller-work2 --train 12000 --mix v2`: guard passed.
  - `python -I read_pages.py <work>\ocr-try --count 3` (reading venv, service on 8785): 3 pages, guard passed.
- **Training 2 and its score:**
  - `python -I train_labeller.py train <work2> --base <ModernBERT-base> --epochs 5` (GPU, B's slot 13:33): 2,383 steps, model written.
  - `python -I train_labeller.py score <work2> --set held-out` (GPU), then again on the CPU (`CUDA_VISIBLE_DEVICES=` empty) after `cover_score` was added: the same span scores, plus the cover scores above.
  - `python -I test_labeller_train.py`: 29 run, 0 failed in both venvs (new: 3 `cover_score` tests: a split card or a tail called PIN is covered while the span score counts it missed; a word left out or called a look-alike is not covered; a look-alike tagged sensitive counts as over-redaction).

- **Training 3:** `python -I test_labeller_train.py`: 34 run, 0 failed (new `ColumnHeaders` 4: a value points at its header past the values between, the column beside it has its own; a header row and a lone label row have none; a label beyond the reach is none; the encoding carries the label's line and place; and a TinyModel test: the feature's model runs and old models keep their parameters). `train <work3> --epochs 5 --column-header` (GPU), `score <work3> --set held-out` (CPU).

**Maps:** `14-build-ci-tools.md` (the `labeller-train` row).

No other product's name or behaviour in code.
