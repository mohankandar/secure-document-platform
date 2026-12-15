# Check 1 of the 10b run: three label switches (causes 1 A, 1 B and 3)

Order: QUEUE-A, design chat 15 Dec 00:17 (GO for `card-stops-at-date` and `label-phrase-head`) and 00:47 (GO for
`label-hash-misread` in the same build). All three are default off. The bar run is B's a17: next with all three on,
work10b on Lambda, two runs.

## Causes (from the 10b round 20261215-040630; the CPU replays and their bars are in the queue's docs)

- **1 B, the card value runs into the expiry** (`docs/two-labels/proposal-b.md`, `result-b.md`). On an ACH form's
  "card number, then MM/YY", the greedy card run took the month: "card + MM", 18 digits. Task 0382's switch then let
  this Luhn-failing run under a card label through as the card's value, held as TWO_LABELS_CLAIM "Card / Exp". The cure
  already existed, 0313 (b)'s `CARD_RUN_BEFORE_DATE`, but only behind the date-role trial switch.
- **1 A, "Account Ref."** (`docs/two-labels/proposal.md`; first replay FAILED because of 1 B, A+B passed in
  `result-b.md`). A statement table's column header "Account Ref." over an 11-digit reference was read as own "Account"
  plus other "Ref", and the value went to a person. Six must-not values were held so.
- **3, "SSNE"** (`docs/cause3/proposal.md`, `result.md`). OCR reads the label "SSN#" with its "#" as a letter ("SSNE",
  "SSNI") and "SSN No" glued ("SSNNO"). No label was found, so a strong SSN went to a person (STRONG_SHAPE_NO_LABEL).

## Change

- `securedoc.detection.card-stops-at-date.enabled`: `OwnLabelRuleReader.cards` uses `CARD_RUN_BEFORE_DATE` when
  date-role or this switch is on. Nothing else of date-role comes with it.
- `securedoc.detection.label-phrase-head.enabled`: in `OwnLabelRule.evidence`, two labels printed as one phrase are one
  label, and its last word decides ("Account Ref" is a reference; "Ref Account" is an account). Any other gap (a slash,
  a word, a line) keeps both labels, and a person decides as before.
- `securedoc.detection.label-hash-misread.enabled`: `PageWords` reads "SSNE"/"SSNI" as "SSN#" and "SSNNO" as "SSN" +
  "No".
  - **Narrower than the PoC's rule, so stated for C's look:** only the pack's one-word labels of 3-4 capitals with **no
    vowel** (SSN, DLN, CVV, RTN, PPT, ...).
  - The PoC's 2-4 letters would also have made real words into labels: "PINE" (PIN), "POPE" (pop), "BORNE" (born), and
    "SSI" (the SS label).
  - Every true hit of the replay was an SSN word, so nothing the replay counted is lost.
  - A word that is itself a pack word ("DLI", "DLNO") is never changed.
- Wiring: `DetectionSettings` (3 keys), `AssistantConfig` and `SensitiveDataDetectionService` (the two label switches),
  `LocalRuleBasedDetectionAdapter.cardStopsAtDate`, and STARTUP_SETTINGS `cardStopsAtDate=`, `labelPhraseHead=`,
  `labelHashMisread=`.

## Proof

- `CheckOneLabelCausesTest` (infrastructure, 9, through the rules' reader on a page read with word places, made-up
  values). Each switch is tested off (today's behaviour reproduced) and on:
  - the card with 0382 on: "card + MM" becomes the 16 digits;
  - the card with 0382 off: missed before, found now;
  - a card with no date glued on: unchanged;
  - "Account Ref." over the number: a person before, nothing now;
  - "Ref Account": a person before, covered now;
  - "Account / Ref" and labels on two lines: unchanged;
  - "Co-Owner SSNE", "SSNI:", "SSNNO": a person before, covered now;
  - the word list: SSNE → SSN#, while DLI, DLNO, PINE, POPE, BORNE, Ssne and SSNEE are untouched;
  - "PINE 4471": unchanged.
- `TaskC3DetectionSettingsTest`: the three new STARTUP_SETTINGS words, off by default and on when flipped.
- Full backend test run: see the results below.
- Replays on every earlier kept case (CPU; the bars were written before each run):
  - 1 B: 0 of 185 key cards lost; 7 of 8 changed runs become exactly the key card.
  - A+B: 0 true values dropped and 0 moved from cover to a person; the 6 "Account Ref" must-nots are freed.
  - 3: 0 must-not values newly labelled; 6 true SSNs newly labelled.

## Results

Commands (from `backend/`, run in the worktree `lv-a-c1` on origin/next `96ef003d`):

- `mvn -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am install -DskipTests`: built.
- `mvn -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest`: first run 7 of 9.
  - The two failures were my own fixture's "off" expectation: "Account Ref." on one row is no TWO_LABELS_CLAIM today.
  - The 10b case is a table header over the number, so the fixture now puts the number on the next line.
  - Then **9 of 9**.
- `mvn -Pdev-build test` (whole backend):
  - domain 238, application 1539, scan bridge 149, infrastructure 613 (132 skipped): all passed.
  - API 1720: **1 failure**, `TaskC3DetectionSettingsTest.noSourceWritesItsOwnDefaultForTheseSettings` (expected 47 settings, found 50: the three new ones).
  - That test counts the settings and is raised with every new switch (its comment lists each). It was raised to 50 with a comment line.
- `mvn -Pdev-build -pl securedoc-api -am test -Dtest=TaskC3DetectionSettingsTest,CheckOneLabelCausesTest`: **all passed** after it.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Frontend not touched.

No other product's name or behaviour in code.
