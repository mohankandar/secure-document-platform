/**
 * Task 0293 proof (B, queue plan 8 Dec): one drop per trigger file format through a running app, on an entity's own
 * watched folder (task 0274), with made-up timeshare cases from task 0289's working part (ts1w).
 *
 *   node test-tools/trigger-proof/trigger-proof.mjs [--test-pdfs C:\dev\lexavault\test-pdfs]
 *
 * A THROWAWAY database container (lexavault-0293-pg), the built app and a mock AI server (no GPU) are started here and
 * stopped at the end; nothing else is touched. The folder's mapping versions are written straight into the throwaway
 * database (the API and the screen are covered by 0293's own tests); every other step is the app's own.
 * Prints names, counts, codes and yes/no only, never a value. The database password is made per run and never printed.
 */
import { spawn, spawnSync, execFileSync } from 'node:child_process';
import { createHash, randomUUID } from 'node:crypto';
import { copyFileSync, existsSync, mkdirSync, openSync, readFileSync, readdirSync, rmSync, unlinkSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '..', '..');
const args = process.argv.slice(2);
const option = (name, fallback) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : fallback; };
const testPdfs = resolve(option('--test-pdfs', 'C:\\dev\\lexavault\\test-pdfs'));
const part = join(testPdfs, 'watched-drops-ts1w');
const jar = join(root, 'backend', 'securedoc-api', 'target', 'securedoc-api-0.1.0-SNAPSHOT.jar');
const container = 'lexavault-0293-pg';
const [dbPort, appPort, aiPort] = [55493, 18293, 11593];
const base = `http://localhost:${appPort}`;
const ENTITY = '30216241-b724-5a3a-aef3-3034fd546d17';
const MODEL = 'text-model';

const run = join(tmpdir(), 'lexavault-0293', new Date().toISOString().replace(/[:.]/g, '-'));
const entities = join(run, 'entities');
const folder = join(entities, 'ts');
for (const d of ['storage', 'watched', 'logs', 'tmp', 'install']) mkdirSync(join(run, d), { recursive: true });
mkdirSync(folder, { recursive: true });
const dbPassword = randomUUID().replaceAll('-', '');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sql = (q) => execFileSync('docker', ['exec', container, 'psql', '-U', 'securedoc', '-d', 'securedoc', '-tA', '-F', '|', '-c', q],
  { encoding: 'utf8' }).trim();
const lit = (s) => (s === null || s === undefined ? 'null' : `'${String(s).replaceAll("'", "''")}'`);
async function until(what, check, seconds = 150) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await sleep(1000)) {
    const v = await check();
    if (v) return v;
  }
  throw new Error(`waited ${seconds} s for: ${what}`);
}

/* ---------- results ---------- */
const results = [];
const check = (name, ok, detail = '') => { results.push({ name, ok, detail }); console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? ` (${detail})` : ''}`); };

/* ---------- the mock AI: finds nothing, so no GPU and no value in any answer ---------- */
const aiAnswer = JSON.stringify({ choices: [{ message: { role: 'assistant', content: '{"findings":[]}' }, finish_reason: 'stop' }],
  usage: { prompt_tokens: 10, completion_tokens: 5 } });
const ai = createServer((req, res) => req.resume().on('end', () => res.writeHead(200, { 'Content-Type': 'application/json' })
  .end(req.url === '/v1/chat/completions' ? aiAnswer : JSON.stringify({ object: 'list', data: [{ id: MODEL, object: 'model' }] }))));

/* ---------- the ts1w cases ---------- */
const index = JSON.parse(readFileSync(join(part, '_index.json'), 'utf8'));
if (index.set !== 'ts1w') throw new Error('the working part ts1w only (task 0289: the held-back part is never used)');
const caseFiles = (c) => readdirSync(join(part, c.folder)).filter((f) => f.toLowerCase().endsWith('.pdf')).sort();
// Small cases keep the app's own processing short (it runs on the CPU with a mock AI).
const cases = index.contracts.filter((c) => !['wrong_contract', 'not_printed', 'ocr_damaged'].some((t) => (c.note || '').includes(t)))
  .map((c) => ({ ...c, files: caseFiles(c) })).sort((a, b) => a.files.length - b.files.length);
const pick = (pred, used) => { const c = cases.find((x) => !used.has(x.folder) && pred(x)); if (!c) throw new Error('no case fits'); used.add(c.folder); return c; };
const used = new Set();
const xmlCase = pick(() => true, used);
const otherEntity = pick((c) => c.entity !== xmlCase.entity, used);
const extraPdfCase = pick((c) => c.entity === xmlCase.entity, used);
const doctypeCase = pick(() => true, used);
const jsonCase = pick(() => true, used);
const missingCase = pick((c) => c.files.length >= 2, used);
const markerCase = pick(() => true, used);
const installedCase = pick(() => true, used);

/* Drops: the PDFs first, the trigger file last (as the customer's export does). */
function drop(name, c, trigger, { extraPdf = false, leaveOut = null, edit = (t) => t } = {}) {
  const at = join(folder, name);
  mkdirSync(at, { recursive: true });
  for (const f of c.files) if (f !== leaveOut) copyFileSync(join(part, c.folder, f), join(at, f));
  if (extraPdf) copyFileSync(join(part, c.folder, c.files[0]), join(at, 'not-in-the-list.pdf'));
  if (trigger.from) writeFileSync(join(at, trigger.name), edit(readFileSync(join(part, c.folder, trigger.from), 'utf8')));
  else writeFileSync(join(at, trigger.name), trigger.text);
  return name;
}
// A drop's reference is the folder key and the first 12 hex characters of the SHA-256 of its folder name (task 0023 B3).
const dropId = (name) => createHash('sha256').update(name, 'utf8').digest('hex').slice(0, 12);
const observation = (name) => sql(`select status, coalesce(reason_code,''), coalesce(package_id::text,''), coalesce(trigger_mapping_version::text,'')
  from intake_observations where source_reference like ${lit(`%/${dropId(name)}`)} order by updated_at desc limit 1`);
async function outcome(name) {
  const row = await until(`the drop ${name}`, () => { const r = observation(name); return r && !r.startsWith('WAITING') ? r : null; });
  const [status, reason, pkg, version] = row.split('|');
  return { status, reason, pkg, version };
}
function caseFields(pkg) {
  const rows = sql(`select lower(v.field_key), v.display_value from document_packages dp
    join fld_record r on r.entity_uuid = dp.tenant_id and r.product_code = 'LEXAVAULT' and r.record_type = 'business-record'
     and r.record_id = cast(dp.business_record_id as text)
    join fld_value v on v.record_uuid = r.record_uuid where dp.id = ${lit(pkg)}`);
  return Object.fromEntries(rows.split('\n').filter(Boolean).map((l) => l.split('|')));
}
const documentNames = (pkg) => sql(`select file_name from documents where package_id = ${lit(pkg)} order by file_name`).split('\n').filter(Boolean);
async function accepted(name, c, version, { fields = true } = {}) {
  const o = await outcome(name);
  check(`${name}: taken in`, o.status === 'ACCEPTED' && !!o.pkg, `${o.status}${o.reason ? ` ${o.reason}` : ''}`);
  check(`${name}: drop records mapping version ${version ?? 'none'}`, o.version === String(version ?? ''), `recorded '${o.version}'`);
  if (o.status !== 'ACCEPTED' || !o.pkg) return;
  const names = await until(`${name}'s documents`, () => { const n = documentNames(o.pkg); return n.length ? n : null; }, 60);
  check(`${name}: every listed PDF and no other`, JSON.stringify(names) === JSON.stringify([...c.files].sort()), `${names.length} of ${c.files.length}`);
  if (!fields) return;
  const got = caseFields(o.pkg);
  check(`${name}: contract and member number read from the trigger file`,
    got.contract_number === String(c.contract) && got.member_number === String(c.member), 'values compared, not shown');
}
async function refused(name, wantReason) {
  const o = await outcome(name);
  check(`${name}: refused as ${wantReason}`, o.status === 'REJECTED' && o.reason === wantReason && !o.pkg, `${o.status} ${o.reason}`);
}

/* ---------- the folder and its mapping versions ---------- */
function makeConnection() {
  const id = randomUUID();
  const required = sql(`select column_name, data_type from information_schema.columns where table_name = 'integration_connections'
    and is_nullable = 'NO' and column_default is null`).split('\n').filter(Boolean).map((l) => l.split('|'));
  const known = { id, tenant_id: ENTITY, name: 'ts1w folder (0293 proof)', purpose: 'INGESTION_SOURCE', direction: 'INBOUND',
    provider_type: 'WATCHED_FOLDER', authentication_type: 'NONE', timeout_seconds: 30, retry_max_attempts: 3,
    acknowledgement_mode: 'NONE', enabled: true, configuration_version: 1, health_status: 'UNKNOWN', created_at: 'now()', updated_at: 'now()' };
  const cols = { ...Object.fromEntries(required.map(([c]) => [c, known[c]])), file_share_root: folder };
  const missing = Object.entries(cols).filter(([, v]) => v === undefined).map(([c]) => c);
  if (missing.length) throw new Error(`integration_connections needs: ${missing.join(', ')}`);
  const values = Object.values(cols).map((v) => (v === 'now()' ? 'now()' : typeof v === 'boolean' || typeof v === 'number' ? String(v) : lit(v)));
  sql(`insert into integration_connections (${Object.keys(cols).join(', ')}) values (${values.join(', ')})`);
  return id;
}
const rule = (format, pattern, m = {}) => JSON.stringify({ fields: {}, filesPath: null, fileNamePath: null, documentIdPath: null,
  replacesPath: null, priorityPath: null, priorityWords: {}, levelPath: null, levelWords: {}, entityCheckPath: null,
  entityCheckValue: null, ...m, format, pattern });
function saveVersion(key, version, format, pattern, mapping) {
  sql(`insert into watched_folder_trigger_mappings (tenant_id, folder_key, version, format, trigger_pattern, mapping, created_at)
    values (${lit(ENTITY)}, ${lit(key)}, ${version}, ${lit(format)}, ${lit(pattern)}, ${lit(mapping)}, now())`);
}
function useVersion(key, version) {
  sql(`insert into watched_folder_settings (tenant_id, folder_key, sensitivity_level, trigger_mapping_version, updated_at)
    values (${lit(ENTITY)}, ${lit(key)}, 'STANDARD', ${version ?? 'null'}, now())
    on conflict (tenant_id, folder_key) do update set trigger_mapping_version = excluded.trigger_mapping_version, updated_at = now()`);
}
const X = '/PackageExport/Transaction';
const XML_RULE = { fields: { contract_number: `${X}/ContractNumber`, member_number: `${X}/MemberNumber`, service_entity: `${X}/Entity` },
  filesPath: '/PackageExport/Documents/Document', fileNamePath: 'FileName', entityCheckPath: `${X}/Entity`, entityCheckValue: xmlCase.entity };
const JSON_RULE = { fields: { contract_number: '/transaction/contractNumber', member_number: '/transaction/memberNumber',
  service_entity: '/transaction/entity' }, filesPath: '/documents', fileNamePath: '/fileName' };

/* ---------- the app ---------- */
let app;
async function stopApp() {
  if (!app || app.exitCode !== null || app.signalCode !== null) return;
  const gone = new Promise((r) => app.once('exit', r));
  app.kill('SIGKILL');
  await gone;
}
async function startApp() {
  app = spawn('java', [`-Djava.io.tmpdir=${join(run, 'tmp')}`, '-jar', jar, '--spring.profiles.active=local',
    `--securedoc.storage.local.root-path=${join(run, 'storage')}`, `--platform.erase-log.location=${join(run, 'erase-log')}`,
    '--securedoc.intake.watched-folder.incomplete-visibility-minutes=0',
    '--securedoc.intake.watched-folder.per-entity=true', `--securedoc.intake.watched-folder.allowed-roots=${entities}`,
    `--securedoc.platform-admin.watched-folder-tenant-id=${ENTITY}`], {
    cwd: run, stdio: ['ignore', openSync(join(run, 'logs', 'app.log'), 'a'), openSync(join(run, 'logs', 'app.err'), 'a')],
    env: { ...process.env, SPRING_DATASOURCE_URL: `jdbc:postgresql://localhost:${dbPort}/securedoc`, SPRING_DATASOURCE_USERNAME: 'securedoc',
      SPRING_DATASOURCE_PASSWORD: dbPassword, SERVER_PORT: String(appPort), SECUREDOC_NODE_ID: 'node-0293-proof', SECUREDOC_AI_PROVIDER: 'openai-compatible',
      SECUREDOC_AI_BASE_URL: `http://localhost:${aiPort}`, SECUREDOC_AI_VISION_BASE_URL: `http://localhost:${aiPort}`,
      SECUREDOC_AI_MODEL: MODEL, SECUREDOC_AI_WARMUP_ENABLED: 'false', SECUREDOC_WATCHED_FOLDER_ENABLED: 'true',
      SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'true', SECUREDOC_WATCHED_FOLDER_SCAN_INTERVAL_MS: '2000',
      SECUREDOC_WATCHED_FOLDER_ROOT_PATH: join(run, 'watched'), SECUREDOC_PROCESSING_PIPELINE_MODE: 'staged', SECUREDOC_PROCESSING_EXPORT_MODE: 'job',
      SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: join(run, 'export'), SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH: join(run, 'logs', 'telemetry.jsonl') },
  });
  await until('the app to start', async () => {
    if (app.exitCode !== null) throw new Error('the app stopped while starting (logs/app.log)');
    try { return (await fetch(`${base}/actuator/health`)).status < 600; } catch { return false; }
  }, 240);
}

let started = false; let stoppedEarly = false;
try {
  if (!existsSync(jar)) throw new Error(`not built yet: ${jar}`);
  if (execFileSync('docker', ['ps', '-aq', '--filter', `name=^/${container}$`], { encoding: 'utf8' }).trim()) throw new Error(`${container} exists already`);
  console.log(`Run folder: ${run}`);
  execFileSync('docker', ['run', '-d', '--name', container, '-e', 'POSTGRES_DB=securedoc', '-e', 'POSTGRES_USER=securedoc',
    '-e', 'POSTGRES_PASSWORD', '-p', `127.0.0.1:${dbPort}:5432`, 'postgres:16-alpine'], { stdio: 'ignore', env: { ...process.env, POSTGRES_PASSWORD: dbPassword } });
  started = true;
  for (let i = 0; i < 60 && spawnSync('docker', ['exec', container, 'pg_isready', '-U', 'securedoc'], { stdio: 'ignore' }).status !== 0; i++) await sleep(1000);
  await sleep(3000);
  const init = spawnSync('powershell.exe', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command',
    `. '${join(root, 'scripts', 'lib', 'LexaVaultTools.ps1')}'; Initialize-LexaVaultDatabase -Jar '${jar}' -DbUrl 'jdbc:postgresql://localhost:${dbPort}/securedoc' -DbUser 'securedoc' -DbPassword $env:PROOF_DB_PASSWORD -StateDir '${join(run, 'install')}'`],
    { env: { ...process.env, PROOF_DB_PASSWORD: dbPassword }, encoding: 'utf8' });
  writeFileSync(join(run, 'logs', 'install.log'), `${init.stdout}\n${init.stderr}`);
  if (init.status !== 0) throw new Error('the install steps failed (logs/install.log)');
  await new Promise((r) => ai.listen(aiPort, '127.0.0.1', r));
  // Start once so every table is there, then set up the folder and its versions.
  await startApp();
  const connection = makeConnection();
  const key = `connection:${connection}`;
  saveVersion(key, 1, 'XML', 'manifest.xml', rule('XML', 'manifest.xml', XML_RULE));
  saveVersion(key, 2, 'JSON', 'manifest-customer.json', rule('JSON', 'manifest-customer.json', JSON_RULE));
  saveVersion(key, 3, 'MARKER', '*.lck', rule('MARKER', '*.lck'));
  useVersion(key, 1);
  console.log(`Folder: one entity connection, versions 1 XML, 2 JSON, 3 marker. Cases from ts1w: ${used.size}.`);

  // Version 1: XML (e-signing package style), with the entity check.
  const xml = { name: 'manifest.xml', from: 'manifest.xml' };
  await accepted(drop('xml-1', xmlCase, xml), xmlCase, 1);
  await refused(drop('xml-other-entity', otherEntity, xml), 'WRONG_ENTITY');
  await refused(drop('xml-extra-pdf', extraPdfCase, xml, { extraPdf: true }), 'UNLISTED_FILE');
  await refused(drop('xml-doctype', doctypeCase, xml, {
    edit: (t) => t.replace('<PackageExport', '<!DOCTYPE PackageExport [<!ENTITY made "up">]>\n<PackageExport') }), 'MALFORMED_TRIGGER');

  // Version 2, from the next scan without a restart: the customer's JSON.
  useVersion(key, 2);
  await sleep(5000);
  const json = { name: 'manifest-customer.json', from: 'manifest-customer.json' };
  await accepted(drop('json-1', jsonCase, json), jsonCase, 2);
  await refused(drop('json-missing-file', missingCase, json, { leaveOut: missingCase.files[missingCase.files.length - 1] }), 'MISSING_FILE');

  // Version 3: a marker; the content is not read and no fields come from the folder name. On an entity with required
  // case fields a marker drop is refused, fail closed (design chat 8 Dec 23:14, decision (a)).
  useVersion(key, 3);
  await sleep(5000);
  await refused(drop('marker-1', markerCase, { name: 'ready.lck', text: 'made up' }), 'MISSING_REQUIRED_IDENTIFIER');

  // Back to as installed (no version): LexaVault's own manifest.json, read as before.
  useVersion(key, null);
  await sleep(5000);
  await accepted(drop('installed-1', installedCase, { name: 'manifest.json', from: 'manifest.json' }), installedCase, null);

  const errors = readFileSync(join(run, 'logs', 'app.log'), 'utf8').split('\n').filter((l) => /"level":"ERROR"|\bERROR\b/.test(l)).length;
  check('the app log has no ERROR line', errors === 0, `${errors} ERROR lines`);
} catch (e) {
  stoppedEarly = true;
  console.error(`STOPPED: ${e.message}`);
} finally {
  await stopApp();
  ai.close(); ai.closeAllConnections();
  if (started && process.env.PROOF_KEEP_DB !== '1') spawnSync('docker', ['rm', '-f', container], { stdio: 'ignore' });
  rmSync(folder, { recursive: true, force: true });
}
const failed = results.filter((r) => !r.ok).length;
const line = `TRIGGER_PROOF checks=${results.length} passed=${results.length - failed} failed=${failed}${stoppedEarly ? ' STOPPED' : ''}`;
console.log(line);
writeFileSync(join(run, 'summary.txt'), [...results.map((r) => `${r.ok ? 'PASS' : 'FAIL'} ${r.name} (${r.detail})`), line].join('\n'));
console.log(`Details: ${run}`);
process.exit(stoppedEarly || failed ? 1 : 0);
