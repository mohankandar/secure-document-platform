# 0309b part 2: the sender certificate store and "Require the sender's certificate"

Branch `feature/0309b2-sender-certificate-store`, from 0309b `b0bc9676` (0309b with `next` `89987d03`). Owner 10 Dec 2026 08:28: yes to option (a) of 0309b Q1. Design chat 08:30: "`integration_sender_certificates` with current/next/retired slots, fingerprint and dates only, switch-at, history like 0309; `integration_connections.require_sender_certificate` default off; changelog 122, expand only."

No other product's name or behaviour in code: "the sender" and "the connection" throughout.

## What changed

1. **Schema (changelog 122, expand only)**, included right after 117 so the roll-back tests that count from the end need no change:
   - `integration_connections.require_sender_certificate`: BOOLEAN NOT NULL, default false. Every existing connection stays as it is.
   - `integration_sender_certificates`:
     - holds the connection, the entity, the state (CURRENT, NEXT or RETIRED), the SHA-256 fingerprint, the validity dates, the switch time, who added it and when, and when it was retired;
     - check constraints: the state, the fingerprint's form, a switch time only on NEXT, and a retired time if and only if RETIRED;
     - one CURRENT and one NEXT at most per connection (partial unique indexes).
   - `integration_sender_certificate_changes`: a numbered history per connection, in the same shape as 0309's.
   - Every column has its remark.
2. **Store** (`JdbcSenderCertificateStore`, port `SenderCertificateStore`):
   - Every change locks the connection's row first, so two changes never take the same history number.
   - The require switch is read and written only here: the JPA entity does not map the column, so saving a connection never changes it (the same approach as 0307's `intake_type`).
   - The sign-in check costs one read per request (`acceptedIfRequired`). It returns nothing when the switch is off. Otherwise it returns the current fingerprint, plus the next one once its switch time has come (before the job has run), each only within its dates.
3. **Service** (`SenderCertificateService`), which is also the sign-in check's `SenderCertificates`:
   - IT pastes the sender's public certificate as PEM. LexaVault reads it and keeps only the fingerprint and the dates.
   - Refused with LV-CFG-003, before the store is touched: empty or too long text, anything holding "PRIVATE KEY", two certificates, or text that is not a certificate.
   - Only push API and scanner connections take sender certificates; these are the two paths the proxy checks.
   - The switch goes on only when there is a certificate to accept. Turning it off needs none.
   - Every change is audited as `INTEGRATION_CLIENT_CERTIFICATE_CHANGED` with `certificate=sender`, the change, the state, the fingerprint and the end date. No name from the certificate is recorded.
4. **Job:**
   - 0309's `ClientCertificateScheduler` round also switches due next sender certificates and warns at 30, 7 and 1 days and at the end. Each warning is recorded once per certificate and threshold, marked `certificate=sender`, and becomes the same message to the entity's IT.
   - The sender part runs in its own try, so a failure on either side never holds up the other.
5. **API:**
   - `GET/POST /api/v1/integrations/{id}/sender-certificates`, `PUT …/required`, `POST …/switch`, `…/schedule` and `…/discard-next`.
   - All need TENANT_INTEGRATION_MANAGE.
6. **Screen:** push API and scanner connections in Admin › Integrations get a "Sender certificates" disclosure, next to 0309's "Client certificates" and the same look and structure.
   - "Require the sender's certificate" can be switched on only after a certificate is added; turning it off asks first.
   - The accepted and next slots show the fingerprint and the dates.
   - IT pastes the certificate or chooses a file; the paste is checked before it is sent.
   - Switch now, Switch at (offered: when it becomes valid), Discard next, History.
7. **Sign-in:** the interceptor, reader and check from part 1 are unchanged. With every switch off by default, senders sign in exactly as before.

## Limits and notes (please confirm or object)

1. **Audit actions reused.** The changes and warnings use 0309's `INTEGRATION_CLIENT_CERTIFICATE_CHANGED` and `…_EXPIRING`, with `certificate=sender` in the detail. Two new actions would also need the allow list, the audit sentences, the action lists and the frozen screens' audit words. The messages to IT say "certificate", which fits both. If you want separate actions, that is a small follow-up.
2. **Frozen area.** The screen is a new disclosure in `src/studio/admin`, built as part of 0309b's approved proposal (item 3: "pasted or chosen on the screen"), with the same look and structure as 0309's panel.
3. **The proxy must be set up.** Requiring the certificate on a connection while the proxy passes no certificate refuses every sender (LV-AUT-012). The switch's hint says the proxy must pass it on (part 1's kit setting `front.senderCa`).
4. **Data dictionary:** regenerated with `scripts/Update-LexaVault-DataDictionary.sh` (the bash twin of the .ps1) on its own throwaway database.

## Files

- Backend:
  - changelog `122-sender-certificates.xml` and the master list;
  - `port/out/SenderCertificateStore.java` and `integration/SenderCertificateService.java` (new);
  - `infrastructure/certificates/JdbcSenderCertificateStore.java` (new);
  - `api/integration/SenderCertificateController.java` (new);
  - `api/config/ClientCertificateConfig.java` (beans), `api/lifecycle/ClientCertificateScheduler.java` (sender round), `api/intake/sender/SenderCertificateConfig.java` (comment).
- Frontend: `types/index.ts`, `api/client.ts`, `studio/admin/clientCertificateRules.ts`, `studio/admin/SenderCertificatesPanel.tsx` (new), `studio/admin/IntegrationsArea.tsx`.
- Tests:
  - New: `SenderCertificateStorePostgresTest` (6), `SenderCertificateServiceTest` (6).
  - Added to: `ClientCertificateSchedulerPostgresTest` (+1), `clientCertificateRules.test.ts` (+1), `adminIntegrations.spec.ts` (+1).
- Docs: `docs/data/DATA-DICTIONARY.md`, `docs/data/RELATIONSHIPS.md`; maps 06, 10, 12 and 13b.

## Proof

| Command | Result |
|---|---|
| Targeted, with Postgres tests on the throwaway `lexavault-0307-pg`: `mvn -o -B -q -Pdev-build test -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api -Dtest='SenderCertificate*Test,ClientCertificate*Test,SenderCertificateStorePostgresTest,ProtectionRulesTest'` | 0 failures: SenderCertificateStorePostgresTest 6, SenderCertificateServiceTest 6, SenderCertificateInterceptorTest 7, SenderCertificateReaderTest 7, ClientCertificateStorePostgresTest 3, ClientCertificateSchedulerPostgresTest 3, ProtectionRulesTest 7. First run: one test failure in my own new test (the testkit's `pem()` also holds the private key, which the service rightly refused); the test now pastes the certificate alone. |
| `node node_modules/typescript/lib/tsc.js --noEmit` | 0 errors |
| `npm run -s test:vocabulary` | 358/358 |
| `LV_E2E_PORT_BASE=15375 npx playwright test --config playwright.oidc-signin.config.ts e2e-oidc/adminIntegrations.spec.ts` | 22/22. First run: the new test used `check()` on a switch that changes after the server answers; now a click and a wait. |
| `git add -N . ; python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |
| Full verify: `cd backend; mvn -o -B -fae -T2 -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api`, Postgres tests on `lexavault-0307-pg` | domain 238, scan bridge 149, application 1278, infrastructure 533 (5 skipped), API 1594 (10 skipped) with **2 failures, both explained**: `DataDictionaryPostgresTest` (the committed dictionary was not yet regenerated: 133 tables, 1282 columns against live 135, 1301; fixed below) and `Task0218ReadingServiceTest.everyAnswerThatIsNotAWholeReadingIsAReason` (expected BAD_ANSWER, got TIMEOUT after 10 s while three sessions' builds and a reading PoC shared the machine; OCR code this change does not touch; rerun alone: 12/12). |
| `mvn -o -B -q -Pdev-build package -DskipTests -pl …` then `bash scripts/Update-LexaVault-DataDictionary.sh` (its own throwaway container, removed) | "135 tables … every table and column has a comment"; DATA-DICTIONARY.md 1282 → 1301 columns (the 18 of the two new tables and `require_sender_certificate`); RELATIONSHIPS.md unchanged |
| `mvn … test -Dtest=DataDictionaryPostgresTest` and `-Dtest=Task0218ReadingServiceTest`, after the regeneration | 3/3 and 12/12 |
