# A field label with two marks (w10, ts1w-25)

Order: NOW.md (14 Dec 12:36), A task 5, (7): ts1w-25's SSN held UNREADABLE_AFTER_LABEL (round 20261214-170208).

## Cause

The points contract prints "SSN#: <the SSN>". The SSN is covered by the AI and the own-label rule. The OCR field guard
(`OcrSensitiveFieldSafetyPolicy`) reads a field line as a label, one mark (`:`, `#` or `-`), then the value. Here it
took `#` as the mark and ": <the SSN>" as the value. The value is the first words of that, and the first word ":" is no
value, so the value range held only ":". No finding overlapped it, so the guard asked a person (UNREADABLE_AFTER_LABEL).

## Change

Switch `securedoc.detection.field-label-double-mark.enabled` (default off; STARTUP_SETTINGS `fieldLabelDoubleMark=`).
With it on, a run of marks ("#:", "# :") is one delimiter, so the value is the number itself. A covered value then asks
no one. A value that no reader covers still raises its review signal, as before.

## Proof

- `FieldLabelDoubleMarkTest` (application, 3): off, a covered SSN after "#:" still raises a signal (as before); on, it
  raises none; on, an uncovered SSN after "#:" still raises one.
- Targeted: `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=FieldLabelDoubleMarkTest,OcrSensitiveFieldSafetyPolicyTest,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`:
  application 22, API 2, 0 failures. `TaskC3DetectionSettingsTest` counts 32 settings. Full suite on GitHub's CI
  (STANDING-RULES §5).
- Replay over every trace's OCR rows: 17 field lines with two marks ("SSN#:" 13, "Social Security #:" 4) in 9 files
  (points contracts, credit applications, handwritten profiles). The guard never covers or uncovers a value; it only
  asks a person. So the change cannot lose a true value. It removes a needless question only where another reader
  already covers the value.

No other product's name or behaviour in code.
