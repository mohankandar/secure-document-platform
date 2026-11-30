# LexaVault Full Build Script

> **Note (task 0143):** the current build guide is `docs/install/BUILD.md`. This page only describes what
> `Build-LexaVault-All.ps1` does.

`Build-LexaVault-All.ps1` (and `build-all.cmd`) are in the repository root, beside `backend\`, `frontend\` and `docker\`.

## Normal full build

```powershell
.\Build-LexaVault-All.ps1
```

or:

```text
build-all.cmd
```

This runs the whole backend Maven reactor from the single backend root:

```text
backend\
  mvn clean install -Pdev-build
```

`-Pdev-build` is the local development build (it accepts the demo licence). `Build-LexaVault-All.ps1 -Production` leaves it
out: every jar for a customer is built that way (`docs/install/BUILD.md`).

Then it verifies and builds the frontend:

```text
frontend\securedoc-ui\
  npm ci                # only when node_modules is missing
  npx tsc --noEmit
  npm run test:ui-framework
  npm run build
```

You do not need to enter individual Maven modules.

## Force clean frontend dependencies

```powershell
.\Build-LexaVault-All.ps1 -RefreshNodeModules
```

## Skip backend tests for a faster local build

```powershell
.\Build-LexaVault-All.ps1 -SkipTests
```

For official verification / Final Acceptance, do not use `-SkipTests`.

The script stops immediately on the first failed backend or frontend build step.
