# Report 0129: adminIntegrations.spec.ts:190 waits for the saved result

Date: 2026-11-29
Branch: `feature/0129-integrations-spec-wait`, from `origin/next` `2d665d1` (after ROUND 3 DONE). Round 4.
Outcome: **DONE** (test only, no product change).

## The fault
The test "0021: Tenant IT sets the level every file from the watched folder gets" (line 190) timed out at 1 min once during 0115's `test:standalone` run. It was not slowness alone. The cause was a race between the test and the screen:
- After "Save times", the test waited with `expect.poll` until the **mock had received** the PUT. The screen had not yet had its answer.
- The test then switched Migration (Bulk) off, which opens the "End migration?" dialog.
- The late answer to "Save times" then ran `SourceBulk.run()`, which closes any open dialog (`setEnding(false)`).
- `click()` on "End migration" has no timeout of its own, so it waited for the button until the 60 s test timeout.

**Shown, not guessed:** with the mock's answer to "Save times" delayed by 2 s (a temporary copy of the spec, removed), the old test failed exactly so: "locator.click: Test timeout of 60000ms exceeded … waiting for getByRole('button', { name: 'End migration' }) … element is not enabled … element was detached from the DOM".

## The fix (test only)
In `frontend/securedoc-ui/e2e-oidc/adminIntegrations.spec.ts`, the test now waits for what the screen shows after each answer:
- after the reload: the Migration switch is there and off before it is clicked;
- after switching on: the progress line and the "This source is a migration now" message;
- after "Save times": the "The migration times are saved." message, and the Save times button gone (both appear only after the answer), before the switch is clicked again;
- before "End migration": the button is enabled; after it: the dialog is gone.
These waits have the normal 15 s limit, so a fault now fails at the step that is wrong instead of hanging until the test timeout. The screen (`SourceBulk.tsx`) is unchanged: it behaves correctly for a person, who sees the saved message before going on.

## Proof
Commands (from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`): `npx playwright test --config playwright.oidc-signin.config.ts e2e-oidc/adminIntegrations.spec.ts:190 --repeat-each N`. The machine was made busy with a script that keeps 48 CPU threads running (CPU at 100%, checked).

| Run | Result |
|---|---|
| Before the fix: 10 idle, 15 and 6 under load | 31 of 31 pass (2.2 to 47.6 s a run): does not show the fault by itself |
| Before the fix, "Save times" answered 2 s late | **fails**: 60 s timeout on the "End migration" click (as in 0115) |
| After the fix, every bulk save answered 2 s late | 3 of 3 pass |
| After the fix: 8 idle | 8 of 8 pass (2.4 to 3.7 s) |
| After the fix: 8, CPU at 100% for the first runs | 8 of 8 pass (25.7, 13.2, 13.5, 4.2, 2.4, 2.5, 2.5, 9.5 s) |
| After the fix: 5, CPU at 100% | 5 of 5 pass (22.5, 12.4, 15.0, 11.6, 3.9 s) |
| The whole spec file once | 13 of 13 pass (27.6 s) |

**21 runs of the fixed test in a row, all green**, 7 of them clearly on a busy machine (11 to 26 s a run against 2.5 s idle).

## Note
Under very heavy load (64 busy threads) the old test took up to 47.6 s of its 60 s. The fix removes the hang; the test is still the longest in the file. If it ever comes near 60 s again, splitting its 0079 and 0073 parts into their own tests is the next step (not done: not needed for the proof).

No other product's name or behaviour in code.
