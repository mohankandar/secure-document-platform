# D-017: a two-line table header pairs with two-line rows

## Why
On the held-back fs1h credit reports, the three bureau scores stayed readable (third night for this layout). The reading splits each table cell into two lines:
- the header reads "Bureau / Score" over "Model / Phone";
- each bureau reads its name and score, then its model and phone.

The trace (read-only, shapes only) shows that the header line right above the score column is "Phone", another thing's label. So:
- the first two scores were dropped as OTHER_LABEL;
- the third got NO_LABEL: past the row "FICO 4 …" (which has its own label), only own-kind labels are kept, "Phone" fell out, and the walk up stopped.

## Change (switch, default off)
`securedoc.detection.stacked-column-header.enabled` (`stackedColumnHeader=` in the start-up line). Walking up a value's column, when the header line right above names only other kinds and the column's values crossed are even in number (the value is on its row's first line), the header line right over it labels the value with its own label or header word ("Score", "Credit Score").

It applies only when that upper line is within two line heights and both lines hold a word left of the column, as a two-line header does. The check runs before the own-kind filter.

- Code: `OwnLabelRule.upperHeaderLine`, in `above`. `DetectionSettings.STACKED_COLUMN_HEADER`.
- Wiring: `SensitiveDataDetectionService.withStackedColumnHeader`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Map: `01-rules.md`.

## Tests (made-up credit report in that layout, made-up values)
- `StackedColumnHeaderTest` (6): all three scores take "Score"; a full label works too; the phone reads as before; a lone title over a one-line header is no header line; an upper line of another kind labels nothing. 6/0. `ColumnHeaderWordsTest` 8/0.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1647/0.
- securedoc-api: StartupSettingsLineTest, ReplaySwitchesTest, PageReplayTool tests: 18/0.
- securedoc-infrastructure: Task0162OwnLabelRulesTest and score tests: 13/0.
- Maps: 0 broken.

No held-back page became a case or a test.

No other product's name or behaviour in code.
