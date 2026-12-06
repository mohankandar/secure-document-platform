"""Task 0256 (TRAINED-LABELLER.md section 6.1, step 4): made-up pages read the way the product reads them.

    python -I read_pages.py WORK --count 600 [--url http://127.0.0.1:8785] [--seed-base 3000000] [--spaced]

Each page is a varied page (``varied_pages``, layout mix v2) drawn as an image in Courier at 200 dpi, with light paper mess
(a small turn, blur, noise, contrast), and read by the reading service (``POST /v1/read``, contract 1, A's own CPU
service). Each word as read takes the tag of the made-up word it covers most (box overlap); a read word over nothing takes
O. ``WORK/ocr.jsonl.gz`` gets the pages in the trainer's record form, so ``train`` can add them to the training pages.

Seeds come from their own range (``--seed-base``, below the held-out range); the held-out guard is run on the result.
Needs Pillow (the reading service's environment has it). Every value is made up; no image is kept. ``--spaced`` waits
after each page as long as its read took, so the reading uses about half a core (while another queue runs a proof round).
"""
import argparse
import gzip
import io
import json
import os
import random
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import varied_pages as vp  # noqa: E402

lp = vp.lp
DPI = 200
FONT = r"C:\Windows\Fonts\cour.ttf"
OCR_SEED_BASE = 3_000_000


def draw(page, seed):
    """The page as a grey image at ``DPI``, words in Courier at their places, with light mess from ``seed``."""
    from PIL import Image, ImageDraw, ImageFilter, ImageFont
    r = random.Random(seed ^ 0x0C12)
    scale = DPI / 72.0
    img = Image.new("L", (int(lp.PAGE_W * scale), int(lp.PAGE_H * scale)), 255)
    d = ImageDraw.Draw(img)
    fonts = {}
    for w in page.words:
        size = w["size"]
        if size not in fonts:
            fonts[size] = ImageFont.truetype(FONT, int(round(size * scale)))
        # The generator's y is the baseline; Pillow's anchor "ls" puts the text's left baseline there.
        d.text((w["x"] * scale, w["y"] * scale), w["text"], fill=r.randint(0, 60), font=fonts[size], anchor="ls")
    angle = r.choice([0, 0, r.uniform(-1.0, 1.0), r.uniform(-2.5, 2.5)])
    if angle:
        img = img.rotate(angle, resample=Image.BICUBIC, fillcolor=255)
    if r.random() < 0.5:
        img = img.filter(ImageFilter.GaussianBlur(r.uniform(0.3, 1.1)))
    if r.random() < 0.5:
        noise = Image.effect_noise(img.size, r.uniform(8, 30))
        img = Image.blend(img, noise, r.uniform(0.05, 0.15))
    return img, angle


def turned(box, angle):
    """A made-up word's box (fractions) after the page was turned by ``angle`` degrees about its centre."""
    import math
    if not angle:
        return box
    a = math.radians(-angle)  # Pillow turns counter-clockwise for a positive angle; y grows downwards
    aspect = lp.PAGE_H / lp.PAGE_W
    left, top, width, height = box
    cx, cy = left + width / 2 - 0.5, (top + height / 2 - 0.5) * aspect
    nx = cx * math.cos(a) - cy * math.sin(a) + 0.5
    ny = (cx * math.sin(a) + cy * math.cos(a)) / aspect + 0.5
    return [nx - width / 2, ny - height / 2, width, height]


def read(img, url):
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    req = urllib.request.Request(url.rstrip("/") + "/v1/read?mode=page&language=eng&psm=3", data=buf.getvalue(),
                                 headers={"Content-Type": "image/png"}, method="POST")
    with urllib.request.urlopen(req, timeout=300) as resp:
        return json.loads(resp.read().decode("utf-8"))


def overlap(a, b):
    ax2, ay2, bx2, by2 = a[0] + a[2], a[1] + a[3], b[0] + b[2], b[1] + b[3]
    w = min(ax2, bx2) - max(a[0], b[0])
    h = min(ay2, by2) - max(a[1], b[1])
    return w * h if w > 0 and h > 0 else 0.0


def labelled(record, answer, size, angle):
    """The words as read, each with the tag of the made-up word it covers most (O when it covers none by at least a
    third of its own box); B-/I- made consistent: a read word that starts a span takes B-, and the second piece of one
    made-up word read as two takes I-."""
    width, height = size
    made = [(i, w, turned(w["box"], angle)) for i, w in enumerate(record["words"])]
    out, sources = [], []
    for rw in answer.get("words", []):
        if not str(rw.get("text", "")).strip():
            continue
        box = [rw["left"] / width, rw["top"] / height, rw["width"] / width, rw["height"] / height]
        best, best_i, best_area = None, -1, 0.0
        for i, w, mbox in made:
            area = overlap(box, mbox)
            if area > best_area:
                best, best_i, best_area = w, i, area
        covered = best is not None and best_area >= box[2] * box[3] / 3
        conf = rw.get("confidence", -1)
        out.append({"text": rw["text"], "tag": best["tag"] if covered else "O",
                    "box": _on_page(box), "conf": 1.0 if conf is None or conf < 0 else round(min(conf / 100.0, 1.0), 3)})
        sources.append(best_i if covered else -1)
    previous, previous_source = "O", -1
    for w, source in zip(out, sources):
        t = w["tag"]
        if t != "O":
            same_span = previous != "O" and previous[2:] == t[2:]
            if t.startswith("I-") and not same_span:
                w["tag"] = "B-" + t[2:]
            elif t.startswith("B-") and same_span and source == previous_source:
                w["tag"] = "I-" + t[2:]
        previous, previous_source = w["tag"], source
    return out


def _on_page(box):
    left = round(min(max(box[0], 0.0), 0.999), 5)
    top = round(min(max(box[1], 0.0), 0.999), 5)
    width = max(round(min(box[2], 1 - left), 5), 0.00001)
    height = max(round(min(box[3], 1 - top), 5), 0.00001)
    return [left, top, min(width, 1 - left), min(height, 1 - top)]


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("work")
    p.add_argument("--count", type=int, default=600)
    p.add_argument("--url", default="http://127.0.0.1:8785")
    p.add_argument("--seed-base", type=int, default=OCR_SEED_BASE)
    p.add_argument("--spaced", action="store_true", help="after each page, wait as long as its read took")
    a = p.parse_args()
    if a.seed_base + a.count >= vp.HELD_OUT_SEED_BASE:
        raise SystemExit("seeds would reach the held-out range")
    path = os.path.join(a.work, "ocr.jsonl.gz")
    manifest, t0 = [], time.time()
    with gzip.open(path, "wt", encoding="utf-8", newline="\n") as f:
        for n in range(1, a.count + 1):
            seed = a.seed_base + n
            k = seed - OCR_SEED_BASE  # page codes follow the seed, so a later part (--seed-base) never repeats one
            code = lp.page_code(301 + (k - 1) // 999, (k - 1) % 999 + 1)
            record = vp.varied_page(code, seed, "v2")
            page = lp.Page(code, "varied", seed)
            page.words = _page_words(code, seed)
            img, angle = draw(page, seed)
            started = time.time()
            answer = read(img, a.url)
            if a.spaced:
                time.sleep(time.time() - started)
            words = labelled(record, answer, img.size, angle)
            out = {"code": code, "form": "varied-ocr", "seed": seed, "page": record["page"], "words": words}
            problems = lp.check_record(out)
            if problems:
                raise SystemExit(f"{code}: {problems[:3]}")
            f.write(json.dumps(out, ensure_ascii=False, separators=(",", ":")) + "\n")
            manifest.append({"seed": seed, "hash": vp.page_hash(out)})
            if n % 25 == 0:
                print(f"{n}/{a.count} pages, {time.time() - t0:.0f}s", flush=True)
    with open(os.path.join(a.work, "ocr-manifest.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(manifest, f)
    with open(os.path.join(a.work, "held-out-manifest.json"), encoding="utf-8") as f:
        vp.guard(manifest, json.load(f))
    print(f"{a.count} pages read into {path}; guard passed")


def _page_words(code, seed):
    """The generator's own word list (points) for the page, the same words ``varied_page`` labels."""
    holder = {}
    original = lp.Page.label_record

    def keep(self):
        holder["words"] = list(self.words)
        return original(self)

    lp.Page.label_record = keep
    try:
        vp.varied_page(code, seed, "v2")
    finally:
        lp.Page.label_record = original
    return holder["words"]


if __name__ == "__main__":
    main()
