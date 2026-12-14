# Connector fit check: Encompass, SharePoint, Box (task 0233)

Date: 2026-12-05. Status: **assessment only, no code.** Owner 08:44: these three are required.
Read: LexaVault's integration code at `next` `27dd2e7d` (export map `docs/architecture/maps/06-export.md`, intake map
`docs/architecture/maps/02-intake.md`), platform-core's `platform-integration` 1.3.0 (the profile engine LexaVault
delivers through; class and field names read from the jar), the integration decision of 21 Nov
(`docs/work/integration-module-decision.md` on A's branch). The design chat's `claude/Integration-Module-Design.md`
is not on this machine; this check stands on the code. Vendor facts are from their **public** API documentation only
(no sign-ups, no keys); a point marked *(confirm)* needs a look at the vendor's current docs or a sandbox before build.

Independence rule: each system below becomes **profile data** (a published profile file plus IT's settings), never
code that names the product. Where a profile can't express a system today, the gap is written as a **general
capability** of the profile engine or of LexaVault's use of it.

## 1. What LexaVault has today

**Push (export to a destination).** A document store is a published profile file plus IT's saved settings
(`DestinationProfiles`, `ProfileDestinationDeliveryAdapter`, on `platform-integration`). A profile is a list of calls:
- each call: method, path template (`{package.*}`, `{doc.*}`, `{step.<name>.<value>}`), headers, body `NONE` / `JSON`
  (template) / `FILE` (the PDF) / `MULTIPART` (one JSON part, one file part, a file-name template), values read from
  the answer by JSON pointer, required values, an integrity check (SHA-256 and/or size) and "accepted, check later";
- calls run `ONCE` per case or `EACH_DOCUMENT`; LexaVault allows **one run** of per-document calls
  (`DestinationProfiles.unsupported` `:261-271`), with progress saved after every call (nothing twice);
- answer rules map status + error code to sent / already received / refused / sign-in failed / busy / outage;
  health check; limits (documents, file and package size, timeouts); field mapping by case-field key;
  sensitivity levels as document attributes.
- Sign-in LexaVault passes on (`DestinationProfiles.signIn` `:275-292`): none, basic, API key header, fixed bearer,
  **OAuth2 client credentials with a client secret** (token address, client id, scope, audience, Basic or form
  client auth). Not passed on although the library has them: a **certificate** credential and a **directory (tenant)
  id** for OAuth2; client certificates (mTLS) are refused.
- Address rule: https and public addresses only unless IT lists the host (`OutboundAddressRule`).

**Pull (intake).** Polling speaks **LexaVault's own pickup contract only** (`GET {endpoint}/lexavault/v1/pickups`,
documents, acknowledgement; `HttpPollingSourceAdapter.java:31`), never follows redirects (`:45`), and signs in with
none, basic, API key or fixed bearer; OAuth2 client credentials and mTLS are refused (`:149-151`). The library has an
inbound `API_POLL` profile kind, but LexaVault doesn't use it. Other doors: push API (LexaVault's own spec), watched
folder, scanner.

## 2. Microsoft SharePoint (Microsoft Graph)

Public docs: Microsoft Graph `driveItem` upload (`PUT /sites/{site-id}/drives/{drive-id}/items/{parent-id}:/{file-name}:/content`,
small files up to 250 MB; larger through an upload session in chunks), `listItem` fields for library columns,
`@microsoft.graph.conflictBehavior` (`fail` / `replace` / `rename`), throttling with 429/503 and `Retry-After`;
sign-in through Microsoft Entra ID, OAuth2 client credentials (token address
`https://login.microsoftonline.com/{tenant}/oauth2/v2.0/token`, scope `https://graph.microsoft.com/.default`), with a
client secret or a certificate; permission `Sites.Selected` (one site granted by the customer's admin) or
`Sites.ReadWrite.All`.

**Push: fits, with two gaps.**
- Fits: OAuth2 client credentials with a secret (token address, client id, scope); a `ONCE` call to make the case's
  folder (`POST .../children`, JSON, `conflictBehavior`), then per document a `PUT` of the file (`FILE` body) into
  that folder by path, then a `PATCH` of the item's `listItem/fields` (case fields → library columns) in the same
  per-document run; 429/503 rules; size limit under 250 MB (LexaVault's own files are 50 MB by default).
- Gap 1, **integrity**: SharePoint answers with `quickXorHash` (and size), not SHA-256. The engine checks SHA-256
  and/or size only: a profile today can check the size alone. General capability: more checksum kinds.
- Gap 2, **certificate sign-in**: Microsoft recommends a certificate over a client secret for app-only access, and
  many customers' policies require it. The library has `CERTIFICATE` and a directory id; LexaVault passes a secret
  only. General capability: pass the certificate credential and directory id through (secret store, like the secret).
- Watch: "nothing twice" relies on fixed ids. Graph has no idempotency key; with `conflictBehavior=fail`, a repeated
  upload answers 409 `nameAlreadyExists`, which the profile maps to "already received" only when the file name is
  the document's own fixed name *(confirm the error code body)*. Folder and file names must avoid characters
  SharePoint refuses (`" * : < > ? / \ |`): the name template must use safe values (ids, not free text).
- Mapping: site, drive (library) and folder are IT's profile settings; the case folder name from a case field
  (contract / loan number) or the case id.

**Pull: doesn't fit.** Polling speaks only LexaVault's pickup contract and has no OAuth2. Pulling from a library
needs: OAuth2 client credentials for polling, a "what's new" call (`/drive/root/delta` with its delta token kept per
source, or a folder listing with a "taken" marker), download (Graph answers a download with a redirect to a
pre-authenticated address: polling refuses redirects today), and a "received" step (move the file to a
"taken in" folder, or set a column). General capability: an inbound profile (the library's `API_POLL` kind) with
redirects allowed to listed hosts only.

**Dedicated connector would add:** upload sessions for files over 250 MB, `quickXorHash`, Graph's batch and change
notifications (webhooks; they need a public LexaVault address, which an on-premises install usually lacks), a site
and library picker for IT. Not needed for V1 push.

## 3. Box (Box Platform API)

Public docs: upload `POST https://upload.box.com/api/2.0/files/content`, **multipart** with an `attributes` JSON
part (`name`, `parent.id`) **before** the `file` part; files over 50 MB through chunked upload sessions; optional
`Content-MD5` header carrying the file's **SHA-1**; 409 `item_name_in_use` on a name clash; folders
`POST /2.0/folders`; metadata templates `POST /2.0/files/{id}/metadata/enterprise/{template}`; 429 with
`Retry-After`; sign-in: **Client Credentials Grant** (`POST https://api.box.com/oauth2/token` with
`grant_type=client_credentials` **plus** `box_subject_type` (`enterprise` or `user`) and `box_subject_id`), or a
JWT app (signed assertion with the app's private key), both authorised by the customer's Box admin.

**Push: fits partly; three gaps.**
- Fits: multipart upload (one JSON part, one file part, file-name template) per document; a `ONCE` call to make the
  case folder (JSON) and read its id for the uploads; metadata per document in the same run; 409 and 429 rules;
  size limit 50 MB per file for a simple upload.
- Gap 1, **token request parameters**: Box's client credentials need `box_subject_type` and `box_subject_id` in the
  token request. LexaVault passes scope and audience only *(confirm whether the library takes extra token
  parameters)*. General capability: extra token-request parameters as IT settings.
- Gap 2, **two hosts**: uploads go to `upload.box.com`, everything else to `api.box.com`. A profile's calls share one
  address *(confirm: whether a step may name its own host)*. General capability: a second listed host per profile
  (each still under the address rule).
- Gap 3, **integrity**: Box answers SHA-1; the engine checks SHA-256 or size. Same capability as SharePoint's.
- JWT app sign-in (private-key JWT) is "Later" in the 21 Nov catalog; client credentials are enough for V1.

**Pull: doesn't fit.** Same reasons as SharePoint: no OAuth2 for polling, LexaVault's own contract only, and a
download answers with a redirect to `dl.boxcloud.com`. Box offers the events stream (`/2.0/events`, a stream position
kept per source) and folder listings; "received" = move to another folder or set metadata.

**Dedicated connector would add:** chunked upload sessions (over 50 MB), preflight check, Box Shield / classification
labels from the case's sensitivity level, webhooks (public address needed).

## 4. Encompass (ICE Mortgage Technology, Developer Connect API)

Public docs: Developer Connect REST API at `https://api.elliemae.com`; token `POST /oauth2/v1/token`. Lender
integrations sign in with an API client (client id and secret) **and an Encompass user** of the instance
(resource-owner password grant, user written as `user@encompass:<instance>`) *(confirm whether a pure client
credentials grant is offered to the customer's API key)*. Documents: loans are addressed by their **loan GUID**,
found from the loan number through the Pipeline API (`POST /encompass/v1/loanPipeline` with a filter on
`Loan.LoanNumber`). Upload is two steps: ask for an upload address for an attachment
(`POST /encompass/v3/loans/{loanId}/attachmentUploadUrl`, answer: attachment id, a media-server address and the
authorisation to use with it), then send the file there; then add the attachment to an eFolder document (placeholder)
*(confirm current version paths)*. Rate limits answer 429.

**Push: doesn't fit yet; three gaps.**
- Fits: the loan lookup as a `ONCE` call (JSON body with the loan number from a case field, read the GUID), then per
  document the "upload address" call (JSON), all in one per-document run; error rules; 429.
- Gap 1, **password grant**: the engine has client credentials only. General capability: OAuth2 password grant
  (a service user's password in the secret store), audited like the client secret *(only if client credentials
  aren't available; confirm first)*.
- Gap 2, **an address from the answer**: the file goes to the media-server address the previous call returned, with
  the authorisation it returned, not to a path under the API's address. General capability: a step whose address
  (and one header) come from an earlier answer, the host still checked against the listed hosts and the address
  rule (never a free redirect).
- Gap 3, **placement**: which eFolder document (placeholder) an attachment goes into is the customer's own setup
  (document titles differ per lender). Profile settings: a placeholder title per LexaVault document type, or "attach
  to the loan only".
- Mapping: the loan number must be a case field (it is the contract field for mortgage customers); a case without it
  is refused as "waiting for you", never guessed.

**Pull: doesn't fit.** Encompass announces new documents by **webhooks** (signed callbacks to a public address) or
by queries; LexaVault's push API is its own specification and polling speaks only LexaVault's contract. A pull needs
an inbound profile that queries the loan's attachments since a time, downloads each (again through an address from
an answer) and marks them taken (a field or a placeholder).

**Dedicated connector would add:** the eFolder placeholder picker, loan-field write-back (e.g. "redacted copy
delivered" date), webhook subscription management, and the ICE partner programme's requirements (listing,
certification) if LexaVault is sold as an Encompass partner app *(a business step, not code)*.

## 5. Summary

| | Push (export) today | Pull (intake) today | Smallest general additions for push |
|---|---|---|---|
| SharePoint | **Fits** with client secret; size-only integrity | No | certificate + directory id pass-through; quickXorHash |
| Box | Partly (multipart fits) | No | token-request parameters; second listed host; SHA-1 |
| Encompass | No | No | address + header from an answer; password grant *(if needed)*; placeholder setting |

Common gaps across all three:
1. **Checksum kinds** beyond SHA-256 (quickXorHash, SHA-1): otherwise size-only checks.
2. **Polling from someone else's API**: LexaVault's polling is its own contract. All three need the library's
   inbound profile (`API_POLL`) with OAuth2, a kept position (delta token / stream position / time), redirects to
   listed hosts, and a "taken" step. This is switch-over part 3 in the 21 Nov decision.
3. **Audit and retries** are already general: every attempt is classified and audited, the export job spaces tries
   and honours `Retry-After`, refusals go to "waiting for you", sign-in failures to IT. Nothing per system.
4. **Size**: LexaVault's files are 50 MB by default, inside SharePoint's 250 MB and Box's 50 MB simple uploads; a
   customer raising the limit past those needs upload sessions (a dedicated-connector item).

**Suggested order:** SharePoint push first (works today with a secret; add the certificate pass-through), then the
general "address from an answer" and token-parameter capabilities (Box, Encompass push), then inbound profiles (pull
for all three) with switch-over part 3. Each profile file gets a contract test against the vendor's published API
description and a live test marked to run only against a sandbox the customer provides.

No other product's name or behaviour in code (this document names the three systems as the task asks; nothing is
built).
