"""Task 0256: trains the word labeller (TRAINED-LABELLER.md, sections 3 to 5, 8.1 and 10) on the laptop GPU.

    python -I train_labeller.py prepare WORK [--train 6000] [--check 1000] [--held-out 1000]
    python -I train_labeller.py train WORK --base MODEL_DIR [--epochs 3] [--resume]
    python -I train_labeller.py score WORK [--set held-out]

``prepare`` writes the made-up page sets (``varied_pages``) and their manifests to ``WORK`` and runs the held-out guard.
``train`` runs the guard again, then trains from the base model's files in ``MODEL_DIR`` (read offline, never fetched
here) and writes ``WORK/model`` and ``WORK/score-check.json``. ``score`` scores ``WORK/model`` on a set; the held-out
score is written once, at the end, and nothing is tuned on it.

**Stopping for the GPU slot:** create the file ``WORK/STOP``. Training saves a checkpoint (``WORK/checkpoint``) after the
step it is on and exits; ``train ... --resume`` goes on from there with the same data order. Ctrl+C does the same.

What the model sees per word (section 5): its tokens; its box (left, top, right, bottom on 0..1000); its line's index and
its place in the line; its reading confidence in tenths. Words go in reading order, line by line, with the separator
token between lines. The label of a word is predicted at its first token, with the probability of that label.

Not wired into the product: this writes files only. Dependencies: torch (the reading service's pinned version, CUDA
build), transformers, safetensors (approved for 0226/0256).
"""
import argparse
import json
import math
import os
import random
import signal
import sys
import time

# Offline only (section 4): nothing is fetched while training or scoring. transformers otherwise turns on "hub kernels",
# which download code from the Hub when a model switches between training and checking (seen 6 Dec: refused there as
# untrusted, and the run stopped). Set before transformers is imported.
OFFLINE = {"HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1", "USE_HUB_KERNELS": "NO", "HF_HUB_DISABLE_TELEMETRY": "1"}
os.environ.update(OFFLINE)

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import varied_pages as vp  # noqa: E402

lp = vp.lp

TAGS = sorted(lp.allowed_tags(), key=lambda t: (t != "O", t))
TAG_ID = {t: i for i, t in enumerate(TAGS)}
IGNORE = -100
MAX_TOKENS = 2048
COORD = 1000
MAX_LINES = 255
MAX_POS = 127
LAYOUT = 10  # numbers per token (see encode)


# ---------------------------------------------------------------------------------------------------- reading order

def reading_lines(words):
    """Word indices grouped into lines, top to bottom, each left to right, as a reader gives them. A word joins the
    line whose horizontally nearest word has its vertical centre within half a word's height, so a skewed row stays
    one line; across a wide gap (another column) only within a quarter, so a tilted column header does not take the
    value of the column beside it (v6e-09). Words stacked in one column are never one line."""
    order = sorted(range(len(words)), key=lambda i: (words[i]["box"][1] + words[i]["box"][3] / 2, words[i]["box"][0]))
    lines = []
    for i in order:
        box = words[i]["box"]
        centre = box[1] + box[3] / 2
        best, best_diff = None, None
        for line in lines[-4:]:
            if any(_overlaps_across(words[j]["box"], box) for j in line):
                continue
            near = min((words[j]["box"] for j in line), key=lambda b: _gap(b, box))
            diff = abs(near[1] + near[3] / 2 - centre)
            tolerance = (0.5 if _gap(near, box) <= WIDE_GAP else 0.25) * max(box[3], near[3])
            if diff <= tolerance and (best_diff is None or diff < best_diff):
                best, best_diff = line, diff
        if best is None:
            lines.append([i])
        else:
            best.append(i)
    for line in lines:
        line.sort(key=lambda i: words[i]["box"][0])
    lines.sort(key=lambda line: min(words[i]["box"][1] + words[i]["box"][3] / 2 for i in line))
    return lines


WIDE_GAP = 0.15  # of the page's width: beyond it the next word is another column


def _gap(a, b):
    """The horizontal gap between two boxes (0 when they overlap across)."""
    return max(0.0, max(a[0], b[0]) - min(a[0] + a[2], b[0] + b[2]))


def _overlaps_across(a, b):
    """Two words stacked in one column overlap across; words of one line do not."""
    return a[0] < b[0] + b[2] and b[0] < a[0] + a[2] and min(a[0] + a[2], b[0] + b[2]) - max(a[0], b[0]) > 0.3 * min(
        a[2], b[2])


HEADER_REACH = 0.3  # of the page's height: how far up a word looks for its column's label


def column_headers(words, lines):
    """For each word, the nearest word above it in its own column (overlapping across) that holds no digit and stands
    on another line: the column's label, values stacked in between skipped (queue A 12:38, design chat 14:38: the
    model ties a value in a table or under a header row to its header). ``{word: label word}``; a word with none is
    left out."""
    line_of = {i: n for n, line in enumerate(lines) for i in line}
    labels = [j for j, w in enumerate(words) if not any(ch.isdigit() for ch in w["text"])]
    out = {}
    for i, w in enumerate(words):
        top = w["box"][1]
        best, best_dy = None, None
        for j in labels:
            if j == i or line_of[j] == line_of[i]:
                continue
            b = words[j]["box"]
            dy = top - (b[1] + b[3])
            if dy < -0.5 * b[3] or dy > HEADER_REACH or not _overlaps_across(b, w["box"]):
                continue
            if best_dy is None or dy < best_dy:
                best, best_dy = j, dy
        if best is not None:
            out[i] = best
    return out


# ---------------------------------------------------------------------------------------------------- encoding

def encode(record, tokenize, cls_id, sep_id, max_tokens=MAX_TOKENS):
    """One page as model input: ``ids``, ``layout`` (10 numbers per token: the box, line, place on the line,
    confidence, then the column label's line, place and 1, or three 0 when the word has none), ``labels`` (the tag id at each word's first
    token, IGNORE elsewhere) and ``first`` (each word's first token index, -1 when cut off). ``tokenize(text)`` gives a
    word's token ids."""
    words = record["words"]
    ids, layout, labels = [cls_id], [[0] * LAYOUT], [IGNORE]
    first = [-1] * len(words)
    full = False
    lines = reading_lines(words)
    where = {i: (min(n, MAX_LINES), min(pos, MAX_POS)) for n, line in enumerate(lines) for pos, i in enumerate(line)}
    headers = column_headers(words, lines)
    for line_no, line in enumerate(lines):
        if full:
            break
        if line_no:
            ids.append(sep_id)
            layout.append([0, 0, 0, 0, min(line_no, MAX_LINES), 0, 10, 0, 0, 0])
            labels.append(IGNORE)
        for pos, i in enumerate(line):
            w = words[i]
            toks = tokenize(" " + w["text"]) or [sep_id]
            if len(ids) + len(toks) >= max_tokens - 1:  # the closing separator still fits; the rest is cut off
                full = True
                break
            left, top, width, height = w["box"]
            box = [_c(left), _c(top), _c(left + width), _c(top + height)]
            place = box + [min(line_no, MAX_LINES), min(pos, MAX_POS), min(int(w.get("conf", 1.0) * 10), 10)]
            place += [*where[headers[i]], 1] if i in headers else [0, 0, 0]
            first[i] = len(ids)
            for k, t in enumerate(toks):
                ids.append(t)
                layout.append(place)
                labels.append(TAG_ID[w["tag"]] if k == 0 and "tag" in w else IGNORE)
    ids.append(sep_id)
    layout.append([0] * LAYOUT)
    labels.append(IGNORE)
    return {"ids": ids, "layout": layout, "labels": labels, "first": first}


def _c(x):
    return max(0, min(COORD, int(round(x * COORD))))


# ---------------------------------------------------------------------------------------------------- scoring

def spans_of(tags):
    """(class, part, first word, last word) for each B- word and its following I- words."""
    out, cur = [], None
    for i, t in enumerate(tags):
        if t.startswith("B-"):
            cur = [t[2:], i, i]
            out.append(cur)
        elif t.startswith("I-") and cur is not None and cur[0] == t[2:] and cur[2] == i - 1:
            cur[2] = i
        else:
            cur = None
    return [(c.rsplit("-", 1)[0], c.rsplit("-", 1)[1], a, b) for c, a, b in out]


def score(pages):
    """Per class and part: true spans, found exactly, predicted spans, and recall / precision (section 8.1). ``pages``:
    (gold tags, predicted tags) per page, in the record's word order."""
    counts = {}
    for gold, pred in pages:
        g, p = set(spans_of(gold)), set(spans_of(pred))
        for s in g:
            c = counts.setdefault(f"{s[0]}-{s[1]}", [0, 0, 0])
            c[0] += 1
            c[1] += s in p
        for s in p:
            counts.setdefault(f"{s[0]}-{s[1]}", [0, 0, 0])[2] += 1
    out = {}
    for k, (true, found, predicted) in sorted(counts.items()):
        out[k] = {"true": true, "found": found, "predicted": predicted,
                  "recall": round(found / true, 5) if true else None,
                  "precision": round(found / predicted, 5) if predicted else None}
    return out


NOT_SENSITIVE = ("OTHER_ID", "OTHER_DATE")  # look-alike values: never to be covered


def _sensitive(tag):
    return tag.endswith("-VALUE") and tag[2:-6] not in NOT_SENSITIVE


def cover_score(pages):
    """What a redaction would do with the tags (queue A, 6 Dec): per sensitive class, how many true values have every
    word tagged as some sensitive value (covered whatever its span's edges or kind: the leak side); per look-alike
    class, how many of its words are tagged sensitive (the over-redaction side)."""
    counts = {}
    for gold, pred in pages:
        for cls, part, a, b in spans_of(gold):
            if part != "VALUE":
                continue
            if cls in NOT_SENSITIVE:
                c = counts.setdefault(cls, {"words": 0, "tagged_sensitive": 0})
                for k in range(a, b + 1):
                    c["words"] += 1
                    c["tagged_sensitive"] += _sensitive(pred[k])
            else:
                c = counts.setdefault(cls, {"values": 0, "covered": 0})
                c["values"] += 1
                c["covered"] += all(_sensitive(pred[k]) for k in range(a, b + 1))
    out = {}
    for cls, c in sorted(counts.items()):
        if "values" in c:
            out[cls] = {**c, "share_covered": round(c["covered"] / c["values"], 5)}
        else:
            out[cls] = {**c, "share_tagged_sensitive": round(c["tagged_sensitive"] / c["words"], 5) if c["words"] else None}
    return out


# ---------------------------------------------------------------------------------------------------- prepare

def prepare(work, n_train, n_check, n_held, mix="v1"):
    os.makedirs(work, exist_ok=True)
    sets = {"train": (vp.TRAIN_SEED_BASE, n_train, 101), "check": (vp.CHECK_SEED_BASE, n_check, 501),
            "held-out": (vp.HELD_OUT_SEED_BASE, n_held, 901)}
    manifests = {}
    for name, (base, count, pack) in sets.items():
        # The training pages take the chosen layout mix; checking and held-out pages are always v1 (comparable).
        pages = vp.make_set(base, count, pack, mix if name == "train" else "v1")
        manifests[name] = vp.write_set(os.path.join(work, f"{name}.jsonl.gz"), pages)
        with open(os.path.join(work, f"{name}-manifest.json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(manifests[name], f)
    run_guard(work)
    print(f"prepared in {work}: " + ", ".join(f"{k} {len(v)}" for k, v in manifests.items()))


def run_guard(work):
    def load(name):
        with open(os.path.join(work, f"{name}-manifest.json"), encoding="utf-8") as f:
            return json.load(f)
    held = load("held-out")
    vp.guard(load("train"), held)
    vp.guard(load("check"), held)
    if os.path.exists(os.path.join(work, "ocr-manifest.json")):  # the pages read with real OCR (read_pages.py)
        vp.guard(load("ocr"), held)


# ---------------------------------------------------------------------------------------------------- the pinned base

BASE_PIN = os.path.join(os.path.dirname(os.path.abspath(__file__)), "base-model.json")


class BaseNotPinned(Exception):
    """A base model file is missing or differs from ``base-model.json``: training must not start."""


def verify_base(base_dir, pin_path=BASE_PIN):
    """Checks every pinned file in ``base_dir`` by size and SHA-256 (section 4); raises ``BaseNotPinned`` otherwise.
    Returns the pin."""
    import hashlib
    with open(pin_path, encoding="utf-8") as f:
        pin = json.load(f)
    for name, want in pin["files"].items():
        path = os.path.join(base_dir, name)
        if not os.path.isfile(path) or os.path.getsize(path) != want["size"]:
            raise BaseNotPinned(f"{name}: missing or not {want['size']} bytes")
        h = hashlib.sha256()
        with open(path, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 20), b""):
                h.update(chunk)
        if h.hexdigest() != want["sha256"]:
            raise BaseNotPinned(f"{name}: SHA-256 differs from the pin")
    return pin


# ---------------------------------------------------------------------------------------------------- the model

def build_model(base_dir, torch, nn, AutoModel, config_only=None, column_header=False):
    """The base model with our layout embeddings (section 5) and a tag head. ``config_only``: a config to build an
    untrained base from (tests), instead of reading ``base_dir``. ``column_header`` (training 3): each token also
    carries its column label's line and place, through the same line and place embeddings the label word has (so
    attention can find it), a learned map and a present flag. Off for the models of trainings 1 and 2."""

    class Labeller(nn.Module):
        def __init__(self):
            super().__init__()
            self.base = AutoModel.from_config(config_only) if config_only is not None else \
                AutoModel.from_pretrained(base_dir, local_files_only=True, use_kernels=False)
            h = self.base.config.hidden_size
            self.x = nn.Embedding(COORD + 1, h)
            self.y = nn.Embedding(COORD + 1, h)
            self.line = nn.Embedding(MAX_LINES + 1, h)
            self.pos = nn.Embedding(MAX_POS + 1, h)
            self.conf = nn.Embedding(11, h)
            for e in (self.x, self.y, self.line, self.pos, self.conf):
                nn.init.normal_(e.weight, std=0.02)
            self.drop = nn.Dropout(0.1)
            self.head = nn.Linear(h, len(TAGS))
            if column_header:
                self.header_map = nn.Linear(h, h)
                self.header_flag = nn.Embedding(2, h)
                nn.init.normal_(self.header_flag.weight, std=0.02)
                nn.init.normal_(self.header_map.weight, std=0.02)
                nn.init.zeros_(self.header_map.bias)

        def forward(self, ids, layout, mask):
            emb = self.base.get_input_embeddings()(ids)
            emb = emb + self.x(layout[..., 0]) + self.y(layout[..., 1]) + self.x(layout[..., 2]) + self.y(layout[..., 3])
            emb = emb + self.line(layout[..., 4]) + self.pos(layout[..., 5]) + self.conf(layout[..., 6])
            if column_header:
                present = layout[..., 9]
                header = self.header_map(self.line(layout[..., 7]) + self.pos(layout[..., 8]))
                emb = emb + header * present.unsqueeze(-1) + self.header_flag(present)
            out = self.base(inputs_embeds=emb, attention_mask=mask).last_hidden_state
            return self.head(self.drop(out))

    return Labeller()


def batches(encoded, order, token_budget):
    """Pages in ``order`` grouped so each batch's padded size stays within ``token_budget``."""
    batch, longest = [], 0
    for i in order:
        n = len(encoded[i]["ids"])
        if batch and max(longest, n) * (len(batch) + 1) > token_budget:
            yield batch
            batch, longest = [], 0
        batch.append(i)
        longest = max(longest, n)
    if batch:
        yield batch


def collate(torch, encoded, idx, pad_id, device):
    n = max(len(encoded[i]["ids"]) for i in idx)
    ids = torch.full((len(idx), n), pad_id, dtype=torch.long)
    layout = torch.zeros((len(idx), n, LAYOUT), dtype=torch.long)
    labels = torch.full((len(idx), n), IGNORE, dtype=torch.long)
    mask = torch.zeros((len(idx), n), dtype=torch.long)
    for row, i in enumerate(idx):
        e = encoded[i]
        k = len(e["ids"])
        ids[row, :k] = torch.tensor(e["ids"])
        layout[row, :k] = torch.tensor(e["layout"])
        labels[row, :k] = torch.tensor(e["labels"])
        mask[row, :k] = 1
    return ids.to(device), layout.to(device), labels.to(device), mask.to(device)


def load_encoded(work, name, tokenizer):
    tok = lambda text: tokenizer(text, add_special_tokens=False)["input_ids"]  # noqa: E731
    records = list(vp.read_set(os.path.join(work, f"{name}.jsonl.gz")))
    return records, [encode(r, tok, tokenizer.cls_token_id, tokenizer.sep_token_id) for r in records]


def predict(torch, model, records, encoded, pad_id, device, budget):
    """Predicted tags (and their probabilities) per page, in each record's word order; a cut-off word gets O."""
    model.eval()
    out = [None] * len(records)
    with torch.no_grad():
        for idx in batches(encoded, range(len(encoded)), budget):
            ids, layout, _, mask = collate(torch, encoded, idx, pad_id, device)
            with torch.autocast(device_type=device.type, dtype=torch.bfloat16, enabled=device.type == "cuda"):
                logits = model(ids, layout, mask)
            prob = torch.softmax(logits.float(), dim=-1)
            best_p, best = prob.max(dim=-1)
            for row, i in enumerate(idx):
                first = encoded[i]["first"]
                out[i] = [(TAGS[best[row, f].item()], round(best_p[row, f].item(), 5)) if f >= 0 else ("O", 0.0)
                          for f in first]
    model.train()
    return out


# ---------------------------------------------------------------------------------------------------- train

def train(work, base_dir, epochs, resume, lr, budget, save_every, seed, pin_path=BASE_PIN, column_header=False):
    import torch
    from torch import nn
    from transformers import AutoModel, AutoTokenizer
    from safetensors.torch import save_model

    run_guard(work)
    pin = verify_base(base_dir, pin_path)
    print(f"base {pin['name']} {pin['revision'][:12]} ({pin['licence']}): pinned files match")
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    tokenizer = AutoTokenizer.from_pretrained(base_dir, local_files_only=True)
    pad_id = tokenizer.pad_token_id
    _, train_enc = load_encoded(work, "train", tokenizer)
    if os.path.exists(os.path.join(work, "ocr.jsonl.gz")):  # pages read with real OCR join the training pages
        _, ocr_enc = load_encoded(work, "ocr", tokenizer)
        train_enc += ocr_enc
        print(f"training pages: {len(train_enc) - len(ocr_enc)} made-up, {len(ocr_enc)} read with real OCR")
    check_rec, check_enc = load_encoded(work, "check", tokenizer)
    torch.manual_seed(seed)
    model = build_model(base_dir, torch, nn, AutoModel, column_header=column_header).to(device)
    new = [p for n, p in model.named_parameters() if not n.startswith("base.")]
    opt = torch.optim.AdamW([{"params": model.base.parameters(), "lr": lr},
                             {"params": new, "lr": lr * 10}], weight_decay=0.01)
    def epoch_order(epoch):
        order = list(range(len(train_enc)))
        random.Random(seed * 100 + epoch).shuffle(order)
        return order

    total = sum(sum(1 for _ in batches(train_enc, epoch_order(e), budget)) for e in range(epochs))
    warm = max(1, total // 20)
    sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / warm) * max(0.0, (total - s) / total))
    ckpt_dir = os.path.join(work, "checkpoint")
    step, start_epoch, skip = 0, 0, 0
    if resume:
        state = torch.load(os.path.join(ckpt_dir, "last.pt"), map_location=device, weights_only=False)
        model.load_state_dict(state["model"])
        opt.load_state_dict(state["opt"])
        sched.load_state_dict(state["sched"])
        step, start_epoch, skip = state["step"], state["epoch"], state["in_epoch"]
        print(f"resumed at step {step} (epoch {start_epoch + 1}, batch {skip})")

    stop = {"now": False}
    signal.signal(signal.SIGINT, lambda *_: stop.update(now=True))

    def save_checkpoint(epoch, in_epoch):
        os.makedirs(ckpt_dir, exist_ok=True)
        tmp = os.path.join(ckpt_dir, "last.pt.tmp")
        torch.save({"model": model.state_dict(), "opt": opt.state_dict(), "sched": sched.state_dict(), "step": step,
                    "epoch": epoch, "in_epoch": in_epoch}, tmp)
        os.replace(tmp, os.path.join(ckpt_dir, "last.pt"))

    loss_fn = nn.CrossEntropyLoss(ignore_index=IGNORE)
    model.train()
    t0 = time.time()
    for epoch in range(start_epoch, epochs):
        for b, idx in enumerate(batches(train_enc, epoch_order(epoch), budget)):
            if epoch == start_epoch and b < skip:
                continue
            if stop["now"] or os.path.exists(os.path.join(work, "STOP")):
                save_checkpoint(epoch, b)
                print(f"stopped at step {step} (epoch {epoch + 1}, batch {b}); checkpoint saved; resume with --resume")
                return 2
            ids, layout, labels, mask = collate(torch, train_enc, idx, pad_id, device)
            with torch.autocast(device_type=device.type, dtype=torch.bfloat16, enabled=device.type == "cuda"):
                logits = model(ids, layout, mask)
            loss = loss_fn(logits.float().view(-1, len(TAGS)), labels.view(-1))
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            opt.step()
            sched.step()
            opt.zero_grad(set_to_none=True)
            step += 1
            if step % 50 == 0:
                print(f"step {step}/{total} epoch {epoch + 1} loss {loss.item():.4f} {time.time() - t0:.0f}s", flush=True)
            if step % save_every == 0:
                save_checkpoint(epoch, b + 1)
        save_checkpoint(epoch + 1, 0)
        pred = predict(torch, model, check_rec, check_enc, pad_id, device, budget)
        s = score([([w["tag"] for w in r["words"]], [t for t, _ in p]) for r, p in zip(check_rec, pred)])
        write_json(os.path.join(work, f"score-check-epoch{epoch + 1}.json"), s)
        print(f"epoch {epoch + 1} checking pages: lowest value recall "
              f"{min(v['recall'] for k, v in s.items() if k.endswith('-VALUE') and v['recall'] is not None)}")
    out = os.path.join(work, "model")
    os.makedirs(out, exist_ok=True)
    save_model(model, os.path.join(out, "labeller.safetensors"))
    model.base.config.save_pretrained(os.path.join(out, "base-config"))
    tokenizer.save_pretrained(os.path.join(out, "tokenizer"))
    write_json(os.path.join(out, "labeller.json"), {"tags": TAGS, "coord": COORD, "max_lines": MAX_LINES,
                                                    "max_pos": MAX_POS, "max_tokens": MAX_TOKENS, "steps": step,
                                                    "epochs": epochs, "lr": lr, "seed": seed,
                                                    "column_header": column_header})
    print(f"model written to {out} after {step} steps, {time.time() - t0:.0f}s")
    return 0


def score_set(work, name, budget):
    import torch
    from torch import nn
    from transformers import AutoConfig, AutoModel, AutoTokenizer
    from safetensors.torch import load_model

    run_guard(work)
    out = os.path.join(work, "model")
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    tokenizer = AutoTokenizer.from_pretrained(os.path.join(out, "tokenizer"), local_files_only=True)
    config = AutoConfig.from_pretrained(os.path.join(out, "base-config"), local_files_only=True)
    with open(os.path.join(out, "labeller.json"), encoding="utf-8") as f:
        column_header = bool(json.load(f).get("column_header", False))
    model = build_model(None, torch, nn, AutoModel, config_only=config, column_header=column_header)
    load_model(model, os.path.join(out, "labeller.safetensors"))
    model.to(device)
    records, enc = load_encoded(work, name, tokenizer)
    pred = predict(torch, model, records, enc, tokenizer.pad_token_id, device, budget)
    pages = [([w["tag"] for w in r["words"]], [t for t, _ in p]) for r, p in zip(records, pred)]
    s = score(pages)
    write_json(os.path.join(work, f"score-{name}.json"), s)
    for k, v in s.items():
        print(f"{k:22s} true {v['true']:6d} recall {v['recall']} precision {v['precision']}")
    cover = cover_score(pages)
    write_json(os.path.join(work, f"score-{name}-cover.json"), cover)
    for k, v in cover.items():
        if "values" in v:
            print(f"{k:11s} covered {v['covered']}/{v['values']} = {v['share_covered']}")
        else:
            print(f"{k:11s} look-alike words tagged sensitive {v['tagged_sensitive']}/{v['words']}")
    return 0


def write_json(path, data):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=1)
        f.write("\n")


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = p.add_subparsers(dest="cmd", required=True)
    a = sub.add_parser("prepare")
    a.add_argument("work")
    a.add_argument("--train", type=int, default=6000)
    a.add_argument("--check", type=int, default=1000)
    a.add_argument("--held-out", type=int, default=1000)
    a.add_argument("--mix", default="v1", choices=sorted(vp.MIXES), help="the training pages' layout mix")
    t = sub.add_parser("train")
    t.add_argument("work")
    t.add_argument("--base", required=True)
    t.add_argument("--epochs", type=int, default=3)
    t.add_argument("--resume", action="store_true")
    t.add_argument("--lr", type=float, default=5e-5)
    t.add_argument("--tokens", type=int, default=16384, help="padded tokens per batch")
    t.add_argument("--save-every", type=int, default=200)
    t.add_argument("--seed", type=int, default=20261206)
    t.add_argument("--column-header", action="store_true", help="training 3: the column label feature")
    t.add_argument("--pin", default=BASE_PIN, help="the base's pinned files (default: base-model.json)")
    s = sub.add_parser("score")
    s.add_argument("work")
    s.add_argument("--set", default="held-out", choices=["check", "held-out"])
    s.add_argument("--tokens", type=int, default=16384)
    args = p.parse_args()
    if args.cmd == "prepare":
        prepare(args.work, args.train, args.check, args.held_out, args.mix)
        return 0
    if args.cmd == "train":
        return train(args.work, args.base, args.epochs, args.resume, args.lr, args.tokens, args.save_every, args.seed,
                     args.pin, args.column_header)
    return score_set(args.work, args.set, args.tokens)


if __name__ == "__main__":
    sys.exit(main())
