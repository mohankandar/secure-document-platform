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
