# 0309: client certificates (mutual TLS) on connections, and OAuth2 for polling: design

Requirement R5/R9 (design chat 9 Dec 2026 09:56): a client certificate on every connection type, as the "passwordless" option. The certificate is stored encrypted through the secret store, never in our tables or logs; it is shown only as subject, fingerprint and expiry. IT gets expiry warnings at 30, 7 and 1 days. A swap needs no downtime (the old and new certificates are valid together). The Test button proves the certificate works. The other sign-in types stay as they are. Folded in from 0308 (Q6): OAuth2 client credentials for a polling source.

No other product's name or behaviour. The far end is "the destination" or "the source".

## What is there today (checked on `next` `5839f3bf`)

- `IntegrationAuthenticationType` already has `MTLS`. It is refused everywhere:
  - the domain refuses it for polling, the document store and split HTTP delivery (`IntegrationConnection.java:367-405`);
  - the adapters refuse it as well: polling (`HttpPollingSourceAdapter.java:151`), destination profiles (`DestinationProfiles.java:289`) and split delivery.
- OAuth2 client credentials works for the document store only. Polling and split HTTP delivery refuse it.
- **Secrets are read, never written.** A connection names a secret (`secretReference`). The app reads it at each use from an environment variable (`env:`) or from a file in the secret folder (`file:`), never keeps it, and allows only names of that entity, `LEXAVAULT_SECRET_<entity>_...` (`AppSecretResolver`, `IntegrationSecrets`). Nothing in LexaVault stores a secret today.
- **The app does not terminate TLS.** No `server.ssl` is set: HTTPS ends in front of the app (the install kits). Inbound senders (push API, scanner) sign in with a token whose client is bound to the connection (`clientPrincipal`).

## Proposal

### 1. Outbound: LexaVault presents a client certificate (all HTTP connections)

This covers the document store, split HTTP delivery and polling sources (including 0308's migration source).

- **Sign-in type "Client certificate".** The connection names a secret holding a PKCS#12 bundle (certificate chain and private key) and a second secret for its password, both `LEXAVAULT_SECRET_<entity>_...`. They are read at each use and never kept, the same way as every secret today.
- **Combined with another type.** A destination can ask for a certificate and a token together. "Client certificate" is therefore a separate switch on the connection ("Also present a client certificate"). It can sit next to None, Basic, API key, JWT or OAuth2; it is not a sixth exclusive type. The existing `MTLS` value becomes "certificate only" (the switch on, no other sign-in).
- **One HTTP client per certificate.** Each connection's HTTP client is built with an `SSLContext` from its bundle. It is cached by the bundle's fingerprint, so a swap takes effect on the next call without a restart.
- **Swap with no downtime.** There are two slots, "current" and "next". When the next certificate is valid (its start date has passed), it is used. If the far end refuses it with a TLS handshake error, the call is retried once with the current certificate, and both outcomes are audited. IT removes the old one when the far end has the new one.
- **What the screen shows:** for each slot, the subject, issuer, SHA-256 fingerprint, "valid from" and "valid until". It never shows the key, the password or the bundle.
- **Private CA:** the existing "trust this CA" setting is used unchanged; it is the server side of the same TLS connection.
- **Test:** the existing Test button does a real TLS handshake with the certificate. It says: works; the far end refused the certificate (new LV code); the certificate has expired; or the certificate can't be read (wrong password or format, new LV code).

### 2. Inbound: a sender proves itself with its certificate (push API, scanner)

The app does not terminate TLS, so it cannot see a client certificate itself. Two ways:

- **(a) Recommended.** The front end (the install kit's reverse proxy) verifies the client certificate and passes it on in one header. The app takes that header only from the configured proxy addresses; it is refused from anyone else. The app then matches the certificate's SHA-256 fingerprint to the connection's "accepted sender certificates" (current and next). Only fingerprints are stored, as they are public values, not secrets. The install kits 0284/0285 get the proxy setting.
- **(b)** The app terminates TLS itself on a separate intake port with client authentication. This is more moving parts for IT (a server certificate and key per installation) and not needed when (a) is there.

Either way, a certificate can be the sender's only proof or sit alongside its token (the same switch idea as outbound).

### 3. OAuth2 client credentials for polling (from 0308)

The token client the document store uses (`DestinationProfiles` OAuth2, with audience and Basic client authentication) is reused for polling: token address, client ID, scope or audience, and the client secret by reference. The token is cached until shortly before it expires. A 401 fetches a new token once.

### 4. Expiry warnings

A daily job (gated like the others) reads each connection's certificates. At 30, 7 and 1 days before expiry, it sends one notification to the entity's IT (the existing notifications, as for outages). An expired certificate shows on the connection's health as "certificate expired" with its LV code. The warning names the connection and the date only.

### 5. Schema (expand only, remarks, dictionary)

`integration_connections` gets nullable columns:
- `client_cert_secret_reference`, `client_cert_password_reference` (current slot);
- `client_cert_next_secret_reference`, `client_cert_next_password_reference` (next slot);
- `client_cert_also` (boolean, default false);
- `accepted_sender_cert_fingerprints` (inbound, text list);
- no new columns for polling OAuth2: the token address, client ID, scope and audience already live in the connection's `destination_settings` (`DestinationSettings`), which a polling source then uses as well.

Only references and fingerprints are stored, never a certificate, key or password. The certificate's subject and dates are read from the secret when the screen asks; they are not stored.

### 6. Tests

- A local HTTPS server that requires a client certificate, using test certificates generated in memory at run time (none in the repository). Cases:
  - accepted;
  - wrong certificate → refused;
  - expired → refused with its code;
  - next slot refused → falls back to the current one, audited;
  - wrong password → "can't be read";
  - the key never appears in logs or answers.
- Inbound: the header is taken only from a proxy address; from anywhere else it is refused. A fingerprint not on the list is refused.
- Polling with OAuth2: token fetched and cached; a 401 refreshes once.
- Frontend: the switch, the two slots shown as subject, fingerprint and expiry, and Test.

## Questions for the design chat

1. **Upload or name?** The task says "upload the certificate (stored encrypted through the secret store)". Today LexaVault writes no secret: IT places a secret in the environment or the secret folder and names it.
   - **(A) Recommended:** keep that. IT places the bundle as a `file:` secret and names it. The screen reads it and shows subject, fingerprint and expiry. Nothing new can write secrets.
   - **(B):** an upload on the screen writes the bundle into the secret folder, under the entity's name prefix, with owner-only file rights. This means the app gains write access to its own secret folder.
   - **(C):** an upload is encrypted with the key service and stored. That puts it in our storage, which the task rules out.
2. **Combined with a token:** a separate "Also present a client certificate" switch, as proposed, rather than a single exclusive "Certificate" type?
3. **Inbound:** (a) the proxy verifies and forwards, with the install kits changed, or (b) the app's own TLS port? Recommended: (a). Is inbound in 0309 at all, or outbound first and inbound as 0309b?
4. **Swap rule:** use the next certificate once it is valid, and fall back to the current one on a handshake refusal, audited. Or should IT switch it explicitly?
5. **Schema:** the columns in section 5, expand only?

Recommended: (A), yes, (a) with inbound as 0309b, yes, yes.

## Revision after reading platform-core 1.3.0 (before building; design chat 16:05 answers kept where they fit)

platform-core 1.3.0, which LexaVault already uses (`platform.version`), has client certificates built in:

- **Using the certificate:** `Outbound.send(..., ClientCertificate)` presents a client certificate. The profile engine (`CallEngine`, used today for the document store) takes a `CertificateSource` and has `SignIn.MutualTls.alone()` and `.with(otherSignIn)`, which is exactly the approved "also present a client certificate" switch (Q2).
- **Managing certificates:** `IntegrationCredentials` has `useKeystore(integration, KeystoreRef(path, passwordSecretRef, alias))`, matching the approved Q1 A: IT places the file and names it, and LexaVault writes no secret. It also has `upload(...)` (sealed under the customer's keys), which we would not offer. Slots are CURRENT, NEXT and RETIRED, with `switchToNext`, `scheduleSwitch(at)`, `discardNext`, `switchDue(now)` for a job, a history of every change with who and when, and `CredentialView` (subject, issuer, serial, SHA-256, valid from and to).
- **Expiry and tests:** `CredentialExpiry.check(now)` gives the warnings at the default days. The testkit has `TestCertificates` and a `MockDestination` that sees the peer certificate.

Following the independence rule (use platform-core's libraries, don't rebuild them), 0309 should use these. Two approved points change:

- **R1 (Q4, swap rule):** the library switches explicitly ("Switch now") or at a time IT sets ("Switch at"); `switchDue` runs from a gated job. It has no automatic "use next once valid, fall back on a handshake refusal". Proposed: when IT adds the next certificate, the screen offers "Switch now" or "Switch at <date and time>" (default: when the next one becomes valid). There is no automatic fallback; a refused handshake shows its LV code and IT can switch back to the old certificate until it is retired. Downtime stays at zero when IT times the switch with the far end.
- **R2 (Q5, schema):** the library's store (`PostgresCredentialStore`) uses its own `int_credential` and `int_credential_change` tables, which belong to its integration schema (`int_integration`, Flyway `db/platform/integration`). LexaVault runs none of that today. Two ways:
  - **(a) Recommended:** LexaVault implements the library's small `CredentialStore` interface (list, version, save, history, active) over two LexaVault tables. These are the same columns as `int_credential` and `int_credential_change`, without the `sealed` value since there is no upload. Liquibase changelog 117, expand only, with remarks. `integration_id` references `integration_connections`.
  - **(b):** install platform-core's integration schema next to ours, and mirror each connection into `int_integration`. That means a second schema tool and a second copy of the connections.
  - The connection itself then needs only the "also present a client certificate" switch (one boolean column), instead of the four reference columns proposed above.

Everything else is unchanged: outbound first, then 0309b inbound through the proxy; OAuth2 for polling through the same engine pieces; Test; 30/7/1-day warnings; nothing secret in our tables or logs.
