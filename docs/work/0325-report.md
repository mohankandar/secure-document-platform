# 0325: a date of birth takes its label only from its own place (R2)

Ordered by the design chat, 10 Dec 08:08: rules (a), (b) and (c) approved, built as a normal task behind a switch.
Branch: `feature/0325-dob-own-place`, from `next` `89987d03`.

## The problem, traced

The P1 proof of concept found three pages where a DATE_OF_BIRTH cover sat on a sale or signing date: ts1w al-home and two mig1 Hawaii disclosures. The final check then found that date's other copies readable and stopped the document (LV-RED-005). Each page was replayed through the product with `PageReplayTool`, using python reading and the live AI, and then the AI's recorded answers. All three stops reproduce.

- **mig1 (both pages): a birth word inside a sentence taken as a column header.**
  - The page reads "Purchaser …, SSN No. …, born March 9, 1985, acknowledges …".
  - Two rows down, the signing date stands alone over a "Date" caption.
  - The own-label rule walks up from that date (`OwnLabelRule.above`): past a row of values and an empty row, it reaches the sentence, where "born" lies over the date's column.
  - It took "born" as the column's header (`place=COLUMN_HEADER`) and covered the date as a date of birth.
  - On a typed page every space is a whole character wide, so each word of the sentence counts as a "cell" of its own, and the rule could not tell the sentence from a header row.
- **al-home: the AI named an unlabelled date a date of birth.** That date is printed three times: under "Date", after "card … on", and on the purchaser's signature line. The own-label rule found no label (LABEL_NOT_RECOGNISED), so the finding was held. A held finding is covered until a person decides.
- **The open point (why "CONFIRMED before review"):** that is what a held finding is. It is covered as proposed, and its other copies are not.
- **Why 0313's date-role check didn't catch any of them:** it was off by default, and its list holds only issue, expiry and validity words.

## What changed

All of it is behind `securedoc.detection.date-of-birth-place.enabled`, default off, shown on STARTUP_SETTINGS as `dateOfBirthPlace=on|off`. The one exception is (c), which is language-pack data and always on.

- **(a) A birth word in running text heads no column.** `OwnLabelRule.above` → `inRunningText`.
  - A label further up than the line above is ignored when the words around it, at a word space, make a run that holds an ordinary word. "Word space" means up to 1.5 times the row's smallest gap, or 1.2 word heights. The run must be 6 words or more, and the ordinary word is lower case, 3 letters or more, and part of no label on the row (for example "acknowledges").
  - A table header row's words are labels, or stand apart from each other, so a real header still heads its column. Both a proportional and a typed header row are tested.
- **(b) The same date under a label of something else is no date of birth.** `DateCopies.labelledOtherwiseElsewhere`.
  - It applies to a date with no birth label at its own place.
  - If another copy of the same date stands under a label of something else, and under no birth label, the proposal is no finding.
  - Labels at each copy are read by `OwnLabelRule.evidence`, so every language pack counts.
  - It applies to the AI's answers (rejected as `DATE_COPY_LABELLED`; when the answer's context does not tell the copies apart, it is judged at every place the date stands) and to the final check's vision (`VisionFindings.dateNotOfThisKind`).
  - A copy with its own birth label is never affected.
- **(c) Transaction dates in the language packs' `other-label` lists.**
  - English: sale date, date of sale, signing date, purchase date, date of purchase, transaction date, contract date.
  - New lists in the other packs: Spanish (fecha de venta/firma/compra/pago…), Portuguese (data da venda/assinatura/compra…), German (Verkaufsdatum, Unterschriftsdatum, Datum der Unterschrift…) and Dutch (verkoopdatum, datum van ondertekening…).
  - Phrases only. A bare "fecha", "data" or "datum" would claim values in other languages' text.
  - **Not behind the switch**, because it is data. It is disclosed here and covered by the proof run.
- **Wiring:**
  - `ApplicationServiceConfig` passes the setting to `withDateOfBirthPlace`, which also sets `OwnLabelRule.headerInItsOwnCell` and `VisionFindings.dateOfBirthPlace`. Both are static, as `VisionFindings.dateRole` already is.
  - `PageReplayTool` gains `REPLAY_DOB_PLACE`.
- **Maps:** `01-detection/01-rules.md` and `14-build-ci-tools.md`.

## Shown on the three pages (replay with the AI's recorded answers, python reading)

| page | switch off | switch on |
|---|---|---|
| mig1 731293000735 HI signed | stopped: DATE_OF_BIRTH WORD_RUN | **passes**; date of birth covered; 1 DATE_OF_BIRTH held for a person (LEFT_READABLE) |
| mig1 733447695570 HI property | stopped: DATE_OF_BIRTH WORD_RUN | **passes**; same as above |
| ts1w al-home | stopped: DATE_OF_BIRTH WORD_RUN | **passes**, nothing held |

**Known limit (fails closed).** On the redacted copy, the final check reads the sentence with its covered values gone. The gaps break the run, so (a) no longer sees running text there, and it takes "born" as a header again over the standalone date. The final check then holds that date for a person (`LEFT_READABLE`). The two mig1 pages therefore go to **Review**, not delivery, and the date is never delivered wrongly covered. A follow-up could let the final check count a cover as a word of the run; not done here.

## Tests

- `Task0325DateOfBirthPlaceTest`, 19 tests:
  - switch off: the old header pick reproduced on a typed page with the traced page's geometry and made-up values;
  - switch on: no label from the sentence, and the sentence's own date keeps its label;
  - real table headers, proportional and typed, still head their column;
  - (b) with seven label phrasings (English, Spanish, German), the labelled copy first or last;
  - a copy under a birth label is no reason; a date with its own birth label keeps it; another date under another label is no reason; unlabelled copies are no reason.
- `Task0325AmbiguousDateTest`: an AI date with no context, both copy orders; a date of birth with its own label stays.
- `OperationsLogLinesTest.task0325_…`: the settings line.
- **Changed on purpose:** `Task0317LabelTablesTest`'s stored table (`detection/kindlabels-before-0317.txt`) gains (c)'s 40 new other-label phrases, with a comment line. The table is rewritten from `KindLabels.ALL`; checked first that, without the 40, its runs of length and kinds are the same as before (some rows move inside their run, which the test treats as the same table).

## Run

From `backend/`: `mvn -q -Pdev-build -T2 clean verify '-Dtest=!RoutedDeliveryCommentsPostgresTest' -Dsurefire.failIfNoSpecifiedTests=false` (the excluded test is the unguarded 0310 Postgres test; its guard comes with round 14). Exit 0. Domain 235, application 1,286, scan bridge 149, infrastructure 512 (114 skipped), API 1,563 (213 skipped): 0 failed, 0 errors.

The first run of the same command stopped on one test, `Task0317LabelTablesTest` (expected 358 phrases, found 398: the 40 of (c)). Its stored table was updated as described under Tests.

## Not done here

- The date-role check's default (design chat: decided by its own proof run on v6d/v6/v6e/ts1w). That proof run, and the proof run of this switch, are next on the laptop GPU. They wait for laptop time: round 14's proof comes first.

No other product's name or behaviour in code.
