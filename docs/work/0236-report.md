# Report 0236: Review holds the rules can settle (passport date of birth, "SS.N.")

Date: 2026-12-06
Branch: `feature/0236-review-causes`, stacked on `feature/0235-v6e-fixes` `edd695bf`. Not merged (overnight mandate: nothing into `next` tonight).
Asked by: the overnight mandate (design chat 23:20, owner 23:17: Review ≤5%) and A's Review-causes list (QUEUE-A 00:05), causes 1 and part of 5.

## What changed
1. **A passport's printed date of birth under a misread caption** (v6d-08, v6d-14, v6d-24).
   - Cause, from replays with the AI off: Find's OCR read the caption "Date of birth" as "Date ofl birth". The rule found no own label, "Sex" below counted as another label, and the printed date was dropped. The final check read the delivered file's exact text, found the label and held the date `LEFT_READABLE`. On v6d-24 the MRZ line was read as 43 characters, so its date of birth went to a person as well (`CHARACTERS_UNSURE`).
   - The near-miss rule (0229 a) does not take it: words of three letters or fewer must match exactly.
   - Fix, `OwnLabelRuleReader.mrzLine`: when the MRZ's date of birth passes its check digit, a printed date on the page that is exactly that date is that date of birth. It is covered with own label "MRZ", unless a date of birth is already found there. It also meets 0179's agreement, so the MRZ date of a line not read as 44 characters is covered on its word share.
   - Unchanged: a printed date a day off, an MRZ date whose check digit fails, the expiry date.
2. **An SSN labelled "(SS.N.)" after it** (v6e-10).
   - Cause: the rule knew "S.S.N." and "SSN", not "SS.N.", so the SSN went to a person (`STRONG_SHAPE_NO_LABEL`).
   - Fix, `KindLabels.matches`: a label word's full stops, wherever they stand, do not change it. Other letters with full stops ("S.N.") are still no label.

4. **The reading fallback's cause** (B 6 Dec 01:04: one fallback logged `cause=IOException/IOException`, which tells nothing).
   - `ReadingServiceClient` adds the message (of the inner exception when it has one) after a `:`, made safe (`safeMessage`): every digit `#`, any mark but `. / : -` as `_`, at most 80 characters. No number (a value, a port) can reach the log.
   - Test: `Task0236SafeMessageTest` (3); `Task0218ReadingServiceTest` 11 still pass.

(1) to (3) cover more; none holds or covers less. (4) only changes a log line.

3. **A strong SSN under a caption OCR misread** (v6e-21's W-2; design chat 6 Dec 00:17: OK, narrowly).
   - Cause: OCR read box a's caption "a Employee's social security number" as "a Employee'ssocials security number", so the strong SSN went to a person (`STRONG_SHAPE_NO_LABEL`).
   - Fix, `OwnLabelRule.ssnCaptionNearMiss` (called from `nearMiss`): a **strong** SSN shape (dashed 3-2-4, issuable) with no own label is covered when the words before it on its row, or the cell of the line directly above, have letters that, joined, end with "social security number" within one letter added, missing or changed.
   - Near miss **plus** strong shape; 0229's "never covered on a near miss alone" stands. Still a person: undashed, not issuable, two letters off, "social security office", a caption further away.

**Not explained yet:** v6-14's MRZ date (`CHARACTERS_UNSURE`, caption read exactly). A test with the same layout agrees and covers, so the real page differs somewhere.

**Maps:** `01-detection/01-rules.md` (MRZ (E7) and label phrases); REGISTER **LV-301**.

## Tests
- New:
  - `Task0236MrzDateAgreesTest` (infrastructure, 4): misread caption covered; 43-character line settled; exact caption gives one finding; a day off or a failed check digit as before.
  - `Task0236LabelFullStopsTest` (application, 3).
  - `Task0236SsnCaptionNearMissTest` (application, 6).
- **Red side** (main code as on 0235): `Task0236LabelFullStopsTest` 1 of 3 failed; `Task0236MrzDateAgreesTest` 2 of 4 failed (the other two are guards that pass both ways); `Task0236SsnCaptionNearMissTest` 2 of 6 failed (the 4 person-guards pass both ways). Restored.
- Along the way, for (3): my first test value was on the never-valid list (not a strong shape), and my matcher took the filler "number" off the caption before matching. Both corrected; the matcher now compares the words as read.

## Commands run (in `C:\dev\lexavault\lv-a-0236\backend`, below-normal priority)
- `mvn -o -B -Pdev-build -pl securedoc-infrastructure -am test -Dtest=Task0236*,Task0179*,Task0169*,Task0189*,OwnLabelRule*,KindLabels*,Task0229*,Task0168* -Dsurefire.failIfNoSpecifiedTests=false`: application 83 run, infrastructure 21 run, 0 failed.
  - Before that, 2 failures in my own test: the expected label words lacked the trailing full stop, and "(S.N.)" was dropped (another label above), not held. The test now asserts only "not covered" there.
- The same with `-Dtest=Task0236*` and the main files as on 0235: the red side above.
- Wider runs, `-Dtest=*`, no test database (the Postgres tests skip):
  - `-pl securedoc-infrastructure -am`: domain 176, application 958, infrastructure 376 (109 skipped), 0 failed;
  - `-pl securedoc-api -am`: API 1266 (171 skipped), 0 failed.
  - After (3), `-pl securedoc-api -am`: domain 176, application 964, infrastructure 376 (109 skipped), API 1266 (171 skipped), 0 failed.
  - No `clean verify` with Postgres on this branch yet. 0235 below it had one (BUILD SUCCESS); 0236 changes only the rule reader and the label words.

## Replays (AI off, python reading, all kinds on; `PageReplayTool`)
| Page | On `next` | On 0236 |
|---|---|---|
| v6d-08 p1 passport | final check held the date of birth (LEFT_READABLE) | held 0; printed and MRZ dates covered |
| v6d-14 p1 passport | the same | held 0 |
| v6d-24 p1 passport | LEFT_READABLE + MRZ date CHARACTERS_UNSURE | held 0; MRZ date covered (agreement) |
| v6e-10 p1 | SSN STRONG_SHAPE_NO_LABEL | SSN covered, "SS.N." |
| v6e-19 p1 | SSN OTHER_LABEL_CLAIMS ("Phone" below) | SSN covered, "SS.N." on the row above |

- v6e-19 has the same "SS.N." caption, so it is settled by (2) too.
- The passports' MRZ **passport number** is still CHARACTERS_UNSURE on a line not read as 44 characters, as 0179 left it. The replay has every kind on; in B's run passports were off on these entities, so it is no Review row there.
- First attempts at v6e-19 and v6d-24 fell back to standard reading. The docTR service was being restarted (`HTTP_503_ENGINE_NOT_READY`, then `CONNECT_FAILED cause=ConnectException`), so I reran both once it was up.

## Checks
- No schema change, no new dependency.
- No other product's name or behaviour in code.
