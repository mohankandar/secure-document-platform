# Round 11: the merge into `next`

Date: 2026-12-09. Queue B. Not from a task file. The owner gave the word in B's session: "Merge 0284, 0285, 0291, 0293, 0294 and 0297 into next with the usual proof round, after the data-dictionary run for 0294." Later the same morning the owner added 0300 ("and 0300"). 0300 goes in as a second merge with its own proof (below), so these six did not wait for it.

Outcome: **done for the six**. The merge was made on `merge/round11`. After the proof below, `next` moves to it with a merge commit (no force).

## What went in

| Task | Branch | Commit |
|---|---|---|
| 0284 (rolling patch and roll back: contract label, expand-only schema step, check-app, rolling-patch script) | `feature/0284-rolling-patch` | `30a8f8bd` |
| 0285 (one-machine cluster install kit, stage 1) | `feature/0285-one-machine-cluster` | `76149ad1` |
| 0291 (machine-readable zone check, ICAO 9303 TD1/TD2/TD3, switch default off; the NATIONAL_ID_NUMBER kind) | `feature/0291-mrz-check` | `51127edc` |
| 0293 (watched folder trigger file set per entity folder: JSON, XML, marker; migration 108) | `feature/0293-trigger-file-mapping` | `ce363a06` |
| 0294 (redaction record per delivered document; migration 109; its data dictionary run by the owner) | `feature/0294-redaction-record` | `0a2add40`, then `443665d9` |
| 0297 (wait and retry when the text reader is too busy; one-click retry of LV-PRC-012 cases) | `feature/0297-reading-busy-retry` | `74daf52d` |

It was based on `next` `89c941ce`.

**Conflicts, all in shared lists, resolved by keeping both sides:**
- `package.json` `test:vocabulary`: both `triggerMappingRules` (0293) and `redactionRecordRules` (0294).
- `AppendixDetailAllowListTest`: 98 (0293, 0294 and 0297 together).
- `LvErrorCodeRegistryTest` and `lvCodes.test.ts`: 169.
- `docs/work/lv-error-codes.md`: PRC 12, 149 codes, "LV-PRC-012 by task 0297".
- `DATA-DICTIONARY`: taken from ours, then regenerated on the branch (`24ed53bc`, 128 tables, every comment present).

The maps check (`check-refs.py`) found 0 broken references.

## Proof (on `merge/round11` `24ed53bc`)

- **Backend:** `mvn -B -Pdev-build clean verify` passed with 0 failed: domain 212, application 1173, scan bridge 149, infrastructure 440, API 1419.
- **Postgres tests** (throwaway container, removed after): 105 + 193, 0 failed.
- **Data dictionary:** `scripts/Update-LexaVault-DataDictionary.ps1` regenerated it with 128 tables; every table and column has its comment.
- **Frontend** (`npm ci`, then each suite with `LV_E2E_PORT_BASE=15275`): 0 failed in every suite.

  | Suite | Tests |
  |---|---|
  | auth | 19 |
  | vocabulary | 332 |
  | ui-framework | 8 |
  | oidc-signin | 268 |
  | tablet | 110 |
  | a11y | 532 |

- **Proof round:** `owner-run.mjs --sets v6d,v6,v6e --reading python --fresh-db`, round `20261209-134140`.

  | Set | Leaks | Must-not covered | Values missed | Review (cases) |
  |---|---|---|---|---|
  | v6d | 0 | 0 of 440 | 0 of 207 | 1 of 30 |
  | v6 | 0 | 0 of 443 | 0 of 211 | 2 of 30 |
  | v6e | 0 | 0 of 449 | 0 of 198 | 2 of 30 |

  As proposed: 0 leaks and 0 must-not values covered on all three sets. No case stopped. Review is 5 of 90, the same as the 0286 merge.
- **Leak traps:** `run-leak-traps.mjs` gave `LEAK_TRAPS held=14 of 14 kept=0 failed=0`.

## 0300

The owner added 0300 (turned text read as words, on by default) at 09:27. It merges onto this branch with two map line-reference conflicts only (`merge/round11-0300` `655e5a7d`); its backend verify passed with 0 failed (domain 212, application 1173, scan bridge 149, infrastructure 457, API 1419). It changes no frontend file. Its proof round runs on the Lambda GPU and its 14 + 15 traps on the laptop; it goes into `next` as a second merge when those pass, with its own lines added here.

No other product's name or behaviour in code.
