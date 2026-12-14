# 0310 design: split routing never delivers twice (R14)

Owner 9 Dec 2026 11:08-11:14 (design chat 11:20). Every page sent costs the customer, so a routed (split) document
must reach its destination once. Plan check against map 06 (Flow B, Flow C, Flow D, `DerivedDeliveryService`) below.
Scope: split deliveries (`derived_deliveries`, SPLIT_EXPORT jobs). The main export to the document store is unchanged.

## What happens today (map 06)

- **People can send a routed document again.** The case panel's Deliveries list has "Send now" / "Send again"
  (`CaseDrawer.tsx`, `POST /packages/{p}/derived-deliveries/{d}/send`, capability PACKAGE_APPROVE_DELIVERY). A
  refused split (LV-DLV-003/004) goes to "Waiting for you", where "Send again" and "Resend all" also act on SPLIT_EXPORT
  jobs (`ExportJobService.resend` :342, `resendAll` :364).
- **Every failure after the upload started is retried on the schedule.** A timeout or a cut connection is LV-DLV-002
  (TRANSIENT), and a 2xx without a receipt is LV-DLV-007 (ANSWER_UNCLEAR). Both follow the 5 m … 12 h schedule
  (`classify` :749, `apply` :770). The `Idempotency-Key` header helps only when the destination honours it.
- **IT's technical retry** (`POST /derived-deliveries/{d}/technical-retry`, and "Retry group" in the IT queue) sends
  again whatever the failure was.
- **Nobody can download a routed document** already: the only download is the full redacted copy
  (`ArtifactDownloadController`); there is no export of `DERIVED_REDACTED` files. 0310 adds a test that keeps it so.

## The three answers

How the adapter tells them apart: the PDF goes out through a stream LexaVault hands to the HTTP client. The adapter
records whether that stream was **opened**, and whether it was **read to the end**. It sees no data, only counts.

| Answer | When | What LexaVault does |
|---|---|---|
| **Received** | 2xx with a receipt (`receiptId`/`documentId`); LV-DLV-009 already received; file share: the atomic move is done | DELIVERED, for good. Nothing ever sends it again |
| **Definitely not received** | no connection (name not found, refused, TLS failed, connect timeout); any answer before the body stream was opened (401/403, 404, 5xx, 417); 429 (waits for its Retry-After, as today); a 4xx refusal (LV-DLV-003/004: the destination said no and kept nothing); file share: the failure came before the move and the target file is not there | RETRY_PENDING on the schedule as today; a refusal goes to IT (below) |
| **Maybe received** | the body stream was opened, then: a timeout, a cut connection, no answer, a 5xx, or a 2xx without a readable receipt (LV-DLV-007) | never retried blindly: the presence check, else **UNCONFIRMED** |

**Presence check (profile data, no code per destination).** An optional `presenceCheck` in the connection's existing
`destination_settings` JSON, for example `{"method": "GET", "path": "/documents/{sourceDerivedDocumentId}", "present":
[200], "absent": [404]}`. The path sits under the connection's own endpoint, on the same address rule and sign-in. After
a maybe it is asked once:
- **present** → DELIVERED; the receipt says "found on check";
- **absent** (a clear no) → definitely not received: re-sent on the schedule with the same `Idempotency-Key`;
- **anything else** (another status, no answer, no check set up) → UNCONFIRMED.

A file share checks its own folder in the same way: the target `<sourceDerivedDocumentId>__<name>` is there with the
right size → DELIVERED; it is not there → not received.

**UNCONFIRMED (new state, no schema change:** `derived_deliveries.status` is VARCHAR(40) with no check). The delivery
is UNCONFIRMED; its SPLIT_EXPORT job goes to NEEDS_IT with a new code **LV-DLV-017 "Maybe received: check by
hand"** (error code guide entry added). It joins IT's grouped alert (one incident and one notification per destination
and code, as `toItQueue` does today). Audit `DERIVED_DOCUMENT_UNCONFIRMED` (code and attempt only, no content). A
person closes it with **Reconciled** (IT only): "the destination has it" or "sent by hand from the document store";
audited `DERIVED_DOCUMENT_RECONCILED` with the choice. LexaVault never sends it again (Q1).

## Who can do what after 0310

1. **The case panel's Deliveries list is read-only.** The "Send now" and "Send again" buttons are removed, and so are
   the endpoint `POST /packages/{p}/derived-deliveries/{d}/send` and `apiClient.sendDerivedDelivery`. Each delivery
   shows its state in words: Delivered, Retrying (not received), Maybe received (IT is checking), Needs IT.
2. **"Send again" and "Resend all" act on the main export only.** A SPLIT_EXPORT job is refused (LV-DLV-014). A split
   that is refused no longer goes to "Waiting for you": it goes to IT (NEEDS_IT with its code), since nobody else can
   act on it. Already-waiting split jobs move to IT on the first start after the update (a data step, not a schema
   change; Q2).
3. **IT's Retry** (technical retry and "Retry group") stays IT only, and is allowed only when the last failure was
   "definitely not received". On UNCONFIRMED, or a maybe, it is refused with LV-DLV-014 "Can't retry this failure".
   A "Retry group" that holds such jobs retries the others and says how many it left.
4. **Rebuild before the 3rd retry** (task 0028) stays: it reads the stored copy only and sends nothing by itself.

## Report and audit

- **Audit:** the existing DERIVED_DOCUMENT_DELIVERED and DERIVED_DOCUMENT_DELIVERY_FAILED, plus the new
  DERIVED_DOCUMENT_UNCONFIRMED, DERIVED_DOCUMENT_PRESENCE_CHECKED (present, absent or unclear) and
  DERIVED_DOCUMENT_RECONCILED. Each failure line says `received=no|maybe`.
- **Reports:** routed deliveries counted by state: delivered, retrying, maybe received, needs IT, reconciled. The night
  kit's morning report counts them too.

## Tests (one per answer type)

Adapter (a local HTTP server, made-up PDFs):
- connection refused, name not found and connect timeout: the stream is never opened, so not received;
- 401/403/404/5xx answered before the body was read: not received;
- 429 with Retry-After: waits as today;
- 4xx after the body: a refusal, not received;
- **a timeout after the whole body was sent: maybe;**
- a connection cut half-way through the body: maybe;
- 5xx after the body: maybe;
- 2xx without a receipt: maybe;
- 2xx with a receipt: received.

Presence check: present → delivered; absent → re-sent once with the same key; 500 or no answer → UNCONFIRMED; no
check set up → UNCONFIRMED.

File share: a failure before the move with no target → not received; the target there after a failed fsync →
delivered.

Service and job:
- UNCONFIRMED goes to NEEDS_IT with LV-DLV-017 and is never claimed again;
- IT retry is refused on it, and "Retry group" skips it and counts it;
- Reconciled closes it;
- resend and resend-all refuse SPLIT_EXPORT;
- a split refusal goes to IT, not to "Waiting for you".

Screens: the case panel has no send button (e2e and tablet); the IT screen shows "Maybe received" with Reconciled.

## Questions (recommendations first)

- **Q1. After "not received" is confirmed by hand, can LexaVault send it again?** Recommended: **no**. The owner said
  resends are done by hand from the document store, so Reconciled only closes the item. The alternative is a
  "Not received: IT may retry" choice.
- **Q2. Split jobs already in "Waiting for you"** move to IT on the first start after the update. Recommended: yes.
- **Q3. Expect: 100-continue** (the destination can refuse before the body is sent, so fewer cases end as maybe).
  Recommended: a profile setting, off by default. Not every server supports it, and the presence check covers the
  rest.
- **Q4. A 5xx after the body was sent** counts as maybe (fail closed), not as "not received". Recommended as written:
  a server can store the file and still answer 500.

## Not in 0310

- Sending split documents to the document store as well (that is task 0312).
- The main export's own resend: unchanged.

No other product's name or behaviour in code: the presence check is profile data per destination.
