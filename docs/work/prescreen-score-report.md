# Report: a credit score under "Pre-screen score" (owner 14 Dec 08:55, item (5))

Branch `fix/prescreen-score`, from main `e67ef5f6`.

**Why.** The owner's item (5) is credit score labels. Lambda round 041043 (fs1w) had 4 credit score leaks, and every one sits under the label "Pre-screen score". The own-label rule had no such phrase and gave NO_LABEL, both on the row ("Pre-screen score: ###") and under a column header ("Store rewards no. | Pre-screen score" over the numbers). The same label stands behind fs1w's LABEL_NOT_RECOGNISED score items (vision): the key has 11 such scores on fs1w. No must-not value of any set sits under a score label.

**Change.** Data only: `kind.CREDIT_SCORE.words-for` in the en language pack gets "pre-screen score", "prescreen score", "pre-screened score" and "pre screen score". It has no switch, as other label spellings have none.

**Tests.**
- `PreScreenScoreTest`: the score under its column header, with the word places as round 041043 read them and a made-up value, is covered. It fails without the phrases (checked).
- `Task0168LabelSpellingsTest`: the 4 spellings before a value on its row are covered (red before).
- `Task0317LabelTablesTest`: its snapshot `kindlabels-before-0317.txt` now lists the 4 phrases. **This changes another task's test data, as 0325 did:** a note at the file's top says so.

**Runs.**
- `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-api -am test "-Dtest=com.securedoc.platform.application.**.*Test,*Score*Test,*Label*Test,*OwnLabel*Test,TaskC3DetectionSettingsTest" -Dsurefire.failIfNoSpecifiedTests=false`: application 1364 and api 409 tests, 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar to propose.** fs1w batch (the 10): 0 credit score leaks under "Pre-screen score", and fewer score items for a person. No new wrong covers (no must-not value sits under a score label in any key).

**Map.** `01-detection/01-rules.md` (label phrases).

No other product's name or behaviour in code.
