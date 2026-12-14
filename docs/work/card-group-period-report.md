# Report: a card read with one full stop between two groups (owner 14 Dec 08:55, item (2))

Branch `fix/card-group-period`, from main `e67ef5f6` (round 18 + 0390, PR #82).

**Why.** The owner's item (2) is card numbers on state disclosures. In Lambda round 20261214-095529, OCR read a stray full stop after a card's second group ("#### ####. #### ####") on two pages: `739991977873-02` (sc-signed, where the deposit line's card leaked twice) and `737422493798-08` (card-auth). Every card rule accepts only a space or a dash between groups. The own-label rule saw two 8-digit pieces, so no rule found a card. The cause analysis of the 6 state-disclosure card leaks is in QUEUE-A (14 Dec, after 09:00).

**Change.**
- `OwnLabelRuleReader.cardsWithOneStop`, behind a switch, runs after `cards`. It takes a run of card groups (4-4-4-4, 4-4-4-1..7, 4-6-5, 4-6-4) with **exactly one** full stop between two groups, the other separators being spaces or dashes.
- Only a card shape (check digit) or an issuer prefix is decided, exactly as `cards` decides one. The own-label rule then decides as for any card (its label, its shape).
- **Never an amount's decimals:** a stop must be followed by a whole group, and the run by no ".digit".
- **Switch:** `securedoc.detection.own-label.card-group-period`, `DetectionSettings.CARD_GROUP_PERIOD`, default **off**, on STARTUP_SETTINGS as `cardGroupPeriod=`.

**Tests.** `CardGroupPeriodTest`, 6 tests:
- the deposit line: a card with the switch on, nothing with it off, which is the red case;
- the card authorisation line, and a stop with no space after it;
- the 4-6-5 shape;
- never a card: two stops, words between the groups, an amount's decimals;
- a failed check digit is decided just as the same card printed with spaces is;
- the spaced card is unchanged, on and off.

`TaskC3DetectionSettingsTest` now counts 16 settings, and the start line shows `cardGroupPeriod=off` by default and `=on` when the setting is flipped.

**Runs:**
- `mvn -o -q -Pdev-build -pl securedoc-infrastructure,securedoc-api -am test "-Dtest=com.securedoc.platform.infrastructure.**.*Test,TaskC3DetectionSettingsTest,OperationsLogLinesTest" -Dsurefire.failIfNoSpecifiedTests=false`: securedoc-infrastructure 579 tests and securedoc-api 276, 0 failures, 0 errors.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

**Bar to propose.** Replay the two pages, `739991977873-02` p1 and `737422493798-08` p1, with the switch on: both cards covered, and the margin copy on the sc page covered too (with 0395a's same-page copies on). Then a ts1w 60 with the switch on: no new wrong covers.

**Map.** `01-detection/01-rules.md` (the new entry after the spaced licence).

No other product's name or behaviour in code.
