/**
 * Task 0067: a load run on one server. Many small documents (one page, every second one a picture that needs OCR) are
 * sent as cases of 10; the workers per stage, the learned AI limit and the memory are read while they are processed.
 *
 *   node test-tools/load-run/load-run.mjs [documents=400] [heap=4g] [memoryLimitMb=8192] [aiMs=120 | priority]
 *
 * With "priority" (task 0073): that many Normal cases of one document, and behind them 1 Urgent case and then 30 more.
 * Checks: the first Urgent case is exported before every Normal case that had not started; Normal cases still finish while
 * Urgent ones wait.
 *
 * A THROWAWAY database container (lexavault-0067-load-pg) and a mock AI server are started here and removed at the end;
 * nothing else is touched. The mock works on 5 requests at once and queues the rest, so the learned limit should settle
 * near 5. The documents hold fake test values only; the database password is made per run and never printed.
 *
 * Checks: every case is exported; Text reaches its highest and every stage comes back to its lowest; the memory of the
 * app and its OCR processes stays under the limit; the learned AI limit is never above the mock's 5 plus the one tried.
 *
 * Task 0078: once everything is sent, the queue's ETA is read too and compared with the real time until the last job
 * ended. It must be within 20% a quarter and half of the way through the drain.
 *
 * Install-ops L1 (docs/design/install-ops.md 3.4; design chat 21 Dec 08:45):
 *
 *   node test-tools/load-run/load-run.mjs --mix <run folder> [heap=4g] [memoryLimitMb=8192] [threads=4]
 *
 * sends the load mix that mix/build-mix.mjs built in <run folder> (outside the repository), one mix document per case. The
 * stand-in AI finds nothing, so only the rules and OCR find values. A case held in Review has its value items confirmed as
 * a reviewer would ("redact"); a page to check is left for a person and counted in review. Marks L1 can give: nothing lost
 * (each case exported, in review or refused with its code; nothing exported twice), nothing leaked (mix/CheckMix.java:
 * every delivered file's text layer and OCR against its answer list; counts by kind only), memory, database connections
 * below the pool, no LV-SYS code in the app's log, clean after (work folder empty, no stored file without a record). A
 * sample of delivered files with their originals goes to <run folder>/look for the design chat's by-eye marks.
 */
import { spawn, spawnSync, execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { copyFileSync, existsSync, mkdirSync, openSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
/** Task 0157: the PDFBox jars the backend builds with (backend/pom.xml pdfbox.version). */
const PDFBOX = readFileSync(new URL('../../backend/pom.xml', import.meta.url), 'utf8').match(/<pdfbox\.version>([^<]+)</)[1];

const mixMode = process.argv[2] === '--mix';
const args = mixMode ? [null, null, null, ...process.argv.slice(4)] : process.argv;
const mixFolder = mixMode ? resolve(process.argv[3] ?? '') : null;
const mix = mixMode ? JSON.parse(readFileSync(join(mixFolder, 'mix-manifest.json'), 'utf8')).documents : null;
const documents = mixMode ? mix.length : Number(args[2] ?? 400);
const heap = args[3] ?? '4g';
const memoryLimitMb = Number(args[4] ?? 8192);
const checkThreads = mixMode ? Number(args[5] ?? 4) : 0;
const priorityMode = !mixMode && args[5] === 'priority';
const PER_CASE = priorityMode || mixMode ? 1 : 10;
const MOCK_AT_ONCE = 5;
const MOCK_MS = priorityMode || mixMode ? 120 : Number(args[5] ?? 120);
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const jar = join(root, 'backend', 'securedoc-api', 'target', 'securedoc-api-0.1.0-SNAPSHOT.jar');
const container = 'lexavault-0067-load-pg';
const [dbPort, appPort, aiPort] = [55468, 18067, 11567];
const base = `http://localhost:${appPort}`;
const model = 'text-model'; // task 0139: a neutral name; the product names no model
const run = join(tmpdir(), 'lexavault-0067-load', new Date().toISOString().replace(/[:.]/g, '-'));
mkdirSync(join(run, 'storage'), { recursive: true });
const password = randomUUID().replaceAll('-', '');
const headers = {
  'X-Tenant-Id': '30216241-b724-5a3a-aef3-3034fd546d17',
  'X-Actor-Id': '00000000-0000-0000-0000-000000000099',
  'X-Actor-Roles': mixMode ? 'DOCUMENT_PROCESSOR,BUSINESS_ADMIN,TENANT_IT_ADMIN' : 'DOCUMENT_PROCESSOR,TENANT_IT_ADMIN',
};
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sql = (q) => execFileSync('docker', ['exec', container, 'psql', '-U', 'securedoc', '-d', 'securedoc', '-tA', '-c', q], { encoding: 'utf8' }).trim();

/* ---------- the mock AI server ---------- */
let working = 0;
let mockMost = 0;
const waiting = [];
// Task 0139: the OpenAI-compatible chat format (POST /v1/chat/completions; GET /v1/models lists the model).
// In the mix mode the stand-in finds nothing: the mix's values are its own, and only the rules and OCR find them.
const answer = mixMode ? JSON.stringify({ choices: [{ message: { role: 'assistant', content: JSON.stringify({ findings: [] }) }, finish_reason: 'stop' }],
  usage: { prompt_tokens: 100, completion_tokens: 5 } }) : JSON.stringify({ choices: [{ message: { role: 'assistant', content: JSON.stringify({ findings: [
  { pageNumber: 1, entityType: 'SSN', matchedText: '412-55-7531', contextText: '', confidence: 0.97 },
  { pageNumber: 1, entityType: 'CREDIT_CARD_NUMBER', matchedText: '4000 0566 5566 5556', contextText: '', confidence: 0.97 },
  { pageNumber: 1, entityType: 'DATE_OF_BIRTH', matchedText: '03/14/1962', contextText: '', confidence: 0.97 }] }) },
  finish_reason: 'stop' }], usage: { prompt_tokens: 100, completion_tokens: 50 } });
function work(reply) {
  working++;
  setTimeout(() => {
    reply();
    working--;
    if (waiting.length) work(waiting.shift());
  }, MOCK_MS * (0.85 + 0.3 * Math.random()));
}
const mock = createServer((req, res) => {
  req.resume().on('end', () => {
    const send = (body) => res.writeHead(200, { 'Content-Type': 'application/json' }).end(body);
    if (req.url !== '/v1/chat/completions') return send(JSON.stringify({ object: 'list', data: [{ id: model, object: 'model' }] }));
    if (working < MOCK_AT_ONCE) work(() => send(answer));
    else waiting.push(() => send(answer));
    mockMost = Math.max(mockMost, working + waiting.length);
  });
});

/* ---------- memory: the app and every Tesseract process on this machine (an upper bound) ---------- */
let memoryMost = { app: 0, ocr: 0, both: 0, ocrProcesses: 0, ocrEach: 0 };
function watchMemory(pid) {
  const script = `while ($true) { $a=(Get-Process -Id ${pid} -ErrorAction SilentlyContinue).WorkingSet64; $t=@(Get-Process tesseract -ErrorAction SilentlyContinue); $s=($t | Measure-Object WorkingSet64 -Sum).Sum; "$([int64]$a) $([int64]$s) $($t.Count)"; Start-Sleep -Milliseconds 1000 }`;
  const child = spawn('powershell.exe', ['-NoProfile', '-Command', script]);
  child.stdout.on('data', (chunk) => {
    for (const line of chunk.toString().split(/\r?\n/).filter(Boolean)) {
      const [app, ocr, n] = line.split(' ').map(Number);
      if (!(app > 0)) continue;
      const mb = (b) => Math.round(b / 1048576);
      memoryMost = {
        app: Math.max(memoryMost.app, mb(app)), ocr: Math.max(memoryMost.ocr, mb(ocr)), both: Math.max(memoryMost.both, mb(app + ocr)),
        ocrProcesses: Math.max(memoryMost.ocrProcesses, n), ocrEach: n ? Math.max(memoryMost.ocrEach, mb(ocr / n)) : memoryMost.ocrEach,
      };
    }
  });
  return child;
}

async function api(method, path, body) {
  const form = body instanceof FormData;
  const res = await fetch(base + path, {
    method, headers: { ...headers, ...(body && !form ? { 'Content-Type': 'application/json' } : {}) },
    body: body ? (form ? body : JSON.stringify(body)) : undefined,
  });
  if (!res.ok) throw new Error(`${method} ${path.replace(/[0-9a-f-]{36}/, '{id}')}: HTTP ${res.status}`);
  return res.json();
}

/** The mix's marks (install-ops 3.4) that L1 can give. Counts and kinds only on the screen; values stay in the run folder. */
async function checkMix({ cases, statuses, cp, reviewed, connectionsMost }) {
  const count = (status) => Number(statuses.find((x) => x.startsWith(`${status} `))?.split(' ')[1] ?? 0);
  const settled = ['COMPLETED', 'PENDING_REVIEW', 'REJECTED'].reduce((n, st) => n + count(st), 0);
  const exportRoot = join(run, 'export');
  const dirs = (d) => (existsSync(d) ? readdirSync(d, { withFileTypes: true }).filter((e) => e.isDirectory()).map((e) => join(d, e.name)) : []);
  const pdfsUnder = (d) => (existsSync(d) ? readdirSync(d, { recursive: true }).map(String).filter((f) => f.endsWith('.pdf')).map((f) => join(d, f)) : []);
  const delivered = {}; let twice = 0;
  for (const tenant of dirs(exportRoot)) for (const pkg of dirs(tenant)) {
    const cycles = dirs(pkg).filter((c) => /cycle-\d+$/.test(c));
    if (cycles.length > 1) twice++;
    delivered[pkg.split(/[\\/]/).pop()] = cycles.flatMap(pdfsUnder);
  }
  const completed = sql("select id from document_packages where status = 'COMPLETED'").split('\n').filter(Boolean);
  const noFile = completed.filter((id) => !(delivered[id]?.length)).length;
  // Nothing leaked: every delivered file against its own answer list (values files in this run's folder only).
  const { lists } = JSON.parse(readFileSync(join(mixFolder, 'answer-lists.json'), 'utf8'));
  const checkDir = join(run, 'check'); mkdirSync(checkDir, { recursive: true });
  const jobs = [];
  for (const id of completed) {
    const m = caseOfMix[id];
    if (!m) continue;
    const values = join(checkDir, `values-${m.n}.tsv`);
    writeFileSync(values, lists[m.sha256].expected.map((e) => `${e.kind}\t${e.value}`).join('\n'));
    for (const f of delivered[id] ?? []) jobs.push(`mix-${m.n}\t${f}\t${join(mixFolder, 'mix', `mix-${String(m.n).padStart(3, '0')}.pdf`)}\t${values}`);
  }
  writeFileSync(join(checkDir, 'jobs.tsv'), jobs.join('\n'));
  console.log(`checking ${jobs.length} delivered files against their answer lists (text layer and OCR)...`);
  const leak = spawnSync('java', ['-cp', cp, join(root, 'test-tools', 'load-run', 'mix', 'CheckMix.java'), join(checkDir, 'jobs.tsv'), String(checkThreads)], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  writeFileSync(join(checkDir, 'result.txt'), leak.stdout ?? '');
  const tail = (leak.stdout ?? '').trim().split('\n').slice(-2);
  // A sample for the design chat's by-eye marks: delivered files beside their originals (values inside: never paste).
  const look = join(mixFolder, 'look'); mkdirSync(look, { recursive: true });
  const sample = completed.filter((id) => caseOfMix[id] && delivered[id]?.length).sort().filter((_, i, all) => i % Math.max(1, Math.floor(all.length / 10)) === 0).slice(0, 10);
  for (const id of sample) {
    const m = caseOfMix[id];
    copyFileSync(delivered[id][0], join(look, `mix-${String(m.n).padStart(3, '0')}-delivered.pdf`));
    copyFileSync(join(mixFolder, 'mix', `mix-${String(m.n).padStart(3, '0')}.pdf`), join(look, `mix-${String(m.n).padStart(3, '0')}-original.pdf`));
  }
  // No LV-SYS code in the app's log; the database's connections below the pool; clean after.
  const log = readFileSync(join(run, 'app.log'), 'utf8');
  const sysCodes = [...new Set(log.match(/LV-SYS-\d{3}/g) ?? [])];
  const storage = join(run, 'storage');
  const work = existsSync(join(storage, '.work')) ? readdirSync(join(storage, '.work'), { recursive: true }).map(String).filter((f) => !existsSync(join(storage, '.work', f)) || !statSync(join(storage, '.work', f)).isDirectory()) : [];
  const keysStored = new Set(sql('select storage_key from stored_files').split('\n').filter(Boolean).map((k) => k.replaceAll('\\', '/')));
  const filesStored = readdirSync(storage, { recursive: true }).map((f) => String(f).replaceAll('\\', '/')).filter((f) => !f.startsWith('.work') && statSync(join(storage, f)).isFile());
  const noRecord = filesStored.filter((f) => !keysStored.has(f)).length;
  return [
    ['nothing lost: every case exported, in review or refused', settled === cases && noFile === 0,
      `${count('COMPLETED')} exported, ${count('PENDING_REVIEW')} in review, ${count('REJECTED')} refused, of ${cases}; ${noFile} exported cases without a file; review: ${reviewed.confirmed} values confirmed in ${reviewed.rounds} round(s), ${reviewed.refused} not taken`],
    ['nothing exported twice', twice === 0, `${twice} cases with two export cycles`],
    ['nothing leaked (text layer and OCR, against the answer lists)', leak.status === 0 && /ALL CLEAN/.test(tail.join(' ')), `${tail.join('; ')}; sample of ${sample.length} in ${look}`],
    ['database connections below the pool', connectionsMost > 0 && connectionsMost < 40, `most ${connectionsMost} of 40`],
    ['no LV-SYS code in the app\'s log', sysCodes.length === 0, sysCodes.join(', ') || 'none'],
    ['clean after: work folder empty, no stored file without a record', work.length === 0 && noRecord === 0, `${work.length} in the work folder, ${noRecord} stored files without a record`],
  ];
}
const caseOfMix = {};

let app; let memory; let started = false; let failed = 1;
try {
  if (execFileSync('docker', ['ps', '-aq', '--filter', `name=^/${container}$`], { encoding: 'utf8' }).trim()) throw new Error(`${container} exists already`);
  execFileSync('docker', ['run', '-d', '--name', container, '-e', 'POSTGRES_DB=securedoc', '-e', 'POSTGRES_USER=securedoc',
    '-e', `POSTGRES_PASSWORD=${password}`, '-p', `127.0.0.1:${dbPort}:5432`, 'postgres:16-alpine'], { stdio: 'ignore' });
  started = true;
  for (let i = 0; i < 60 && spawnSync('docker', ['exec', container, 'pg_isready', '-U', 'securedoc'], { stdio: 'ignore' }).status !== 0; i++) await sleep(1000);
  await sleep(3000);
  const url = `jdbc:postgresql://localhost:${dbPort}/securedoc`;
  const init = spawnSync('powershell.exe', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command',
    `. '${join(root, 'scripts', 'lib', 'LexaVaultTools.ps1')}'; Initialize-LexaVaultDatabase -Jar '${jar}' -DbUrl '${url}' -DbUser 'securedoc' -DbPassword $env:LOAD_DB_PASSWORD -StateDir '${join(run, 'install')}'`],
    { env: { ...process.env, LOAD_DB_PASSWORD: password }, encoding: 'utf8' });
  if (init.status !== 0) throw new Error('the install steps failed');

  const m2 = join(process.env.USERPROFILE, '.m2', 'repository');
  const logging = join(m2, 'commons-logging', 'commons-logging');
  const version = readdirSync(logging).find((v) => /^\d/.test(v) && readdirSync(join(logging, v)).some((f) => f.endsWith('.jar')));
  const cp = [...['pdfbox', 'fontbox', 'pdfbox-io'].map((a) => join(m2, 'org', 'apache', 'pdfbox', a, PDFBOX, `${a}-${PDFBOX}.jar`)),
    join(logging, version, `commons-logging-${version}.jar`)].join(';');
  const pdf = {};
  for (const kind of ['typed', 'scanned']) {
    const file = join(run, `${kind}.pdf`);
    execFileSync('java', ['-cp', cp, join(root, 'test-tools', 'two-servers', 'MakeCasePdf.java'), file, kind, '1']);
    pdf[kind] = readFileSync(file);
  }

  await new Promise((r) => mock.listen(aiPort, '127.0.0.1', r));
  app = spawn('java', [`-Xmx${heap}`, '-jar', jar, '--spring.profiles.active=local', `--securedoc.storage.local.root-path=${join(run, 'storage')}`, `--platform.erase-log.location=${join(run, 'erase-log')}`], {
    cwd: run, stdio: ['ignore', openSync(join(run, 'app.log'), 'w'), openSync(join(run, 'app.err'), 'w')],
    env: { ...process.env, SPRING_DATASOURCE_URL: url, SPRING_DATASOURCE_USERNAME: 'securedoc', SPRING_DATASOURCE_PASSWORD: password,
      SERVER_PORT: String(appPort), SECUREDOC_NODE_ID: 'node-load', SECUREDOC_AI_PROVIDER: 'openai-compatible',
      SECUREDOC_AI_BASE_URL: `http://localhost:${aiPort}`, SECUREDOC_AI_VISION_BASE_URL: `http://localhost:${aiPort}`,
      SECUREDOC_AI_MODEL: model, SECUREDOC_AI_WARMUP_ENABLED: 'false', SECUREDOC_READING_ENGINE: 'STANDARD', // no reading service here
      SECUREDOC_AI_REQUESTS_AT_ONCE: '',
      SECUREDOC_AI_LEARN_UP_EVERY_MS: '8000', SECUREDOC_WATCHED_FOLDER_ENABLED: 'false',
      SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'false', SECUREDOC_PROCESSING_PIPELINE_MODE: 'staged',
      SECUREDOC_PROCESSING_EXPORT_MODE: 'job', SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: join(run, 'export'),
      SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH: join(run, 'telemetry.jsonl') },
  });
  let up = false;
  for (let i = 0; i < 90 && !up; i++) {
    await sleep(2000);
    if (app.exitCode !== null) throw new Error('the app stopped while starting');
    try { up = (await (await fetch(`${base}/actuator/health`)).json()).status === 'UP'; } catch { /* not yet */ }
  }
  if (!up) throw new Error('the app did not start');
  memory = watchMemory(app.pid);

  const cases = Math.ceil(documents / PER_CASE);
  const suffix = String(Math.floor(100000 + Math.random() * 900000));
  const begin = Date.now();
  let next = 0;
  let sent = 0;
  let sendingDone = false;
  const errors = [];
  const caseOf = {}; // package id -> mix document
  const mixFile = (n) => join(mixFolder, 'mix', `mix-${String(n).padStart(3, '0')}.pdf`);
  const upload = async (packageId, form) => {
    for (let tries = 0; ; tries++) {
      try { return await api('POST', `/api/v1/packages/${packageId}/documents`, form()); } catch (e) {
        // A server that started a moment ago stores no document for a few seconds (LV-SYS-016, 503): a sender tries again.
        if (!/HTTP 503/.test(e.message) || tries >= 20) throw e;
        await sleep(3000);
      }
    }
  };
  const send = async (n, priority) => {
    const { packageId } = await api('POST', '/api/v1/packages', { packageType: 'MANUAL_UPLOAD', metadata: { source: 'load-run' }, priority,
      businessIdentifiers: { contract_number: `88${String(n).padStart(4, '0')}${suffix}`, member_number: `9${String(n).padStart(4, '0')}${suffix}`, service_entity: '001' } });
    if (mixMode) {
      caseOf[packageId] = mix[n]; caseOfMix[packageId] = mix[n];
      const bytes = readFileSync(mixFile(mix[n].n));
      await upload(packageId, () => { const f = new FormData(); f.append('file', new Blob([bytes], { type: 'application/pdf' }), `mix-${mix[n].n}.pdf`); return f; });
      sent++;
    }
    for (let d = 0; d < (mixMode ? 0 : PER_CASE); d++) {
      const form = new FormData();
      const kind = d % 2 ? 'scanned' : 'typed';
      form.append('file', new Blob([pdf[kind]], { type: 'application/pdf' }), `${kind}-${d}.pdf`);
      await api('POST', `/api/v1/packages/${packageId}/documents`, form);
      sent++;
    }
    await api('POST', `/api/v1/packages/${packageId}/submit`);
    return packageId;
  };
  const senders = Array.from({ length: 4 }, async () => {
    while (next < cases) {
      const n = next++;
      try {
        await send(n);
      } catch (e) {
        errors.push(e.message);
      }
    }
  });
  const urgent = { ids: [] };
  Promise.all(senders).then(async () => {
    if (priorityMode) {
      const done = () => Number(sql("select count(*) from document_packages where status = 'COMPLETED'"));
      urgent.waitingBefore = cases - done();
      urgent.ids.push(await send(cases, 'URGENT'));
      for (let i = 1; i <= 30; i++) urgent.ids.push(await send(cases + i, 'URGENT'));
      // Each finished case, in the order it was exported (the export job's last change).
    }
    sendingDone = true;
  }).catch((e) => { errors.push(e.message); sendingDone = true; });

  const most = {};
  const samples = [];
  const etas = [];
  let highest = {};
  let aiMost = 0;
  let quiet = 0;
  let exportedAt = null;
  let connectionsMost = 0;
  const drain = async () => {
  quiet = 0;
  while (Date.now() - begin < 3 * 3600_000 && quiet < 12) {
    await sleep(2000);
    let state;
    try { state = await api('GET', '/api/v1/platform-admin/capacity'); } catch (e) { errors.push(e.message); continue; }
    for (const s of state.stages) {
      most[s.stage] = Math.max(most[s.stage] ?? 0, s.current);
      highest[s.stage] = s.highest;
    }
    const ai = state.aiServers[0]?.requestsAtOnce ?? 0;
    aiMost = Math.max(aiMost, ai);
    samples.push({ s: Math.round((Date.now() - begin) / 1000), queue: state.queueLength, ai, slowdown: state.intakeSlowdown,
      workers: Object.fromEntries(state.stages.map((s) => [s.stage, s.current])) });
    if (sendingDone) {
      const q = await api('GET', '/api/v1/platform-admin/queue').catch((e) => { errors.push(e.message); return null; });
      if (q) etas.push({ at: Date.now(), eta: q.etaSeconds ?? null, left: q.stages.map((s) => `${s.stage} ${s.waiting + s.running}+${s.toCome} ${s.etaSeconds ?? '?'}`).join(', ') });
    }
    if (samples.length % 5 === 0) {
      try { connectionsMost = Math.max(connectionsMost, Number(sql("select count(*) from pg_stat_activity where datname = 'securedoc' and application_name <> 'psql'"))); } catch { /* next time */ }
    }
    if (samples.length % 15 === 0) console.log(JSON.stringify(samples.at(-1)), `sent ${sent}`, JSON.stringify(memoryMost));
    if (sendingDone && state.queueLength === 0 && state.stages.every((s) => s.busy === 0)) {
      exportedAt ??= Date.now();
      quiet++;
    } else {
      quiet = 0;
      exportedAt = null;
    }
  }
  };
  await drain();
  // The mix: a case held in Review has its value items confirmed as a reviewer would; a page to check stays for a person.
  const reviewed = { rounds: 0, confirmed: 0, refused: 0 };
  for (let round = 0; mixMode && round < 3; round++) {
    const held = sql("select id from document_packages where status = 'PENDING_REVIEW'").split('\n').filter(Boolean);
    let confirmedNow = 0;
    for (const packageId of held) {
      const items = (await api('GET', `/api/v1/review-items?packageId=${packageId}&limit=500`).catch(() => ({ items: [] }))).items ?? [];
      for (const i of items.filter((x) => x.entityType !== 'UNREAD_PAGE')) {
        try { await api('POST', `/api/v1/review-items/${i.findingId}/confirm`, { reason: 'load run: redact' }); confirmedNow++; } catch { reviewed.refused++; }
      }
    }
    if (!confirmedNow) break;
    reviewed.rounds++; reviewed.confirmed += confirmedNow;
    await drain();
  }
  const last = samples.at(-1);
  const order = priorityMode ? sql("select package_id from pipeline_jobs where stage = 'EXPORT' and status = 'DONE' order by updated_at").split('\n') : [];
  const places = urgent.ids.map((id) => order.indexOf(id) + 1).sort((a, b) => a - b);
  const statuses = sql("select status || ' ' || count(*) from document_packages group by status").split('\n');
  const doubles = sql('select count(*) from (select 1 from pipeline_jobs where stage in (\'TEXT\', \'FIND\', \'REDACT\') group by document_id, stage, page_from having count(*) > 1) x');
  // The database says when the last job ended; its clock and this machine's are the same clock.
  const ended = Number(sql("select extract(epoch from max(updated_at)) from pipeline_jobs where status = 'DONE'")) * 1000;
  const draining = etas.filter((e) => e.at < ended);
  const drainStart = draining[0]?.at ?? ended;
  const etaAt = (part) => {
    const e = draining.find((x) => x.at >= drainStart + (ended - drainStart) * part);
    if (!e || e.eta === null) return { part, ok: false, text: 'no ETA' };
    const real = (ended - e.at) / 1000;
    const off = (e.eta - real) / real;
    return { part, ok: Math.abs(off) <= 0.2, text: `said ${e.eta} s, was ${Math.round(real)} s (${off >= 0 ? '+' : ''}${Math.round(off * 100)}%)` };
  };
  const etaRows = [0, 0.1, 0.25, 0.5, 0.75].map(etaAt);
  for (const r of etaRows) console.log(`ETA at ${r.part * 100}% of the drain: ${r.text}`);
  const mixChecks = mixMode ? await checkMix({ cases, statuses, cp, reviewed, connectionsMost }) : [];
  const checks = [
    ...mixChecks,
    ...(priorityMode ? [] : [['the ETA is within 20% at a quarter and at half of the drain', etaRows[2].ok && etaRows[3].ok, `${etaRows[2].text}; ${etaRows[3].text}`]]),
    ['no request failed', errors.length === 0, errors.slice(0, 3).join('; ') || 'none'],
    ...(mixMode ? [] : [['every case exported', statuses.length === 1 && statuses[0] === `COMPLETED ${cases + urgent.ids.length}`, statuses.join(', ')]]),
    ['no job twice', doubles === '0', doubles],
    ...(priorityMode ? [
      ['Normal cases still waited when the Urgent ones came', urgent.waitingBefore > 300, `${urgent.waitingBefore} of ${cases}`],
      ['the Urgent cases finished ahead of the Normal ones still waiting', places[0] > 0 && order.indexOf(urgent.ids[0]) + 1 < cases - urgent.waitingBefore / 2 && places.at(-1) < cases,
        `first Urgent case at place ${order.indexOf(urgent.ids[0]) + 1}, the 31 at ${places[0]} to ${places.at(-1)} of ${order.length}; ${cases - urgent.waitingBefore} were done before`],
      ['Normal cases finished among the Urgent ones', places.at(-1) - places[0] + 1 > places.length, `${places.at(-1) - places[0] + 1 - places.length} Normal cases between the first and the last Urgent one`],
    ] : []),
    ['Text workers rose to their highest', priorityMode || most.TEXT === highest.TEXT, `${most.TEXT} of ${highest.TEXT}`],
    ['every stage came back to its lowest', Object.values(last.workers).every((n) => n === 1), JSON.stringify(last.workers)],
    ['the learned AI limit stayed within one of what the AI server takes', aiMost <= MOCK_AT_ONCE + 1 && (priorityMode || aiMost > 1), `most ${aiMost}, at the end ${last.ai}, AI server takes ${MOCK_AT_ONCE}`],
    ['memory stayed under the limit', memoryMost.both > 0 && memoryMost.both < memoryLimitMb, `${memoryMost.both} MB of ${memoryLimitMb} MB`],
  ];
  for (const [name, ok, detail] of checks) console.log(ok ? 'PASS' : 'FAIL', name, '-', detail);
  const summary = { documents, cases, seconds: Math.round(((exportedAt ?? Date.now()) - begin) / 1000), most, highest, aiMost, mockMost, memoryMost, checks };
  writeFileSync(join(run, 'summary.json'), JSON.stringify({ ...summary, samples, etas, etaRows, ended }, null, 1));
  console.log(JSON.stringify(summary));
  console.log('Run folder:', run);
  failed = checks.filter((c) => !c[1]).length;
} catch (e) {
  console.error('STOPPED:', e.message, '- run folder', run);
} finally {
  memory?.kill();
  if (app && app.exitCode === null) app.kill('SIGKILL');
  mock.close();
  mock.closeAllConnections();
  if (started) spawnSync('docker', ['rm', '-f', '-v', container], { stdio: 'ignore' });
}
process.exit(failed ? 1 : 0);
