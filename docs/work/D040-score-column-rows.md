# D-040: a credit score whose bureau name can't be read is no longer left readable in a covered column

## Why
The design chat's family 2 (19 Dec 13:17): on striped credit reports, one bureau's score was left readable while the others were covered. Many reports give each bureau two table lines: the name and score on one line, the model and phone on the next.

**Facts on `next` `5198659a`, made-up pages, rules only** (`queue/review/d040-made-up/`):

| Page | Layout | Result |
|---|---|---|
| A | text layer, two lines per bureau | 3 of 3 covered; each score takes its bureau's name on its row |
| B | text, one line per bureau | 3 of 3 covered, by the model name |
| C | A as a clean scan | 3 of 3 covered |
| D | heavy stripes | needs vision; can't run with the AI off |
| E | A with OCR-misread names ("Exper1an", "TransUni0n") | **1 of 3 readable.** OCR reads "Exper1an" as "Expertan"; its score is dropped with no label |
| F | light stripes | no score read; the doubtful-reading net sends the whole page to a person |
| G | A with one name garbled past reading | **1 of 3 readable** |
| H | A plus a fee table in another column | 3 of 3 covered; the fees stay readable |

**Cause:** a score with no label takes its row's name (a bureau) when that name matches a known row name. When OCR misreads or garbles the name, the row has no name, and its score is dropped for want of a label. The scores above and below it in the same column are still covered.

## Rule (switch `securedoc.detection.score-column-rows.enabled`, default off)
The design chat chose (b) with (a), behind one switch (13:58).

**General cause (§4c):** a table row whose name OCR could not read.

**(a) A misread row name still names its row.**
- A digit read for a look-alike letter (1 for i or l, 0 for o, 5 for s, 8 for b) is folded back before row names are compared, as label words already are (`KindLabels.lettersFor`).
- "Exper1an" names its row. "Exper1ence" names none.

**(b) A score with no name, in a covered column, goes to a person.**
- It applies to a value of a kind that has row names (today: credit score) that:
  - has a valid shape;
  - is dropped only for want of a label.
- It goes to a person when the same column holds a covered value of its kind, which must:
  - be written exactly like it (same form: "742" beside "738", never "(800)");
  - stand up or down within 7 of its word heights;
  - overlap it across.
- Reason: `NO_OWN_LABEL` with no label words. The Case File shows "Has the credit score form, but no credit score label is beside it."
- The column never covers on its own. A column with no covered value holds nothing.
- It runs on the rules path: `OwnLabelRule.evaluate` and `OwnLabelRuleReader.decide`.
- AI and vision proposals are unchanged. A valid one dropped for want of a label already goes to a person (`LABEL_NOT_RECOGNISED`).

**Reach:** on page G the next bureau's score stands 4.4 word heights below. A table with three lines per bureau puts it about 6.6 away, hence 7.

## Tests
`ScoreColumnRowsTest` (7 tests; plain-text pages of the A, E, G and H layouts):
- misread names fold, and all three scores are covered;
- a garbled name's score goes to a person (`NO_OWN_LABEL`), and its neighbour stays covered;
- switched off, both cases are as before;
- a word that folds to no bureau name names no row;
- a number in another column beside covered scores is not held, nor is the range sentence below the table;
- a number far down the same column is not held;
- a column with no covered score holds nothing.

Two changes while writing the tests (both test data, not the rule):
- The test table's header "Score / Phone" first stood over the score column. The column-header rule then covered every score, and the test didn't match page G. I moved it off the column and added two blank lines under it, as on page G, where the header stands more than two lines above the first row.
- The range sentence first had "300" under the score column within reach. On page H it stands far left of the column. I shifted the test sentence to match.

Switch wiring: `DetectionSettings.SCORE_COLUMN_ROWS`, `AssistantConfig`, `OperationsLogLines` (`scoreColumnRows=`), `StartupSettingsLineTest` (71 → 72 settings, default and flipped values), `ReplaySwitches` (`SCORE_COLUMN_ROWS`).

## Proof
- Replay of the made-up pages with `REPLAY_SWITCHES=SCORE_COLUMN_ROWS=on`, rules only, on this branch:
  - A, B, C and H: unchanged, 3 of 3 covered, and the range numbers dropped.
  - **E and G: the unnamed row's score goes to a person (`NO_OWN_LABEL`)**; the other two are covered.
  - F: unchanged (whole page to a person).
- Earlier runs on this branch with the reach at 4 word heights left E and G dropped. On the read pages the next score is 4.4 heights away.
- Suites (`mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`), with the whole-word fix: domain 257/0, application 1725/0, infrastructure 744/0 (134 skipped), API 1818/0 (237 skipped). No frontend change.

## Gate and second part
**Gate on `ff4a9ad7`** (switch on, standard reader; `score-column-ff4a9ad7-on.json`): 781 pages in 22.0 min, 0 stopped. Against next `5198659a`: one change, a needless ask.
- ts1w-05 `734822312032-01` credit application page 2: "604" inside "Section 604(a)(3)(A)" in the body text, under a covered "815" score in a table above, went to a person.
- Cause: the rule compared the form of the value's own characters ("604") with the covered score ("815"). The word it stands in, "604(a)(3)(A)", is not written like a score.

**Fix:** the form compared is that of the words the value stands in. New test (8 in `ScoreColumnRowsTest`): a score-shaped part of a longer word ("604(a)(3)(A)") under a covered score is not held. It fails with the old form (PERSON) and passes with the fix.
- Test data, stated: my first version of this test put "604(a)(3)(A)" two lines under the "Credit Score" caption, where the caption-above rule covers it. That tested nothing of the column rule. Three lines of body text now stand between them, as on the gate page. C's look, note 2: a comment on why the guard is set back to false.

**Live-AI run of the made-up pages on next** (switch off, the models of rerun 2):
- E and G leave the unnamed row's score readable with the AI on too. The AI proposes nothing for it, and vision isn't run on a page OCR reads well, so the rules path is the only one.
- D and F (stripes): the doubtful-reading net holds the page, and vision covers all three scores, held for a person.

## Known limits
- (a) folds digits only. OCR read page E's "Exper1an" as "Expertan" (a letter for a letter), so on that page it is (b) that answers.
- A column whose every row name is unreadable has no covered value, so (b) holds nothing. Such a page has other nets only (for example the doubtful-reading net on a poor scan).
- A number written like a score, under the score column and within reach, with no label of its own, goes to a person. It is never covered.
- A mark at the end of a value ("742," or "738.") is trimmed before its form is compared (C's look, could), so a score with a trailing comma or full stop still matches its covered neighbours. Test `aMarkAtTheEndOfAScoreDoesNotChangeItsForm`. Full backend suites after this: domain 257, application 1726, infrastructure 744 (134 skipped), API 1818 (237 skipped), 0 failures.
- A value read as two words ("7 42") has the form "9 99", which no single-word neighbour matches, so a split score is never held this way (C's look, note 1). This fails toward the behaviour with the switch off.

No other product's name or behaviour in code. The bureau names are language-pack data (`kind.CREDIT_SCORE.row-names`), as before.
