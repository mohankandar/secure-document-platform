/**
 * Task 0114: LexaVault's install proof. Installs LexaVault from its package alone, step by step as docs/install/INSTALL.md
 * says, on a clean machine (GitHub's Linux and Windows runners), and checks the first-install criteria a machine can:
 *
 *   1. no secret is in the package;
 *   -  a throwaway login system (Keycloak from its own zip), with one person and one administrator, and a throwaway key
 *      service (Vault from its own zip, development mode, Transit);
 *   2. the schema step runs with an administrator account (the schema owner), and gives the everyday account its rights;
 *   3. setup with the sign-in file, the first entity by the install command, then LexaVault runs with the everyday account;
 *   4. a person signs in; one document end to end (intake, redaction with a stand-in AI server since there is no GPU, one
 *      finding decided in review, delivery to a folder), and no redacted value in the delivered file; the test mark
 *      (task 0057) on it under the demo licence, none under a PRODUCTION licence (task 0282);
 *   5. stop and start again: the case is still there;
 *   6. a backup of the database restored to a test copy;
 *   7. the licence (task 0282): the demo licence shows as for tests; a PRODUCTION licence shows as none, LexaVault starts
 *      on it VALID, the guide's renewal shows EXPIRING, EXPIRED_IN_GRACE (new work still taken) and VALID again, the
 *      licence's second entity slot is activated and a slot no licence lists is refused;
 *   8. an upgrade from the previous build: the previous package installed in a database of its own with a case in it, then
 *      upgraded with this package (stop, schema step, start); the case is still there and a new one goes through;
 *   9. (Linux) LexaVault as a Linux service (install/linux-service, INSTALL.md): the install script refuses an erase log on
 *      the storage's file system and changes nothing; --what-if changes nothing; --apply installs and starts it, and
 *      "systemctl start" returns once it takes requests; a stop is graceful (exit 143, a success); after kill -9, and after
 *      the server ends by itself, systemd starts it again; an erase log that can't be mounted keeps it from starting; the
 *      removal leaves the package, the settings and the logs.
 *
 *   node test-tools/install-proof/install-proof.mjs <package folder> <previous package folder>
 *
 * LEXAVAULT_PROOF_NO_PREVIOUS (PR #81, design chat 14 Dec 02:58 (a)): when the previous commit predates the package (a
 * first release), the workflow gives no previous package and sets this to why; step 8 is then SKIPPED with that reason in
 * the summary. Without it, a missing previous package fails step 8 (never skipped by itself).
 *
 * A production build (LEXAVAULT_BUILD_KIND=production, task 0282) also needs LEXAVAULT_PROOF_LICENCE (below) and keytool.
 *
 * Needs PostgreSQL's command-line tools on the PATH and an administrator login in PGHOST, PGPORT, PGUSER and PGPASSWORD
 * (the runner's own PostgreSQL); KEYCLOAK_HOME (an unpacked Keycloak zip) and VAULT_BIN (Vault's program); Java 21 (java and jar) and Node 22. Everything
 * it makes (accounts, databases, folders, the login system's realm and people) is new and named for this run. No password
 * or token is printed or written to a file, except where the install guide puts the service's secrets: step 9 writes
 * /etc/lexavault/application.properties (root:lexavault, 0640) on the runner. Codes, counts and times only.
 * Step 9 needs systemd and sudo without a password (GitHub's Linux runner).
 */
import { spawn, spawnSync } from 'node:child_process';
import { createHash, randomUUID } from 'node:crypto';
import { appendFileSync, existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { testMarked } from './test-mark.mjs';

const isPackage = (dir) => dir && existsSync(join(dir, 'lexavault.jar'));
const pkg = resolve(process.argv[2] ?? '');
const previousPkg = process.argv[3] ? resolve(process.argv[3]) : null;
const noPrevious = (process.env.LEXAVAULT_PROOF_NO_PREVIOUS ?? '').trim();
if (!isPackage(pkg)) {
  console.error(`Not a LexaVault package folder (no lexavault.jar): ${pkg}`);
  process.exit(2);
}
const keycloakHome = process.env.KEYCLOAK_HOME ? resolve(process.env.KEYCLOAK_HOME) : '';
if (!existsSync(join(keycloakHome, 'bin'))) {
  console.error('KEYCLOAK_HOME does not name an unpacked Keycloak (no bin folder).');
  process.exit(2);
}
const vaultBin = process.env.VAULT_BIN ? resolve(process.env.VAULT_BIN) : '';
if (!existsSync(vaultBin)) {
  console.error('VAULT_BIN does not name the Vault program.');
  process.exit(2);
}
const windows = process.platform === 'win32';
/*
 * Task 0282: a production build (LEXAVAULT_BUILD_KIND=production) is proven with the proof's own licences
 * (LEXAVAULT_PROOF_LICENCE: the folder ProofLicenceFiles wrote; the build trusts its throwaway key). A production key gets
 * no http login system (SETUP_HTTP_ISSUER_NOT_ALLOWED), so the throwaway login system serves https with a certificate made
 * here; LexaVault is told it as a private certificate authority (platform.outbound.private-ca-file), and this script trusts
 * it by starting itself again with NODE_EXTRA_CA_CERTS. The certificate is for localhost and two days; its store's password
 * is made here, given to the login system only, and never printed.
 */
const production = (process.env.LEXAVAULT_BUILD_KIND ?? 'development') === 'production';
const proofLicenceDir = production ? resolve(process.env.LEXAVAULT_PROOF_LICENCE ?? '') : '';
if (production && !existsSync(join(proofLicenceDir, 'proof-licence.properties'))) {
  console.error('A production build needs LEXAVAULT_PROOF_LICENCE: the folder with the proof\'s licences (proof-licence.properties).');
  process.exit(2);
}
if (production && !process.env.LEXAVAULT_PROOF_TLS_DIR) {
  const dir = join(tmpdir(), 'lexavault-install-proof-tls', new Date().toISOString().replace(/[:.]/g, '-'));
  mkdirSync(dir, { recursive: true });
  const env = { ...process.env, LEXAVAULT_PROOF_TLS_PASSWORD: randomUUID().replaceAll('-', '') };
  const keytool = (args) => {
    const r = spawnSync('keytool', args, { env, encoding: 'utf8' });
    if (r.status !== 0) { console.error(`keytool ${args[0]} exited ${r.status}: ${(r.stderr || r.stdout || '').slice(0, 300)}`); process.exit(2); }
  };
  const pass = ['-storepass:env', 'LEXAVAULT_PROOF_TLS_PASSWORD'];
  keytool(['-genkeypair', '-alias', 'proof-login', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '2', '-dname', 'CN=localhost',
    '-ext', 'SAN=dns:localhost,ip:127.0.0.1', '-ext', 'EKU=serverAuth', '-storetype', 'PKCS12',
    '-keystore', join(dir, 'login.p12'), ...pass, '-keypass:env', 'LEXAVAULT_PROOF_TLS_PASSWORD']);
  keytool(['-exportcert', '-rfc', '-alias', 'proof-login', '-keystore', join(dir, 'login.p12'), ...pass, '-file', join(dir, 'login-ca.pem')]);
  // The same certificate in a Java trust store (JKS: read without a password), for JVM_TRUST below.
  keytool(['-importcert', '-noprompt', '-alias', 'proof-login', '-file', join(dir, 'login-ca.pem'), '-storetype', 'JKS',
    '-keystore', join(dir, 'trust.jks'), ...pass]);
  const again = spawnSync(process.execPath, process.argv.slice(1), { stdio: 'inherit',
    env: { ...env, LEXAVAULT_PROOF_TLS_DIR: dir, NODE_EXTRA_CA_CERTS: join(dir, 'login-ca.pem') } });
  process.exit(again.status ?? 1);
}
const tlsDir = production ? resolve(process.env.LEXAVAULT_PROOF_TLS_DIR) : '';
/*
 * Task 0282 finding: LexaVault checks a person's token with Spring's NimbusJwtDecoder.withIssuerLocation (SecurityConfig),
 * which reads the login system's discovery document and keys with its own client: it trusts the JVM's trust store only,
 * not platform.outbound.private-ca-file. Until that is settled, the production proof also gives its JVMs a trust store
 * with the login system's certificate, and says so. LEXAVAULT_PROOF_JVM_TRUST=off leaves it out (to show the finding).
 */
const jvmTrustOn = production && process.env.LEXAVAULT_PROOF_JVM_TRUST !== 'off';
const JVM_TRUST = jvmTrustOn ? [`-Djavax.net.ssl.trustStore=${join(tlsDir, 'trust.jks')}`, '-Djavax.net.ssl.trustStoreType=JKS'] : [];
/** The proof's licences (public): key id, customer, slots, the slot no licence lists, and the files in the order stored. */
const proofLicence = production ? Object.fromEntries(readFileSync(join(proofLicenceDir, 'proof-licence.properties'), 'utf8')
  .split(/\r?\n/).filter((l) => l && !l.startsWith('#')).map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1)])) : null;
const run = join(tmpdir(), 'lexavault-install-proof', new Date().toISOString().replace(/[:.]/g, '-'));
mkdirSync(join(run, 'logs'), { recursive: true });

const [appPort, aiPort, kcPort, kcManagementPort] = [18114, 11514, 18180, 19114];
// Each installation has its own key service, as every customer site does.
const vaultPorts = { fresh: 18200, upgrade: 18201 };
const base = `http://localhost:${appPort}`;
const kcBase = `${production ? 'https' : 'http'}://localhost:${kcPort}`;
const [REALM, PROVIDER, AUDIENCE, WEB] = ['lv114', 'proof-kc', 'lexavault-api', 'lexavault-web'];
const issuer = `${kcBase}/realms/${REALM}`;
// A slot of the demo licence, or of the proof's licence for a production build.
const SLOTS = production ? proofLicence.slots.split(',') : ['ENT-DEMO-0001'];
const [SLOT, ENTITY_NAME] = [SLOTS[0], 'Install Proof Entity'];
// Task 0139: the product names no model; the stand-in AI server offers these two neutral names and the app is told them.
const MODEL = 'text-model';
const VISION = 'vision-model';
const DIGEST = 'b'.repeat(64); // only the previous build (step 7) pins a model digest; the stand-in states it
const [DB, COPY, UPGRADE] = ['lexavault_proof', 'lexavault_proof_copy', 'lexavault_proof_upgrade'];
const OWNER = 'lexavault_owner';
const APP = 'lexavault_app';
const secret = () => randomUUID().replaceAll('-', '');
const [ownerPassword, appPassword, kcAdminPassword, vaultToken] = [secret(), secret(), secret(), secret()];
// The login system's people: groups of the demo role mapping (install/demo/role-mapping-lexavault-demo.csv).
const people = {
  person: { username: 'proof-person', password: secret(), groups: ['BusinessUsers', 'ElevatedUsers'] },
  admin: { username: 'proof-admin', password: secret(), groups: ['BusinessAdmins', 'TenantITAdmins', 'PlatformOperationsAdmins'] },
};
const dbUrl = (db) => `jdbc:postgresql://${process.env.PGHOST ?? 'localhost'}:${process.env.PGPORT ?? '5432'}/${db}`;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const results = [];
const started = Date.now();

/* ---------- reporting ---------- */
async function step(name, body) {
  const t0 = Date.now();
  console.log(`\n=== ${name}`);
  try {
    const detail = await body();
    results.push({ name, ok: true, seconds: Math.round((Date.now() - t0) / 1000), detail: detail ?? '' });
    console.log(`PASS ${name}${detail ? ` - ${detail}` : ''}`);
  } catch (e) {
    results.push({ name, ok: false, seconds: Math.round((Date.now() - t0) / 1000), detail: e.message });
    console.log(`FAIL ${name} - ${e.message}`);
    if (appLog && existsSync(appLog)) {
      // The app's error lines (messages and codes only; the app never logs a value, password or token).
      const lines = readFileSync(appLog, 'utf8').split(/\r?\n/).filter((l) => /"level":"(ERROR|WARN)"|LV-[A-Z]{3}-\d{3}|Exception/.test(l));
      // The message, and the exception's own line and its causes (class and message, never the frames).
      const message = (l) => {
        try {
          const j = JSON.parse(l);
          const causes = String(j.stack_trace ?? '').split(/\r?\n/).filter((t) => t && !/^\s+(at |\.\.\.)/.test(t)).slice(0, 4);
          return [String(j.message).slice(0, 400), ...causes.map((c) => `    ${c.trim().slice(0, 300)}`)].join('\n');
        } catch { return l.slice(0, 400); }
      };
      for (const l of lines.slice(-15)) console.log(`  app: ${message(l)}`);
    }
    throw e;
  }
}
function summary() {
  const total = Math.round((Date.now() - started) / 1000);
  const version = (dir) => (dir && existsSync(join(dir, 'VERSION')) ? readFileSync(join(dir, 'VERSION'), 'utf8').split(/\r?\n/)[0] : 'none');
  const kind = production ? `production build, the proof's throwaway key ${proofLicence['key-id']} and its PRODUCTION licences`
    : 'development build, demo licence';
  const lines = [`Package: ${version(pkg)} (${kind}) · previous: ${version(previousPkg)}`, '',
    '| Step | Result | Seconds | Detail |', '|---|---|---|---|',
    ...results.map((r) => `| ${r.name} | ${r.skipped ? 'SKIPPED' : r.ok ? 'PASS' : 'FAIL'} | ${r.seconds} | ${r.detail.replaceAll('|', '/')} |`),
    '', `Install (steps 2 and 3): ${results.filter((r) => /^[23]\./.test(r.name)).reduce((s, r) => s + r.seconds, 0)} s · whole proof: ${total} s`];
  console.log(`\n${lines.join('\n')}`);
  if (process.env.GITHUB_STEP_SUMMARY) {
    appendFileSync(process.env.GITHUB_STEP_SUMMARY, `## LexaVault install proof (${process.platform})\n\n${lines.join('\n')}\n`);
  }
}

/* ---------- commands ---------- */
/** A command that must succeed; its output is shown (it never holds a password: those are in the environment only). */
function must(command, args, env = {}, { quiet = false, cwd } = {}) {
  const r = spawnSync(command, args, { cwd, env: { ...process.env, ...env }, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  if (!quiet && r.stdout) process.stdout.write(r.stdout);
  if (r.stderr) process.stdout.write(r.stderr);
  if (r.status !== 0 && quiet && r.stdout) {
    // Why it failed: the error lines only (Spring's start report names the setting or the check, never a password).
    const why = r.stdout.split(/\r?\n/).filter((l) => /ERROR|Exception|LV[-_][A-Z]|Description:|Reason:|Action:|^\s{2,}\S.*(property|bean|config)/i.test(l));
    console.log(why.slice(-25).map((l) => l.slice(0, 400)).join('\n'));
  }
  if (r.status !== 0) throw new Error(`${command} ${args.find((a) => !a.startsWith('-')) ?? ''} exited ${r.status ?? r.error?.code}`);
  return r.stdout ?? '';
}
const psql = (sql, db = 'postgres') => must('psql', ['-v', 'ON_ERROR_STOP=1', '-qtA', '-d', db, '-c', sql], {}, { quiet: true }).trim();
const javaMain = (jar, main, args, env) => must('java', [...JVM_TRUST, '-cp', jar, `-Dloader.main=${main}`,
  'org.springframework.boot.loader.launch.PropertiesLauncher', ...args], env);
/** Ends a process and what it started (Keycloak's start script starts Java). */
function endTree(p) {
  if (!p || p.exitCode !== null || p.signalCode !== null) return;
  if (windows) spawnSync('taskkill', ['/PID', String(p.pid), '/T', '/F'], { stdio: 'ignore' });
  else try { process.kill(-p.pid, 'SIGTERM'); } catch { p.kill('SIGTERM'); }
}

/* ---------- 1. no secret in the package ---------- */
const SECRET_PATTERNS = [
  [/-----BEGIN [A-Z ]*PRIVATE KEY-----/, 'a private key'],
  [/AKIA[0-9A-Z]{16}/, 'a cloud access key'],
  [/gh[pousr]_[A-Za-z0-9]{36}/, 'a GitHub token'],
  [/xox[abprs]-[A-Za-z0-9-]{10,}/, 'a chat token'],
  [/(password|secret|token)\s*[:=]\s*["']?([A-Za-z0-9+/_\-]{12,})/i, 'a value after password, secret or token'],
];
/**
 * Values that are no secret, by their SHA-256 (never the value here): the local development database's default password
 * in application-local.yml, the same as docker/compose/postgres.yml in the public repository. A production package should
 * leave application-local.yml out (0114 report, for 0088).
 */
const NOT_SECRETS = new Set(['9727bcffc4909967fcf8f6d9a748151e3fd6c4b691afaef5e4693d8ad03a94bb']);
const SECRET_FILES = /\.(pem|key|p12|pfx|jks|keystore)$|(^|[\\/])\.env(\.|$)/i;
function filesUnder(dir, out = []) {
  for (const name of readdirSync(dir)) {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) filesUnder(path, out); else out.push(path);
  }
  return out;
}
function scanForSecrets() {
  // The package's own files, and LexaVault's own classes and settings inside its jars (the libraries in a jar are not ours).
  const unpacked = join(run, 'scan');
  for (const j of ['lexavault.jar', 'lexavault-setup.jar']) {
    const into = join(unpacked, j);
    mkdirSync(into, { recursive: true });
    const r = spawnSync('jar', ['xf', join(pkg, j), 'BOOT-INF/classes', 'META-INF'], { cwd: into, encoding: 'utf8' });
    if (r.status !== 0) throw new Error(`jar xf ${j} exited ${r.status}`);
  }
  const files = [...filesUnder(pkg).filter((f) => !f.endsWith('.jar')), ...filesUnder(unpacked)];
  const found = [];
  for (const f of files) {
    const shown = f.startsWith(unpacked) ? f.slice(unpacked.length + 1) : f.slice(pkg.length + 1);
    if (SECRET_FILES.test(f)) found.push(`${shown}: a key or settings file`);
    if (statSync(f).size > 5 * 1024 * 1024) continue;
    const text = readFileSync(f, 'latin1');
    for (const [pattern, what] of SECRET_PATTERNS) {
      const flags = pattern.flags.includes('g') ? pattern.flags : `${pattern.flags}g`;
      for (const m of text.matchAll(new RegExp(pattern.source, flags))) {
        const value = m.length > 2 ? m[m.length - 1] : null;
        if (value && NOT_SECRETS.has(createHash('sha256').update(value).digest('hex'))) continue;
        found.push(`${shown}: ${what}`);
        break;
      }
    }
  }
  if (found.length > 0) throw new Error(`secrets in the package: ${found.slice(0, 10).join('; ')}`);
  return `${files.length} files read`;
}

/* ---------- the throwaway login system ---------- */
let keycloak;
function startKeycloak() {
  const log = join(run, 'logs', 'keycloak.log');
  writeFileSync(log, '');
  const script = join(keycloakHome, 'bin', windows ? 'kc.bat' : 'kc.sh');
  // Task 0282: https only for a production build (its store's password in the environment, never on the command line).
  const listen = production
    ? [`--https-port=${kcPort}`, `--https-key-store-file=${join(tlsDir, 'login.p12')}`, '--http-enabled=false']
    : [`--http-port=${kcPort}`];
  keycloak = spawn(script, ['start-dev', ...listen, `--http-management-port=${kcManagementPort}`,
    `--hostname=${kcBase}`], { shell: windows, detached: !windows,
    env: { ...process.env, KC_BOOTSTRAP_ADMIN_USERNAME: 'admin', KC_BOOTSTRAP_ADMIN_PASSWORD: kcAdminPassword,
      ...(production ? { KC_HTTPS_KEY_STORE_PASSWORD: process.env.LEXAVAULT_PROOF_TLS_PASSWORD } : {}) } });
  keycloak.stdout.on('data', (d) => appendFileSync(log, d));
  keycloak.stderr.on('data', (d) => appendFileSync(log, d));
}
async function form(url, fields) {
  const res = await fetch(url, { method: 'POST', body: new URLSearchParams(fields) });
  const json = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(`the login system refused a token (HTTP ${res.status} ${json.error ?? ''})`);
  return json;
}
async function makeRealm() {
  await until('the login system', async () => {
    if (keycloak.exitCode !== null) throw new Error(`the login system stopped (exit ${keycloak.exitCode})`);
    try { return (await fetch(`${kcBase}/realms/master`)).ok; } catch { return false; }
  }, 240);
  const admin = (await form(`${kcBase}/realms/master/protocol/openid-connect/token`,
    { grant_type: 'password', client_id: 'admin-cli', username: 'admin', password: kcAdminPassword })).access_token;
  const mapper = (name, protocolMapper, config) => ({ name, protocol: 'openid-connect', protocolMapper, config });
  const user = ({ username, password, groups }) => ({ username, enabled: true, emailVerified: true, email: `${username}@example.test`,
    firstName: 'Proof', lastName: username.split('-')[1], groups, credentials: [{ type: 'password', value: password, temporary: false }] });
  const res = await fetch(`${kcBase}/admin/realms`, { method: 'POST', headers: { Authorization: `Bearer ${admin}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ realm: REALM, enabled: true, sslRequired: 'none', accessTokenLifespan: 900,
      groups: [...new Set(Object.values(people).flatMap((p) => p.groups))].map((name) => ({ name })),
      users: Object.values(people).map(user),
      clients: [{ clientId: WEB, publicClient: true, directAccessGrantsEnabled: true, protocolMappers: [
        mapper('aud', 'oidc-audience-mapper', { 'included.custom.audience': AUDIENCE, 'access.token.claim': 'true' }),
        mapper('groups', 'oidc-group-membership-mapper', { 'claim.name': 'groups', 'full.path': 'false', 'access.token.claim': 'true' })] }] }) });
  if (res.status !== 201) throw new Error(`the realm was not made (HTTP ${res.status})`);
}
const tokens = {};
/** A person's access token from the login system (password grant on the web client), kept for two minutes. */
async function tokenOf(who) {
  const t = tokens[who];
  if (t && Date.now() - t.at < 120_000) return t.value;
  const { username, password } = people[who];
  const value = (await form(`${issuer}/protocol/openid-connect/token`,
    { grant_type: 'password', client_id: WEB, scope: 'openid profile email', username, password })).access_token;
  tokens[who] = { value, at: Date.now() };
  return value;
}

/* ---------- the throwaway key service ---------- */
const vaults = {};
const vaultAddress = (name) => `http://127.0.0.1:${vaultPorts[name]}`;
function startVault(name) {
  const log = join(run, 'logs', `vault-${name}.log`);
  writeFileSync(log, '');
  // -dev-no-store-token: the development server does not write its token into the runner's home folder.
  const vault = spawn(vaultBin, ['server', '-dev', '-dev-no-store-token', `-dev-listen-address=127.0.0.1:${vaultPorts[name]}`],
    { env: { ...process.env, VAULT_DEV_ROOT_TOKEN_ID: vaultToken } });
  vault.stdout.on('data', (d) => appendFileSync(log, d));
  vault.stderr.on('data', (d) => appendFileSync(log, d));
  vaults[name] = vault;
}
/** Transit, the engine LexaVault's keys live in (KEY_SERVICE.md). */
async function transit(name) {
  const vault = vaults[name];
  await until('the key service', async () => {
    if (vault.exitCode !== null) throw new Error(`the key service stopped (exit ${vault.exitCode})`);
    try { return (await fetch(`${vaultAddress(name)}/v1/sys/health`)).ok; } catch { return false; }
  }, 60);
  const res = await fetch(`${vaultAddress(name)}/v1/sys/mounts/transit`, { method: 'POST',
    headers: { 'X-Vault-Token': vaultToken, 'Content-Type': 'application/json' }, body: JSON.stringify({ type: 'transit' }) });
  if (!res.ok) throw new Error(`Transit was not mounted (HTTP ${res.status})`);
}

/* ---------- the stand-in AI server (no GPU on the runners) ---------- */
// One value the AI is sure of (redacted without a person) and one it is not (decided in review).
const VALUES = { ssn: '412-55-7531', dob: '03/14/1962' };
const aiFindings = JSON.stringify({ findings: [
  { pageNumber: 1, entityType: 'SSN', matchedText: VALUES.ssn, contextText: '', confidence: 0.97 },
  { pageNumber: 1, entityType: 'DATE_OF_BIRTH', matchedText: VALUES.dob, contextText: '', confidence: 0.62 }] });
// Task 0139: the app speaks the OpenAI-compatible chat format (POST /v1/chat/completions, GET /v1/models).
const aiAnswer = JSON.stringify({ choices: [{ message: { role: 'assistant', content: aiFindings }, finish_reason: 'stop' }],
  usage: { prompt_tokens: 100, completion_tokens: 50 } });
const aiModels = JSON.stringify({ object: 'list', data: [MODEL, VISION].map((m) => ({ id: m, object: 'model' })) });
// A previous build (step 7) made before task 0139 asks the older local-server paths; the stand-in answers those too,
// only so that the upgrade step can start such a build (previousAiSettings).
const previousBuildAnswer = JSON.stringify({ done: true, done_reason: 'stop', message: { content: aiFindings } });
const previousBuildModels = JSON.stringify({ models: [MODEL, VISION].map((m) => ({ name: m, model: m, digest: DIGEST })) });
const ai = createServer((req, res) => {
  const path = (req.url ?? '').split('?')[0];
  req.resume().on('end', () => res.writeHead(200, { 'Content-Type': 'application/json' }).end(
    path === '/v1/chat/completions' ? aiAnswer
      : path === '/v1/models' ? aiModels
        : path === '/api/chat' ? previousBuildAnswer : previousBuildModels));
});

/**
 * The AI settings the previous build (step 7) starts with, read from that build itself: the AI connector its own
 * application.yml names by default (`provider: ${SECUREDOC_AI_PROVIDER:<connector>}`).
 * - `openai-compatible` (task 0139 and later, the only connector they know): the same settings as this build (appEnv).
 * - `ollama` (before 0139): its local-server connector, with its own setting names and a model digest pin.
 * Anything else, or no such line, stops the step: the proof does not guess how to start a build it does not know.
 */
function previousAiSettings(jar) {
  const into = join(run, 'previous-settings');
  mkdirSync(into, { recursive: true });
  const r = spawnSync('jar', ['xf', jar, 'BOOT-INF/classes/application.yml'], { cwd: into, encoding: 'utf8' });
  const yml = join(into, 'BOOT-INF', 'classes', 'application.yml');
  if (r.status !== 0 || !existsSync(yml)) throw new Error(`the previous build's settings could not be read from ${jar} (jar xf exited ${r.status})`);
  const connector = readFileSync(yml, 'utf8').match(/^\s*provider:\s*\$\{SECUREDOC_AI_PROVIDER:([A-Za-z_-]+)\}/m)?.[1];
  if (connector === 'openai-compatible') return { env: {}, note: '' };
  if (connector === 'ollama') {
    return { env: { SECUREDOC_AI_PROVIDER: 'ollama', SECUREDOC_AI_OLLAMA_BASE_URL: `http://localhost:${aiPort}`,
      SECUREDOC_AI_MODEL_DIGEST: DIGEST, SECUREDOC_AI_VISION_MODEL_DIGEST: DIGEST, SECUREDOC_AI_OLLAMA_PRELOAD_ENABLED: 'false' },
    note: ' (the previous build predates 0139: it ran with its local-server AI settings)' };
  }
  throw new Error(`the previous build names an AI connector this proof does not know how to start: ${connector ?? 'none found'}`);
}

/** A one-page PDF with the fake values as text (no library). */
function fakePdf() {
  const text = `BT /F1 12 Tf 72 720 Td (Borrower SSN: ${VALUES.ssn}) Tj 0 -20 Td (Date of birth: ${VALUES.dob}) Tj ET`;
  const objects = ['<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>',
    `<< /Length ${text.length} >>\nstream\n${text}\nendstream`, '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>'];
  let body = '%PDF-1.4\n';
  const offsets = [];
  objects.forEach((o, i) => { offsets.push(body.length); body += `${i + 1} 0 obj\n${o}\nendobj\n`; });
  const xref = body.length;
  body += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n${offsets.map((o) => `${String(o).padStart(10, '0')} 00000 n \n`).join('')}`;
  body += `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`;
  return Buffer.from(body, 'latin1');
}

/* ---------- an installation: a package, its database and its folders ---------- */
function installation(name, from, db) {
  const root = join(run, name);
  for (const d of ['work', 'storage', 'export', 'logs', 'tmp']) mkdirSync(join(root, d), { recursive: true });
  return { name, pkg: from, db, root, jar: join(from, 'lexavault.jar'), setupJar: join(from, 'lexavault-setup.jar'),
    demo: join(from, 'install', 'demo'), dbUser: APP, dbPassword: appPassword, note: '', extraEnv: {} };
}
/** The app's settings, as the install guide names them (step 4), for this installation. */
function appEnv(inst) {
  return {
    SPRING_DATASOURCE_URL: dbUrl(inst.db), SPRING_DATASOURCE_USERNAME: inst.dbUser, SPRING_DATASOURCE_PASSWORD: inst.dbPassword,
    PLATFORM_TENANT_CONFIG: `optional:file:${join(inst.root, 'work', 'platform-tenant.properties')}`,
    SECUREDOC_SECURITY_MODE: 'OIDC', SECUREDOC_SECURITY_OIDC_ISSUER_URI: issuer, SECUREDOC_SECURITY_OIDC_AUDIENCE: AUDIENCE,
    SECUREDOC_SECURITY_OIDC_PROVIDER_ID: PROVIDER,
    SERVER_PORT: String(appPort), SECUREDOC_NODE_ID: `install-proof-${inst.name}`,
    SECUREDOC_AI_PROVIDER: 'openai-compatible', SECUREDOC_AI_BASE_URL: `http://localhost:${aiPort}`,
    SECUREDOC_AI_VISION_BASE_URL: `http://localhost:${aiPort}`, SECUREDOC_AI_MODEL: MODEL, SECUREDOC_AI_VISION_MODEL: VISION,
    SECUREDOC_AI_WARMUP_ENABLED: 'false',
    // The key service (KEY_SERVICE.md). A customer gives LexaVault an AppRole login with platform-crypto-app only; the
    // throwaway development server has its root token.
    PLATFORM_CRYPTO_VAULT_ADDRESS: vaultAddress(inst.name), PLATFORM_CRYPTO_VAULT_LOGIN: 'TOKEN', PLATFORM_CRYPTO_VAULT_TOKEN: vaultToken,
    SECUREDOC_STORAGE_LOCAL_ROOT_PATH: join(inst.root, 'storage'), PLATFORM_ERASELOG_LOCATION: join(inst.root, 'erase-log'),
    SECUREDOC_DELIVERY_TYPE: 'local', SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: join(inst.root, 'export'),
    SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH: join(inst.root, 'logs', 'telemetry.jsonl'),
    SECUREDOC_PROCESSING_PIPELINE_MODE: 'staged', SECUREDOC_PROCESSING_EXPORT_MODE: 'job',
    SECUREDOC_WATCHED_FOLDER_ENABLED: 'false', SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'false',
    ...outboundEnv(),
    ...inst.extraEnv,
  };
}
/** The install guide's steps 1 and 2: the database, its two accounts (made once), and the schema step with the owner. */
function databaseAndSchema(inst) {
  if (psql(`select count(*) from pg_roles where rolname = '${OWNER}'`) === '0') {
    psql(`create role ${OWNER} login password '${ownerPassword}'`);
    psql(`create role ${APP} login password '${appPassword}'`);
  }
  psql(`create database ${inst.db} owner ${OWNER}`);
  psql(`revoke all on database ${inst.db} from public`);
  psql(`grant connect on database ${inst.db} to ${APP}`);
  schemaStep(inst);
}
const schemaStep = (inst, jar = inst.jar) => javaMain(jar, 'com.securedoc.install.SchemaStep', ['apply', '--runtime-user', APP], {
  LEXAVAULT_SCHEMA_DB_URL: dbUrl(inst.db), LEXAVAULT_SCHEMA_DB_USER: OWNER, LEXAVAULT_SCHEMA_DB_PASSWORD: ownerPassword });
/**
 * Task 0282: a production build's sign-in file and role mapping, written as a customer writes them (INSTALL.md step 3): the
 * proof's customer, the login system on https, and the demo's groups. The admin manages the licence's two slots. PR #81
 * (13 Dec): the slot no licence lists (NOT_LICENSED) is no longer in the mapping, since setup refuses a row for an entity no
 * licence lists (SETUP_MAPPING_INVALID, UNKNOWN_ENTITY); step 7 still shows that the slot can't be activated.
 */
function proofSignin(dir) {
  mkdirSync(dir, { recursive: true });
  const [one, two] = SLOTS;
  const rows = [`${one},,BusinessUsers,DOCUMENT_PROCESSOR`, `${one},,ElevatedUsers,DOCUMENT_SUPERVISOR`,
    `${one},,BusinessAdmins,BUSINESS_ADMIN`, `${one},,ReportViewers,REPORT_VIEWER`, `${one},,TenantITAdmins,TENANT_IT_ADMIN`,
    `${two},,BusinessUsers,DOCUMENT_PROCESSOR`, `${two},,BusinessAdmins,BUSINESS_ADMIN`,
    '*,,PlatformOperationsAdmins,PLATFORM_OPERATIONS_ADMIN'];
  writeFileSync(join(dir, 'role-mapping-proof.csv'), ['# Format: platform-role-mapping/1', '# Product: LEXAVAULT',
    '# Task 0282: the production-shaped install proof (made-up customer).', 'entity_id,entity_name,group,role', ...rows, ''].join('\n'));
  writeFileSync(join(dir, 'signin.json'), `${JSON.stringify({ format: 'platform-signin/1', tenantId: proofLicence['tenant-id'],
    mode: 'direct', loginSystem: { type: 'OIDC', issuer, providerId: PROVIDER },
    products: { LEXAVAULT: { browserClientId: WEB, apiAudience: AUDIENCE, roleMappingFile: 'role-mapping-proof.csv' } } }, null, 2)}\n`);
  return join(dir, 'signin.json');
}
/** Task 0282: the login system's certificate, as a customer names a private certificate authority (SETUP.md). */
const outboundEnv = () => (production ? { PLATFORM_OUTBOUND_PRIVATE_CA_FILE: join(tlsDir, 'login-ca.pem'),
  PLATFORM_OUTBOUND_ALLOW_INTERNAL_ADDRESSES: 'true' } : {});
/** The install guide's step 3: the sign-in file for this login system, setup, and the first entity. */
function setupAndFirstEntity(inst) {
  const signinDir = join(inst.root, 'work', 'signin');
  let signin;
  if (production) {
    signin = proofSignin(signinDir);
  } else {
    javaMain(inst.jar, 'com.securedoc.install.LocalOidcSignin', ['--from', join(inst.demo, 'signin-demo.json'), '--out', signinDir,
      '--issuer', issuer, '--provider-id', PROVIDER, '--audience', AUDIENCE, '--browser-client-id', WEB], {});
    signin = join(signinDir, 'signin-local-oidc.json');
  }
  const licence = production ? join(proofLicenceDir, proofLicence.files.split(',')[0]) : join(inst.demo, 'licence-demo.json');
  javaMain(inst.setupJar, 'com.documentplatform.setup.SetupCommand', ['apply', '--licence', licence,
    '--signin', signin, '--product', 'LEXAVAULT',
    '--product-roles', join(inst.pkg, 'install', 'product-roles.json'),
    '--config-out', join(inst.root, 'work', 'platform-tenant.properties'), '--run-log', join(inst.root, 'logs', 'setup-runs.log')],
  { PLATFORM_SETUP_DB_URL: dbUrl(inst.db), PLATFORM_SETUP_DB_USER: APP, PLATFORM_SETUP_DB_PASSWORD: appPassword,
    PLATFORM_SETUP_VAULT_ADDR: vaultAddress(inst.name), PLATFORM_SETUP_VAULT_TOKEN: vaultToken, ...outboundEnv() });
  const said = must('java', [...JVM_TRUST, '-jar', inst.jar, '--activate-first-entity', `--entity-slot=${SLOT}`, `--entity-name=${ENTITY_NAME}`,
    '--server.port=0', '--server.address=127.0.0.1', '--spring.main.banner-mode=off'], { ...appEnv(inst), SERVER_PORT: '0' },
  { quiet: true, cwd: join(inst.root, 'work') });
  if (!/^ACTIVATED\b/m.test(said)) throw new Error(`the first entity was not activated (${said.split(/\r?\n/).find((l) => /^[A-Z_]{6,}:/.test(l)) ?? 'no answer'})`);
}

/* ---------- the app ---------- */
let app;
let appLog;
const logOf = (inst, label) => join(inst.root, 'logs', `app-${label}.log`);
async function startApp(inst, label, jar = inst.jar) {
  const log = (appLog = logOf(inst, label));
  writeFileSync(log, '');
  // As the install guide says: java -jar lexavault.jar, no profile; the settings are in the environment.
  app = spawn('java', [...JVM_TRUST, `-Djava.io.tmpdir=${join(inst.root, 'tmp')}`, '-jar', jar, '--spring.main.banner-mode=off'],
    { cwd: join(inst.root, 'work'), env: { ...process.env, ...appEnv(inst) } });
  app.stdout.on('data', (d) => appendFileSync(log, d));
  app.stderr.on('data', (d) => appendFileSync(log, d));
  let last = 'no answer';
  for (const end = Date.now() + 180_000; Date.now() < end; await sleep(1000)) {
    if (app.exitCode !== null) throw new Error(`the app stopped at start (exit ${app.exitCode}); log: ${tail(log)}`);
    try {
      // The guide: ready when /actuator/health answers 200 (UP: every required check is up, the login system too).
      const health = await fetch(`${base}/actuator/health`);
      last = `health ${health.status} ${(await health.text()).slice(0, 80)}`;
      if (health.status === 200) return;
    } catch { /* not up yet */ }
  }
  throw new Error(`the app was not ready within 180 s (${last}); log: ${tail(log)}`);
}
const tail = (file) => readFileSync(file, 'utf8').split(/\r?\n/).filter((l) => /ERROR|LV_STARTUP|Exception|refused/i.test(l))
  .slice(-5).map((l) => l.slice(0, 300)).join(' / ');
async function stopApp() {
  if (!app || app.exitCode !== null || app.signalCode !== null) return;
  const gone = new Promise((r) => app.once('exit', r));
  app.kill();
  await Promise.race([gone, sleep(30_000)]);
  if (app.exitCode === null && app.signalCode === null) { app.kill('SIGKILL'); await gone; }
}
/** A call to the app as a signed-in person of the login system. */
async function call(who, method, path, body, entity) {
  const raw = body instanceof FormData;
  const res = await fetch(base + path, {
    method,
    // PR #81: `entity` is the chosen entity's id, sent as the browser sends it (X-Selected-Tenant-Id).
    headers: { Authorization: `Bearer ${await tokenOf(who)}`, ...(body && !raw ? { 'Content-Type': 'application/json' } : {}),
      ...(entity ? { 'X-Selected-Tenant-Id': entity } : {}) },
    body: body ? (raw ? body : JSON.stringify(body)) : undefined,
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch { /* not JSON */ }
  if (res.status >= 300) throw new Error(`${method} ${path.replace(/[0-9a-f-]{36}/g, '{id}')}: HTTP ${res.status} ${json?.code ?? ''}`);
  return json;
}
async function until(what, check, seconds) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await sleep(1000)) {
    const value = await check();
    if (value) return value;
  }
  throw new Error(`waited ${seconds} s for ${what}`);
}

/* ---------- Platform Operations: where LexaVault keeps its documents ---------- */
/** The install guide's step 5: a processing storage location, checked on this server, then the default for every entity. */
async function processingStorage(inst, rootPath = join(inst.root, 'storage'), name = 'Install proof storage', entity = undefined) {
  const provider = await call('admin', 'POST', '/api/v1/platform/processing-storage/providers',
    { name, providerType: 'LOCAL_FILESYSTEM', rootPath }, entity);
  // Task 0125: a server that stops cleanly (the first-entity command) no longer counts, so this build takes it at once. A
  // build before 0125 (the upgrade step's previous build) left its row for 30 s: refused (LV-CFG-001), tested again.
  let refused = 0;
  await until('the processing storage to be made the default', async () => {
    await call('admin', 'POST', `/api/v1/platform/processing-storage/providers/${provider.id}/test`, undefined, entity);
    try {
      await call('admin', 'POST', `/api/v1/platform/processing-storage/providers/${provider.id}/activate-default`, undefined, entity);
      return true;
    } catch (e) {
      if (!/LV-CFG-001/.test(e.message)) throw e;
      refused++;
      await sleep(4000);
      return false;
    }
  }, 90);
  await storageReady(entity);
  return refused;
}
/**
 * Ready: the default is set and every active server checked it. A local folder takes no document while two servers count
 * as active; one that stopped without saying so still counts for up to 30 s (task 0125). Returns the
 * seconds waited.
 */
async function storageReady(entity = undefined) {
  const t0 = Date.now();
  let last = null;
  await until('the processing storage to be ready', async () => {
    last = await call('admin', 'GET', '/api/v1/platform/processing-storage', undefined, entity);
    return last?.ready === true;
  }, 90).catch((e) => { throw new Error(`${e.message} (active servers: ${last?.activeNodeCount})`); });
  return Math.round((Date.now() - t0) / 1000);
}

/* ---------- a case, as a person works it ---------- */
/**
 * The Business Admin sets up the new entity: its case field (a 12-digit contract number), and a person reviews every
 * finding (review mode REVIEW_ALL; the rest of the entity's policy stays as it is). Returns the field's key.
 */
async function caseField() {
  const config = await call('admin', 'PUT', '/api/v1/business-admin/identifiers', { identifiers: [{ label: 'Contract Number',
    required: true, primary: true, searchable: true, extractable: true, displayable: true, validationType: 'TEXT', exactLength: 12 }] });
  const key = config?.identifiers?.[0]?.key;
  if (!key) throw new Error('the case field was not saved');
  const policy = config.sensitiveDataPolicy;
  const saved = await call('admin', 'PUT', '/api/v1/business-admin/sensitive-data-policy', {
    enabledEntityTypes: policy.enabledEntityTypes, autoRedactThreshold: policy.autoRedactThreshold, reviewMode: 'REVIEW_ALL' });
  if (saved?.sensitiveDataPolicy?.reviewMode !== 'REVIEW_ALL') throw new Error('the review mode was not saved');
  return key;
}
let contracts = 0;
/** One case with the fake PDF, followed to its delivery. Every finding the review shows is decided as proposed. */
async function oneCase(inst, label, field) {
  try {
    return await caseOn(inst, label, field);
  } catch (e) {
    throw new Error(`[${label} case] ${e.message}`);
  }
}
async function caseOn(inst, label, field) {
  const contract = `114${String(Date.now() + contracts++).slice(-9)}`;
  const packageId = (await call('person', 'POST', '/api/v1/packages', { packageType: 'MANUAL_UPLOAD',
    metadata: { source: 'install-proof' }, businessIdentifiers: { [field]: contract } })).packageId;
  const upload = new FormData();
  upload.append('file', new Blob([fakePdf()], { type: 'application/pdf' }), 'install-proof.pdf');
  // Task 0125: right after a server stopped without saying so (a hard stop) the storage asks to try again in a few
  // seconds (LV-SYS-016, retryable); a sender tries again, and so does the proof. Counted, so the result shows it.
  let retries = 0;
  for (;;) {
    try {
      await call('person', 'POST', `/api/v1/packages/${packageId}/documents`, upload);
      break;
    } catch (e) {
      if (!/LV-SYS-016/.test(e.message) || retries >= 20) throw e;
      retries++;
      await sleep(2000);
    }
  }
  await call('person', 'POST', `/api/v1/packages/${packageId}/submit`);
  const decided = { findings: 0, pages: 0, approved: false, fieldChecks: 0 };
  const keptBatches = new Set();
  await until('the case to be delivered', async () => {
    const s = (await call('person', 'GET', `/api/v1/packages/${packageId}`)).status;
    if (s === 'COMPLETED') return s;
    if (s === 'FAILED') {
      const detail = await call('person', 'GET', `/api/v1/packages/${packageId}`);
      const codes = JSON.stringify(detail).match(/LV-[A-Z]{2,3}-\d{3}|[A-Z]+_[A-Z_]{4,}/g) ?? [];
      throw new Error(`the case went to FAILED (${[...new Set(codes)].slice(0, 8).join(' ')}); log: ${tail(logOf(inst, label))}`);
    }
    if (s === 'PENDING_FINAL_APPROVAL') {
      await call('person', 'POST', `/api/v1/packages/${packageId}/finalize`);
      decided.approved = true;
    } else if (s === 'PENDING_REVIEW' || s === 'IN_REVIEW') {
      if (await keepHeldFieldCheck(packageId, keptBatches)) decided.fieldChecks++;
      const items = (await call('person', 'GET', `/api/v1/review-items?limit=1000&packageId=${packageId}`))?.items ?? [];
      for (const i of items) {
        if (i.entityType === 'UNREAD_PAGE') {
          await call('person', 'POST', `/api/v1/review-items/${i.findingId}/page-checked`, { reviewed: true, boxes: [] });
          decided.pages++;
        } else if (i.hasBoundingBox) {
          await call('person', 'POST', `/api/v1/review-items/${i.findingId}/confirm`, { reason: 'install proof: redact as proposed' });
          decided.findings++;
        } else {
          throw new Error(`a ${i.entityType} finding without a place is in review (a person would have to mark it)`);
        }
      }
      await sleep(2000);
    }
    return null;
  }, 300);
  const delivered = filesUnder(join(inst.root, 'export')).filter((f) => f.endsWith('.pdf'));
  if (delivered.length === 0) throw new Error('no PDF in the delivery folder');
  for (const f of delivered) {
    const bytes = readFileSync(f, 'latin1');
    if (bytes.includes(VALUES.ssn) || bytes.includes(VALUES.dob)) throw new Error('a redacted value is in the delivered file');
  }
  return { packageId, decided, delivered: delivered.length, retries, marked: delivered.filter(testMarked).length };
}
/** Task 0282: a development build marks every delivered file (the demo licence is for tests); a production build none. */
function markAsExpected(result) {
  if (production && result.marked > 0) throw new Error(`${result.marked} of ${result.delivered} delivered file(s) carry the test mark under a PRODUCTION licence`);
  if (!production && result.marked !== result.delivered) throw new Error(`${result.delivered - result.marked} of ${result.delivered} delivered file(s) lack the test mark under the demo licence`);
  return production ? 'no test mark on them (PRODUCTION licence)' : 'each carries the test mark (demo licence)';
}
/**
 * Task 0107: before export every case field is looked for in the case's documents. The fake PDF never prints the made-up
 * contract number, so the check holds the case in Review; as in test-tools/intake-paths, the stand-in reviewer keeps it as
 * entered, with a reason, once per batch, and the case goes on. A build before 0107 has no check (404): nothing to keep.
 * Returns true when a held check was kept.
 */
async function keepHeldFieldCheck(packageId, keptBatches) {
  let check;
  try {
    check = await call('person', 'GET', `/api/v1/packages/${packageId}/case-field-check`);
  } catch (e) {
    if (/HTTP 404/.test(e.message)) return false;
    throw e;
  }
  const batch = `${packageId}:${check?.batchNumber}`;
  if (check?.state !== 'HELD' || keptBatches.has(batch)) return false;
  await call('person', 'POST', `/api/v1/packages/${packageId}/case-field-check/decision`,
    { choice: 'KEEP', reason: 'install proof: kept as entered (stand-in reviewer)' });
  keptBatches.add(batch);
  return true;
}
const statusOf = async (packageId) => (await call('person', 'GET', `/api/v1/packages/${packageId}`)).status;

/* ---------- the licence (task 0282) ---------- */
const licensing = () => call('admin', 'GET', '/api/v1/licensing');
/** A development build: the demo licence says it is for tests, and LexaVault says so too. */
async function developmentLicence() {
  const l = await licensing();
  if (l?.licence?.kind !== 'NON_PRODUCTION' || l.licence.testEnvironment !== true) {
    throw new Error(`the demo licence shows as kind ${l?.licence?.kind}, test environment ${l?.licence?.testEnvironment}`);
  }
  return `kind NON_PRODUCTION, "Test environment", state ${l.licence.state}; the delivered files carry the test mark (step 4)`;
}
/** The install guide's renewal (LICENSING.md, "Renewing"): the licence command of the app jar, with the everyday account. */
const storeLicence = (inst, file) => javaMain(inst.jar, 'com.documentplatform.licensing.command.LicenceCommand', ['store',
  '--file', join(proofLicenceDir, file), '--jdbc-url', dbUrl(inst.db), '--db-user', APP,
  '--tenant-id', proofLicence['tenant-id'], '--product-code', 'LEXAVAULT'], { PLATFORM_LICENSING_DB_PASSWORD: appPassword });
/**
 * A production build: the licence is PRODUCTION and no test environment; LexaVault started on a VALID licence; each renewal
 * counts without a restart (within 10 s, LICENSING.md): expiring (a warning, days left), in its grace (new work still taken,
 * the grace's end shown), valid again. Then the entity slots: the licence's second slot is activated; a slot the role
 * mapping gives the administrator but no licence lists is refused.
 */
async function productionLicence(inst) {
  const said = [];
  const started = readFileSync(logOf(inst, 'first'), 'utf8').match(/LICENCE_STATE state=([A-Z_]+)/);
  if (started?.[1] !== 'VALID') throw new Error(`at the first start LexaVault said LICENCE_STATE ${started?.[1] ?? '(nothing)'}`);
  let l = await licensing();
  if (l?.licence?.kind !== 'PRODUCTION' || l.licence.testEnvironment !== false || l.licence.state !== 'VALID' || !l.intakeAllowed) {
    throw new Error(`the licence shows as kind ${l?.licence?.kind}, test environment ${l?.licence?.testEnvironment}, state ${l?.licence?.state}, intake ${l?.intakeAllowed}`);
  }
  said.push(`started on LICENCE_STATE VALID; kind PRODUCTION, no "Test environment", version ${l.licence.version}`);
  const files = proofLicence.files.split(',');
  for (const [index, state] of [[1, 'EXPIRING'], [2, 'EXPIRED_IN_GRACE'], [3, 'VALID']]) {
    storeLicence(inst, files[index]);
    const t0 = Date.now();
    l = await until(`licence ${index + 1} to count`, async () => {
      const now = await licensing();
      return now?.licence?.version === index + 1 ? now : null;
    }, 60);
    const v = l.licence;
    if (v.state !== state) throw new Error(`licence ${index + 1} (${files[index]}) shows state ${v.state}, not ${state}`);
    if (!l.intakeAllowed) throw new Error(`licence ${index + 1} (${state}) stops new work (${l.stopped?.code ?? 'no code'})`);
    let detail = `${state} after ${Math.round((Date.now() - t0) / 1000)} s`;
    if (state === 'EXPIRING') {
      if (!(v.daysUntilExpiry > 0 && v.daysUntilExpiry <= 30)) throw new Error(`an expiring licence shows ${v.daysUntilExpiry} days left`);
      detail += ` (${v.daysUntilExpiry} days left)`;
    }
    if (state === 'EXPIRED_IN_GRACE') {
      if (!v.graceEndsOn) throw new Error('a licence in its grace shows no end of the grace');
      // New work is still taken in the grace: a case and its document.
      const packageId = (await call('person', 'POST', '/api/v1/packages', { packageType: 'MANUAL_UPLOAD',
        metadata: { source: 'install-proof' }, businessIdentifiers: { [field]: `282${String(Date.now()).slice(-9)}` } })).packageId;
      const upload = new FormData();
      upload.append('file', new Blob([fakePdf()], { type: 'application/pdf' }), 'install-proof-grace.pdf');
      await call('person', 'POST', `/api/v1/packages/${packageId}/documents`, upload);
      detail += ` (grace ends ${v.graceEndsOn}; a document was still taken in)`;
    }
    said.push(`renewal ${index + 1}: ${detail}`);
  }
  const [, second] = SLOTS;
  // PR #81 (13 Dec): the administrator's role mapping names both slots, so the server asks which entity a call is for
  // (LV-AUT-004, AMBIGUOUS_SELECTION). The browser always sends its choice; the proof chooses the first entity as it does.
  const choices = await call('admin', 'GET', '/api/v1/me/tenants');
  const entity = (choices ?? []).find((c) => c.name === ENTITY_NAME)?.tenantId;
  if (!entity) throw new Error(`the administrator's entities do not include "${ENTITY_NAME}"`);
  const slots = async () => (await call('admin', 'GET', '/api/v1/admin/entities', undefined, entity))?.entities ?? [];
  const before = await slots();
  if (before.find((s) => s.slotId === SLOT)?.status !== 'ACTIVE') throw new Error(`the first slot is ${before.find((s) => s.slotId === SLOT)?.status ?? 'not listed'}`);
  const activated = await call('admin', 'POST', `/api/v1/admin/entities/${second}/activate`, { name: 'Install Proof Second Entity' }, entity);
  if (!activated?.done) throw new Error(`the licence's second slot was not activated (${activated?.code})`);
  if ((await slots()).find((s) => s.slotId === second)?.status !== 'ACTIVE') throw new Error('the second slot does not show as ACTIVE');
  const notLicensed = proofLicence['not-licensed-slot'];
  let refusal;
  try {
    const answer = await call('admin', 'POST', `/api/v1/admin/entities/${notLicensed}/activate`, { name: 'Not In The Licence' }, entity);
    if (answer?.done) throw new Error(`a slot no licence lists (${notLicensed}) was activated`);
    refusal = answer?.code;
  } catch (e) {
    if (/was activated/.test(e.message)) throw e;
    refusal = e.message.replace(/^POST \S+: /, '');
  }
  said.push(`entity slots: ${second} activated; ${notLicensed} (in no licence) refused: ${refusal}`);
  return said.join('; ');
}

/* ---------- the Linux service (install/linux-service, INSTALL.md "Run LexaVault as a Linux service") ---------- */
const sudo = (args, { input, quiet = false } = {}) => {
  const r = spawnSync('sudo', args, { input, encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
  if (!quiet && r.stdout) process.stdout.write(r.stdout);
  if (r.stderr) process.stdout.write(r.stderr);
  return { status: r.status, out: r.stdout ?? '' };
};
const sudoMust = (args, options) => {
  const r = sudo(args, options);
  if (r.status !== 0) throw new Error(`sudo ${args.slice(0, 2).join(' ')} exited ${r.status}`);
  return r.out;
};
const ERASE_LOG = '/var/lib/lexavault-erase-log';
const unitShow = (prop) => sudoMust(['systemctl', 'show', 'lexavault.service', '-p', prop, '--value'], { quiet: true }).trim();
async function ready() {
  try { return (await fetch(`${base}/actuator/health/readiness`)).status === 200; } catch { return false; }
}
/** The service's own lines (messages and codes; the app never logs a value, password or token). */
function journalTail() {
  const r = sudo(['journalctl', '-u', 'lexavault.service', '-n', '200', '--no-pager', '-o', 'cat'], { quiet: true });
  return r.out.split(/\r?\n/).filter((l) => /ERROR|LV_STARTUP|LV-[A-Z]{3}-\d{3}|Exception|Failed|Dependency|status=|code=|Permission/i.test(l))
    .slice(-6).map((l) => l.slice(0, 300)).join(' / ');
}
/** The erase log's own file system: a mount unit, as a customer's fstab line makes one. A wrong option makes it fail. */
function eraseLogMount(options) {
  const name = must('systemd-escape', ['-p', '--suffix=mount', ERASE_LOG], {}, { quiet: true }).trim();
  sudoMust(['tee', `/etc/systemd/system/${name}`], { quiet: true, input: ['[Unit]', 'Description=LexaVault erase log (install proof)', '',
    '[Mount]', 'What=tmpfs', `Where=${ERASE_LOG}`, 'Type=tmpfs', `Options=${options}`, ''].join('\n') });
  sudoMust(['systemctl', 'daemon-reload']);
  return name;
}
/** The fresh installation's settings, as the guide splits them: no secret in lexavault.env, the secrets in application.properties. */
function serviceSettings(inst) {
  const env = { ...appEnv(inst), LEXAVAULT_MAX_HEAP: '1g', SECUREDOC_STORAGE_LOCAL_ROOT_PATH: '/var/lib/lexavault/storage',
    PLATFORM_ERASELOG_LOCATION: ERASE_LOG, SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: '/var/lib/lexavault/export' };
  const secrets = { 'spring.datasource.password': env.SPRING_DATASOURCE_PASSWORD, 'platform.crypto.vault.token': env.PLATFORM_CRYPTO_VAULT_TOKEN };
  for (const k of ['SPRING_DATASOURCE_PASSWORD', 'PLATFORM_CRYPTO_VAULT_TOKEN', 'PLATFORM_TENANT_CONFIG', 'SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH']) delete env[k];
  if (production) {
    // The login system's certificate authority and the JVM's trust store (finding 1 of report 0282), in /etc/lexavault:
    // the service can't read the runner's home folder (ProtectHome).
    for (const f of ['login-ca.pem', 'trust.jks']) {
      if (existsSync(join(tlsDir, f))) sudoMust(['install', '-m', '0644', join(tlsDir, f), `/etc/lexavault/${f}`]);
    }
    env.PLATFORM_OUTBOUND_PRIVATE_CA_FILE = '/etc/lexavault/login-ca.pem';
    if (jvmTrustOn) env.JAVA_TOOL_OPTIONS = '-Djavax.net.ssl.trustStore=/etc/lexavault/trust.jks -Djavax.net.ssl.trustStoreType=JKS';
  }
  return { env: `${Object.entries(env).map(([k, v]) => `${k}=${v}`).join('\n')}\n`,
    props: `${Object.entries(secrets).map(([k, v]) => `${k}=${v}`).join('\n')}\n` };
}
async function linuxService(inst) {
  const scripts = join(inst.pkg, 'install', 'linux-service');
  const java = must('bash', ['-c', 'readlink -f "$(command -v java)"'], {}, { quiet: true }).trim();
  const install = (...args) => sudo(['bash', join(scripts, 'install-lexavault-service.sh'), ...args, '--package', inst.pkg, '--java', java]);
  const unchanged = () => !existsSync('/etc/systemd/system/lexavault.service') && spawnSync('id', ['lexavault']).status !== 0;
  // A service keeps its documents in /var/lib/lexavault/storage (it can't see the run folder: PrivateTmp, ProtectHome).
  // Platform Operations makes that the processing storage while this run's app is up (INSTALL.md step 5); the folder is
  // the runner's until the install gives it to lexavault.
  // The app running now may be step 8's upgraded installation (its own database): this one's app is started for it.
  await stopApp();
  await startApp(inst, 'before-service');
  const runner = must('id', ['-un'], {}, { quiet: true }).trim();
  sudoMust(['install', '-d', '-m', '0755', '/var/lib/lexavault']);
  sudoMust(['install', '-d', '-o', runner, '-m', '0700', '/var/lib/lexavault/storage']);
  // After step 7 a production run's people have two entities: each call names this one (LV-AUT-004 otherwise).
  const entity = (await call('admin', 'GET', '/api/v1/me/tenants') ?? []).find((c) => c.name === ENTITY_NAME)?.tenantId;
  if (!entity) throw new Error(`the administrator's entities do not include "${ENTITY_NAME}"`);
  await processingStorage(inst, '/var/lib/lexavault/storage', 'Linux service storage', entity);
  await stopApp();
  // The settings, written as the guide says (root, 0640): the secrets go only into /etc/lexavault/application.properties.
  sudoMust(['install', '-d', '-m', '0750', '/etc/lexavault']);
  const settings = serviceSettings(inst);
  sudoMust(['bash', '-c', 'umask 027 && cat > /etc/lexavault/lexavault.env'], { input: settings.env, quiet: true });
  sudoMust(['bash', '-c', 'umask 027 && cat > /etc/lexavault/application.properties'], { input: settings.props, quiet: true });
  sudoMust(['install', '-m', '0640', join(inst.root, 'work', 'platform-tenant.properties'), '/etc/lexavault/platform-tenant.properties']);

  // a. An erase log on the storage's file system is refused, and nothing changes. So is a secret-id file outside
  //    /etc/lexavault, which the install would otherwise give to the service's account (both refusals are listed at once).
  const writeEnv = (text) => sudoMust(['bash', '-c', 'umask 027 && cat > /etc/lexavault/lexavault.env'], { input: text, quiet: true });
  writeEnv(`${settings.env}\nPLATFORM_CRYPTO_VAULT_SECRETIDFILE=/etc/hostname\n`);
  const hostnameOwner = () => sudo(['stat', '-c', '%U:%G %a', '/etc/hostname']).out.trim();
  const ownerBefore = hostnameOwner();
  const sameFs = install('--apply');
  writeEnv(settings.env);
  if (sameFs.status !== 2 || !/SERVICE_INSTALL_REFUSED the erase log .* same file system/.test(sameFs.out) || !unchanged()) {
    throw new Error(`an erase log on the storage's file system was not refused cleanly (exit ${sameFs.status})`);
  }
  if (!/SERVICE_INSTALL_REFUSED the key service's secret-id file .* under \/etc\/lexavault\//.test(sameFs.out) || hostnameOwner() !== ownerBefore) {
    throw new Error('a secret-id file outside /etc/lexavault was not refused, or its owner changed');
  }
  // b. Its own file system; --what-if changes nothing.
  const mount = eraseLogMount('size=64m,mode=0700');
  sudoMust(['systemctl', 'start', mount]);
  const whatIf = install('--what-if');
  if (whatIf.status !== 0 || !/SERVICE_INSTALL_DRY_RUN/.test(whatIf.out) || !unchanged()) throw new Error(`--what-if: exit ${whatIf.status} or it changed something`);
  // c. --apply, then systemctl start: it returns once the server takes requests.
  const applied = install('--apply');
  if (applied.status !== 0 || !/SERVICE_INSTALL_DONE/.test(applied.out)) throw new Error(`--apply exited ${applied.status}`);
  sudoMust(['chown', '-R', 'lexavault:lexavault', '/var/lib/lexavault/storage']); // what this run's app wrote there
  const t0 = Date.now();
  const startedOk = sudo(['systemctl', 'start', 'lexavault.service']).status === 0;
  const startSeconds = Math.round((Date.now() - t0) / 1000);
  if (!startedOk) throw new Error(`systemctl start failed; journal: ${journalTail()}`);
  if (!(await ready())) throw new Error('systemctl start returned before the server took requests');
  const s = (await call('person', 'GET', `/api/v1/packages/${first.packageId}`, undefined, entity)).status;
  if (s !== 'COMPLETED') throw new Error(`as a service, the case is ${s}`);
  // d. A stop is graceful: the JVM ends with 143, counted as a success, and no restart follows.
  sudoMust(['systemctl', 'stop', 'lexavault.service']);
  const stopped = `${unitShow('ExecMainStatus')}/${unitShow('Result')}/${unitShow('ActiveState')}`;
  if (stopped !== '143/success/inactive') throw new Error(`the stop ended ${stopped} (exit/result/state), not 143/success/inactive`);
  sudoMust(['systemctl', 'start', 'lexavault.service']);
  // e. kill -9, then f. the server ends by itself (SIGTERM not asked for by systemctl stop): each time systemd starts it again.
  const restarted = async (what, signal) => {
    const before = Number(unitShow('NRestarts'));
    sudoMust(['systemctl', 'kill', '--kill-whom=main', '-s', signal, 'lexavault.service']);
    const t = Date.now();
    await until(`a restart after ${what}`, async () => Number(unitShow('NRestarts')) > before && unitShow('ActiveState') === 'active' && (await ready()), 60 + 300)
      .catch((e) => { throw new Error(`${e.message}; journal: ${journalTail()}`); });
    return Math.round((Date.now() - t) / 1000);
  };
  const afterKill = await restarted('kill -9', 'KILL');
  const afterEnd = await restarted('the server ended by itself', 'TERM');
  // i. The erase replay unit (a restore): refused while LexaVault runs, which keeps running; with LexaVault stopped it runs
  //    with the service's account and settings, LexaVault is refused meanwhile, and it ends 0, done and verified.
  const REPLAY = 'lexavault-erase-replay.service';
  const replayShow = (prop) => sudoMust(['systemctl', 'show', REPLAY, '-p', prop, '--value'], { quiet: true }).trim();
  const restartsBefore = Number(unitShow('NRestarts'));
  const replayWhileRunning = sudo(['systemctl', 'start', REPLAY], { quiet: true });
  if (replayWhileRunning.status === 0 || unitShow('ActiveState') !== 'active' || Number(unitShow('NRestarts')) !== restartsBefore) {
    throw new Error(`the erase replay was not refused while LexaVault ran (exit ${replayWhileRunning.status}, LexaVault ${unitShow('ActiveState')})`);
  }
  sudoMust(['systemctl', 'stop', 'lexavault.service']);
  const replayStart = Date.now();
  sudoMust(['systemctl', 'start', '--no-block', REPLAY]);
  await until('the erase replay to be running', async () => replayShow('ActiveState') === 'activating', 30);
  const startDuringReplay = sudo(['systemctl', 'start', 'lexavault.service'], { quiet: true });
  sudoMust(['systemctl', 'stop', 'lexavault.service']); // its restart, 60 s later, is not wanted here
  if (startDuringReplay.status === 0) throw new Error('LexaVault started while the erase replay ran');
  await until('the erase replay to end', async () => ['inactive', 'failed'].includes(replayShow('ActiveState')), 600);
  const replaySeconds = Math.round((Date.now() - replayStart) / 1000);
  const replaySaid = sudo(['journalctl', '-u', REPLAY, '--no-pager', '-o', 'cat', '-n', '300'], { quiet: true }).out;
  if (replayShow('Result') !== 'success' || replayShow('ExecMainStatus') !== '0' || !/done and verified/i.test(replaySaid)) {
    throw new Error(`the erase replay unit: result ${replayShow('Result')}, exit ${replayShow('ExecMainStatus')}; `
      + `${replaySaid.split('\n').filter((l) => /eras|verif|refus|error/i.test(l)).slice(-6).join(' / ')}`);
  }
  if (replayShow('User') !== 'lexavault') throw new Error(`the erase replay ran as ${replayShow('User')}`);
  // g. An erase log that can't be mounted keeps LexaVault from starting, and nothing is written in the empty folder.
  sudoMust(['systemctl', 'stop', 'lexavault.service']);
  sudoMust(['systemctl', 'stop', mount]);
  eraseLogMount('size=not-a-size');
  const blocked = sudo(['systemctl', 'start', 'lexavault.service'], { quiet: true });
  const state = unitShow('ActiveState');
  const written = sudoMust(['find', ERASE_LOG, '-mindepth', '1'], { quiet: true }).trim();
  if (blocked.status === 0 || state === 'active') throw new Error(`LexaVault started without its erase log's file system (state ${state})`);
  if (written) throw new Error('something was written into the unmounted erase-log folder');
  // h. The removal: the unit goes; the package, the settings and the logs stay.
  const removed = sudo(['bash', join(scripts, 'remove-lexavault-service.sh'), '--apply']);
  if (removed.status !== 0 || existsSync('/etc/systemd/system/lexavault.service') || existsSync('/etc/systemd/system/lexavault-erase-replay.service')) {
    throw new Error(`the removal exited ${removed.status}, or left a unit`);
  }
  for (const kept of ['/opt/lexavault/current/lexavault.jar', '/etc/lexavault/lexavault.env', '/var/log/lexavault']) {
    if (sudo(['test', '-e', kept], { quiet: true }).status !== 0) throw new Error(`the removal took ${kept}`);
  }
  return `same file system and a secret-id file outside /etc/lexavault refused; installed, then started as lexavault (systemctl start returned when ready, ${startSeconds} s); `
    + `stop graceful (143, success); restarted after kill -9 (${afterKill} s) and after ending by itself (${afterEnd} s); `
    + `erase replay unit refused while LexaVault ran, LexaVault refused while it ran, done and verified as lexavault (${replaySeconds} s); `
    + `no start without the erase log's file system, nothing written in its folder; removal kept the package, settings and logs`;
}

/* ---------- the proof ---------- */
const fresh = installation('fresh', pkg, DB);
let first;
let field;
try {
  startKeycloak(); // it takes a while to start; step 1 runs meanwhile
  for (const name of Object.keys(vaultPorts)) startVault(name);
  // The AI server is up before anything starts LexaVault (the first-entity command starts it too, and its start checks the
  // AI server's models).
  await new Promise((r) => ai.listen(aiPort, '127.0.0.1', r));
  await step('1. No secret in the package', scanForSecrets);

  await step('A throwaway login system (Keycloak) and key service (Vault), each from its own zip', async () => {
    await makeRealm();
    for (const name of Object.keys(vaultPorts)) await transit(name);
    return `realm ${REALM}: one person (processor and supervisor), one administrator; Transit on the key service`;
  });

  await step('2. Database, accounts and the schema step (administrator account)', () => {
    databaseAndSchema(fresh);
    return `schema owner ${OWNER}, everyday account ${APP}`;
  });

  await step('3. Setup, the first entity, and LexaVault starts (everyday account)', async () => {
    setupAndFirstEntity(fresh);
    await startApp(fresh, 'first');
    return `${SLOT} active as "${ENTITY_NAME}"; health UP`
      + (production ? `; login system on https (its certificate as platform.outbound.private-ca-file${jvmTrustOn ? ', and in the JVM trust store: finding 1 of report 0282' : ' only'})` : '');
  });

  await step('4. Sign-in, and one document end to end (intake, redaction, review, delivery)', async () => {
    const me = await call('person', 'GET', '/api/v1/me');
    if (me?.tenantName !== ENTITY_NAME) throw new Error(`the person signed in to "${me?.tenantName ?? 'no entity'}"`);
    const refused = await processingStorage(fresh);
    field = await caseField();
    first = await oneCase(fresh, 'first', field);
    if (first.decided.findings < 1) throw new Error('the case went through without a review decision');
    return `signed in to "${ENTITY_NAME}"; processing storage set (${refused ? `after ${refused} refusal(s)` : 'at once'}); COMPLETED after ${first.decided.findings} finding(s) decided in review`
      + `${first.decided.approved ? ' and the final approval' : ''}`
      + `${first.decided.fieldChecks ? `; case-field check held ${first.decided.fieldChecks}x, kept as entered` : ''}`
      + `; ${first.delivered} delivered file(s), no redacted value in them, ${markAsExpected(first)}`;
  });

  await step('5. Stop and start again', async () => {
    await stopApp();
    await startApp(fresh, 'again');
    const s = await statusOf(first.packageId);
    if (s !== 'COMPLETED') throw new Error(`after the restart the case is ${s}`);
    return 'the case is still COMPLETED';
  });

  await step('6. Backup, and its restore to a test copy', async () => {
    const backup = join(run, 'lexavault.dump');
    must('pg_dump', ['-Fc', '-f', backup, DB]);
    psql(`create database ${COPY} owner ${OWNER}`);
    must('pg_restore', ['--no-owner', '--role', OWNER, '-d', COPY, backup]);
    const count = (db) => psql('select count(*) from document_packages', db);
    if (count(DB) !== count(COPY)) throw new Error(`cases: ${count(DB)} in the database, ${count(COPY)} in the copy`);
    javaMain(fresh.jar, 'com.securedoc.install.SchemaStep', ['status'], {
      LEXAVAULT_SCHEMA_DB_URL: dbUrl(COPY), LEXAVAULT_SCHEMA_DB_USER: OWNER, LEXAVAULT_SCHEMA_DB_PASSWORD: ownerPassword });
    return `${count(COPY)} case(s) in the copy; the schema step reads it`;
  });

  await step(production ? '7. The PRODUCTION licence: its states and the entity slots' : '7. The licence: the demo licence is for tests',
    () => (production ? productionLicence(fresh) : developmentLicence()));

  if (noPrevious && !isPackage(previousPkg)) {
    // PR #81 (design chat 14 Dec 02:58 (a)): no earlier build to upgrade from (a first release); said, never silent.
    results.push({ name: '8. Upgrade from the previous build', ok: true, skipped: true, seconds: 0,
      detail: `no previous build (first release): ${noPrevious}` });
    console.log(`\n=== 8. Upgrade from the previous build\nSKIPPED - no previous build (first release): ${noPrevious}`);
  } else await step('8. Upgrade from the previous build', async () => {
    if (!isPackage(previousPkg)) throw new Error('no previous package given (second argument)');
    await stopApp();
    // The previous build, installed by its own package in a database of its own.
    const old = installation('upgrade', previousPkg, UPGRADE);
    // A build before 0114 ran Liquibase at a start without a profile (and stopped): this keeps it from that. Later builds
    // run nothing at start anyway. The AI settings are the ones the previous build itself knows (previousAiSettings).
    const oldAi = previousAiSettings(old.jar);
    old.extraEnv = { SPRING_LIQUIBASE_ENABLED: 'false', ...oldAi.env };
    old.note += oldAi.note;
    databaseAndSchema(old);
    if (psql(`select has_table_privilege('${APP}', 'document_packages', 'INSERT')`, UPGRADE) !== 't') {
      // A build before 0114 gave the everyday account no rights on LexaVault's tables: it ran with the owner account.
      Object.assign(old, { dbUser: OWNER, dbPassword: ownerPassword, note: old.note + ' (the previous build ran with the owner account: it gave the everyday account no rights on its tables)' });
    }
    setupAndFirstEntity(old);
    await startApp(old, 'previous');
    await processingStorage(old);
    const oldField = await caseField();
    const before = await oneCase(old, 'previous', oldField);
    await stopApp();
    // The upgrade, as the guide says: every server stopped, the new schema step, then the new build starts.
    schemaStep(old, fresh.jar);
    Object.assign(old, { dbUser: APP, dbPassword: appPassword, extraEnv: {} });
    await startApp(old, 'upgraded', fresh.jar);
    const s = await statusOf(before.packageId);
    if (s !== 'COMPLETED') throw new Error(`after the upgrade the previous build's case is ${s}`);
    const after = await oneCase(old, 'upgraded', oldField);
    markAsExpected(after);
    return `the previous build's case is still COMPLETED; a new case is ${await statusOf(after.packageId)} on the upgraded install`
      + ` (${after.retries ? `the upload was asked to try again ${after.retries} time(s), LV-SYS-016` : 'taken at once'})${old.note}; the previous build started with Liquibase off`;
  });

  if (!windows) await step('9. LexaVault as a Linux service (systemd)', () => linuxService(fresh));
} catch {
  process.exitCode = 1;
} finally {
  await stopApp();
  endTree(keycloak);
  for (const v of Object.values(vaults)) endTree(v);
  ai.close();
  summary();
  console.log(`\nRun folder: ${run} (logs, delivered files; fake values only)`);
}
