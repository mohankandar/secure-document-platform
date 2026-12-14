# Report 0188: no over-redaction from the shared benchmark

Date: 2026-12-03
Branch: `feature/0188-no-over-redaction`, from `next` `02670c9b`.
Outcome: **DONE for items 1, 2, 4 and 5; item 3 not reproduced (open).** It goes into `next` under the slot; the slot line gives the pre-merge test.

## Plan check
In QUEUE-A at 15:44, with the causes at 16:02. Every page was replayed live before any change, by the Maven route (owner, 3 Dec), on `next` in a separate clean worktree, with the set's kinds (v6d: EIN, ITIN and passport off; real-v3: the tool's default).

| Item | Page | What the replay showed |
|---|---|---|
| 1 | v6d-28 `465463321580-01` (URLA) | The AI's SSN under "SSN (or ITIN)" on a 9xx value: covered as an SSN with ITIN off. |
| 2 | v6d-16 `582446342674-01` | A 9xx value held as an SSN (`STRONG_SHAPE_NO_LABEL`); in the benchmark, vision took it for a licence. |
| 3 | v6d-09 `733367657253-03`, v6d-16 `582446342674-02` | **Not reproduced.** The final check held nothing on either page; its vision proposal for a card on the member number was dropped (`OTHER_LABEL`). |
| 4 | v6d-19 `583332677453-03` (photo ID) | The card's field code "5DD" was read as "SDD", so the document discriminator went to a person as a licence (`LABEL_NOT_RECOGNISED`). |
| 5 | real-10 `610050686137` (credit application) | The held "routing number" is the **Driver License** number (it passes the ABA check) under "Driver License", already covered as a licence. The scorer counted it against the "Reference Number" control, which has no value. |

## Change
**Item 1 and 2: an ITIN is never an SSN** (owner 3 Dec 15:25; replaces task 0138, owner answer 3 of 30 Nov). A 9xx value is an ITIN whatever its label ("SSN", "SSN or ITIN", none), on every path, and follows only the ITIN switch:
- **Own-label rule** (`OwnLabelRule`): no SSN shape for a 9xx value; the ITIN shape takes any 9xx value (3-2-4 in the issued ranges is strong, as for an SSN); `issuable` excludes 9xx again; an SSN proposal on a 9xx value, or an ITIN proposal on another area, is no finding (`notThisKind`). New `kindOfValue`: a 9xx value proposed as an SSN, or as another ID kind and written 3-2-4, is an ITIN. New `decide(kind, evidence)`: an ITIN under the label of something else only is no finding.
- **Labels** (`KindLabels`): `ssn.addAll(itin)` removed, so an ITIN label is not an SSN label; an SSN label is an ITIN's own label (the ITIN shape takes only 9xx values). `OcrLabelBinding` binds ITIN too.
- **Rule readers:** `OwnLabelRuleReader.ssns` skips 9xx; `itins` reads every 9xx value, labelled or not. `LocalRuleBasedDetectionAdapter` emits kind ITIN for a 9xx value (under a business label alone: nothing). `ValueShapes`: no SSN shape for 9xx, its own ITIN shape.
- **AI:** a proposal is re-kinded by its value before the kind switch is applied.
- **Vision:** an item's kind comes first from the value in its box (`VisionFindings.typeOf`): 9xx is an ITIN (ITIN off: dropped), nine digits of another area in an SSN item are an SSN. An ITIN known by its value is no "kind unsure" stand-in.
- **Detection service:** after the merge, every finding on a 9xx value becomes an ITIN, or is dropped with ITIN off (`ninesAreItins`, log `NINE_HUNDREDS_ARE_ITINS`).
- **Final check:** the 0180 wide net holds a 9xx value only with ITIN on, as an ITIN, near an ITIN or SSN word.

**Item 4:** a card's field code 5 read as "S" counts as the code before DD, DOB, DLN, ISS and EXP only (`KindLabels.afterFieldCode`), so "SDD" is the DD rule-out label. No everyday word starting with "s" becomes a label.

**Item 5:** a hold for another kind (`OTHER_LABEL_CLAIMS`) is dropped where a finding of another kind covers the same place without a person, at or above the threshold (`notAnotherKindWhereCovered`, log `OTHER_KIND_HOLD_DROPPED`). The value stays covered.

**Not changed:** option B (30 Nov, an issued-range SSN under a business label goes to a person) and D3 (a strong shape under another label goes to a person). The task's rule would drop those; they are leak guards and no over-redaction here needs them changed. Asked in QUEUE-A at 16:02; the design chat answered at 16:20: **keep** both (zero leaks wins over Review cost); "never offered" stays for ITIN and for holds where the value is already covered as its label's kind, as built. Item 3 stays open as not reproduced; the final benchmark will show whether it comes back.

**Tests changed because they encoded task 0138** (now the owner's 15:25 rule):
- `Task0138ItinAsSsnRulesTest`: rewritten (9xx is an ITIN, never an SSN; under another label nothing; other areas are never ITINs).
- `OptInPatternDetectorTest`: `itinNearMisses`, `taxIdsAreNotSsnFindings`, `theNamedLabelsAndTheCheckDigits` (ITIN 912-00-1234 now found), `impossibleSsnRanges` (987-65-4320 no SSN), `itinOrSsnInEitherOrderIsAnItin` (an SSN label alone now makes an ITIN).
- API: `OptInPatternKindsDetectionTest.a9xxValueFollowsTheItinSwitchOnly` (was `a9xxValueIsCoveredLikeAnSsnWithItinOnOrOff`) and `.ssnOrItinOnOneBoxIsOneFindingAndItinWinsWhenBothAreOn` (SSN alone: no finding); `DeterministicContextPrecisionTest.clearlyLabeledSyntheticSsnIsProtectedEvenWhenNumberIsNonAssignable` (a non-assignable SSN is now 666-65-4321; 987-65-4321 is an ITIN); `TesseractOcrAdapterSpatialReadingOrderTest` (its sample SSN 987-65-4323 became 487-65-4323, the test is about reading order).
- `OwnLabelRuleEvaluateTest.itinLabelOwnForBoth`, `ScannedPages0131Test.a9xxValueIsAnItinNeverAnSsnOnTheVisionPath` (was `a9xxValueIsAnSsnOnTheVisionPath`), `ScannedPages0131Test.aKindTheEntityTurnedOffIsNeverCoveredAsTheKindItCantBeToldFrom` (an ITIN known by its value is no stand-in).

**New tests:** `Task0188NoOverRedactionTest` (8), `Task0180WideNetTest.task0188ANineHundredValueIsHeldAsAnItinOnlyWithItinOn`.

**Maps:** 01-rules, 03-orchestration, 04-ocr-vision, 05-redaction, DETECTION-MAP; REGISTER LV-232 is MOOT (0138 reversed by the owner); REDACTION_CATALOG's ITIN row.

## Proof
**Page replays.** Before: on `next`, live. After: this branch, on the AI and vision answers recorded in the before run. The photo ID was also replayed live, because recorded mode drops the vision model's own characters and label words and so cannot run 0184's lift (told to C, QUEUE-C).

| Page | Before | After |
|---|---|---|
| v6d-28 URLA | SSN 264-31-6552 covered; **ITIN 989-94-3506 covered as SSN** | SSN 264-31-6552 covered; the ITIN visible |
| v6d-16 `-01` | **ITIN 998-81-3811 held as SSN** (`STRONG_SHAPE_NO_LABEL`) | not a finding; every other finding unchanged |
| v6d-16 `-02` | DOB, SSN, score covered; final check held 0 | the same |
| v6d-09 `733367657253-03` | DOB, SSN, licence covered; final check held 0 | the same |
| v6d-19 photo ID (live) | licence covered (lifted); **DD 8837692946 to a person as a licence** | licence covered (lifted); DD dropped |
| real-10 credit application | licence covered and **also held as a routing number** | licence covered; no routing hold |

No value to cover was lost on any page.

**Tests:**
- Application: 689 passed, 0 failed before the new tests were added. The 8 new tests and the changed classes (`Task0188*`, `Task0180WideNetTest`, `OwnLabelRule*`, `ScannedPages0131Test`, `VisionFindings*`): 94 run, 0 failed.
- Infrastructure: 353 run, 0 failed, 107 skipped (as before).
- API (no PostgreSQL, so its database tests skip): 1215 run, 4 failed, all four encoding task 0138, changed as listed above; the three classes again: 30 run, 0 failed. The full run with a throwaway PostgreSQL is the pre-merge (slot line).

No other product's name or behaviour in code.

## Pre-merge
On `a2038040` (this branch with origin/next `660bef7d` merged in: 0186, 0189, 0191; no conflicts): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0188m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 716, scan bridge 149, infrastructure 353 / 2 skipped, API 1230 / 8 skipped, 0 failed. Infrastructure is one below `next` (354) because the rewritten `Task0138ItinAsSsnRulesTest` has 5 tests where it had 6 (its "an ITIN label is the value's SSN label" is now part of `labelled9xxIsAnItinNeverAnSsn`). No frontend or schema change.
