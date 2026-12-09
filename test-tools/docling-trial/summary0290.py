"""Summarise trial0290 results: counts only, no values, no names."""
import json
import statistics
import sys
from collections import Counter, defaultdict
from pathlib import Path

OUT = Path("C:/dev/lexavault/docling-trial/results")  # outside the repo


def pct(a, b):
    return f"{a}/{b} ({100 * a / b:.0f} %)" if b else "0/0"


def main(sets):
    allspp = []
    kinds_all = defaultdict(Counter)
    for s in sets:
        f = OUT / f"{s}.json" if not s.endswith("-tesseract") else OUT / f"{s}.json"
        if not f.exists():
            print(s, "no result")
            continue
        rows = json.loads(f.read_text(encoding="utf-8"))
        ok = [r for r in rows if "error" not in r]
        errs = Counter(r["error"] for r in rows if "error" in r)
        pages = sum(r["pages"] for r in ok)
        spp = [r["seconds_per_page"] for r in ok]
        allspp += spp
        textless = sum(1 for r in ok for p in range(1, r["pages"] + 1)
                       if r["text_chars_by_page"].get(str(p), 0) == 0)
        tables = sum(len(r["tables"]) for r in ok)
        pages_with_table = sum(len({t["page"] for t in r["tables"]}) for r in ok)
        hdr_tables = sum(1 for r in ok for t in r["tables"] if t["header_cells"])
        labels = Counter()
        for r in ok:
            for k, n in r["regions"].items():
                labels[k.split(":", 1)[1]] += n
        by_render = defaultdict(Counter)
        for r in ok:
            rend = r.get("rendering") or "?"
            by_render[rend]["tables"] += len(r["tables"])
            by_render[rend]["pages"] += r["pages"]
            for e in r["expected"]:
                linked = e["header_over_it"] or e.get("label_beside") or e.get("label_in_cell")
                targets = [by_render[rend]] + ([kinds_all[e["kind"]]] if rend == "typed" else [])
                for c in targets:
                    c["values"] += 1
                    c["in_table"] += e["in_table"]
                    c["header"] += e["header_over_it"]
                    c["beside"] += bool(e.get("label_beside"))
                    c["incell"] += bool(e.get("label_in_cell"))
                    c["linked"] += bool(linked)
                    c["right"] += bool(e.get("right_label"))
        print(f"== {s}: files {len(ok)} (errors {dict(errs) or 0}), pages {pages}, "
              f"pages with no text layer {textless}")
        if not spp:
            print(f"== {s}: no files read (errors {dict(errs)})")
            continue
        print(f"   seconds/page median {statistics.median(spp):.2f}, p90 {sorted(spp)[int(0.9 * (len(spp) - 1))]:.2f}, max {max(spp):.2f}")
        print(f"   tables {tables} on {pages_with_table} pages; tables with header cells {pct(hdr_tables, tables)}")
        print("   regions:", dict(labels.most_common()))
        for rend, c in sorted(by_render.items()):
            print(f"   {rend}: pages {c['pages']}, tables {c['tables']}; expected values {c['values']}, "
                  f"in a table cell {pct(c['in_table'], c['values'])}, header {pct(c['header'], c['values'])}, "
                  f"label beside {pct(c['beside'], c['values'])}, label in cell {pct(c['incell'], c['values'])}, "
                  f"any label {pct(c['linked'], c['values'])}, label naming its kind {pct(c['right'], c['values'])}")
    print("== all sets by kind, typed pages only")
    for k, c in sorted(kinds_all.items()):
        print(f"   {k}: {c['values']} values, in a table cell {pct(c['in_table'], c['values'])}, any label {pct(c['linked'], c['values'])}, naming its kind {pct(c['right'], c['values'])}")
    if allspp:
        print(f"== seconds/page over all files: median {statistics.median(allspp):.2f}, mean {statistics.mean(allspp):.2f}")


if __name__ == "__main__":
    main(sys.argv[1:] or ["v6d", "v6", "v6e", "v7", "v7x"])
