# The timeshare test set (task 0289)

Made-up timeshare cases for the January requirements R1 (0 leaks), R2 (0 over-redaction) and R3 (Review about 1%). Every page, name and number comes from our own generators. No real document is used.

| Part | Name | Cases | Seed | Used for |
|---|---|---|---|---|
| Working | `ts1w` | 60 | 20261209 | rounds, the fix loop, the starting score |
| Held back | `ts1h` | 30 | 20261231 | the final January score only, never for tuning |

## Build

`build-ts1.sh` runs inside a throwaway Linux container. It needs fonts and poppler, as `v6b/v6bgen.py` does. It runs the generator's tests first, then builds both parts into `C:\dev\lexavault\test-pdfs`:

```
docker run --rm --name lexavault-0289-gen -v "C:/dev/lexavault/lv-b-0289/test-tools:/tools:ro" -v "C:/dev/lexavault/test-pdfs:/out" python:3.13-slim sh /tools/timeshare/build-ts1.sh
```

Then copy each part's `_index.json` to where owner-run reads its expected file:

- `ts1w`: `C:\dev\lexavault\queue\test-sets\watched-drops-ts1w-expected.json`
- `ts1h`: `C:\dev\lexavault\queue\test-sets\held-back\watched-drops-ts1h-expected.json`

`ts_counts.py <part folder>/_index.json` prints what a part holds, per era, document type, rendering, licence state, deal state and kind. It prints counts only, never a value.

The check logs (`ts1w-check.log`, `ts1h-check.log`) hold values. Never paste them into a queue file or a chat.

## What a case holds

The cases follow the owner's spec of 8 Dec 20:57.

**Documents in every case:**

- A purchase or points contract.
- One disclosure for each state of the deal: the buyer's home, the state the sale was signed in, and the property's state. The text is made up, in the style of state timeshare acts.
- Federal lending pages: the Truth in Lending box and the credit, equal-credit and privacy notices.
- Two to four other documents: credit application, ACH and card down payment, card authorisation, maintenance-fee statement, deed, autopay, rescission, upgrade, voided check, handwritten forms, or an ID and payment page with pictures inside.

**IDs:**

- US owners always have their driver's licence copy, and a co-owner's when there is one.
- US owners' and co-owners' licence states go round the 51 (50 and DC) before any repeats, so `ts1w` holds every state's licence. `ts1h` starts its round half way down the list. Each state has its own number shape and card layout.
- Foreign owners, about a third, have a passport (CAN, GBR, MEX, DEU, BRA), a driving licence, or a national ID card (MEX, DEU, ESP, NLD) whose back carries the ICAO TD1 zone.

**Where values sit:** in forms, tables, sentences, the left margin (turned text), handwriting, and pictures pasted into a typed page (turned, small, faint).

**Must stay visible:**

- Already-masked cards (`XXXX XXXX XXXX 1234`, `****1234`).
- Business numbers.
- Look-alikes:
  - SSN-shaped confirmations;
  - 9-digit numbers that fail the routing check;
  - 16-digit rewards numbers that fail the card check;
  - 11-digit account references.

**Scans:** typed pages, scans (clean, noisy, skew, fax, photo) and photo copies are mixed. Labels, layouts and fonts vary (v6bgen's `VARY=on`).

**Eras (owner 8 Dec 21:21: the archive runs from the 1970s to today):** each part has a third of its cases in each era.

- **1975-1989:** typewriter and dot-matrix print, carbon copies, card imprint slips, microfilm and fax scans, faded ink and stamps. Full card numbers and SSNs are printed, often by hand. Some states' licences of that time used the SSN as the number.
- **1990-2005:** mostly scans, with full card numbers and SSNs printed.
- **2006 to today:** typed and scanned pages. Only this era has already-masked cards.

The era is a test label only. The product never relies on a document's date.

**Values no person can read (owner 9 Dec 01:19):** on about 15 % of the archive-era typed pages that are scanned, one value is damaged on purpose: an ink smudge over most of it, or faded to nothing. The answer key lists each under `not_human_readable` (`[label, value, page, box, how]`); it stays in `expected` too. Every other value counts as readable by a person (when in doubt, readable). A separate random stream picks them, so every other page is the same as without them. owner-run's scorecard counts Review two ways from it (`review-split.mjs`): **true review** (a case held only on such values) and **system review** (the rest: the R3 target, 1-3 % of the cases).

**Field-check traps:** case 02 is a wrong contract (hold), case 15 is one digit off on a scan (pass), and case 28 prints no contract number (pass).

**Manifests:** each case folder holds three:

- `manifest.json`: LexaVault's own form, used by today's rounds;
- `manifest.xml`: in the style of an e-signing platform's package export (contract, member, first and last name, entity, sale date, the files in order);
- `manifest-customer.json`: the same fields as JSON.

The XML and customer JSON are for the configurable trigger file (task 0293). The PDFs go first and the manifest last.

## Kinds

Values to cover use the scorer's labels (`owner-run/labels.mjs`).

- **Passport:** on for both parts (owner 8 Dec 21:05).
- **National ID number:** has its own kind, NATIONAL_ID_NUMBER (owner 21:03). It joins `kindsOn` once the app has the kind (task 0291). Until then its values count as missed, and the 0289 report gives them apart.

## Leak traps

`ts_traps.py` picks one value for each hard place in `ts1w` (a typewriter-era scan, an imprint slip, handwriting, an old licence, a foreign passport, a picture inside a page, microfilm, fax, and others). It places each value from the page's text, or from tesseract's words on a scan, and writes `test-tools/leak-traps/traps-ts1w.json`. The file holds pages and places only, never values. Run it in the same container as the build:

```
python3 /tools/timeshare/ts_traps.py /out/watched-drops-ts1w /out/traps-ts1w.json
```

It refuses `ts1h`. Tests: `python ts_traps_test.py`. A trap tesseract cannot place is reported and left out (today: the dot-matrix pages).

## The held-back part

- `owner-run.mjs --set ts1h` stops unless `--held-back` is given (`held-back.mjs`).
- It never runs combined with another set.
- Its scorecard leaves out the per-case and per-file lines.
- Its expected file is kept in its own folder.
- Its scores are only reported, never used to change the product.
