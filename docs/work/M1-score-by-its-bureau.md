# A credit score takes its bureau's name (credit scores outside a table)

## Why
The held-back fs1h and sealed fs1n credit reports left bureau scores readable in two readings of one summary table, whose cells the reader splits into two lines:
- **as a table:** "Bureau A  712" then "FICO 2  phone". The header line over the score column reads "Phone".
- **as text:** "Bureau B: FICO 4" then "phone (722)", or "741: phone".

The scores have no "score" beside them. The design chat asked for one general step, "a bureau's score near its bureau name", instead of narrow ones. It also covers D-017's two-line table, so the stacked-header switch (`88377c2a`) is not needed.

## Change (switch, default off)
`securedoc.detection.score-by-its-bureau.enabled` (`scoreByItsBureau=` in the start-up line). A value with no label of its own takes the name of its row:
- the names are language-pack data, `kind.CREDIT_SCORE.row-names` = bureau, Equifax, Experian, TransUnion;
- the name may be on the value's own row, or on the line right under it (within two line heights) when that line holds no value of the kind;
- only on a page that names the kind (one of its labels, or "Score" or "Scores").

A column header of another kind ("Phone") then yields. A label of another kind right before the value on its row stays, and both stand.

- Code: `OwnLabelRule.rowName`, at the end of `evidence`. `KindLabels.ROW_NAMES` (the header-words loader made general).
- Wiring: `withScoreByItsBureau`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Map: `01-rules.md`.

## Tests (made-up reports)
- `ScoreByItsBureauTest` (6): the table's three scores; the text list's three, glued or in brackets; off as before; a page that names no score; two lines under is too far; a number under a row that already holds its score. 6/0.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1676/0.
- securedoc-api: StartupSettingsLineTest, ReplaySwitchesTest, PageReplayTool tests: 18/0.
- securedoc-infrastructure: Task0162OwnLabelRulesTest and score tests: 13/0.
- Maps: 0 broken.

No held-back or sealed page became a case or a test.

No other product's name or behaviour in code.
