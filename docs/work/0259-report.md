# Report 0259: the trained labeller in shadow mode

Date: 2026-12-06
Branch: `feature/0259-labeller-shadow`, from `feature/0256-labeller-train` `29cb6437`. Not merged (the owner merges). Not in tonight's tip (design chat 15:07).
Asked by: design chat 6 Dec 15:07 ("shadow mode (step 4) yes, as a separate branch: the labeller runs beside the rules, logs counts only, changes nothing, internal switch default off"); `docs/architecture/TRAINED-LABELLER.md` section 7.

## What changed
- **Reading service: `POST /v1/label`** (only when started with `--labeller MODEL_DIR`; off by default: 404 `LABELLER_OFF`).
  - A page's words go in: text, box as fractions of the page, confidence. One tag and its probability per word come out, in the words' order, with the model's version.
  - A request that isn't a list of words as the contract says is 400 `BAD_REQUEST`; more than 2 MB is 413.
  - The model code moved from the trainer to `reading-service/labeller_model.py`, so the trainer and the service share it. The trainer's results are unchanged (its 34 tests pass).
  - A model folder that is missing a file or doesn't load stops the service's start.
  - Packages: `reading-service/requirements-labeller.txt` (transformers, safetensors; approved by the owner on 6 Dec 08:57).
- **LexaVault: the switch `securedoc.labeller.engine`.**
  - OFF is the default: nothing is built and nothing is asked.
  - SHADOW, with `securedoc.labeller.url`: after the rules' findings of each batch (or of a whole-document search), `LabellerShadow` sends each page's words to the labeller and compares its values with the findings on that page.
  - Another value, or SHADOW with no URL, stops the start (fail closed). It is ours, never a customer's setting: no column, no screen, no schema change.
- **It logs counts only and changes nothing.** One line per document:
  `LABELLER_SHADOW document= pages= skipped= agree= kindDiffers= labellerOnly= rulesOnly= lookAlikeOverFinding= labeller=<version> ms=`

  | Count | What it means |
  |---|---|
  | `agree` | A finding of the same kind overlaps the labeller's value. |
  | `kindDiffers` | Findings overlap the value, but none of the same kind. |
  | `labellerOnly` | No finding overlaps the value. |
  | `rulesOnly` | A finding of a kind the labeller knows, with no labeller value over it. |
  | `lookAlikeOverFinding` | The labeller says look-alike (never to be covered), and a finding covers it. |
  | `skipped` | A page without word boxes, or one too big for the labeller. |

  - No page text, value or word is logged.
  - Any failure logs `LABELLER_FALLBACK document= reason=<code>`. Nothing is thrown, and detection goes on as without it.
- **Cost when on:** about 1 s a page on the CPU, added to the Find step. That is why it is off by default.
- **Model for shadow mode (proposal):** training 3 (`555b01973f35`, the column label feature). It is about even with training 2 on the held-out set (A 15:23), and better on SSN, PIN and account, the most common values. Training 2 is kept in `labeller-work2` if you prefer it.

## Tests
- `Task0259LabellerShadowTest` (application, 8):
  - the five counts on one page;
  - a value only the labeller finds, and no page word in any log line;
  - B-/I- spans;
  - a page without boxes is skipped and not sent;
  - the labeller unavailable, a wrong answer and a runtime failure each fall back, logged, nothing thrown;
  - the words sent;
  - the switch (OFF default, SHADOW, other values refuse).
- `Task0259LabellerClientTest` (infrastructure, 4): one label per word; refuses a short answer, an unknown tag, p over 1, non-JSON, another contract, 404 `LABELLER_OFF`, and a 400 with text (only the code is kept); no service is `CONNECT_FAILED`; no address refuses.
- `Task0259LabellerSettingTest` (API, 4): OFF by default and logged; SHADOW with its URL; SHADOW without a URL, or another value, stops the start; the bean's joined setting.
- `test_reading_service.LabelTest` (4, in the Python commit): off is 404, labels in order, bad requests are 400, health names the labeller.
- These are new classes, so the tests cannot run on the old code. The proof that nothing changes is the full backend run, which passed with the switch OFF.

## Commands run
- From `reading-service`: `python test_reading_service.py`: 20 tests OK. `python test_doctr_engine.py`: OK (3 skipped, opt-in models).
- From `test-tools/labeller-train`: `python -I test_labeller_train.py`: 34 OK.
- Live, on A's own CPU service (port 8785, `--labeller` training 3, made-up words only):
  - an earlier 162-word made-up page had 162 of 162 tags right, in 0.29 s;
  - the answer shape the Java client checks (contract 1, version `555b01973f35`, tags `B-SSN-LABEL`, `B-SSN-VALUE`).
- From the scratchpad, below-normal priority (`lowtest.cmd`: `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter>`):
  - `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=Task0259*,Task0218ReadingSettingTest`: 15 run, 0 failed (before the last setting test was added).
  - `MODS=securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*` (final code, switch OFF): domain 176, application 1069, infrastructure 399 (109 DB skipped), API 1276 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0259`: 7055 references, 0 broken.
- The hook adds no line before the end of `SensitiveDataDetectionService` and one line in `ApplicationServiceConfig`'s detection bean (`Cfg:1010`), so the maps' line references there hold.

**Switch, by the owner's standing rule of 6 Dec 19:17:**
- `securedoc.labeller.engine`: OFF (default) or SHADOW. It is internal, never a customer setting.
- It is named at start-up in `STARTUP_SETTINGS … reading=<engine> labeller=<OFF|SHADOW>` (added afterwards, with the reading switch beside it), and in its own `LABELLER_ENGINE` line.
- It is tested in both positions: `Task0259LabellerSettingTest` and `OperationsLogLinesTest.theSettingsLineNamesTheTechniqueSwitches`.
- The existing path (the rules alone) is unchanged and stays the default.
- From the scratchpad, `MODS=securedoc-api TESTS=OperationsLogLinesTest,Task0259*`: application 8, infrastructure 4, API 9, 0 failed.

**Maps:**
- `11-operations.md` (the settings line);
- `01-detection/03-orchestration.md` (settings table: the switch and the shadow);
- `01-detection/04-ocr-vision.md` (`/v1/label` and the client);
- `14-build-ci-tools.md` (the trainer's model code is shared);
- the contract `READING-SERVICE-CONTRACT.md`;
- the install guide `READING-SERVICE.md` section 6.

**No REGISTER entry:** this is not a defect.

No other product's name or behaviour in code.

## Per-kind breakdown (design chat 7 Dec 03:20)
- **What:** the `LABELLER_SHADOW` line now ends with `byKind=SSN:1/0/2,DOB:0/1/0,…` (agree/labellerOnly/rulesOnly, per labeller kind) before `labeller=`.
  - Kind names and counts only, in name order; only kinds with a count; `byKind=-` when none.
  - A rules-only finding is counted under the labeller's name for its kind.
  - Kind differs and look-alikes stay totals only.
  - Totals unchanged. Shadow only, behind the same switch; no finding changes.
- **Tests:** `Task0259LabellerShadowTest`:
  - `counts` now also checks the per-kind map and the line;
  - new `perKindOverPages`: two pages add up under kind names, the per-kind sums equal the totals, and none gives `-`.
- **A test changed on purpose:** `labellerOnlyAndNoPageText` checked that no page word reaches the log. The page's label word "SSN" is also a kind name, which is now logged by design. The check skips the labeller's own kind names; every other word is still checked.
- **Command:** from the scratchpad, `MODS=securedoc-application TESTS='Task0259*,OperationsLogLinesTest'` (`mvn -o -B -Pdev-build -pl securedoc-application -am test`): `Task0259LabellerShadowTest` 9 run, **0 failed**. The first run failed only on the "SSN" check above.
- **check-refs:** 7056 references, 0 broken. Map: `01-detection/03-orchestration.md` (the line and the new references).

No other product's name or behaviour in code.

### Per-kind rerun (7 Dec 05:50-06:45)
`queue/docs/check-0259-kinds.sh`, folder `queue/docs/check-0259-kinds-20261207-0550`.
- **Set-up:** next `1a03eca6` + 0259 with the breakdown (`cc3a34c2`); v6d + v6 + v6e, Python reading (docTR, CPU), `--fresh-db`; labeller training 3 (`555b01973f35`) in SHADOW on the CPU.
- **Shadow:** 313 documents, 0 skipped, 0 fallbacks. Agree 554, kind differs 11, labeller only 665, rules only 52, look-alike over a finding 36 (as the first run: 553 / 12 / 665 / 52 / 36).

| Kind | Agree | Labeller only | Rules only |
|---|---|---|---|
| ACCOUNT | 83 | 23 | 8 |
| CARD | 16 | 52 | 1 |
| CVV | 17 | 206 | 0 |
| DL | 61 | 50 | 8 |
| DOB | 172 | 37 | 14 |
| EIN | 0 | 58 | 0 |
| ITIN | 0 | 10 | 0 |
| PASSPORT | 0 | 17 | 0 |
| PIN | 0 | 60 | 0 |
| ROUTING | 34 | 38 | 19 |
| SCORE | 17 | 48 | 0 |
| SSN | 154 | 66 | 2 |

- **Reading the table:**
  - "Labeller only" is mostly CVV (206), PIN, EIN, ITIN and PASSPORT. The rules find none of PIN, EIN, ITIN or PASSPORT on these sets, which carry none of those values to cover. So these are most likely the labeller's over-tagging, not misses.
  - "Rules only" is mostly ROUTING (19), DOB (14), ACCOUNT and DL (8 each).
- **Product (the shadow changes nothing):** leaks 1 / 1, over-redaction 0 / 0, Review 3 of 90, 3894 s (first shadow run 4028 s).
  - **The leak:** v6e-20, the auto-ric file, page 1, DRIVERS_LICENSE_NUMBER, no finding there.
  - In the first shadow run, the AI alone (`ai:qwen3.5:9b`) found it. This time it did not, and no rule covers it: the AI varies from run to run.
  - The labeller tagged a DL value on that document (`DL:0/1/0`), the only kind the rules missed there. The count alone cannot show it is the same place.
  - Report `test-tools/owner-run/results/benchmark-20261207-114530.md` (in `lv-a-0259`).
