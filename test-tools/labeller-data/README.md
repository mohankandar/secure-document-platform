# Made-up labelled pages (task 0226)

Training pages and the print pack for the word labeller (`docs/architecture/TRAINED-LABELLER.md`, §6.1, §12, §13 step 1).
Every value is made up from a recorded seed. Nothing here is a product setting, and nothing downloads or trains.

    python -I make_pages.py OUT_DIR --pack 1 --pages 100 --seed 20261205
    python -I test_labeller_pages.py

`OUT_DIR` gets:
- `print-pack-1.pdf`: each page carries its page code (`LVP1-037`) bottom right and the footer "Test document: made-up data. Not a real person or account."
- `labels/LVP1-037.json`: every word's text, box (fractions of the page: left, top, width, height) and tag (`O`, or `B-`/`I-` + class + `-VALUE`/`-LABEL`, §3). Never printed.
- `pack.json`: the pack's seed and each page's code, form and seed, so it can be made again exactly.

Standard library only: text is set in Courier, so every word's box is exact without measuring a font.

Not yet (§13 step 1):
- handwriting;
- paper mess (blur, skew, fax);
- reading the pages as the product does and moving the labels onto the words as read;
- the held-out guard.
