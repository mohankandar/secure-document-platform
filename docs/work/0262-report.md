# Report 0262: the branded loader (U9)

Date: 2026-12-06
Task: design chat 17:43 (QUEUE-C), owner's UI decision U9, "after 0258, round 10". Frozen `studio` area: the change is the owner's own decision.
Branch: `feature/0262-brand-loader`, from 0258 part 3 `65a88a4b`.

## What changed

**One shared loader** (`studio/BrandLoader.tsx`, `studio/brandLoader.css`): the LexaVault mark from the top bar (three bars: ink, yellow, ink; the middle one 62 % wide).
- Motion: each bar draws in from its left edge (`scaleX`, `transform-origin: left`), staggered 0 / 80 / 140 ms, `cubic-bezier(0.23, 1, 0.32, 1)`; drawn by 40 % of the cycle, held to 72 %, faded by 84 % (144 ms, quicker than the 480 ms draw); one cycle is 1.2 s. Only `transform` and `opacity` are animated; no bounce.
- Nothing is drawn until the wait passes 300 ms (`LOADER_DELAY_MS`), so fast loads never flash it.
- Reduced motion: the bars stand still and the mark pulses gently (opacity 1 → 0.5 → 1, 1.6 s).
- `role="status"` with the same names as before ("Loading cases", "Opening case", …), so screen readers and the existing tests read the same thing.
- The CSS is loaded with the loader itself (not with `studio.css`), so the app-start wait has it. Colours are the `.cf` tokens; dark mode follows the theme (`theme.ts` is imported by the loader so the start screen is dark too when chosen).

**Where** (`PageLoader` = the loader centred where the content will be; it is re-exported from `atoms.tsx`):
- App start, after sign-in, while the workspace's code and `/me` come in: `App.tsx` `WorkspaceLoading`, the mark alone on the page colour (was a card with "Loading workspace…").
- Cases (`Desk.tsx`), the case panel ("Opening case", `CaseDrawer.tsx`), New case fields (`Intake.tsx`), Waiting for you (`WaitingForYou.tsx`).
- Review: the cases list, the open case's items, "Rendering page" in the viewer, "Reading the documents" for the field check (`Review.tsx`); "Loading the page" in the field check viewer (`FieldCheck.tsx`).
- Reports (`reports/Reports.tsx`) and every Admin area (`admin/shared.tsx` `Loading`).
- Unchanged: waits inside buttons and small inline waits keep the small `Spinner` (Save, Confirm, Sending, Exporting, audit filters, case details, the Automation card, the entity menu).
- Not touched: the sign-in, entity chooser and switching screens (frozen sign-in area); they keep their text lines.

## Tests

Added:
- `src/studio/brandLoader.test.ts` (in `test:vocabulary`), 5 tests: the 300 ms delay; the stagger, ease, 1.2 s cycle, left origin and yellow middle bar; only transform and opacity in the keyframes, the fade quicker than the draw; reduced motion is still plus pulse; every page and viewer wait uses the loader and no `cf-center` Spinner is left.
- `e2e-oidc/brandLoader.spec.ts`, 4 tests: a held Reports load shows "Loading reports" no sooner than about 300 ms after the request, three bars with the computed animation (name, 1.2 s, 0 / 0.08 / 0.14 s, the ease, left origin), ink-yellow-ink, and it goes when the answer comes; a 100 ms load never draws it; reduced motion (bars `animation: none`, no transform, the mark pulses); app start with the workspace code held shows "Loading workspace" full height on the page colour, then the workspace.

Changed: none. (The page-wait names stay the same, so `exports.spec.ts` "Opening case" reads the new loader.)

## Proof

All from `frontend/securedoc-ui`, `LV_E2E_PORT_BASE=15375`, below-normal priority (`cmd /c "start /belownormal /wait /b npm run test:<suite>"`), on the branch with U9 and 0258 V1–V6 together:
- test:auth 10 pass; test:vocabulary 300 pass; test:ui-framework 8 pass (`tsc --noEmit` clean); test:oidc-signin 257 pass; test:tablet 110 pass; test:a11y 480 pass: 0 failed.
- Backend (V6 log line): `mvn -o -B -Pdev-build test -pl securedoc-application -am -Dtest=CaseFieldCheck* -Dsurefire.failIfNoSpecifiedTests=false`: 20 tests, 0 failed, BUILD SUCCESS.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- On the way, my own new spec failed twice (no product change): this user's start page is Reports, so the loader can show during sign-in and the Overview answer is already cached; the spec now watches only after sign-in and holds the Daily tab's answer (`--repeat-each=3`: 12 passed).

## Maps

- 13a: F1 step 9 (app-start loader) and the feature "Branded loader"; App.tsx line references moved by one (the new import).
- 13b: the feature "Branded loader on Reports and Admin"; App.tsx line references moved by one.
- 10-security: App.tsx line references moved by one.

No schema change, no dependency. No other product's name or behaviour in code.
