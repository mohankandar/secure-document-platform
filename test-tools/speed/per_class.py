"""Stage 5 (R4): seconds of work per page, by page class, from a round's app log (JSON lines). Counts and times only.

A document is a *picture* document when any page needed OCR (DOCUMENT_EXTRACTION_COMPLETED ocrPages>0) or was read by
the vision model (VISION_PAGE_READ); otherwise it is *digital* (its text is in the PDF). Per document the work is the
sum of its own job lines: TEXT (DOCUMENT_EXTRACTION_COMPLETED), FIND (DOCUMENT_DETECTION_COMPLETED, the text AI
included), VISION (each VISION_PAGE_READ) and REDACT (DOCUMENT_REDACTION_COMPLETED, the final check and its vision
re-read included). Jobs run side by side, so work is not elapsed time; with --elapsed (first job queued to last job
done, seconds) the run's overlap is used to turn work into pages a minute per class.

    python test-tools/speed/per_class.py <app.log or times.txt> [--elapsed 560] [--label N=2]
"""
import argparse
import json
import re
import sys
from collections import defaultdict

DOC = re.compile(r"document=([0-9a-f-]{36})")
MS = re.compile(r"durationMs=(\d+)")


def field(message, name):
    m = re.search(name + r"=(\d+)", message)
    return int(m.group(1)) if m else 0


def read(path):
    docs = defaultdict(lambda: {"pages": 0, "ocr": 0, "vision": 0, "TEXT": 0, "FIND": 0, "VISION": 0, "REDACT": 0})
    with open(path, encoding="utf-8", errors="replace") as lines:
        for line in lines:
            line = line.strip()
            if not line:
                continue
            try:
                message = json.loads(line).get("message", "") if line.startswith("{") else line
            except ValueError:
                message = line
            d = DOC.search(message)
            if not d or "durationMs=" not in message:
                continue
            doc, ms = docs[d.group(1)], int(MS.search(message).group(1))
            if "DOCUMENT_EXTRACTION_COMPLETED" in message:
                doc["pages"], doc["ocr"], doc["TEXT"] = field(message, "pages"), field(message, "ocrPages"), ms
            elif "DOCUMENT_DETECTION_COMPLETED" in message:
                doc["FIND"] = ms
            elif "VISION_PAGE_READ" in message:
                doc["vision"] += 1
                doc["VISION"] += ms
            elif "DOCUMENT_REDACTION_COMPLETED" in message:
                doc["REDACT"] = ms
    return {k: v for k, v in docs.items() if v["pages"] > 0}


def main():
    p = argparse.ArgumentParser()
    p.add_argument("log")
    p.add_argument("--elapsed", type=float, default=0.0, help="first job queued to last job done, seconds")
    p.add_argument("--label", default="")
    a = p.parse_args()
    docs = read(a.log)
    stages = ("TEXT", "FIND", "VISION", "REDACT")
    classes = {"digital": [d for d in docs.values() if d["ocr"] == 0 and d["vision"] == 0],
               "picture": [d for d in docs.values() if d["ocr"] > 0 or d["vision"] > 0]}
    total_work = sum(sum(d[s] for s in stages) for d in docs.values()) / 1000.0
    overlap = total_work / a.elapsed if a.elapsed > 0 else 0.0
    print(f"# {a.label} documents {len(docs)}, pages {sum(d['pages'] for d in docs.values())}, work {total_work:.0f} s"
          + (f", elapsed {a.elapsed:.0f} s, work at once {overlap:.2f}" if overlap else ""))
    print("| Class | Documents | Pages | Vision pages | " + " | ".join(f"{s} s/page" for s in stages)
          + " | Work s/page | Pages a minute (alone) |")
    print("|---|---|---|---|" + "---|" * len(stages) + "---|---|")
    for name, ds in classes.items():
        pages = sum(d["pages"] for d in ds)
        if pages == 0:
            print(f"| {name} | 0 | 0 | 0 |" + " - |" * len(stages) + " - | - |")
            continue
        per = [sum(d[s] for d in ds) / 1000.0 / pages for s in stages]
        work = sum(per)
        rate = f"{60.0 * overlap / work:.1f}" if overlap else "-"
        print(f"| {name} | {len(ds)} | {pages} | {sum(d['vision'] for d in ds)} | "
              + " | ".join(f"{x:.1f}" for x in per) + f" | {work:.1f} | {rate} |")


if __name__ == "__main__":
    sys.exit(main())
