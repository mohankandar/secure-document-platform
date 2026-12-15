# 0394 report: a cover's glyph margin stops at the next row's words (pkg/DOB-1, item 3)

**Task.** Design chat 13 Dec 22:57 (2): ts1w-39's Oregon DD under the date of birth's cover is a real wrong cover (the scorer's line, a tenth of the area, stays). Add it to pkg/DOB-1 as a new item: cause from the trace, general fix, own switch. Number 0394 taken by A (unused in the queue); the design chat may renumber.

**Cause (trace, b1 rounds 212813 to 000103).**
- OCR's word box for the date of birth is 0.0235 tall, but the card's rows stand only 0.0226 apart.
- The finding's box adds a 0.002 glyph margin all round (`FindingLocationMapper.resolveBoundingBox`).
- The delivered cover lay over 14 % of the document discriminator's key box on the next row: over the scorer's tenth, in 3 of 4 scorecards.

**Fix, behind `securedoc.detection.cover-margin-trim.enabled` (default off).**
- `FindingLocationMapper.marginCut`: the cover's top and bottom edges stop at a word of another row. Such a word is no part of the value, lies across the value's width, and has its middle above or below the value's own words.
- The edges never move inside the value's own word boxes, so the value stays covered whole.
- Left and right keep their margin.
- Wiring: `DetectionSettings.COVER_MARGIN_TRIM`, `AssistantConfig` → `SensitiveDataDetectionService.withCoverMarginTrim`, startup `coverMarginTrim`.

**PoC** (`queue/docs/0394-poc/p_trim.py`), every text cover in the 6 traced rounds:
- 94 of 890 covers trimmed;
- must-not values covered by the scorer's rule: 10 fewer (ts1w-39's Oregon DD and a must-not value on its ID payment page, each in 5 rounds), 0 newly covered;
- true values: 0 with less of their area covered.

**Pixel check (C's 23:15 point 1).** The word-box count above can't show a leak by construction: the 0.002 margin exists because glyphs reach past their word box. So the 94 trimmed covers were also checked on pixels (`queue/docs/0394-poc/p_list.py` lists them, `Pixels.java` checks them):
- each page drawn at 300 dpi from its test PDF;
- every dark pixel in the strip the trim gives back (across the cover's width) followed through its dark neighbours;
- a shape that reaches inside the trimmed cover is a glyph the trim would cut.
- Result: **0 of 94 covers cut, 0 pixels.**
- Control: the same covers trimmed a further 0.003 into the value: 12 cut (1866 pixels; card number 6, DOB 6). The check sees a cut when there is one.

**What the switch touches (C's point 2).** It acts on every text cover, not only dates of birth. The 94 trimmed covers by kind: DATE_OF_BIRTH 43, CREDIT_CARD_NUMBER 18, DRIVERS_LICENSE_NUMBER 17, CVV 6, PASSPORT_NUMBER 5, SSN 5.

**C's point 3.** `Task0394CoverMarginTrimTest` already resets the static switch in `@AfterEach`. No other test sets it.

**Tests.** `Task0394CoverMarginTrimTest` (3), the Oregon page's OCR words:
- off: the DOB cover over a tenth of the DD key box (as in the rounds); on: under a tenth, the DOB's own word box covered whole, left and right unchanged;
- a value with no word above or below keeps its margin;
- the edge never moves inside the value's own word box.
- `TaskC3DetectionSettingsTest`: 17 settings, `coverMarginTrim`.

**Commands** (single classes; the overnight 60 runs):
- `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=Task0394*,TaskC3DetectionSettingsTest,*FindingLocationMapper*,Task0377*,Task0378*" -Dsurefire.failIfNoSpecifiedTests=false`: Task0394 3, TaskC3 2, Task0377 3 + 2, Task0378 2: 0 failures.
- Full build: after the overnight.
- `check-refs.py`: 0 broken.

**Bar (B, with pkg/DOB-1, not before Wednesday):** ts1w-39's DD not covered; every true value covered as before; 0 new leaks or wrong covers.

**Map.** `01-detection/03-orchestration.md` step 10. REGISTER LV-334. Trial-switches row.

No other product's name or behaviour in code.
