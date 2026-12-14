# 0322 design: the kinds and presets settings screen

Session C, 9 Dec 2026, for the design chat (and the owner's canvas later). Task from the design chat 16:15 and 16:16 (owner 16:11, 16:14). Built on A's kinds list (0317, `feature/0317-kinds-list` `47b0ccb2`, `docs/work/0317-design.md`). Branch `feature/0322-kinds-settings` from `next` `5839f3bf`.

## 1. Today

The Business Admin's Sensitive data card (`PolicyArea.tsx`, "What is redacted") already has:
- the regulation packs (GLBA, PCI DSS, HIPAA, FRCP 5.2; task 0062) as switches;
- one chip per kind, from a **list written in the screen** (`SENSITIVE_TYPES`) plus `GET /business-admin/redaction-catalog`;
- card number, CVV and PIN as **locked** chips;
- the style per kind (remove fully, or keep the last four).

It is saved through `PUT /business-admin/configuration` (`enabledEntityTypes`, `enabledPacks`, `keepLastFourKinds`). Each change is audited as `SENSITIVE_DATA_POLICY_CHANGED`, with every value before and after. The compliance report rebuilds the policy in force at any time from those audit records (`ComplianceReportService.policyAt`).

A new kind needs code in the screen today. That is what 0322 removes.

## 2. What 0322 builds

**Source of truth: A's `GET /api/v1/business-admin/kinds`.** The answer has `listVersion`, the kinds (key, name, group, suggested, locked, whose, styles, presets) and the presets (key, name, covers, notCovered, kinds, suggestedKinds). The screen draws every kind, group and preset from it; the list written in the screen goes. A kind added as data appears with its switch, its suggestion and its style choice, with no UI change. Saving stays on today's endpoint, by kind key.

**The "What is redacted" section becomes:**

1. **Presets:** Card (PCI DSS) and Financial (GLBA) are switches, as today's packs. **Health** and **Europe** are shown greyed, marked "Coming", and cannot be switched on. A preset switched on turns its kinds on. A kind the customer then turns off is shown under the preset as "turned off by you" (today's `tunedOff`).
2. **Kinds, grouped** by the list's `group` (identity, financial, card, contact, images; the group names come from the language pack). Each row has:
   - the switch;
   - the name and one line on what it finds;
   - a small tag, **"We suggest: on"** or **"We suggest: off"**, plus "differs" when the customer's choice is not the suggestion;
   - whose it is (person or company), where the list says;
   - the style choice (remove fully / keep the last four), where `styles` allows it.
3. **"Use our suggestions"**: one button that sets every kind to its suggested value. It is a normal change (draft, confirm, save, audited), never applied without a save.
4. **Footer:** "Kinds list 2026.12.1", the list's version.

**Nothing is locked** (owner 16:14). Card number, CVV and PIN become switches with "We suggest: on". Turning one of them off asks once: "Card numbers will be left visible on finished documents. You are responsible for this choice." A kind the list still marks `locked=true` would be drawn locked, as today, so the screen stays correct whatever A's question 1 decides.

**Review at install:** until the entity has saved its sensitive-data settings once, the card opens with a notice: "These are our suggestions. Review them: you choose what is redacted." The Save button reads "Save my choices". After the first save the notice is gone. Whether a policy is stored is already known server-side (the repository's `findByTenantId`); the configuration answer gains one boolean, `policyReviewed`. There is no schema change.

**Audit:** the existing record stays. Its detail gains readable from/to lines: `turned on: ITIN, PASSPORT_NUMBER; turned off: CREDIT_SCORE; presets on: GLBA; list 2026.12.1`. The Audit page shows them with who and when (already recorded).

**The redaction record's settings line** (per case, `RedactionRecord.tsx`):
- It shows "Settings: 9 kinds on (SSN, ITIN, …) · presets Card, Financial · kinds list 2026.12.1".
- It is built from the policy in force when the case was redacted, with the compliance report's `policyAt` (audit history; no new storage).
- The list version is taken from where A's question 3 puts it: a stored column, or the policy audit detail at save time plus one audit record when a new list version is first loaded.

**Words:** every label is in the screen's words file (`words.ts`), with kind names from the list's language pack. No internal key is shown.

## 3. Install defaults (owner 16:14)

- **On at install:** SSN, ITIN, date of birth, card number, CVV, bank account number, driver's licence/state ID, passport, foreign national ID.
- **Off at install:** card expiry, routing number, phone, email, home address, member/loan/reference numbers.

These are the list's `suggested` values (A's 0317 file already carries them). A new entity starts with them. This changes today's defaults:
- now on: ITIN, bank account, driver's licence, passport;
- now off: credit score.

See question 2 for entities that have never saved.

## 4. Tests

- **Rules (`kindsRules.ts`, node test):**
  - grouping;
  - suggestion and "differs";
  - a preset turning its kinds on;
  - "turned off by you";
  - "Use our suggestions" as a draft;
  - the audit from/to text;
  - the settings line.
- **Browser (`adminPolicy`/`e2e-oidc` mocks):** the **plug-in test** for the screen. The mocked `/kinds` answer adds a made-up kind, "Medical record number", in a new group. It appears with its switch and suggestion, is saved by its key, and shows in the settings line, with no code for it in the screen. Also covered:
  - Health and Europe greyed;
  - the install notice until the first save;
  - turning card number off asks once.
- **Backend:**
  - `policyReviewed` true/false;
  - the audit detail's from/to;
  - the settings line from `policyAt`;
  - a kind key the list does not know is refused (LV-CFG-001, fail closed).
- **Tablet and accessibility suites:** the card does not scroll sideways, and each switch is reachable and named.

## 5. What 0322 needs from A (0317)

1. Settings stored and accepted **by kind key**. Today `enabledEntityTypes` is the Java enum, so a data-only kind cannot be saved. A's design says "settings stored per kind key"; 0322 uses that once it is in.
2. The group names and the "what it finds" line in the language pack, next to the kind names.

## 6. Questions for the design chat

1. **Greyed presets:** today's HIPAA and FRCP 5.2 packs exist and can be switched on. Should Health (= HIPAA) be greyed "Coming" anyway (and FRCP 5.2 hidden), or stay as they are until their kinds are measured? Recommended: grey Health and hide FRCP 5.2 for new entities. An entity that has one on keeps it, shown as "in use, being reworked".
2. **Entities that never saved** follow the code's defaults today, so the new install defaults would change what they redact without anyone choosing it. Recommended: at upgrade, store each such entity's current effective settings once, audited as a system change. The new defaults then apply only to new entities, and the install notice asks existing ones to review. This is a data write, with no schema change.
3. **Kinds the owner's list leaves out:** PIN, credit score, EIN, person name, signature, face photo. Recommended suggestions:
   - PIN on (it sits with the card data);
   - credit score, EIN and person name off;
   - signature and face photo off, as today.
4. **Turning off a kind that was suggested on:** a one-time confirm ("you are responsible") for the card kinds only, or for every kind suggested on? Recommended: every kind suggested on. The wording stays short.

## 7. Order

The design chat's answers and A's kind-key settings come first. Then the rules and screen, behind the list's switch:
- when `kindsList` is off, the screen reads today's catalog through the same answer shape;
- so 0322 can land before 0317's switch is turned on.

No schema change. No new dependency. No other product's name or behaviour in code.
