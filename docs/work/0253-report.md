# Report 0253: 0252 applies only to the "nowhere" test (P-C3, v6d-23)

Date: 2026-12-06
Branch: `feature/0253-scoreless-only-nowhere`, from `9b73b3b8` (B's final tip `462977a5` + the 0252 docs commit). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight). Proposed to the design chat in QUEUE-C 07:19 (P-C3); design chat 07:40: P-C3 yes.
Source: B's final run on `462977a5` (v6d-23 `03-credit-auth` p1 held before keeping); C's live replay of that page, 6 Dec 07:16 (CPU reading service 8775, slot from B 07:14).

## Cause (0252, mine)
- The final check's model gave a CREDIT_SCORE item labelled "Model" with characters "FICO #", boxed at the right of the score row. OCR's "FICO" and "#" stand just right of the box's centre line, so the box holds no OCR word.
- Before 0252, `VisionFindings.decideModelBox` → `noScoreEither` dropped it: no score in the box's words nor in the model's characters.
- 0252 erased characters without a three-digit run before every decision, so `noScoreEither` could not drop it; `decided` found no word in the box → `CHARACTERS_UNSURE` → held.

## Change (holds less than the tip: full proof needed)
- `SecondCheck.readItems` uses the model's characters again for every decision. 0252's rule moved into `SecondCheck.nowhereOn`: a credit-score item whose characters hold no three-digit run is never "nowhere". v6e-20 (0252's case) stays cleared; v6d-23 is back to its pre-0252 behaviour.

## Tests
- `Task0253ScorelessOnlyNowhereTest` (3): v6d-23's item ("FICO 8", label "Model", OCR's words beside the box) → no hold; characters with a possible score on the same empty box → still held; no characters at all → still held. **Red on 0252's code** (`SecondCheck.java` from `9b73b3b8`, run, put back): 1 failed (`v6d23FicoEightBesideTheBoxIsNoHold`: held SCORE `CHARACTERS_UNSURE`, as in the replay); the other two green both ways.
- While writing the test: the first page had no standalone possible score ("604." is not one), so `scoreIn` let every item go and the two "still held" tests failed; a temporary print before each `break placed` showed line 489. The page was changed ("604"); no code change. The print was removed (file restored from a copy).
- Unchanged and green: `Task0252ScorelessCharactersTest` 4, `Task0249PlaceholderLoopTest` 12, `Task0196FinalCheckVisionTest` 4, `Task0205FinalCheckTest` 17, `Task0210PageCheckCauseTest` 6, `Task0242OwnCoverReadTest` 3, `Task0217FinalCheckCvvTest` 5, `FinalPatternCheckVisionTest` 8, and the 0225/0228/0246 final-check tests.
- Full module run (`mvn -o -B -Pdev-build test -pl securedoc-api -am`, below-normal priority): domain 176, application 1055, infrastructure 393 (107 skipped: database tests without a Postgres), API 1266 (168 skipped), 0 failed.

**Maps:** `01-detection/05-redaction.md` (0252 line), `REGISTER.md` LV-313. `python docs/architecture/maps/check-refs.py .`: 0 broken.

v6e-20 still cleared: `Task0252ScorelessCharactersTest.v6e20ScorelessCharactersOnTheCoverAreNoHold`, green on the change.

**Still needed before it counts:** the full proof (v6d + v6 + v6e, python reading, 0 leaks, 14/14 traps) on a tip with it.

No other product's name or behaviour in code.
