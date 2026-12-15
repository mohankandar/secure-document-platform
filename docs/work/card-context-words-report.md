# A strong card with a card word near it: report

Queue A, 14 Dec 2026, 10:00 ORDER, working-10 cause 2 (design chat 10:44: "the context chain for no-label shapes, Luhn first"). Branch `fix/card-context-words`, from main `e67ef5f6`.

## The cause

Working 10, check 1 alone (round 20261214-150239): 3 Review items are card numbers on card imprint slips held `STRONG_SHAPE_NO_LABEL` (ts1w-05, -13, -50). The embossed card stands on its own line; "SALES DRAFT - CARDHOLDER COPY" is above it and "GOOD THRU mm/yy AMERICAN EXPRESS" two lines below, past the cardholder's name. The rule reads labels only before the value on its row, the caption above or below, so it sees no label and a person decides.

## The fix

Behind `securedoc.detection.card-context-words.enabled` (default off): a card whose shape is STRONG (check digit passes, issuer prefix and length) and that the rule would send to a person as `STRONG_SHAPE_NO_LABEL` is covered when a phrase of the new language-pack list `card-context` stands on its lines or within two lines above or below. Whole words only, as the pack compares them. The finding's label words are the phrase found, never the line (the line may hold other values). Every other card decision is unchanged, and so is every card whose check digit fails.

The words are data (`card-context` in en, es, pt, de, nl).

## Replay on earlier cases

Every card held `STRONG_SHAPE_NO_LABEL` by the rules in all 14 traced rounds on this machine (9 Lambda rounds of 14 Dec, 5 local; 2929 pages), scored against the keys:

- 48 holds. **47 are true cards, and every one has a card word within two lines**: all 47 would be covered (47 Review items fewer).
- 1 is no key value; it has no card word near it and stays with a person.
- 0 true cards lost (the change only covers more), 0 new wrong covers.

## Tests

New `CardContextWordsTest` (infrastructure, 4): the imprint slip, covered on and held off (red without the fix: off is today's behaviour); two lines is enough and three is not; whole words only ("Discovery", "exposed"); a card whose check digit fails is decided the same on and off. `TaskC3DetectionSettingsTest` (16 settings, `cardContextWords=off`, flipped on) and `OperationsLogLinesTest` pass.

Full suite, `mvn -o -q -Pdev-build -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api -am test` (backend): domain 238, application 1363, infrastructure 577 (132 skipped), api 1682 (229 skipped), 0 failures, 0 errors.

## Docs

Map `docs/architecture/maps/01-detection/01-rules.md`.

No other product's name or behaviour in code.
