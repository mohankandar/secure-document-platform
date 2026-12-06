# Report 0226: design of our own trained word labeller

Date: 2026-12-05
Branch: `feature/0226-labeller-design`, from `next` `513fe66e`.
Asked by: the owner, 5 Dec 08:22 and 08:26–08:28 (`queue\0226-task.md`). Design only; no code, as the task says.

## Delivered
`docs/architecture/TRAINED-LABELLER.md`:
- the labels: 12 kinds plus `OTHER_ID` and `OTHER_DATE`, each split into value and label;
- the base model and its licence: ModernBERT-base (Apache-2.0), with DeBERTa-v3-base (MIT) as the fallback. Not LayoutLMv3 or LiLT, and nothing Chinese-made;
- the features: words, boxes, line order and reading confidence;
- the training data: real blank public forms filled with made-up values, some printed, scanned or photographed; about 6,000 training pages and 1,000 checking pages; held-out sets guarded by hash;
- where it plugs in: in Find, before the rules and the AI, through the own-label rule and the hard checks. It is off by default behind `securedoc.labeller.engine`;
- uncertainty: a page or value the labeller is unsure of goes to a person (`LABELLER_UNSURE`, `READERS_DISAGREE`);
- the proof steps: per-word scores, the 14 traps, `--quick`, the full benchmark, then v6e and the owner's outside documents;
- the pilot training tool: trained on the customer's own servers from their Review decisions, signed off on a part kept aside;
- time on the owner's machine, and what the owner must install.

## Questions
Six questions for the design chat (§14): base model, labels, where it sits, four new dependencies, one schema column, and the cover line.

## Checks
- Design text only: no product code, schema or dependency changed.
- No other product's name or behaviour in code.

## Follow-up (design chat 08:58, owner 08:57)
- The four dependencies are approved for round 10; the design says so (§11).
- New §12, **the print pack**:
  - 100 made-up pages: 50 to scan, 50 to photograph, across 8 form groups, with handwritten fill-ins;
  - each page has a page code that ties the scan back to its labels, and a "made-up data" footer;
  - scan and photo settings mixed on purpose;
  - the folder for the returned files, the rules, and about 2.5 h of the owner's time.

## The page generator (5 Dec 22:40, design chat QUEUE-A 22:25: code only, not merged)
Branch `feature/0226-labeller-data` (from `next` `27dd2e7d`, with the design branch merged in).
- `test-tools/labeller-data/labeller_pages.py`, with `make_pages.py`, `test_labeller_pages.py` and a README. It makes made-up labelled pages:
  - six generated form layouts of our own in the §12 families;
  - values from a recorded seed;
  - every word with its box and BIO tag (values and their label words; `OTHER_ID` / `OTHER_DATE` look-alikes value only);
  - the page code `LVP<pack>-<nnn>` bottom right and the made-up-data footer on every page.
- `make_pages.py` writes the print-pack PDF, one label file per page and the pack index.
- **Standard library only.** reportlab and Pillow, which `v6bgen.py` uses, are not on this machine, and installing them would be a new dependency, so the text is set in Courier, where every word's box is exact. Proper fonts, handwriting and paper mess need Pillow or reportlab: that is a dependency question for round 10.
- **Not yet:** handwriting, paper mess, reading the pages as the product does, and the held-out guard (the rest of §13 step 1).
- **Tests:** `cd test-tools/labeller-data; python -I test_labeller_pages.py`: 13 run, 0 failed. They cover:
  - the page code round trip, including OCR's O/I/l, and anything else refused;
  - every form gives a clean record, with its values' label words tagged;
  - the look-alikes are value only, and the footer and code are on every page;
  - a label file round trips, and the same seed gives the same page;
  - a broken record is reported;
  - the boxes match Courier's advance;
  - the values have their kinds' shapes;
  - a pack writes its PDF, label files and index.
- A 100-page pack made in the session's scratch folder: 100 label files, PDF 283 KB.
- No other product's name or behaviour in code.
