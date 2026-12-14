# 0312: routed (split) documents also delivered to the document store: design

Requirement R13 (owner 9 Dec 2026, 10:22 and 11:08; design chat 11:22). LexaVault deletes its copies 24 hours to 7 days after delivery, and resends are done by hand from the document store. So a split document must also reach the document store, together with the case's full documents. The switch is "Also send to the document store", per routing rule, default off. The split carries:
- its link to its source document;
- the destination label;
- its pages;
- its fixed ID.

It is delivered in the same export cycle as the master documents and counted in the report.

Branch `feature/0312-splits-to-store`, from 0310 (`41a5ddf7`, which settles how a split is never sent twice). No other product's name or behaviour: "the document store" and "the destination" throughout.

## Plan check (map 06, Flows A and B; destination profiles)

- **Order today:** the main export to the document store finishes first (Flow A, steps 6-8). Only then does split routing find the markers, cut the splits and queue one SPLIT_EXPORT job per split (Flow B, from `MasterExportCompletion.complete`). So no split exists yet while the main export runs.
- The document store is reached only through a published destination profile. Profile steps fill per-document values from templates (`{doc.fileName}`, `{doc.sourceDocumentId}`, `{doc.attr.<name>}`). The profile engine is platform-core's, so a new template variable would be a platform-core change. Document attributes are listed in the profile under `documentAttributes`.
- One `DeliverySubmission` per case and export cycle (`PackageDocumentExportService`, find-or-create on tenant, case and cycle).
- 0310 holds a split's receipt and the received / not received / maybe received rule. It covers SPLIT_EXPORT jobs only.

## Proposal

1. **Setting:** `routing_rules.also_to_document_store` (boolean, default false), shown on the rule sheet as "Also send to the document store". Per rule, not per destination: one destination may take several kinds of split.
2. **When:** after routing has cut the splits of a cycle, one more job, **SPLIT_STORE_EXPORT**, is queued for that case and cycle. It carries every split of the cycle whose rule has the switch on.
   - It runs on the same export workers and the same profile as the main export. "Same export cycle" means the same cycle number: a process-again cycle sends its own splits again, as the master documents are sent again.
   - The main export is not held back for routing, so a routing problem never delays or blocks the case's main delivery (as today).
3. **What is sent:** each split PDF, as another document of the case for that profile, with four document attributes:
   - `documentKind` = `SPLIT`;
   - `sourceDocumentId` = the master document's ID at the store (the one its export returned) or, if there is none, LexaVault's;
   - `routeLabel` = the destination label;
   - `pages` = for example "3-5".

   The split's fixed ID is `doc.sourceDocumentId`, the split's own stable ID. A profile that names these attributes sends them; a profile that doesn't sends the split as one more document of the case. No platform-core change is needed if attributes may carry free text (Q2).
4. **Bookkeeping:** a second `DeliverySubmission` for the same case and cycle, with the part `SPLITS` (a new nullable column `delivery_submissions.part`; unique on tenant, case, cycle and part). The main submission is unchanged.
   - Retries, pausing, Need IT and the 0310 received / not received / maybe received rule are the same as for the main export.
   - A receipt is recorded per split; a split already received by the store is never sent there again.
5. **Keeping files:** a case's split copies follow the case's keep settings. The keep clock starts only when both the main export and, if there is one, the SPLITS part are delivered. This way the files are still there for a resend from LexaVault while the store has not confirmed them.
6. **Report:** the daily report's routed section (0310) gets "also sent to the document store" (sent, waiting, failed). The case panel shows, per split, "also in the document store" with its receipt.
7. **Audit:** `SPLIT_STORE_EXPORT_QUEUED` and `SPLIT_STORE_EXPORTED` (counts and IDs only, no file names or values).

### Schema (expand only, remarks, dictionary)

- `routing_rules.also_to_document_store` BOOLEAN NOT NULL DEFAULT false;
- `delivery_submissions.part` VARCHAR(16) NULL (null = the main documents, as every existing row), with the unique key widened to include `part`;
- the job type SPLIT_STORE_EXPORT (a new allowed value where job types are listed).

### Tests

- A rule with the switch on: the splits reach the store in the same cycle, with their four attributes; a rule with it off sends nothing to the store.
- The store down: the SPLITS part retries and pauses like the main one; the main export is already done and stays done.
- A split already received by the store is not sent twice (0310's rule).
- Process again: the new cycle sends its own splits.
- The keep clock waits for the SPLITS part.
- A profile without the attributes still delivers the split as a document.

## Questions for the design chat

1. **Separate job after routing (recommended), or route before the main export and send everything in one delivery?** One delivery is the literal "same export cycle", but it changes Flow A's order, and a routing problem could then hold up the main delivery.
2. **Attributes:** may a profile's `documentAttributes` carry free text (IDs, labels, page ranges)? If the profile format allows only listed values, the store gets the split as a plain document, or platform-core needs a small generic change (no LexaVault knowledge in it).
3. **Keep clock:** wait for the SPLITS part to be delivered (recommended), or start at the main delivery as today?
4. **Schema:** the three items above, expand only?

Recommended: separate job, then check the profile format with platform-core's owner, wait, yes.
