# Training the word labeller (task 0256)

Design: `docs/architecture/TRAINED-LABELLER.md`. Every page is made up from a recorded seed. Nothing here is wired into the product.

Python 3.12 with torch (the reading service's pinned 2.15.0, CUDA build for the GPU), transformers, safetensors and accelerate, in a venv of its own (not the reading service's).

    python -I train_labeller.py prepare WORK                    # 6000 training, 1000 checking, 1000 held-out pages + the guard
    python -I train_labeller.py train WORK --base MODEL_DIR     # trains on the GPU; writes WORK/model and per-epoch checking scores
    python -I train_labeller.py score WORK --set held-out       # once, at the end; nothing is tuned on it
    python -I test_labeller_train.py                            # tests (the model tests are skipped without torch)

Training 2 adds a share of pages **read with real OCR** (design §6.1 step 4), made with the reading service's own venv (it has Pillow):

    python -I train_labeller.py prepare WORK --train 12000 --mix v2   # more header rows and tables in the training pages
    python -I train_labeller.py prepare WORK --train 14000 --mix v3   # training 4: v2 + pair rows (v6e-20) + look-alikes of CVV, PIN, EIN, ITIN, passport
    python -I train_labeller.py prepare WORK --train 14000 --mix v4   # training 5: v3 + voided checks, W-2 boxes, ID cards, no-value pages
    python -I read_pages.py WORK --count 600 --url http://127.0.0.1:8785   # the queue's own CPU reading port; --spaced halves its CPU use

- Each page is drawn in Courier at 200 dpi with light mess (a small turn, blur, noise) and read by `POST /v1/read`. Each word as read takes the tag of the made-up word it covers most (O when it covers none by a third of its box); a word read in two pieces continues its span. `WORK/ocr.jsonl.gz` joins the training pages when present, and the held-out guard covers it. No image is kept.
- Ask for the reading slot before a long run (the queues' merge slot); never on another queue's port.

- `MODEL_DIR` is the base model's files, fetched once, pinned by size and SHA-256, with the model card and licence beside them. The trainer reads it offline.
- **Stopping for the GPU slot:** create `WORK/STOP`. Training saves `WORK/checkpoint/last.pt` and exits. `train ... --resume` goes on with the same data order. Ctrl+C does the same.
- **Held out:** the three sets come from separate seed ranges. `prepare` and `train` refuse when a training or checking page shares a seed or a page hash with a held-out page. The product's own sets (v6, v6d, v6e, the leak traps, the owner's documents) are never an input.
- `WORK` stays outside the repository.
