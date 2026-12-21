/**
 * Hardening (task 0051): the web and API scan. Starts a throwaway LexaVault (LOCAL mode, the demo files, the database in
 * LEXAVAULT_SCAN_DB_URL / _USER / _PASSWORD, which must be a throwaway one), then runs OWASP ZAP's baseline scan and its API
 * scan (with the API description of ApiDescriptionForScanTest) against it, with the demo entity's identity headers.
 *
 *   node test-tools/web-scan/web-scan.mjs <folder with lexavault.jar and lexavault-setup.jar> <install/demo> <openapi.json> <out folder>
 *
 * Prints counts by risk only (the repository is public: no alert names, addresses or details leave the runner, and the
 * reports stay in the out folder, which is never uploaded). Fails on any High alert. ZAP runs from its image, named by
 * digest in ZAP_IMAGE, with --network host (Linux).
 *
 * WEB_SCAN_PART picks the part (scan-parts.mjs): not set, both scans over the whole description; "baseline"; or
 * "api-<k>of<n>", the API scan over one share of the paths. WEB_SCAN_MAX_MINUTES is ZAP's limit for the whole scan
 * (20 when not set). An API scan that did not run every rule to the end (its time limit, or a rule's own 3 minutes) fails:
 * ZAP's own end of scan cannot tell, so a hook saves the active scan's progress (scan-parts.mjs, ZAP_STATE_HOOK). Each
 * scan's minutes are printed.
 */
import { spawn, spawnSync } from 'node:child_process';
import { appendFileSync, chmodSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { ZAP_STATE_HOOK, apiPart, clearEarlierResults, scanCompleteness, scansFor } from './scan-parts.mjs';

const [jars, demo, description, out] = process.argv.slice(2).map((p) => resolve(p ?? ''));
let scans;
try {
  scans = scansFor(process.env.WEB_SCAN_PART);
} catch (e) {
  console.error(e.message); process.exit(2);
}
const maxMinutes = process.env.WEB_SCAN_MAX_MINUTES ?? '20';
if (!/^[1-9][0-9]?$/.test(maxMinutes)) { console.error('WEB_SCAN_MAX_MINUTES must be a whole number of minutes, 1 to 99'); process.exit(2); }
for (const f of [join(jars, 'lexavault.jar'), join(jars, 'lexavault-setup.jar'), join(demo, 'licence-demo.json'), description]) {
  if (!existsSync(f)) { console.error(`missing: ${f}`); process.exit(2); }
}
const image = process.env.ZAP_IMAGE;
if (!image || !image.includes('@sha256:')) { console.error('ZAP_IMAGE must name the image by digest'); process.exit(2); }
const db = { url: process.env.LEXAVAULT_SCAN_DB_URL, user: process.env.LEXAVAULT_SCAN_DB_USER, password: process.env.LEXAVAULT_SCAN_DB_PASSWORD };
if (!db.url || !db.user || !db.password) { console.error('LEXAVAULT_SCAN_DB_URL, _USER and _PASSWORD are needed'); process.exit(2); }
const port = 18051;
const base = `http://127.0.0.1:${port}`;
const ENTITY = '30216241-b724-5a3a-aef3-3034fd546d17'; // the demo entity (slot ENT-DEMO-0001)
const ACTOR = '00000000-0000-0000-0000-000000000051';
const ROLES = 'DOCUMENT_PROCESSOR,DOCUMENT_SUPERVISOR,BUSINESS_ADMIN,REPORT_VIEWER,TENANT_IT_ADMIN';
for (const d of ['work', 'storage', 'export', 'erase-log', 'zap']) mkdirSync(join(out, d), { recursive: true });
// ZAP's container runs as its own user: it writes its reports into this folder (fake values only, never uploaded).
chmodSync(join(out, 'zap'), 0o777);
clearEarlierResults(join(out, 'zap')); // the out folder may be reused: never judge a scan on an earlier run's files
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function must(command, args, env = {}) {
  const r = spawnSync(command, args, { env: { ...process.env, ...env }, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  if (r.status !== 0) throw new Error(`${command} exited ${r.status}`);
}
const main = (jar, mainClass, args, env) => must('java', ['-cp', jar, `-Dloader.main=${mainClass}`,
  'org.springframework.boot.loader.launch.PropertiesLauncher', ...args], env);
const dbEnv = (prefix) => ({ [`${prefix}_DB_URL`]: db.url, [`${prefix}_DB_USER`]: db.user, [`${prefix}_DB_PASSWORD`]: db.password });

let app;
let failed = false;
try {
  main(join(jars, 'lexavault.jar'), 'com.securedoc.install.SchemaStep', ['apply'], dbEnv('LEXAVAULT_SCHEMA'));
  must('java', ['-cp', join(jars, 'lexavault-setup.jar'), '-Dloader.main=com.documentplatform.setup.SetupCommand',
    'org.springframework.boot.loader.launch.PropertiesLauncher', 'apply', '--licence', join(demo, 'licence-demo.json'),
    '--signin', join(demo, 'signin-demo.json'), '--product', 'LEXAVAULT', '--product-roles', join(demo, 'product-roles-development.json'),
    '--no-customer-keys', '--config-out', join(out, 'work', 'platform-tenant.properties'), '--run-log', join(out, 'work', 'setup-runs.log')],
  dbEnv('PLATFORM_SETUP'));
  main(join(jars, 'lexavault.jar'), 'com.securedoc.install.DemoStep', ['apply'], dbEnv('LEXAVAULT_DEMO'));

  const log = join(out, 'app.log');
  writeFileSync(log, '');
  app = spawn('java', ['-jar', join(jars, 'lexavault.jar'), '--spring.profiles.active=local', '--spring.main.banner-mode=off'], {
    cwd: join(out, 'work'),
    env: { ...process.env, SPRING_DATASOURCE_URL: db.url, SPRING_DATASOURCE_USERNAME: db.user, SPRING_DATASOURCE_PASSWORD: db.password,
      SPRING_LIQUIBASE_ENABLED: 'false', SERVER_PORT: String(port), SECUREDOC_AI_PROVIDER: 'heuristic',
      SECUREDOC_AI_WARMUP_ENABLED: 'false', SECUREDOC_WATCHED_FOLDER_ENABLED: 'false',
      SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'false', PLATFORM_TENANT_CONFIG: `optional:file:${join(out, 'work', 'platform-tenant.properties')}`,
      SECUREDOC_STORAGE_LOCAL_ROOT_PATH: join(out, 'storage'), SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: join(out, 'export'),
      PLATFORM_ERASELOG_LOCATION: join(out, 'erase-log') } });
  app.stdout.on('data', (d) => appendFileSync(log, d));
  app.stderr.on('data', (d) => appendFileSync(log, d));
  let up = false;
  for (const end = Date.now() + 180_000; !up && Date.now() < end; await sleep(1000)) {
    if (app.exitCode !== null) throw new Error(`the app stopped at start (exit ${app.exitCode})`);
    try {
      // nosemgrep (hardening, task 0051): the throwaway app on this machine's loopback; plain http by design.
      up = (await fetch(`${base}/api/v1/packages`, { headers: { 'X-Tenant-Id': ENTITY, 'X-Actor-Id': ACTOR, 'X-Actor-Roles': ROLES } })).ok;
    } catch { /* not yet */ }
  }
  if (!up) throw new Error('the app did not answer within 180 s');

  if (scans.api) {
    writeFileSync(join(out, 'zap', 'openapi.json'), JSON.stringify(apiPart(JSON.parse(readFileSync(description, 'utf8')), scans.api)));
    writeFileSync(join(out, 'zap', 'scan-state-hook.py'), ZAP_STATE_HOOK);
  }
  // The demo entity's identity headers on every request ZAP makes (LOCAL mode).
  const headers = [['X-Tenant-Id', ENTITY], ['X-Actor-Id', ACTOR], ['X-Actor-Roles', ROLES]].flatMap(([name, value], i) => [
    `-config replacer.full_list(${i}).description=h${i}`, `-config replacer.full_list(${i}).enabled=true`,
    `-config replacer.full_list(${i}).matchtype=REQ_HEADER`, `-config replacer.full_list(${i}).matchstr=${name}`,
    `-config replacer.full_list(${i}).regex=false`, `-config replacer.full_list(${i}).replacement=${value}`]).join(' ')
    // A time limit, so the scan ends in CI: WEB_SCAN_MAX_MINUTES in all (20 when not set), 3 for each rule.
    + ` -config scanner.maxScanDurationInMins=${maxMinutes} -config scanner.maxRuleDurationInMins=3`
    // Diagnostic branch only: ZAP's threads per host (its default is 2).
    + (process.env.WEB_SCAN_THREADS ? ` -config scanner.threadPerHost=${Number(process.env.WEB_SCAN_THREADS)}` : '');
  const zap = (script, args) => spawnSync('docker', ['run', '--rm', '--network', process.env.ZAP_NETWORK ?? 'host',
    '-v', `${join(out, 'zap')}:/zap/wrk:rw`, image, script, ...args, '-z', headers], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  const target = process.env.ZAP_TARGET ?? base;
  const apiName = scans.api && scans.api.of > 1 ? `api ${scans.api.index} of ${scans.api.of}` : 'api';
  const runs = [
    ...(scans.baseline ? [['baseline', 'baseline', () => zap('zap-baseline.py', ['-t', `${target}/api/v1/packages`, '-J', 'baseline.json', '-I'])]] : []),
    ...(scans.api ? [['api', apiName, () => zap('zap-api-scan.py', ['-t', '/zap/wrk/openapi.json', '-f', 'openapi', '-O', target, '-J', 'api.json', '-I',
      '--hook=/zap/wrk/scan-state-hook.py'])]] : []),
  ].map(([file, name, run]) => { const started = Date.now(); const result = run(); return [file, name, result, (Date.now() - started) / 60000]; });
  const lines = ['| Scan | High | Medium | Low | Info |', '|---|---|---|---|---|'];
  const notes = [];
  for (const [file, name, run, minutes] of runs) {
    const took = `${name}: ${minutes.toFixed(1)} min`;
    const report = join(out, 'zap', `${file}.json`);
    if (!existsSync(report)) { failed = true; lines.push(`| ${name} | no report (exit ${run.status}) | | | |`); notes.push(took); continue; }
    const alerts = JSON.parse(readFileSync(report, 'utf8')).site?.flatMap((s) => s.alerts ?? []) ?? [];
    const count = (code) => alerts.filter((a) => String(a.riskcode) === code).length;
    if (count('3') > 0) failed = true;
    lines.push(`| ${name} | ${count('3')} | ${count('2')} | ${count('1')} | ${count('0')} |`);
    if (file !== 'api') { notes.push(took); continue; }
    try {
      const saved = JSON.parse(readFileSync(join(out, 'zap', 'ascan-state.json'), 'utf8'));
      // Diagnostic branch only: counts per rule (ZAP's rule names, time, requests); no alert detail.
      for (const { scan, progress: hosts } of saved) {
        notes.push(`DIAG threads=${process.env.WEB_SCAN_THREADS ?? 'default'} paths=${Object.keys(JSON.parse(readFileSync(join(out, 'zap', 'openapi.json'), 'utf8')).paths).length}`
          + ` requests=${scan.reqCount} progress=${scan.progress} state=${scan.state}`);
        for (const h of hosts.filter((x) => x && Array.isArray(x.HostProcess))) {
          for (const { Plugin: [name, id, , status, ms, reqs] } of h.HostProcess) notes.push(`DIAG rule ${id} | ${name} | ${status} | ${(Number(ms) / 60000).toFixed(1)} min | ${reqs} requests`);
        }
      }
      const done = scanCompleteness(saved);
      if (done.complete) notes.push(`${took}, every rule ran to the end (${done.rules} rules)`);
      else {
        failed = true;
        notes.push(`${took}, NOT complete: progress ${done.progress}%, ${done.notRun} of ${done.rules} rules not run`
          + ` (time limit ${maxMinutes} min in all, 3 a rule): give the API scan more parts`);
      }
    } catch (e) {
      failed = true;
      notes.push(`${took}, NOT proven complete: ${e.code === 'ENOENT' ? 'no saved scan state' : e.message}`);
    }
  }
  lines.push('', ...notes);
  console.log(lines.join('\n'));
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `## Web and API scan (counts only)\n\n${lines.join('\n')}\n`);
} catch (e) {
  failed = true;
  console.log(`web scan stopped: ${e.message}`);
} finally {
  if (app && app.exitCode === null) app.kill();
}
process.exit(failed ? 1 : 0);
