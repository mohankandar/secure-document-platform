# M1: column-header words (switch, default off)

Design chat 18 Dec 14:51 and 15:23: a column header that names a kind labels the values under it, rows apart, for every kind in the pack, stopping at the next header; behind a switch, default off. The 5 own credit-report layouts are its test pages.

## What was there already

`OwnLabelRule.above` already labels a value from a column header further up. It goes up the value's column through cells of values, stops at a cell of other words or after more than 2 empty cells, and covers every kind. It has done so since E10, with no switch. A header with a full label of the kind ("Credit Score / Phone") labels both scores of the test layout today.

What the own pages lacked is a word: their header is "Score / Phone". "Score" alone names no kind in the pack. Beside a value it is too common a word to be a label.

## What this adds

- **Header-only words**, a new language-pack key `kind.<KEY>.header-words`: words that name a kind only as a column's header.
  - `KindLabels.HEADER_ONLY` loads them apart from the label phrases (`ALL`), so no other rule reads them.
  - A key naming no kind refuses the class (fail closed).
  - en: `kind.CREDIT_SCORE.header-words=score`. No other kind has one yet, and no other language.
- **In `OwnLabelRule.above`, with the switch on**, `withHeaderWord` adds a label of the value's own kind when the cell over the value's column holds such a word and no digit. Directly above, the place is LINE_ABOVE; further up, COLUMN_HEADER.
  - A header word in running text further up heads no column.
  - It only ever adds a label of the value's own kind. It never takes a value away from another rule, and a value of another kind under the word reads as with the switch off.
  - Where the walk stops is unchanged (`above`'s).
- **Switch** `securedoc.detection.column-header-words.enabled`, default off (`DetectionSettings.COLUMN_HEADER_WORDS`). The general cause (§4c cause 3) is a column header that names a kind. It is wired in `AssistantConfig` → `SensitiveDataDetectionService.withColumnHeaderWords` → `OwnLabelRule.columnHeaderWords`, and named on the startup line (`columnHeaderWords=`).

## Tests

`ColumnHeaderWordsTest` (8):
- off, the "Score / Phone" column labels no score;
- on, both scores, rows apart, get COLUMN_HEADER CREDIT_SCORE;
- a full label still labels as before;
- the word directly above gives LINE_ABOVE;
- the word in running text heads no column (this test fails with that guard taken out, checked);
- a cell with a digit is no header;
- the walk stops at the next header of words;
- a date under "Score" reads the same off and on.

## Runs (lv-a49, on next `8a2dbe41`)

- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure -am install`: domain 251, application 1574, infrastructure 669, 0 failures.
- `mvn -o -q -Pdev-build -pl securedoc-api test -Dtest=StartupSettingsLineTest,OperationsLogLinesTest`: 2 and 25, 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Measure

- The 5 own score pages, replayed off and on: facts in `queue/review/m1-own-pages-d017-d018/facts.md`.
- The follow-up rules gate, with merge-keeps-cover, counts the corpus effect. "Score" is a common word: a column of test scores between 300 and 850 under "Score" would now be read as credit scores.

No other product's name or behaviour in code.
