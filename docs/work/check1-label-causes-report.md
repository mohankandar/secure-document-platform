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

- `securedoc.detection.card-stops-at-date.enabled`: `OwnLabelRuleReader.cards` keeps `CARD_RUN` and, when the run is
  followed by "/" and ends in a space plus 1-2 digits, drops that last group, only when what is left is still 13-19
  digits and the whole run fails Luhn. Nothing of date-role comes with it.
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

## C's look (15 Dec 01:11) and what changed

- **Must:** the first build used 0313 (b)'s `CARD_RUN_BEFORE_DATE`, which also cut a card glued to "/"
  ("4111111111111111/12" lost its last group). Now the cut is only for a spaced month before "/" (above); a glued
  card stays whole.
- **Should:** label-phrase-head frees the value only when the head is a rule-out label (no sensitive kind of its
  own), never a card or routing number whose check passes (VALID or STRONG), in either order; each freeing is logged
  `LABEL_PHRASE_HEAD_FREED kind=... head=[...]` (label words only, no value).
- label-hash-misread: no change asked.
- **C's re-look (01:21), must:** the cut had no floor. A 4-4-4-2 card with a slash glued after it ("3056 9309 0259 04/Diners", a
  Luhn-valid test number) was cut to 12 digits and lost. Now the cut needs 13-19 digits left and a whole run that fails Luhn.

## Proof

- `CheckOneLabelCausesTest` (infrastructure, 13, through the rules' reader on a page read with word places, made-up
  values). Each switch is tested off (today's behaviour reproduced) and on:
  - the card with 0382 on: "card + MM" becomes the 16 digits;
  - the card with 0382 off: missed before, found now;
  - a card with no date glued on: unchanged;
  - "Account Ref." over the number: a person before, nothing now;
  - "Ref Account": a person before, covered now;
  - "Account / Ref" and labels on two lines: unchanged;
  - "Co-Owner SSNE", "SSNI:", "SSNNO": a person before, covered now;
  - the word list: SSNE → SSN#, while DLI, DLNO, PINE, POPE, BORNE, Ssne and SSNEE are untouched;
  - "PINE 4471": unchanged;
  - after C's look: "Card 4111111111111111/12", "Card 4111 1111 1111 1111/Visa" and "Card 4111-1111-1111-1111 /12" are
    the same off and on, and the first is the whole 16-digit card; "Routing Account" over a routing number is the same
    off and on (a head of a sensitive kind frees nothing); "Card Ref" over a card passing Luhn is not freed;
  - after C's re-look: "Card 3056 9309 0259 04/Diners" is the same off and on (the whole 14-digit card).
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
- After C's look (second commit):
  - `mvn -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest -Dsurefire.failIfNoSpecifiedTests=false`: **12 of 12** passed.
  - `mvn -Pdev-build test` (whole backend): domain 238, application 1539, scan bridge 149, infrastructure 616 (132 skipped), API 1720 (229 skipped): **all passed, BUILD SUCCESS**.
  - `python docs/architecture/maps/check-refs.py .`: 0 broken (line refs updated).
- After C's re-look (third commit):
  - `mvn -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest -Dsurefire.failIfNoSpecifiedTests=false`:
    first run 12 of 13. The new test's off-equals-on assert passed; my expected string was wrong (the helper gives the
    card as printed, with its spaces). Fixed to "3056 9309 0259 04"; then **13 of 13**.
  - `mvn -Pdev-build test` (whole backend): domain 238, application 1539, scan bridge 149, infrastructure 617 (132 skipped), API 1720 (229 skipped): **all passed, BUILD SUCCESS**.
  - `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Frontend not touched.

No other product's name or behaviour in code.

## Two more switches (design chat 15 Dec 01:47; for a18 = a17 + these two)

New commits after `47f25243` (a17 runs on that commit, unchanged). Both default off.

- `securedoc.detection.card-border-bar.enabled` (B's Lambda case 00:52): `OwnLabelRuleReader.cards` drops a run's first or
  last group when it is one look-alike glyph that is no digit (`l I O | o S B`), set apart by a space.
  - Cause: on Lambda, Tesseract 5.3.4 read a table's rule line as a lone "|" before a 12-digit contract number. The
    look-alike class made it a 13-digit card run, which 0382 kept under the page title's card label, and a person held it.
  - Replay (queue docs/card-border: 2809 reading texts, 928 card runs, 120 changed): 0 key cards lost, 0 trimmed glyphs
    inside a key value, the aim met. 55 padded runs are no card any more (none a key value); 5 become exactly their key
    value; 15 become exactly a must-not that was a card run before too, failing Luhn both before and after.
- `securedoc.detection.spent-label-near.enabled` (cause 4, ts1w-30; acts with spent-label): in `OwnLabelRule.spentOnItsRow`,
  a value spends the label only when it is near (not `farRight`, task 0368's 3 heights).
  - Replay (queue docs/cause4, second PoC, the product's own reader on 1127 kept pages, a17 profile): 3 changes, all true
    (ts1w-30's account, an ACH account, a W-2 SSN covered), 0 true values weakened, 0 must-not found. The first PoC's
    must-not ("Account Ref.") stays dropped because label-phrase-head is on; so spent-near belongs only in a profile with
    label-phrase-head on.
- Wiring: `DetectionSettings` (2 keys); `LocalRuleBasedDetectionAdapter.cardBorderBar`; `SensitiveDataDetectionService.withSpentLabelNear`
  and `AssistantConfig`; STARTUP_SETTINGS `cardBorderBar=`, `spentLabelNear=`. `TaskC3DetectionSettingsTest` count 50 → 52.
- Tests (`CheckOneLabelCausesTest`, now 17):
  - a lone "|" between "Account / Contract" and a contract number under a "Credit Card ..." title: a card off, none on;
  - "Card | 4111 ..." and "Card 4111 ... |": the whole card on; no lone glyph: unchanged;
  - an ACH form's two columns: the account under "Acct. No." is covered on, not off;
  - "Acct. No." with its value right beside it: unchanged.
- The test helper now moves on by 0.02 of the page for each space at a line's start or after another space (a column gap).
  No earlier fixture has such spaces, so their geometry is unchanged.
- Commands:
  - `mvn -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest -Dsurefire.failIfNoSpecifiedTests=false`:
    first run 16 of 17. My own "|" fixture did not reproduce the case with the switch off (its "Contract" sat right
    beside the "|" and dropped the value as another label). Rebuilt as on B's page: the title over the number, a wide
    gap and 0387's near-label-before on. Then **17 of 17**.
  - `mvn -Pdev-build test` (whole backend): domain 238, application 1539, scan bridge 149, infrastructure 621 (132 skipped), API 1720 (229 skipped): **all passed, BUILD SUCCESS**.
  - `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## A fifth switch: licence-any-format (design chat 15 Dec 04:27; for a19 = a18 + it)

- Cause (work10c run 1, Lambda, B 04:07): a handwritten New Hampshire licence (2 digits, 3 letters, 5 digits) read one
  character off (3+2+5; run 2 the same, plus 3+3+3 with a stray dash). `plausibleLicense` takes only known state
  formats, so neither the rules nor the final check made it a candidate: a leak.
- Stop-rule check (04:27 (1)): a one-page replay (test-tools/page-replay, laptop readers, AI off) on a18's `5e7f48bd` and
  on 14 Dec's `06e99b16` reads the row the same way and holds 0 on both. Tonight's switches are not the cause.
- `securedoc.detection.licence-any-format.enabled` (default off): `OwnLabelRuleReader.licences` makes such a value a
  candidate with the shape NONE and characters unsure (`OptInPatternDetector.licenceLikeAnyFormat`). Its own label sends
  it to a person; any other label or none drops it; it never covers (C's points 1 and 3).
- Replay (queue docs/licence-format, the product's own reader, 1367 kept pages, a18 profile): 0 newly covered, 0 must-not
  to a person, ts1w-29's licence to a person. All 6 changes are true licences (4 of them foreign licences the rules never
  saw). The shapes are in shapes.txt (C's point 2).
- Wiring: `DetectionSettings` (1 key), `LocalRuleBasedDetectionAdapter.licenceAnyFormat`, STARTUP_SETTINGS
  `licenceAnyFormat=`. `TaskC3DetectionSettingsTest` 52 → 53.
- Tests (`CheckOneLabelCausesTest`, now 20):
  - "Operator License No.: 123AB45678": none off, a person (0.7) on; the 3+3+3 read too;
  - another field's label ("Contract No.:") on a licence page: dropped both ways;
  - 4 letters, 3 digits, SSN and phone shapes: never taken;
  - a known state format: unchanged.
- C's nit from 02:10 (the MONTH_BEFORE_SLASH Javadoc above BAR_FIRST's) is fixed in this commit.
- Commands:
  - `mvn -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest -Dsurefire.failIfNoSpecifiedTests=false`: **20 of 20**.
  - `mvn -Pdev-build test` (whole backend): domain 238, application 1539, scan bridge 149, infrastructure 624 (132 skipped), API 1720 (229 skipped): **all passed, BUILD SUCCESS**.
  - `python docs/architecture/maps/check-refs.py .`: 0 broken.

## C's nit 04:50 (108a9a4c)

The Javadoc lines above the `cardBorderBar` and `licenceAnyFormat` fields were swapped; comment only. Whole
infrastructure chain tested before the commit (domain 238, application 1539, infrastructure 624, 0 failed).

## final-cover-spends and card-stray-dot (design chat 15 Dec 06:03; a20)

### final-cover-spends (work10c cause 2)

- Cause (Lambda traces, ts1w-28 -03 and ts1w-51 -03): the find step covers the real CVV. The final check reads the finished
  page, where the CVV is gone, so "Card Verification Value" looks free. As a column header it labels a group of the
  rewards number two rows below: a false CVV hold, then a wrong cover on the loop's next pass.
- `securedoc.detection.final-cover-spends.enabled` (default off): in `OwnLabelRule.spentOnItsRow`, a cover of one of the
  label's kinds on its row, within `NEAR_LABEL_HEIGHTS` right after or right before it, spends the label. Log line
  `FINAL_COVER_SPENT kind label` (C's (c)).
- The covers are known only inside the final check. `DocumentRedactionService` wraps both `finalCheck.run` calls in
  `OwnLabelRule.withCovers(coversForFinalCheck(...))` (the findings being covered, with a place). The final check's and
  the second check's own findings are left out (C's (b)). The reader names its page (`OwnLabelRule.readingPage`).
- PoC (queue docs/final-cover-spends): 641 final-check readings with covers. 0 true values no longer held, both false
  CVV holds gone, and a must-not (a licence's document discriminator) no longer held. The same with the final check's
  own covers left out (run-b.txt).

### card-stray-dot (work10c cause 4)

- Cause (ts1w-10 -02): OCR read a speck as "." after a card's group ("#### ####. #### ####"), so no card run was made.
- `securedoc.detection.card-stray-dot.enabled` (default off): after the card loop, `OwnLabelRuleReader.strayDotCards`
  joins a run across one "." or "," glued after a group of 4 or more digits, then a space. All of these must hold:
  - the run is 13-19 digits and passes Luhn;
  - no digit follows it on its row;
  - no finding already overlaps it;
  - it stands under the card's own label and no other (C's guards 05:20).
  Otherwise it is dropped and never covered on its shape. ":" stays out (part 2 FAILED: a rewards look-alike glued to
  the next field's digits).
- PoC (queue docs/card-stray-dot): 3,231 page traces, 3 new runs, 3 true cards, each under a card label (Probe7).

### Wiring, tests, commands

- `DetectionSettings` (2 keys), `SensitiveDataDetectionService.withFinalCoverSpends` and `AssistantConfig`,
  `LocalRuleBasedDetectionAdapter.cardStrayDot`, and STARTUP_SETTINGS `finalCoverSpends=`, `cardStrayDot=`.
  `TaskC3DetectionSettingsTest` 53 → 55.
- Tests: `CheckOneLabelCausesTest` 20 → 31 (both switches both ways: own kind, other kind, other row, far, other page,
  no covers outside the final check, a cover before the label; card label, no label, a routing label, Luhn fail,
  digits after, a colon, a 3-digit group, today's cards untouched, "Account No." decided as the whole card).
  `FinalCheckCoversTest` (new, 1): the checks' own covers are left out.
- **Two of my test fixtures failed on the first run (stated):**
  - the cover before the label was 0.11 of the page away (the five leading spaces put the label at 0.18); it now ends
    0.02 before it;
  - "Account No." is a card's own label today (a whole card under it is covered, checked by probe), so "another
    kind's label" is now "Routing number". A test now pins that a joined run under "Account No." is decided as the
    whole card is.
  The code was not changed for either.
- Maps: 01-rules.md has two bullets. Line references in 12 map files were shifted by the diff's hunks for the 8 changed
  files; four of this branch's older references, already one line off, were corrected.
- Commands:
  - `mvn -q -Pdev-build install -DskipTests` (compile; this one also installed the branch's snapshot jars into the
    local .m2, stated);
  - `mvn -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.install.skip=true`:
    first run 28 of 30 (the two fixtures above), then **31 of 31**;
  - `mvn -q -Pdev-build test -Dmaven.install.skip=true` (whole backend): domain 238, application 1540, scan bridge 149,
    infrastructure 635 (132 skipped), API 1720 (229 skipped): **all passed**;
  - `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## C's nit 06:20

`OwnLabelRule.withCovers` also clears `READING_PAGE` in its finally block, so a pooled thread keeps no stale page number
(harmless before, since the covers were already cleared). Map ref `coverBeside` 2123 → 2124.
`mvn -q -Pdev-build -pl securedoc-infrastructure -am test -Dmaven.install.skip=true`: domain 238, application 1540,
infrastructure 635 (132 skipped): all passed. check-refs: 0 broken.
