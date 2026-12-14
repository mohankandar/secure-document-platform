# 0309: client certificates on connections, and OAuth 2.0 for a polling source

Branch `feature/0309-client-certificates` (from `next` `5839f3bf`; `next` `e44dea55` merged in `710d0112`). Design: `docs/work/0309-design.md` (and its revision after reading platform-core 1.3.0). Owner answers: R1 as proposed and R2 (a), in C's session 21:28 and the design chat 22:16, 9 Dec 2026. This report covers the outbound part: **0309b** (inbound client certificates through the proxy) comes later, after 0312.

No other product's name or behaviour in code. Code says "destination", "source" and "the other side" only. Platform-core's credential model is used as it is (independence rule).

## What changed

**Part 1, OAuth 2.0 for a polling source** (commits `f72c0f4b`, `9ccacd8d`, already on the branch): a polling source can sign in with OAuth 2.0 client credentials through platform-core's token client. The token address, client ID, scope and audience are kept as the connection's settings with no profile; the source can't be switched on without them (LV-CFG-003). A 401 from the source drops the held token. Token failures are POLL_TOKEN_UNAVAILABLE (LV-INT-040) and POLL_TOKEN_REFUSED (LV-CFG-003). The screen asks for these settings.

**Part 2, client certificates** (this commit):

1. **Every outbound web connection can present a client certificate.** This covers the document store, polling sources and split delivery over the web. It can be the sign-in ("Client certificate (mutual TLS)") or come on top of another sign-in, using the new switch "Also present a client certificate". That switch is `integration_connections.client_certificate_also`, allowed only with a sign-in that isn't NONE or MTLS. MTLS is no longer refused for polling or the document store. On an inbound source, MTLS keeps its old meaning (the sender's certificate).
2. **Platform-core's credential model, in LexaVault's tables (R2 a).** `ConnectionCertificates` wraps platform-core 1.3.0's `IntegrationCredentials` and `CredentialExpiry`. Underneath is `JdbcClientCertificateStore`, the library's `CredentialStore`, which writes two new tables. Changelog 117 is expand-only and has remarks on every table and column. Saves use an optimistic version check. There is at most one certificate in use and one next per connection, and a retired row never changes.
3. **The app never writes a secret.** IT places the PKCS#12 keystore in the secret folder as `file:LEXAVAULT_SECRET_<entity>_…` and names the secret that holds its password. Both references are checked with the entity's secret-name rule, and the file must be inside the secret folder. The tables and screen hold subject, issuer, serial, SHA-256 fingerprint, validity and the references. They never hold a certificate, key or password.
4. **Switching (R1).** The first certificate added is the one in use. A later one waits as "next". IT can test it ("Test next" makes one real secure connection presenting it), then switch now or set a switch time. The screen offers the time it becomes valid. IT can also discard it. A gated job (`ClientCertificateScheduler`, RunOnce `client-certificates`, every 5 min, `securedoc.integrations.client-certificates-enabled`) makes due switches and records them as the system. There is no automatic fallback.
5. **Using the certificate.** The document store goes through platform-core's `CallEngine` with the connection's certificate source. A profile must list `MUTUAL_TLS` in its sign-in types, or it refuses a certificate connection. Polling and split delivery use the JDK client. Each certificate gets its own client, cached by fingerprint, so a switch takes effect on the next call without a restart. A refused handshake is **LV-CFG-017** "Client certificate refused". A missing, ended, not-yet-valid or unreadable certificate is **LV-CFG-016** "Client certificate can't be used". Both codes have guide text and steps.
6. **Expiry warnings at 30, 7 and 1 days, and at the end.** The job writes one audit record INTEGRATION_CLIENT_CERTIFICATE_EXPIRING per certificate and threshold, however often it runs. Each record becomes one message to the entity's IT, through the new technical event `integration.certificate-expiring` (sent at once). Every change is audited as INTEGRATION_CLIENT_CERTIFICATE_CHANGED, and the audit trail lists both actions under Administration.
7. **Screen.** Admin › Integrations: an outbound web connection that presents a certificate gets a "Client certificates" section on its row. It shows the certificate in use and the next one: subject, issuer, fingerprint, valid from and until, and a warning within 30 or 7 days. It offers Add (keystore reference, password reference, alias, switch time), Test next, Switch now, Set switch time, Discard next and History. The editor has the "Also present a client certificate" switch. For an outbound MTLS connection, the editor hides "Where the key is stored" and points to the section instead. The look and structure are unchanged.

## Limits and notes (please confirm or object)

1. **Switching back.** Platform-core retires the old certificate at the switch. "Switch back" therefore means adding the old keystore again as next and switching now, which works while it is still valid. The confirmation dialog says so.
2. **Trust for polling and split delivery** is the JVM's own, as before 0309: the private-CA setting reaches only platform-core's calls (the document store).
3. **The OAuth 2.0 token request doesn't present the certificate** (polling with "also"). Only the call to the source does. Tell me if a token server needs it too.
4. **The library's KEYSTORE_RENEWED** (written by the library during a call when the keystore file changes) appears in the certificate history but not in LexaVault's audit trail.
5. **TLS handshake tests skip on this laptop.** TLS to 127.0.0.1 is intercepted here (antivirus), so `ConnectionCertificatesTest` and `DestinationClientCertificateTest` skip their real handshake cases and run them on CI. The other cases run here.
6. **LV codes CFG-016 and CFG-017**: another branch may also add codes to the CFG area. Whoever merges second renumbers.
7. **Gated scheduled task count** in `ProtectionRulesTest` goes from 15 to 16. 0308 also adds one, so it becomes 17 when both are in `next` (round 13 already has 0308: settled at the merge).

## Disclosed test changes

- `IntegrationConnectionTest`: the assertion "polling refuses MTLS" is replaced by `aConnectionLexaVaultCallsMayPresentAClientCertificate` and `anInboundSourceNeverPresentsALexaVaultCertificate`, because 0309 now allows it.
- `ProtectionRulesTest`: gated scheduled tasks 15 → 16 (the new job).
- `LvErrorCodeRegistryTest`: CFG area 15 → 17, total 169 → 171. `lvCodes.test.ts`: 169 → 171.
- My own test mistakes fixed while building (not product changes): a timestamp compared without truncating to microseconds, a list order assumed where `added_at` is equal, and an unresolvable test host replaced by `localhost`.

## Files

- Domain: `integration/IntegrationConnection.java` (flag, `presentsClientCertificate`, rules), `audit/AuditAction.java` (+2), `error/LvErrorCode.java` (+2), `lv-error-guide.properties`, `lv-what-to-do.properties` (generated).
- Application: `port/out/ClientCertificatePort.java`, `integration/ClientCertificateService.java` (new); `integration/IntegrationConnectionService.java`, `error/LvErrorCodes.java`, `compliance/AuditSentences.java`.
- Infrastructure: `certificates/ConnectionCertificates.java`, `certificates/JdbcClientCertificateStore.java` (new); `delivery/DestinationProfiles.java`, `delivery/ProfileDestinationDeliveryAdapter.java`, `intake/polling/HttpPollingSourceAdapter.java`, `routing/DerivedDestinationDeliveryAdapter.java`, JPA entity and adapter; changelog 117 and the master list.
- API: `integration/ClientCertificateController.java`, `config/ClientCertificateConfig.java`, `lifecycle/ClientCertificateScheduler.java` (new); `config/DestinationDeliveryConfig.java`, integration request/response/controller, `controller/AuditController.java`, `notifications/LexaVaultEvents.java`, `notifications/StoredNotices.java`.
- Frontend: `studio/admin/ClientCertificatesPanel.tsx`, `studio/admin/clientCertificateRules.ts` (new); `IntegrationsArea.tsx`, `auditRules.ts`, `types/index.ts`, `api/client.ts`, `lvErrorCodes.generated.ts` (generated), `package.json` (new test file in `test:vocabulary`).
- Tests (new): `ConnectionCertificatesTest` (11), `DestinationClientCertificateTest` (5), `ClientCertificateServiceTest` (5), `ClientCertificateStorePostgresTest` (3), `ClientCertificateSchedulerPostgresTest` (2), `clientCertificateRules.test.ts` (9).
- Docs: `docs/api/error-codes.md` (two codes), `docs/work/lv-error-codes.md`, `docs/data/DATA-DICTIONARY.md` (130 tables); maps 02, 06, 11, 12, 13b.

## Proof

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` with `LEXAVAULT_TEST_PG_URL` set to C's throwaway PostgreSQL (`lexavault-0307-pg`) | domain 218, application 1,197, scan bridge 149, infrastructure 515 (5 skipped), API 1,456 (10 skipped): **1 failed**, `WindowsServiceTest.anAppThatEndsByItselfEndsTheProcessWithAFailureSoWindowsRestartsIt` (its 10 s thread wait ran out while A's night run and the browser suites loaded the machine; 0309 does not touch `WindowsService`). New Postgres tests passed: ClientCertificateStorePostgresTest 3, ClientCertificateSchedulerPostgresTest 2 |
| same, `-Dtest='WindowsServiceTest,ConnectionCertificatesTest'` | BUILD SUCCESS: WindowsServiceTest 7/7 (1 s), ConnectionCertificatesTest 11 (2 handshake cases skipped: local TLS interception) |
| first verify runs, not counted | (1) stopped at the CFG/total code-count expectation (169, then corrected to 171, disclosed above); (2) my error: the database user was read from a container variable that does not exist, so 58 Postgres tests could not sign in; rerun with the image's default user |
| `mvn ... -Dtest='LvErrorCodeGuideTest,LvErrorCodeFrontendFileTest' -Dlv.codes.write=true` | guide properties and `lvErrorCodes.generated.ts` written from `docs/api/error-codes.md` |
| `scripts/Update-LexaVault-DataDictionary.ps1 -JarPath <0309 jar>` (its own throwaway postgres:16, removed by the script) | 130 tables, 1,248 columns; every table and column has a comment |
| `cd frontend/securedoc-ui; npm run test:auth; npm run test:vocabulary; npm run test:ui-framework` | auth 19, vocabulary 351 (incl. clientCertificateRules 9), ui-framework 8 (tsc clean): 0 failed |
| `$env:LV_E2E_PORT_BASE=15375; npm run test:oidc-signin; npm run test:tablet; npm run test:a11y` | oidc-signin 271 passed, tablet (WebKit, iPad) 110 passed, keyboard and screens (a11y) 532 passed: 0 failed |
| `git add -N .; python docs/architecture/maps/check-refs.py .` | 7,416 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean (2,471 files) |

## Next

- 0322 Q2 follow-up (design chat 22:16: store each entity's effective settings once at upgrade), then 0312 (splits also to the document store, changelog 118), then 0309b (inbound client certificates through the proxy).
