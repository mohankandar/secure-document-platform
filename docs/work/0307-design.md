# 0307 design: migration documents are never re-routed (R12)

Owner 9 Dec 09:48, design chat 09:52. Migration documents went to the title companies years ago, so a migration case must
not be split and sent again by a barcode rule. Checked against map 06-export Flow B (split by barcode,
`DerivedRoutingService.processPackage`) and map 02-intake (the four sources).

## What is there today

- **Sources.** Each entity's sender is an `integration_connections` row: polling (HTTP_API inbound), push API (PUSH_API),
  scanner (SCANNER) and an entity's own watched folder (WATCHED_FOLDER). The **installed** watched folder has no
  connection row; its settings live in `watched_folder_settings` under the key `installed`. A person's upload has no
  source.
- **A case** records how it came in (`document_packages.package_type`: MANUAL_UPLOAD, FOLDER_INTAKE, API_SUBMISSION,
  SCANNER_INTAKE) and a source reference, but **not which connection** it came from.
- **Split routing** (Flow B) runs after the main export, for every enabled rule of the entity, on the current batch's
  documents (task 0104). A rule has no idea of where its case came from.

## Design

1. **Intake type per source: LIVE (default) or MIGRATION.**
   - A new column `integration_connections.intake_type`, `LIVE` or `MIGRATION`, not null, default `LIVE`, a check
     constraint. Used by the four inbound kinds; outbound connections keep `LIVE` and never read it.
   - The installed watched folder: a new column `watched_folder_settings.intake_type` (same rule), next to its level
     (task 0021), set on the same Admin card.
   - Admin › Integrations: a "Type of documents" choice on each source ("Live: new business" / "Migration: documents
     from the old system, already delivered years ago"). Changed by `TENANT_INTEGRATION_MANAGE` only; audited
     (`INTEGRATION_CONNECTION_UPDATED` already carries the changed settings; the folder's own audit line for the
     installed folder) with the old and new type.
   - A person's upload is always LIVE.
2. **Each split rule: "applies to" LIVE_ONLY (default) / MIGRATION_ONLY / BOTH.** A new column
   `routing_rules.applies_to`, not null, default `LIVE_ONLY`, a check constraint. Admin › Integrations › Sending by
   barcode shows it in the rule's sentence ("…for live cases only"). Changing it is audited as a rule change is today.
3. **The case remembers its type.** A new column `document_packages.intake_type` (LIVE / MIGRATION, not null, default
   `LIVE`), written once when the case is made, from the source that made it; never changed afterwards.
   - **A drop never joins a case of the other type.** When a migration drop would join an open live case (same
     contract, task 0286's field check) or the other way round, it makes its own case. (Question Q3.)
   - Reprocessing, a resend or a new export cycle reads the case's type, so a migration case is never routed under a
     LIVE_ONLY rule, whatever the source's type is by then.
4. **Routing** (`DerivedRoutingService.processPackage`): the enabled rules are filtered by the case's type before
   anything is detected or built: LIVE case → LIVE_ONLY and BOTH; MIGRATION case → MIGRATION_ONLY and BOTH. No rule
   left: the log line says `status=SKIPPED reason=migration` (or `reason=no-rules`, as today).
5. **The main export to the document store is unchanged** for both types.
6. **What is recorded:**
   - **Audit:** one line per migration case whose routing was skipped because of its type, `ROUTING_SKIPPED_MIGRATION`
     (new action), detail `cycle=N rules=K` (the count of LIVE_ONLY rules left out), no value.
   - **The redaction record (0294):** `routing=skipped:migration` on each document's record, beside its other
     outcomes. 0294 is not in `next` yet (round 11): this part is built on top of it once it is merged, or carried by
     the audit line until then (question Q4).
   - **The morning report (0299 kit):** documents and cases counted separately for MIGRATION and LIVE (from
     `document_packages.intake_type`), plus the number of migration cases whose routing was skipped.
7. **Defaults keep today's behaviour exactly:** every existing source is LIVE and every existing rule LIVE_ONLY, so every
   case made today routes exactly as before. Expand-only migration (four columns with defaults, one audit action); no
   data is changed.

## Changes

- Domain: `IntakeType` (LIVE, MIGRATION) and `RuleScope` (LIVE_ONLY, MIGRATION_ONLY, BOTH) with `RuleScope.covers(IntakeType)`;
  `IntegrationConnection.intakeType`, `RoutingRule.appliesTo`, `DocumentPackage.intakeType`.
- Application: each source passes its type to the case it makes (watched folder: installed settings or the folder's
  connection; polling, push API and scanner: their connection); `DerivedRoutingService` filters the rules; the audit line.
- Infrastructure: the three columns in the JPA adapters.
- API and screen: the source's type and the rule's "applies to" in Admin › Integrations (`IntegrationsArea.tsx`,
  `RoutingRules.tsx`).
- Database: one changeset, `expand`, with column remarks; the data dictionary regenerated.
- Night kit (0299): the drops' folder set as MIGRATION; the morning report's split.
- Maps 02-intake, 06-export, 12-database, 13b; the install guide's integrations section.

## Tests

- A migration case with a matching barcode is not routed (audit `ROUTING_SKIPPED_MIGRATION`, no derived delivery row);
  a MIGRATION_ONLY rule routes it; a BOTH rule routes both kinds; a live case routes exactly as today.
- Reprocessing a migration case after its source was switched to LIVE still skips LIVE_ONLY rules.
- Each source writes its type on the case; a person's upload is LIVE; a migration drop does not join a live case.
- The Postgres test: the defaults on existing rows; the check constraints refuse an unknown value.
- Screen: the type on a source and on a rule, saved and audited.
- The 2,000-document night: every mig1 case MIGRATION, 0 derived deliveries, the morning report's split.

## Questions

- **Q1. Schema change.** Four new columns (`integration_connections.intake_type`, `watched_folder_settings.intake_type`, `routing_rules.applies_to`, `document_packages.intake_type`) and one
  audit action, all expand-only with defaults. OK?
- **Q2. Tonight's night.** The night (Lambda, 14:30) uses a jar from `next`. To build 0307 into it, the night runs on a
  proof branch (`next` + 0307) instead, if 0307 is approved by about 11:30 and passes its tests by 14:00; otherwise the
  night runs as booked and 0307 gets its own short run (a few hundred mig1 documents) afterwards. Which?
- **Q3. A drop of the other type** makes its own case rather than joining an open case (recommended). Or should a
  migration drop be refused when a live case with the same contract is open?
- **Q4. The redaction record line** waits for 0294 in `next` (recommended: audit line now, the record line right after
  round 11 merges).
- **Q5. Names on screen:** "Live" and "Migration" as the owner said, with the hint "documents from the old system,
  already delivered years ago". OK?
