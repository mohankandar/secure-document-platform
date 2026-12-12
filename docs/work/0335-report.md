# 0335: the Review key race (report)

Asked by the design chat, 12 Dec 04:05: B found `e2e-a11y/shortcuts.spec.ts:41` failing on round 15 and on `next`, and on a quiet machine too (B, 03:57). C owns the 0258 review screen. Branch `feature/0335-review-key-race`, from `next` `227f46b2`. It merges only after the owner's yes.

## The cause: the test, not the screen

C's first reading (QUEUE-C, 00:2x) was a dropped key while the queue loads again. **That was wrong.** A temporary log in `decide()` (removed) showed what happens in a failing run:

- `v` → `decide keep selected f1 busy false`: the decision starts.
- `r` → `decide redact selected f1 busy true`: the first decision is **still being saved**, and the current finding is **still f1**.

The test had waited for `decisionPanel(page).toContainText('••••7741')` before pressing `r`. Since 0258 (U2), the decision panel lists every finding of the page ("On this page"), so the panel always holds `••••7741`. That wait passed at once and proved nothing. In the failing runs `r` came before the screen moved on. Dropping a key while a decision is saving is correct: it can never decide the same finding twice.

A fix in the screen (the queue loaded again in the background) was tried and did not help (2 of 8 still failed). It is not part of this change. **The Review screen is unchanged.**

## What changed

- `e2e-a11y/shortcuts.spec.ts`: a helper `nowIs(page, lastFour)` waits for the panel's row "... ••••nnnn now", the current finding. All eight waits that used `toContainText('••••nnnn')` on the decision panel now use it. Six of them checked that a key moved to, or stayed on, a finding, and could never fail.
- Map `13a-frontend-cases.md` (Review keys): states that a key during a save does nothing, and names the test's `nowIs`.

Other suites use `toContainText('••••0193')` only to wait for Review to open (`proof`, `screens`, `states0089`, `tablet`), where any value would do. Not changed.

## Proof

- **Before**, on `next`'s test: `npx playwright test --config playwright.a11y.config.ts -g "the keys work straight away" --repeat-each 3` (queue C ports, `LV_E2E_PORT_BASE=15375`) failed most runs. With the temporary log, 5 of 8 failed, each with `r` arriving while `busy` was true.
- **After:** `npx playwright test --config playwright.a11y.config.ts e2e-a11y/shortcuts.spec.ts --repeat-each 4`: **136 passed, 0 failed**.
- `LV_E2E_PORT_BASE=15375 npm run test:standalone` (12 Dec, about 04:05 to 04:50): auth 19, vocabulary 366, ui-framework 8, oidc-signin 278, tablet 110, **a11y 532 passed, 0 failed**. Round 15's run had a11y 531 passed and 1 failed, the test fixed here.

- **Reproved on `next` `30a6178a`** (round 15 merged; merge `dd49bfcf`, clean): `test:standalone` auth 19, vocabulary 368, ui-framework 8, oidc-signin 279, tablet 110, **a11y 532 passed, 0 failed**. Maps 0 broken, names clean.

No other product's name or behaviour in code.
