# D-052 follow-up report: made-up sample numbers (D's values 6, 7 and 12)

Design chat 00:01 (owner's synthetic-only and defect rules). Branch `fix/B-D052-made-up-sample-ids` from next. No history
change; no old value is repeated here, in the commit message or in the queue.

## Changed

| File | What | Count |
|---|---|---|
| `frontend/securedoc-ui/e2e-a11y/screens0132.spec.ts` | sample case IDs and member numbers (value 12 among them) | 11 |
| `frontend/securedoc-ui/src/studio/caseColumns.test.ts` | the same sample case IDs and member numbers | 4 |
| `docs/api/EXTERNAL_INGESTION_V1.md` | the sample contract number (value 6) | 1 |
| `backend/securedoc-application/src/test/java/.../casefields/CaseFieldServiceTest.java` | the contract and member numbers (values 6 and 7) and the refused variants beside them | 10 |

Every number was replaced by a plainly made-up one (runs of zeros, then a repeating pattern) of the same length, with
its leading zero kept or not as before, the same value getting the same stand-in, and no stand-in inside another. The
numbers were found and replaced by hash, never printed. A check by hash finds 0 old values left in the four files.

All case IDs and member numbers in the two frontend files were replaced, not only value 12, so no other sample there
can be a real one.

## Proof (before = the files on next, after = this branch)

| Run | Before | After |
|---|---|---|
| `node --experimental-strip-types --test src/studio/caseColumns.test.ts` | 6 pass, 0 fail | 6 pass, 0 fail |
| `LV_E2E_PORT_BASE=15275 npx playwright test --config playwright.a11y.config.ts e2e-a11y/screens0132.spec.ts` | 34 passed | 34 passed |
| `mvn -B -q -Pdev-build -pl securedoc-application -am test -Dtest=CaseFieldServiceTest` | 13 run, 0 failed | 13 run, 0 failed |

`bash scripts/ci/check-product-names.sh`: clean. No map names these values.

## For D's sweep (paths only)

One of the frontend case IDs (not one with a leading zero) is also in 12 tracked run results under
`test-tools/owner-run/results/` (39 tracked files there). They are run outputs, not tests; they are left for D's plan.

No other product's name or behaviour in code.
