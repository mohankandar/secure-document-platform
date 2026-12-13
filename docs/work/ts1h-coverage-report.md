# ts1h coverage of today's page cases (BACKLOG B 7, 13 Dec)

ts1h is the held-back set. This check counts which of today's page cases it holds. It reads only `watched-drops-ts1h/_index.json`, counts document shapes, and prints no value. Nothing is tuned on it. ts1h and ts1w come from the same generator (`test-tools/timeshare/tsgen.py` after 0289), built 9 Dec.

| Page case (today's b1 leak, never-again case) | ts1h | ts1w (for scale) |
|---|---|---|
| Sideways margin note (NA-0030), on state disclosures | about 25 of 63 state disclosures (the generator draws it on 40% and does not record which) | about 46 of 115 |
| Card on a striped dot-matrix or fax scan (NA-0031) | 4 state disclosures with a card, dot-matrix or fax | 16 |
| Spaced passport date of birth (NA-0032) | 8 of 9 passports | 17 of 23 |
| Licence number on a credit application (NA-0033) | 5 credit applications, 3 of them scanned or photographed | 20, 12 |
| Licence numbers with letters (0360's letter formats) | 25 of 83, in 25 documents | 82 of 156 |

**Gaps**
1. **Few striped-scan cards (4) and few licences on credit applications (5).** One run says little about either fix on these two cases. A ts1h part 2 from the same generator could double both. It would be built and held back as ts1h is; B builds it on the owner's word.
2. **The margin note is not recorded in the key.** Neither the place nor even its presence is written down, so a leak there shows only as a value left on the page. ts1w has the same gap.
3. **ts1h's key has no places.** It was built before the key gained places (13 Dec, `7bdf70ff`), so a traced ts1h run gets no KEY block on its pages. A key with places can be written again from the same seed with no new pages, but only on the owner's word: the held-back set is not opened casually.

No other product's name or behaviour in code (no code changed).
