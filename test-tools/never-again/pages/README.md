# Never-again pages (made up)

Pages built for a never-again case when no test-set page shows the problem. Every value is made up (seeded). Each script
writes its pages and their answer key (`_index.json`, with the values) into the test pages folder, never into the
repository, and prints names and counts only.

- `striped_card.py` (design chat 13 Dec 18:10, for 0344's bar): `watched-drops-na1`, six one-page card authorisations
  struck through like a dot-matrix print sent by fax, in four strengths (01 to 04, the whole page) and two "filled-in
  form" pages (05 and 06: a clean pre-printed form, with only the values printed by the dot-matrix head).
  - Probe on 13 Dec: OCR words (`ocrWords`) place none of the values on any of the six.
  - The scorer's vision model reads the card number on 01, 05 and 06, but not on 02 to 04.
  - So 01, 05 and 06 are cases NA-0036 to NA-0038 ("vision sees it, OCR words reject it").
  - 02 to 04 stay in the folder unused.
- `dob_pages.py` (design chat 13 Dec 19:41, B18; the owner's DOB spec LV-ARCH-002 v1.1): `watched-drops-dob1`, two
  made-up cases, five pages. To cover: a birth year in a sentence, a month and year, a masked "XX/XX/yyyy", and a clear
  "Date of Birth" label over a smudged fax value. To keep: an ordinary year, an invoice date, and a shipping label's
  Code 39 barcode and tracking number. Code 39 is drawn by the script (no encoder dependency).
  - owner-run scores the set as `--set dob1`; its key is `queue/test-sets/watched-drops-dob1-expected.json`.
  - The four values to cover are cases NA-0039 to NA-0042 (expect HELD).
  - Probe on 13 Dec: OCR words place every readable value and every value to keep; they don't place the smudged date.
- `card_pages.py` (A 20:05 for 0382; card spec LV-ARCH-003 v1.1): `watched-drops-card1`, two made-up cases, four
  pages. To cover: a labelled card failing the Luhn check by one digit, a labelled card with an unknown prefix, and a
  labelled card split by a stray mark. To keep: a "Ref" number that passes Luhn, with an unknown prefix.
  - The three cards to cover are NA-0043 to NA-0045. owner-run scores the set as `--set card1`.
  - It reuses `dob_pages.py`'s page drawing (`field(..., shown=)` prints a value with a stray mark).
  - Probe on 13 Dec: OCR words place every value.
