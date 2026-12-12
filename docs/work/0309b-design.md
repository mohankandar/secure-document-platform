# 0309b: inbound client certificates through the proxy (design, for the design chat)

Approved 9 Dec 2026 16:05 (0309 Q3): inbound senders prove themselves with a client certificate, verified by the front end (the install kits' nginx), as 0309b after the outbound part. Branch `feature/0309b-inbound-client-certificates`, from 0309 (`98911de5`). No other product's name or behaviour: "the sender" throughout.

## What is there today

- **The app does not terminate TLS.** Both install kits put nginx in front (`install/cluster/nginx-lexavault.conf`, used by the one-machine kit too): `listen 443 ssl` with the server certificate, and `X-Forwarded-For` / `X-Real-IP` set. The app has no trusted-proxy setting.
- **Inbound senders:** the push API (`/api/v1/external-intakes`) and the scanner (`/api/v1/scanner-intakes`). They sign in with an OIDC machine token whose client is bound to the connection (`clientPrincipal`, `ActiveOidcMachineTenantBindings`).
- **platform-core 1.3.0 has nothing for inbound certificates.** Its certificate pieces are outbound only: `ClientCertificate`, `CertificateSource`, `IntegrationCredentials`. So this is LexaVault code, kept generic: "sender", "proxy".
- **0309's approved schema item for inbound** was a text list `accepted_sender_cert_fingerprints` on the connection. 0309's revision R2 replaced the connection columns with the library's two tables and kept only the outbound switch. So inbound has no schema yet.

## Proposal

1. **nginx (both kits):** `ssl_verify_client optional;` with `ssl_client_certificate` pointing at a CA bundle IT places (a new kit setting; no CA bundle means nothing changes). For the two sender paths only, the proxy sets `X-Client-Cert: $ssl_client_escaped_cert` when `$ssl_client_verify = SUCCESS`. It always clears any `X-Client-Cert` that came from outside.
2. **The app takes the header only from the proxy.** A new setting gives the proxy addresses (`securedoc.intake.client-certificate.trusted-proxies`, a list of addresses or ranges; empty, the default, means the header is never read). From any other address a request carrying the header is refused with a new LV code. The app reads the certificate itself: it computes the SHA-256 fingerprint and checks the validity dates. It does not take a fingerprint the proxy worked out.
3. **Per connection: accepted sender certificates.** IT adds the sender's certificate (public, PEM, pasted or chosen on the screen); only its fingerprint, subject, issuer and dates are kept, never anything secret. There are two slots, current and next, as for outbound. "Switch now" or "Switch at" uses 0309's job and history, so a sender can renew with no gap. Expiry warnings come at 30/7/1 days through 0309's job.
4. **Certificate with the token (this task):** on a connection with "Require the sender's certificate" switched on, a request also needs a matching certificate besides its token. No certificate, or one not on the list, is refused with an LV code and audited (fingerprint only). Connections with the switch off work as today.
5. **Tests:** test certificates generated in memory with the testkit's `TestCertificates`, none in the repository. Cases:
   - the header from a non-proxy address is refused;
   - the header from the proxy with an accepted certificate is admitted;
   - a certificate not on the list is refused;
   - an expired certificate is refused;
   - the next slot is accepted only after its switch;
   - a request with no certificate on a "require" connection is refused;
   - with the switch off, today's behaviour holds.
   Kit checks: the nginx file clears the header from outside and sets it only on the sender paths.

## Questions for the design chat

- **Q1 schema (needs the owner's word):**
  - **(a, recommended)** a new table `integration_sender_certificates` with: connection, entity, state CURRENT / NEXT / RETIRED, sha256, subject, issuer, valid from and to, switch at, added by and at, retired at. Its changes are written into 0309's `integration_client_certificate_changes` with a direction column (or a sibling table), plus `integration_connections.require_sender_certificate` (boolean, default false). Changelog 122, expand only.
  - (b) the approved text list column. It is simpler, but it has no slots, switch time, history or expiry dates.
- **Q2 certificate alone:** should a certificate ever be a sender's only proof, with no token? That is a new sign-in path next to OIDC machine admission (an area that needs the owner's word). **Recommended: not in 0309b.** The certificate is required in addition to the token; "certificate alone" can be a later task if a customer needs it.
- **Q3 header and kit:** `X-Client-Cert` carrying the URL-escaped PEM (nginx's `$ssl_client_escaped_cert`), and the CA bundle as a new kit setting (absent means no change), as above? Recommended: yes.
