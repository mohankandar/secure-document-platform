"""Tasks 0256 and 0259 (TRAINED-LABELLER.md sections 5 and 7): the word labeller's model, shared by the trainer
(`test-tools/labeller-train/train_labeller.py`) and the reading service's `POST /v1/label` (shadow mode, 0259).

What the model sees per word (section 5): its tokens; its box (left, top, right, bottom on 0..1000); its line's index and
its place in the line; its reading confidence in tenths; its column label's line and place (training 3). Words go in
reading order, line by line, with the separator token between lines. Standard library only at import; torch and
transformers are passed in by the caller, so the service starts without them when the labeller is off.
"""
import json
import os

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

def encode(record, tokenize, cls_id, sep_id, max_tokens=MAX_TOKENS, tag_id=None):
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
                labels.append(tag_id[w["tag"]] if tag_id is not None and k == 0 and "tag" in w else IGNORE)
    ids.append(sep_id)
    layout.append([0] * LAYOUT)
    labels.append(IGNORE)
    return {"ids": ids, "layout": layout, "labels": labels, "first": first}


def _c(x):
    return max(0, min(COORD, int(round(x * COORD))))


def build_model(base_dir, torch, nn, AutoModel, n_tags, config_only=None, column_header=False):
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
            self.head = nn.Linear(h, n_tags)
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


def predict(torch, model, tags, encoded, pad_id, device, budget):
    """Predicted tags (and their probabilities) per page, in each page's word order; a cut-off word gets O. ``tags``:
    the model's tag names by id (its ``labeller.json``)."""
    model.eval()
    out = [None] * len(encoded)
    with torch.no_grad():
        for idx in batches(encoded, range(len(encoded)), budget):
            ids, layout, _, mask = collate(torch, encoded, idx, pad_id, device)
            with torch.autocast(device_type=device.type, dtype=torch.bfloat16, enabled=device.type == "cuda"):
                logits = model(ids, layout, mask)
            prob = torch.softmax(logits.float(), dim=-1)
            best_p, best = prob.max(dim=-1)
            for row, i in enumerate(idx):
                first = encoded[i]["first"]
                out[i] = [(tags[best[row, f].item()], round(best_p[row, f].item(), 5)) if f >= 0 else ("O", 0.0)
                          for f in first]
    model.train()
    return out


# ---------------------------------------------------------------------------------------------------- the service's use

OFFLINE = {"HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1", "USE_HUB_KERNELS": "NO", "HF_HUB_DISABLE_TELEMETRY": "1"}
MODEL_FILES = ("labeller.json", "labeller.safetensors", "tokenizer", "base-config")
MAX_WORDS = 5000  # a page's words in one request
MAX_TEXT = 200  # characters in one word


class LabellerNotReady(Exception):
    """The model folder is missing a file, or its description is not one this code reads: the labeller stays off."""


def model_version(model_dir):
    """The model's version for logs and health: the first 12 hex of its weights' SHA-256 (no page data)."""
    import hashlib
    h = hashlib.sha256()
    with open(os.path.join(model_dir, "labeller.safetensors"), "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()[:12]


def check_words(words):
    """The request's words as the encoder takes them, or ``ValueError`` (fail closed: nothing is guessed). Each word:
    ``text`` (a string), ``left``, ``top``, ``width``, ``height`` (fractions of the page, 0 to 1) and ``confidence``
    (0 to 1, optional)."""
    import math
    if not isinstance(words, list) or len(words) > MAX_WORDS:
        raise ValueError("words")
    out = []
    for w in words:
        if not isinstance(w, dict) or not isinstance(w.get("text"), str) or len(w["text"]) > MAX_TEXT:
            raise ValueError("word")
        box = [w.get(k) for k in ("left", "top", "width", "height")]
        conf = w.get("confidence", 1.0)
        if any(isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v) for v in box + [conf]):
            raise ValueError("box")
        if not (0 <= box[0] <= 1 and 0 <= box[1] <= 1 and 0 <= box[2] <= 1 and 0 <= box[3] <= 1 and 0 <= conf <= 1):
            raise ValueError("box")
        out.append({"text": w["text"], "box": [float(v) for v in box], "conf": float(conf)})
    return out


class WordLabeller:
    """A trained labeller loaded once from its model folder (what ``train`` writes: ``labeller.json``, the weights,
    ``tokenizer``, ``base-config``), offline, on the CPU unless told otherwise. ``label(words)`` answers a tag and its
    probability per word, in the words' order."""

    def __init__(self, model_dir, device="cpu", budget=8192):
        missing = [n for n in MODEL_FILES if not os.path.exists(os.path.join(model_dir, n))]
        if missing:
            raise LabellerNotReady("missing " + ", ".join(missing))
        with open(os.path.join(model_dir, "labeller.json"), encoding="utf-8") as f:
            desc = json.load(f)
        tags = desc.get("tags")
        if (not isinstance(tags, list) or "O" not in tags or desc.get("coord") != COORD
                or desc.get("max_lines") != MAX_LINES or desc.get("max_pos") != MAX_POS):
            raise LabellerNotReady("description")
        os.environ.update(OFFLINE)
        import torch
        from torch import nn
        from transformers import AutoConfig, AutoModel, AutoTokenizer
        from safetensors.torch import load_model
        self.torch, self.tags, self.budget = torch, tags, budget
        self.device = torch.device(device)
        self.tokenizer = AutoTokenizer.from_pretrained(os.path.join(model_dir, "tokenizer"), local_files_only=True)
        config = AutoConfig.from_pretrained(os.path.join(model_dir, "base-config"), local_files_only=True)
        self.model = build_model(None, torch, nn, AutoModel, len(tags), config_only=config,
                                 column_header=bool(desc.get("column_header", False)))
        load_model(self.model, os.path.join(model_dir, "labeller.safetensors"))
        self.model.to(self.device).eval()
        self.version = model_version(model_dir)
        self.column_header = bool(desc.get("column_header", False))

    def label(self, words):
        page = {"words": check_words(words)}
        if not page["words"]:
            return []
        tok = self.tokenizer
        encoded = [encode(page, lambda t: tok(t, add_special_tokens=False)["input_ids"], tok.cls_token_id,
                          tok.sep_token_id)]
        return predict(self.torch, self.model, self.tags, encoded, tok.pad_token_id, self.device, self.budget)[0]
