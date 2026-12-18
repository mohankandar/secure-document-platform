# "Place unknown" on the review screen (report)

Orders: the owner's decision 15 Dec 15:36 ("place unknown" approved; frozen screens, that wording only) and the design chat 15 Dec 20:12 ("use the owner's words on screen"). Branch `feature/place-unknown-words`, from `next` `f7f3b2ff`.

## What changed

- A page held because the vision model saw something sensitive but its box can't be trusted (`ITEM_NOT_PLACED`) is labelled **"Place unknown: check by hand"** (was "Item not placed: check by hand").
- Its why sentence and its short reason now say "its place is unknown".
- Only `PAGE_CHECK_WORDS` and `PAGE_CHECK_REASONS` in `frontend/securedoc-ui/src/studio/words.ts`. No layout, no other screen, no backend change.
- Map: `13a-frontend-cases.md`, the "Place unknown" line.

Not built (design chat 20:38, parked as a box 4 case): sending an empty-box picture-AI item to `ITEM_NOT_PLACED`.

## Tests

- New: `words.test.ts` "an item the vision model could not place is shown as "Place unknown", in the label, the sentence and the reason".
- No existing test changed.

## Commands run (from `frontend/securedoc-ui`)

| Command | Result |
|---|---|
| `npm run test:vocabulary` | 370 passed, 0 failed |
| `npm run test:standalone` (`LV_E2E_PORT_BASE=15375`: auth, vocabulary, ui-framework, oidc-signin, tablet, a11y) | exit 0; tablet 110 passed, a11y 532 passed |
| `npx tsc -b --noEmit` | 0 errors |
| `python docs/architecture/maps/check-refs.py .` (repo root) | 0 broken |

No other product's name or behaviour in code.
