# D-035: a licence field's number vouches for its label read one letter off

## Why
On a North Dakota licence (trap ts1w-28, -04) the birth date stayed readable while the licence number was covered. In the trace OCR read the tiny "3 DOB" as "3 DOD": the field number was read right and one letter of the label was wrong. "DLN" was read exactly, so the licence number had its label.

- No birth phrase is "dod", so the rule found no label.
- The AI's date of birth was refused (DOB_CONTEXT_NOT_BIRTH).
- The vision item was dropped on the page's reading.

## Change (switch, default off)
`securedoc.detection.field-number-vouches.enabled` (`fieldNumberVouches=` in the start-up line). On a page titled as a driving licence, the word right after a licence field number counts as that field's label when both of these hold:

- the number is 3 for a date of birth, or 4d for the licence number;
- the word has the length of one of the kind's own one-word labels of three letters or more, and differs from it in one letter.

It does not apply after another field's number, without a number, or on a page with no licence title (a death record's "DOD" stays a date of death).

- Code: `OwnLabelRule.vouchedLabel`, in the same-row search and in a row's labels. `DetectionSettings.FIELD_NUMBER_VOUCHES`.
- Wiring: `SensitiveDataDetectionService.withFieldNumberVouches`, `AssistantConfig`, `OperationsLogLines`.
- Replay: `ReplaySwitches.FIND`.
- Map: `01-rules.md`.

## Tests
- `FieldNumberVouchesForLabelTest` (9, made-up pages): 9/0.
- `mvn -o -Pdev-build -pl securedoc-application test`: 1650/0.
- securedoc-api: StartupSettingsLineTest, ReplaySwitchesTest, PageReplayTool tests: 18/0.
- securedoc-infrastructure: Task0162OwnLabelRulesTest, LicenceWordOnLicenceTest, Task0177 tests: 14/0.
- `python docs/architecture/maps/check-refs.py .`: 7584 references, 0 broken.

## Next
- Built on next `e3909b03`. It merges after batch 4; the settings count in StartupSettingsLineTest goes from 64 to 65 then.
- Turn it on only after B's gate and the design chat's look.

No other product's name or behaviour in code.
