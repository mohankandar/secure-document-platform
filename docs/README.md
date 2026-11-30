# LexaVault Documentation

This directory contains the **current** documentation needed to understand, build, operate, test and continue LexaVault. Superseded candidate/FIX readmes and archived unit-by-unit notes are intentionally excluded from the clean source handoff.

## Read first

1. `../CLAUDE.md` — working rules, frozen areas and the current known state.
2. `design/LOGIN_CUSTOMER_ENTITY_DESIGN.md` — the current plan for login, customers and entities.
3. `architecture/maps/README.md` — the code maps; read the map for your area before changing code.
4. `continuity/CURRENT_STATE.md` — the V1 state of 2026-10-06 (history; the current state is in the three above and the task reports in `work/`).
5. `continuity/DEVELOPMENT_WORKING_AGREEMENT.md` — development and verification rules (its code-owner part is out of date, see `CLAUDE.md`).
6. `product/V1_SCOPE.md` — product boundary.
7. `product/AUTHORIZATION.md` — roles/capabilities.
8. `product/WORKFLOW_AND_LIFECYCLE.md` — processing lifecycle.
9. `security/IDENTITY_AND_TENANCY.md` — current identity/tenant trust boundary.

## Areas

- `adr/` — architectural decisions.
- `api/` — machine intake/delivery/API contracts.
- `architecture/` — target architecture and processing design.
- `continuity/` — authoritative handoff and working agreement.
- `design/` — current designs (`LOGIN_CUSTOMER_ENTITY_DESIGN.md`) and history (the old SecureDocs UI framework, removed by task 0117).
- `intelligence/` — Document Intelligence foundation.
- `operations/` — build/local run/AI/OCR/logging guidance.
- `product/` — product behavior and authorization.
- `scanner-bridge/` — scanner boundary and end-to-end contract.
- `security/` — identity and tenancy.
- `testing/` — reusable acceptance/regression procedures and accepted verification references.
- `training/` — business/support/operator training material.

Precedence for active work:

1. current source code and database migrations;
2. `../CLAUDE.md`, the code maps (`architecture/maps`) and the task reports (`work/`);
3. current canonical docs;
4. test/verification evidence for regression context.
