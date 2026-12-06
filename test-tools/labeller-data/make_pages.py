"""Task 0226: writes a pack of made-up labelled pages. Usage:

    python -I make_pages.py OUT_DIR [--pack 1] [--pages 100] [--seed 20261205]

OUT_DIR gets ``print-pack-<pack>.pdf`` (every page with its page code and the made-up-data footer), one label file per
page in ``labels/<code>.json`` (each word's text, box and tag; never printed), and ``pack.json`` (the seed, and per page
its code, form and seed, so the pack can be made again exactly). Forms take turns in the order of ``FORMS``.
"""
import argparse
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import labeller_pages as lp  # noqa: E402


def make_pack(out, pack, count, seed):
    os.makedirs(os.path.join(out, "labels"), exist_ok=True)
    forms = list(lp.FORMS)
    pages, index = [], []
    for n in range(1, count + 1):
        form = forms[(n - 1) % len(forms)]
        page_seed = seed * 1000 + n
        page = lp.make_page(pack, n, form, page_seed)
        record = page.label_record()
        problems = lp.check_record(record)
        if problems:
            raise SystemExit(f"{page.code}: {problems}")
        lp.write_label_file(record, os.path.join(out, "labels", page.code + ".json"))
        pages.append(page)
        index.append({"code": page.code, "form": form, "seed": page_seed})
    with open(os.path.join(out, f"print-pack-{pack}.pdf"), "wb") as f:
        f.write(lp.pdf_bytes(pages))
    with open(os.path.join(out, "pack.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump({"pack": pack, "seed": seed, "pages": index}, f, indent=1)
        f.write("\n")
    return index


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("out")
    p.add_argument("--pack", type=int, default=1)
    p.add_argument("--pages", type=int, default=100)
    p.add_argument("--seed", type=int, default=20261205)
    a = p.parse_args()
    index = make_pack(a.out, a.pack, a.pages, a.seed)
    print(f"{len(index)} pages: {os.path.join(a.out, f'print-pack-{a.pack}.pdf')}, labels in {os.path.join(a.out, 'labels')}")


if __name__ == "__main__":
    main()
