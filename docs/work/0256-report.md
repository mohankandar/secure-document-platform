# Report 0256: training the word labeller (in progress)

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
  - transformers 5.26.0, safetensors 0.8.0, accelerate 1.16.0, onnxruntime 1.32.0 (approved).

## Waiting
- **Step (2):** the base model was posted for confirmation (QUEUE-A, 09:1x): ModernBERT-base, Answer.AI and LightOn, Apache-2.0, 149 M parameters. Nothing is downloaded before the design chat confirms.
- **The GPU slot:** B's round is using it. Training must also stay off it during the owner's windows (11:50–13:00, 18:50–20:15).
- **Step (4):** not wired into the product.

## §14 defaults used (for the owner)
- Labels: the 12 kinds plus `OTHER_ID` / `OTHER_DATE`, value and label (§3). Names and addresses stay with the rules and the AI.
- Cover line, schema column, and where it sits in Find: not needed for training; left open.

## Commands run
- `python -I test_labeller_train.py` (labeller venv, below-normal priority): 16 run, 0 failed. The first run had 1 failure: the cut-off of a long page stopped only the current line. Fixed in the encoder.
- `python -I ../labeller-data/test_labeller_pages.py`: 13 run, 0 failed.
- `python -I train_labeller.py prepare C:\dev\lexavault\labeller-work`: 6,000 / 1,000 / 1,000 pages, guard passed.
- **CPU dry run** of the whole path, with a tiny untrained model and tokenizer built offline in the scratchpad (nothing downloaded):
  - `prepare` (120 / 30 / 30), then `train`, a stop through `WORK/STOP` at the end of epoch 1 and again mid-epoch, then `--resume`, the model written, and `score --set held-out`. All ran;
  - it found one flaw, now fixed: the learning-rate schedule's step total counted batches in unshuffled order (87 steps run against 88 counted). It now counts each epoch's real order.

**Maps:** `14-build-ci-tools.md` (the `labeller-train` row).

No other product's name or behaviour in code.
