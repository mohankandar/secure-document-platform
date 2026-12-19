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

## Narrowing (switch sweep: a default-on switch may not break the old rule tests)

With the switch on, `CardContextWordsTest` ("a word only inside another word is no card word": "Discovery" read as "Discover") and `Task0396NearMissProseTest` (a misread "datc of birth" inside a sentence) failed. The tests are unchanged; the rule is narrowed:
- **Whole words only:** a run whose letters hold the phrase whole and more ("Discovery") is another word, not a slip of it (`holdsAPhraseWhole`).
- **Only in a caption:** the phrase must be a part of the caption of its own: between the caption's separators ("/" or "|", a word of its own or glued between two words) or before the first one (`partedBefore`). Words inside a sentence stand between other words, so running text labels nothing. The running-text check (`inRunningText`) was tried first and refused: it takes "Date de naissance" ("naissance" is a lower-case ordinary word) for a sentence and drops the real caption.
- The replay did not set the switch (`ReplaySwitchesTest` failed on `3c14a836`; its first report ran only two API classes). `ReplaySwitches` now sets `LABEL_INSIDE_CAPTION`.

New tests in `LabelInsideCaptionTest` (9 now), each failing on the rule without its part: the longer word, the sentence (typed page with word boxes), the glued slash (words as the slash split places them). The typed caption of several languages with word boxes still covers.

**Tests run (lv-a54):**
- With the switch forced on for the run (both lines in `OwnLabelRule`, reverted after): `mvn -o -Pdev-build -pl securedoc-api -am install -Dmaven.test.failure.ignore=true`: domain 257/0, application 1587/1, infrastructure 682/0, api 1804/1. The application failure is `switchedOffOnlyTheCaptionsEndIsLookedAt`, expected with the switch forced on. The api failure is `ReplaySwitchesTest`, fixed above. `CardContextWordsTest` and `Task0396NearMissProseTest` pass as written.
- At the default (off): `mvn -o -Pdev-build -pl securedoc-application test`: 1587, 0 failures. `-pl securedoc-api test -Dtest=ReplaySwitchesTest,StartupSettingsLineTest,OperationsLogLinesTest`: 30, 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. The map's `OwnLabelRule.java` line numbers past the change moved by 36.
