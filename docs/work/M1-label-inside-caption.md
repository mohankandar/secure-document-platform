# M1: label inside the caption (D-029, cause 2)

**What:** a value's own label read one letter off ("Date off birth") was taken from the caption above only when it stood at the caption's end. A caption of several languages ("Geburtstag/Date off birth/Date de naissance") holds it in the middle, so a printed passport date of birth had no label. The existing one-letter-off rule (`OwnLabelRule.ownLabelOneLetterOff`) now also looks at every run of whole words inside that caption (`oneLetterOffInside`). No new rule: the valid shape, the other kind's label checks and the running-text check stand as before.

**Switch:** `securedoc.detection.label-inside-caption.enabled`, default **off** (`DetectionSettings.LABEL_INSIDE_CAPTION`), startup line `labelInsideCaption=`.

**General cause (§4c):** label place, a reading slip inside a caption of several words; every kind except SSN and ITIN (their own narrower rule).

**Tests run (lv-a54, from next `3554d789`):**
- `mvn -o -q -Pdev-build -pl securedoc-application -am install -DskipTests`: exit 0.
- `mvn -o -q -Pdev-build -pl securedoc-application test`: 1583 tests, 0 failures, 0 errors.
- `mvn -o -q -Pdev-build -pl securedoc-api test -Dtest=StartupSettingsLineTest,OperationsLogLinesTest`: 27, 0 failures.
- `LabelInsideCaptionTest` 5 (the switched-off test shows the same page uncovered without the new path); `OneLetterOffLabel0244Test` 11 unchanged.
- `python docs/architecture/maps/check-refs.py .`: 7576 references, 0 broken.

**Own pages:** `queue/review/m1-own-pages-d029/` (facts.md). The dotted date "12.08.1964" is a valid shape only with ID_DATE_FORMS, so the page proof runs on the gate tree with both switches.

No other product's name or behaviour in code.
