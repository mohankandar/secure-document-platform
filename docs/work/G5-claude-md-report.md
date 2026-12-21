# G5 report: LexaVault CLAUDE.md facts brought up to date

Continuity audit 2026-12-20, gap G5 (B, docs only, after the security items). Branch `docs/B-G5-claude-md` from next.

## Changed (`CLAUDE.md`, facts only; no rule changed)

- Repository table: LexaVault's working branch is `next`, not `feature/lexavault-r1b-tenant-identity`. platform-core added
  (released versions from GitHub Packages, `platform.version` in `backend/pom.xml`; no number in CLAUDE.md, so it stays true at the next version). SDV marked as a
  separate product LexaVault doesn't depend on. Enterprise Identity marked as no longer used (no pom names it).
- Branch rule: one branch per piece of work, taken from `next`, its pull request into `next`.
- Read-first item 3: the R1B document is the record of that work, not "this branch".

## Left as they are

The rules (proof, frozen areas, secrets, local services, ask-before), the independence rule and the dated
"Known state" section. The frozen area "Enterprise Identity R1, and OIDC session continuity" is a rule, so the owner
decides on its wording.

## Checks

- `grep -rl enterprise-identity --include=pom.xml backend`: 0 files.
- `backend/pom.xml`: `platform.version` 1.3.0.
- `bash scripts/ci/check-product-names.sh`: clean. `python docs/architecture/maps/check-refs.py .`: 0 broken. Docs only: no build or test run.

No other product's name or behaviour in code.
