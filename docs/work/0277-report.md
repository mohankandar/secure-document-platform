# Report 0277: the screens' sign-in settings set at install time

Date: 2026-12-07
Branch: `feature/0277-ui-runtime-config`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: the design chat 7 Dec 04:55 (stage-1 plan, installer; readiness gap 2: "the UI's sign-in settings are fixed at
build time").

## What changed
1. **The screens read `config.json` before the first screen** (`src/api/runtimeSignIn.ts`, `src/main.tsx`, `src/api/auth.ts`).
   - The installer writes it next to the screens (`ui/config.json`; the same file on every UI server). It holds only
     public values: `oidcIssuer`, `oidcClientId`, and optionally `oidcScope` and `oidcRedirectUri`.
   - The file is read without the browser cache. It is read only when the screens use sign-in: local test mode reads
     nothing, as before.
2. **What counts:**
   - **No file** (404), or a server's fallback page in its place (HTML): the build-time values (`VITE_OIDC_*`), as before.
   - **A valid file:** its values, never mixed with the build's. Scope defaults to `openid profile email`, and the way back
     to the screens' own address.
   - **Anything wrong** fails closed: sign-in is refused and **never falls back to the build's values**, so a mistyped
     setting cannot send people to another login system. Wrong means any of these:
     - not JSON, or an unknown setting name;
     - an address that is not `https` (`http` only for `localhost`), or one with a user, password, fragment or (for the
       issuer) a query;
     - a client id with other characters;
     - a scope without `openid`;
     - a way back on another address;
     - a file that cannot be read.
3. **A plain message instead of nothing.** Until now, a build without sign-in values did nothing when Sign in was clicked
   (the error was dropped). Now both cases say on the sign-in screen: "Sign-in is not set up correctly for this
   installation. Ask your IT administrator to check the screens' sign-in settings (config.json)." This covers wrong
   install-time settings and no settings at all.
   - The reason is in the browser's console (`UI_SIGNIN_SETTINGS_INVALID ...`), never a value from the login system.
   - The screen's existing error line is used: no change to the look.
   - Other sign-in failures behave as before.
4. **Install:**
   - `install/ui/config.example.json` ships in the package's `install/` folder.
   - `docs/install/INSTALL.md` section 4 has a new part, "The screens and their sign-in settings": how to serve `ui/`,
     the four settings, and several UI servers.
   - `scripts/package/make-package.sh` refuses built screens that hold a `config.json`, so a package never carries one
     install's settings.
5. **No switch.** The old build-time values still work whenever there is no `config.json` (the design chat: switch-free
   if they work as the fallback).

## Tests
- `src/api/runtimeSignIn.test.ts` (7, in `npm run test:auth`):
  - issuer and client id alone, with the defaults;
  - scope and way back taken;
  - http only on this computer;
  - every wrong case refused (13 kinds);
  - no file and a fallback page count as no file;
  - the file is read next to the screens without the cache;
  - an unreadable file refuses.
- `e2e-oidc/installedSignIn.spec.ts` (4, in `npm run test:oidc-signin`, real app on the Vite dev server):
  - valid settings send the browser to the installed login system with the installed client, scope and way back, and
    the build's login system is never asked;
  - a setting-name typo shows the message and no login system is asked;
  - without `config.json` the build-time settings are used;
  - a fallback page counts as no file.
- The existing sign-in race tests pass unchanged. No test adjusted.

## Commands run
In `frontend/securedoc-ui`, with `LV_E2E_PORT_BASE=15275` (queue B):
- `npm ci` (the locked dependencies, nothing added).
- `npm run test:auth`: 17 run, 0 failed.
- `tsc --noEmit`: clean.
- `npx playwright test --config playwright.oidc-signin.config.ts e2e-oidc/installedSignIn.spec.ts e2e-oidc/signinRace.spec.ts`:
  8 passed.
- `npm run build`: built (exit 0), and `dist` holds no `config.json`.
- `npm run test:standalone`: **all passed, 0 failed**. Auth 17, vocabulary 301, ui-framework 8, oidc-signin 261 (with
  the 4 new), tablet 110 (WebKit, iPad settings), a11y 488.
- `bash -n scripts/package/make-package.sh`: ok.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- No backend change, so no backend build.

## Maps
- `13b-frontend-admin.md`: build settings row, plus a row for `ui/config.json`.
- `10-security.md`: frontend settings.
- `14-build-ci-tools.md`: Flow 7, the package guard; line numbers moved by 2.
- `REGISTER.md`: LV-173 evidence lines moved by 2.

## Not done
- The install proof (`install-proof.yml`) builds the screens but does not serve them or sign in through them. Writing
  `ui/config.json` there and signing in through the served screens is a next step.
- No web server is shipped for `ui/`. INSTALL.md asks for static files from a web server of the customer's choice.

## Merging
- C's 0272 changes `src/api/config.ts`, which 0277 does not touch.
- 0277 changes `src/api/auth.ts` (`oidcConfig`, and a loader above it), `src/main.tsx` and one line of `src/App.tsx`.

No other product's name or behaviour in code.
