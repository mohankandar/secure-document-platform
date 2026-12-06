# Training the word labeller (task 0256)

Design: `docs/architecture/TRAINED-LABELLER.md`. Every page is made up from a recorded seed. Nothing here is wired into the product.

Python 3.12 with torch (the reading service's pinned 2.15.0, CUDA build for the GPU), transformers, safetensors and accelerate, in a venv of its own (not the reading service's).

    python -I train_labeller.py prepare WORK                    # 6000 training, 1000 checking, 1000 held-out pages + the guard
    python -I train_labeller.py train WORK --base MODEL_DIR     # trains on the GPU; writes WORK/model and per-epoch checking scores
    python -I train_labeller.py score WORK --set held-out       # once, at the end; nothing is tuned on it
    python -I test_labeller_train.py                            # tests (the model tests are skipped without torch)

- `MODEL_DIR` is the base model's files, fetched once, pinned by size and SHA-256, with the model card and licence beside them. The trainer reads it offline.
- **Stopping for the GPU slot:** create `WORK/STOP`. Training saves `WORK/checkpoint/last.pt` and exits. `train ... --resume` goes on with the same data order. Ctrl+C does the same.
- **Held out:** the three sets come from separate seed ranges. `prepare` and `train` refuse when a training or checking page shares a seed or a page hash with a held-out page. The product's own sets (v6, v6d, v6e, the leak traps, the owner's documents) are never an input.
- `WORK` stays outside the repository.
