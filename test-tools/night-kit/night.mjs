#!/usr/bin/env node
// Task 0299: one rehearsal night, start to morning report.
//   node test-tools/night-kit/night.mjs --set <set folder> --night <name> [--limit N] [--wave 50] [--every 120]
//        [--coordination on|off] [--stops 0] [--stop-every-min 3] [--ai mock|real] [--jar <app jar>] [--keep]
// Starts a THROWAWAY database container (lv-night-<name>-pg, removed at the end unless --keep), the built app
// (local profile, watched folder, local delivery) and, with --ai mock (the default), a stand-in AI server that finds
// nothing (no GPU). With --ai real the AI link and models come from test-tools/lib/ai-settings.mjs and the GPU or CPU
// use is sampled. The drops are dripped in waves by drop.mjs (its own process, so it goes on while the app is down).
// --stops N hard-stops the app N times while cases are mid-pipeline (as a power cut) and starts it again.
// Then it waits until nothing moves, reconciles and writes the morning report into the run folder.
// Never touches the protected containers or the owner's folders. Counts and codes only, never a value.
import { spawn, spawnSync, execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { createServer } from 'node:http';
import { existsSync, mkdirSync, openSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { aiSettings, requireSetting } from '../lib/ai-settings.mjs';
import { reconcile } from './buckets.mjs';
import { PROTECTED, readDatabase, readFolders, printSummary } from './reconcile.mjs';
import { render, readGuide, stageTimes, hardware, GUIDE } from './morning-report.mjs';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '..', '..');
const ENTITY = '30216241-b724-5a3a-aef3-3034fd546d17';

export function parseArgs(argv) {
  const a = { wave: '50', every: '120', coordination: 'on', stops: '0', 'stop-every-min': '3', ai: 'mock', keep: false };
  for (let i = 0; i < argv.length; i++) {
    const k = argv[i].replace(/^--/, '');
    if (k === 'keep') { a.keep = true; continue; }
    a[k] = argv[++i];
  }
  for (const k of ['set', 'night']) if (!a[k]) throw new Error(`--${k} is required`);
  if (!/^[a-z0-9-]{1,30}$/.test(a.night)) throw new Error('--night: small letters, digits and dashes only');
  if (!['on', 'off'].includes(a.coordination)) throw new Error('--coordination must be on or off');
  if (!['mock', 'real'].includes(a.ai)) throw new Error('--ai must be mock or real');
  a.plan = stopPlan(a);
  a.container = `lv-night-${a.night}-pg`;
  if (PROTECTED.includes(a.container)) throw new Error('refused');
  return a;
}

/** Task 0301: the stages a stop may wait for; PICKUP waits for a drop in _processing. */
export const STOP_STAGES = ['TEXT', 'FIND', 'REDACT', 'EXPORT', 'PICKUP'];

/**
 * Task 0301: the hard stops of a night. `--stops n` (every `--stop-every-min`, whatever runs then), or `--stop-at`
 * with a comma list of stages (one stop each, in that order), or `--stop-at <STAGE> --same-job n` (n stops while the
 * same job of that stage runs again, so finding F2 happens on purpose).
 */
export function stopPlan(a) {
  const sameJob = a['same-job'] === undefined ? 0 : Number(a['same-job']);
  if (!Number.isInteger(sameJob) || sameJob < 0 || sameJob > 5) throw new Error('--same-job: 1 to 5');
  if (a['stop-at'] === undefined) {
    if (sameJob) throw new Error('--same-job needs --stop-at with one stage');
    return { kind: 'timed', stops: Number(a.stops) };
  }
  if (Number(a.stops) !== 0) throw new Error('--stops and --stop-at: one or the other');
  const stages = String(a['stop-at']).split(',').map((x) => x.trim().toUpperCase());
  for (const st of stages) if (!STOP_STAGES.includes(st)) throw new Error(`--stop-at: one of ${STOP_STAGES.join(', ')}`);
  if (sameJob) {
    if (stages.length !== 1 || stages[0] === 'PICKUP' || stages[0] === 'EXPORT') throw new Error('--same-job: one stage of TEXT, FIND or REDACT');
    return { kind: 'same-job', stage: stages[0], stops: sameJob };
  }
  return { kind: 'stages', stages };
}

/** The app's settings for a night. Coordination on is the installed setting; off is owner-run's (finding F1). */
export function appEnv({ password, dbPort, appPort, run, coordination, ai }) {
  return {
    SPRING_DATASOURCE_URL: `jdbc:postgresql://localhost:${dbPort}/securedoc`, SPRING_DATASOURCE_USERNAME: 'securedoc',
    SPRING_DATASOURCE_PASSWORD: password, SERVER_PORT: String(appPort), SECUREDOC_NODE_ID: 'node-night',
    SECUREDOC_AI_PROVIDER: 'openai-compatible', SECUREDOC_AI_BASE_URL: ai.baseUrl, SECUREDOC_AI_VISION_BASE_URL: ai.visionBaseUrl ?? ai.baseUrl,
    SECUREDOC_AI_MODEL: ai.model, ...(ai.visionModel ? { SECUREDOC_AI_VISION_MODEL: ai.visionModel } : {}),
    ...(ai.apiKey ? { SECUREDOC_AI_API_KEY: ai.apiKey } : {}), SECUREDOC_AI_WARMUP_ENABLED: 'false',
    SECUREDOC_WATCHED_FOLDER_ENABLED: 'true', SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'true',
    SECUREDOC_WATCHED_FOLDER_SCAN_INTERVAL_MS: '10000', SECUREDOC_WATCHED_FOLDER_ROOT_PATH: join(run, 'watched'),
    SECUREDOC_PROCESSING_PIPELINE_MODE: 'staged', SECUREDOC_PROCESSING_EXPORT_MODE: 'job',
    SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: join(run, 'export'), SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH: join(run, 'telemetry.jsonl'),
    COORDINATION: coordination,
  };
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/**
 * Ends a process at once, with no shutdown (a hard stop). Windows: taskkill with its children. Elsewhere (a Linux GPU box
 * such as Lambda, which has no taskkill: mig1 night 9 Dec, the app kept running): SIGKILL. Says how it did it.
 */
/** Task 0301: the app's PIPELINE_JOB_CLAIM_EXPIRED / EXPORT_JOB_CLAIM_EXPIRED lines, from "job=" on (ids and codes only). */
export function claimExpiredLines(logText) {
  const out = [];
  for (const line of logText.split('\n')) {
    const m = /\b((?:PIPELINE|EXPORT)_JOB_CLAIM_EXPIRED) (job=[^"\\]*)/.exec(line);
    if (m) out.push(`${m[1]} ${m[2].trim()}`);
  }
  return out;
}

/** Task 0301: a job read as "<status> <claim_token>" is claimed again since a stop made at claim token `before`. */
export function isClaimedAgain(statusAndToken, before) {
  const [status, token] = String(statusAndToken).trim().split(' ');
  return status === 'RUNNING' && Number(token) > Number(before);
}

/**
 * Task 0301: the job to stop next. The same job once it is claimed again; if it is no longer RUNNING under its old claim
 * (it finished as the app was stopped), another job of the stage that was claimed again after a stop (`reclaimed()`).
 */
export function nextTarget(statusAndToken, before, reclaimed, job) {
  if (isClaimedAgain(statusAndToken, before)) return job;
  if (String(statusAndToken).trim().startsWith('RUNNING ')) return null;
  return reclaimed() || null;
}

export function killNow(child, platform = process.platform, run = spawnSync) {
  if (!child?.pid || child.exitCode !== null || child.signalCode !== null) return 'not running';
  if (platform === 'win32') {
    run('taskkill', ['/PID', String(child.pid), '/T', '/F'], { stdio: 'ignore' });
    return 'taskkill';
  }
  child.kill('SIGKILL');
  return 'SIGKILL';
}

/** A hard stop that waits until the process is gone, so its port is free before the next start. */
export async function stopAndWait(child, { platform = process.platform, run = spawnSync, waitMs = 30000 } = {}) {
  if (!child?.pid || child.exitCode !== null || child.signalCode !== null) return;
  const gone = new Promise((done) => child.once('exit', done));
  killNow(child, platform, run);
  await Promise.race([gone, sleep(waitMs)]);
  if (child.exitCode === null && child.signalCode === null) throw new Error(`the app (pid ${child.pid}) did not stop`);
}

async function main() {
  const a = parseArgs(process.argv.slice(2));
  const set = resolve(a.set);
  const jar = resolve(a.jar ?? join(root, 'backend', 'securedoc-api', 'target', 'securedoc-api-0.1.0-SNAPSHOT.jar'));
  if (!existsSync(jar)) throw new Error(`no built app at ${jar} (build it, or pass --jar)`);
  const run = join(tmpdir(), 'lexavault-night', a.night);
  if (existsSync(run)) throw new Error(`${run} exists: a night name is used once`);
  for (const d of ['watched', 'export', 'tmp', 'db']) mkdirSync(join(run, d), { recursive: true });
  const dbPort = 55499; const appPort = 18299; const base = `http://localhost:${appPort}`;
  const say = (line) => { const l = `${new Date().toISOString().slice(11, 19)}Z ${line}`; console.log(l); writeFileSync(join(run, 'night.log'), `${l}\n`, { flag: 'a' }); };
  const exists = execFileSync('docker', ['ps', '-a', '--filter', `name=^/${a.container}$`, '--format', '{{.State}}'], { encoding: 'utf8' }).trim();
  if (exists) throw new Error(`${a.container} already exists: a night's database is made new`);

  // The stand-in AI: finds nothing, answers in a second. (With --ai real: the settings file or environment.)
  let mock = null; let ai;
  if (a.ai === 'mock') {
    mock = createServer((req, res) => req.resume().on('end', () => {
      const body = req.url === '/v1/chat/completions'
        ? { choices: [{ message: { role: 'assistant', content: JSON.stringify({ findings: [] }) }, finish_reason: 'stop' }], usage: { prompt_tokens: 1, completion_tokens: 1 } }
        : { object: 'list', data: [{ id: 'stand-in', object: 'model' }] };
      setTimeout(() => res.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify(body)), 1000);
    })).listen(18298);
    ai = { baseUrl: 'http://localhost:18298', model: 'stand-in' };
  } else {
    ai = aiSettings();
    requireSetting(ai.model, 'the text model', '--text-model');
  }

  const password = randomUUID().replaceAll('-', '');
  writeFileSync(join(run, 'db', 'password'), password);
  const sql = (q) => execFileSync('docker', ['exec', a.container, 'psql', '-U', 'securedoc', '-d', 'securedoc', '-tA', '-c', q], { encoding: 'utf8' }).trim();
  let app = null; let dropper = null; let sampler = null;
  const stopApp = async () => { const running = app; app = null; await stopAndWait(running); };
  const cleanUp = () => {
    killNow(app); app = null;
    if (dropper?.exitCode === null) dropper.kill();
    if (sampler?.exitCode === null) sampler.kill();
    mock?.close();
    if (!a.keep) spawnSync('docker', ['rm', '-f', a.container], { stdio: 'ignore' });
  };
  process.on('SIGINT', () => { cleanUp(); process.exit(130); });
  try {
    say(`night ${a.night}: set ${set}, coordination ${a.coordination}, stops ${a.stops}, AI ${a.ai}; run folder ${run}`);
    execFileSync('docker', ['run', '-d', '--name', a.container, '-e', 'POSTGRES_DB=securedoc', '-e', 'POSTGRES_USER=securedoc',
      '-e', 'POSTGRES_PASSWORD', '-p', `127.0.0.1:${dbPort}:5432`, 'postgres:16-alpine'], { stdio: 'ignore', env: { ...process.env, POSTGRES_PASSWORD: password } });
    for (let i = 0; i < 60 && spawnSync('docker', ['exec', a.container, 'pg_isready', '-U', 'securedoc'], { stdio: 'ignore' }).status !== 0; i++) await sleep(1000);
    await sleep(3000);
    // Windows PowerShell on the laptop; PowerShell 7 (pwsh) on a Linux GPU box such as Lambda (0306 installs it).
    const init = spawnSync(process.platform === 'win32' ? 'powershell.exe' : 'pwsh', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command',
      `. '${join(root, 'scripts', 'lib', 'LexaVaultTools.ps1')}'; Initialize-LexaVaultDatabase -Jar '${jar}' -DbUrl 'jdbc:postgresql://localhost:${dbPort}/securedoc' -DbUser 'securedoc' -DbPassword $env:NIGHT_DB_PASSWORD -StateDir '${join(run, 'install')}'`],
    { env: { ...process.env, NIGHT_DB_PASSWORD: password }, encoding: 'utf8' });
    writeFileSync(join(run, 'install.log'), `${init.stdout}\n${init.stderr}`);
    if (init.status !== 0) throw new Error(`the install steps failed (${join(run, 'install.log')})`);

    const { COORDINATION, ...env } = appEnv({ password, dbPort, appPort, run, coordination: a.coordination, ai });
    const startApp = async () => {
      app = spawn('java', [`-Djava.io.tmpdir=${join(run, 'tmp')}`, '-jar', jar, '--spring.profiles.active=local',
        `--securedoc.storage.local.root-path=${join(run, 'storage')}`, `--platform.erase-log.location=${join(run, 'erase-log')}`,
        `--securedoc.platform-admin.watched-folder-tenant-id=${ENTITY}`,
        `--securedoc.platform-admin.watched-folder-coordination-enabled=${COORDINATION === 'on'}`], {
        cwd: run, stdio: ['ignore', openSync(join(run, 'app.log'), 'a'), openSync(join(run, 'app.err'), 'a')], env: { ...process.env, ...env } });
      for (let i = 0; i < 120; i++) {
        await sleep(2000);
        if (app.exitCode !== null) throw new Error('the app stopped while starting (app.log in the run folder)');
        // Healthy only counts while this start's own process still runs: on the 9 Dec Lambda night the old app answered
        // while the new one had failed on the port.
        try { if ((await fetch(`${base}/actuator/health`)).ok && app.exitCode === null) return; } catch { /* not yet */ }
      }
      throw new Error('the app did not start in 4 minutes');
    };
    await startApp();
    say('app started');
    if (a.ai === 'real') {
      sampler = spawn(process.execPath, [join(here, 'hw-sample.mjs'), '--ai', ai.baseUrl.replace(/\/v1\/?$/, ''), '--out', join(run, 'hw.jsonl')], { stdio: 'ignore' });
    }
    dropper = spawn(process.execPath, [join(here, 'drop.mjs'), '--set', set, '--watched', join(run, 'watched'), '--night', a.night,
      '--wave', a.wave, '--every', a.every, ...(a.limit ? ['--limit', a.limit] : [])], { stdio: ['ignore', 'pipe', 'inherit'] });
    dropper.stdout.on('data', (b) => say(`drop: ${String(b).trim()}`));
    const dropsFile = join(run, `drops-${a.night}.json`);

    // Hard stops while cases are mid-pipeline: kill the app (no shutdown), start it again.
    const running = () => sql("select count(*) from pipeline_jobs where status = 'RUNNING'");
    const hardStop = async (label) => {
      say(`HARD STOP ${label}: ${running()} stage jobs running, ${readFolders(join(run, 'watched')).processing.length} drops in _processing`);
      await stopApp();
      await sleep(5000);
      await startApp();
      say(`started again after stop ${label}`);
    };
    const waitFor = async (test, ms, every = 2000) => {
      for (const end = Date.now() + ms; Date.now() < end; await sleep(every)) { const v = test(); if (v) return v; }
      return null;
    };
    const plan = a.plan;
    if (plan.kind === 'timed') {
      for (let s = 1; s <= plan.stops; s++) {
        await sleep(Number(a['stop-every-min']) * 60000);
        await waitFor(() => Number(running()) > 0, 300000);
        await hardStop(String(s));
      }
    } else if (plan.kind === 'stages') {
      for (const [i, stage] of plan.stages.entries()) {
        if (i > 0) await sleep(Number(a['stop-every-min']) * 60000);
        const hit = stage === 'PICKUP'
          ? await waitFor(() => readFolders(join(run, 'watched')).processing.length > 0, 600000, 200)
          : await waitFor(() => Number(sql(`select count(*) from pipeline_jobs where status = 'RUNNING' and stage = '${stage}'`)) > 0, 600000, 500);
        if (!hit) { say(`NO STOP ${i + 1}: nothing of ${stage} was running for 10 minutes`); continue; }
        await hardStop(`${i + 1} (${stage})`);
      }
    } else {
      // The newest claim: the job least likely to finish in the moment of the stop (F2 proof on the laptop: the oldest
      // one finished as the app was stopped, so it was never claimed again).
      let job = await waitFor(() => sql(`select id from pipeline_jobs where status = 'RUNNING' and stage = '${plan.stage}' order by claim_until desc limit 1`), 600000, 500);
      if (!job) say(`NO STOP: nothing of ${plan.stage} was running for 10 minutes`);
      let claim = 0;
      for (let s = 1; job && s <= plan.stops; s++) {
        if (s > 1) {
          // After a hard stop the job still reads RUNNING under the stopped process's claim until that claim runs out
          // (lease 2 min). Only a new claim (claim_token up, RUNNING again) means the restarted app runs it: stop then.
          // (0301 R2 on Lambda: waiting for RUNNING alone stopped three times in 24 s, before any new claim.)
          const again = await waitFor(() => nextTarget(sql(`select status || ' ' || claim_token from pipeline_jobs where id = '${job}'`), claim,
            () => sql(`select id from pipeline_jobs where status = 'RUNNING' and stage = '${plan.stage}' and claim_token > 1 order by claim_until desc limit 1`), job), 600000, 200);
          if (!again) { say(`job ${job} was not claimed again (status ${sql(`select status from pipeline_jobs where id = '${job}'`)}); stops end at ${s - 1}`); break; }
          if (again !== job) { say(`job ${job} finished without being claimed again; the stops go on with ${again}, also claimed again after a stop`); job = again; }
        }
        claim = Number(sql(`select claim_token from pipeline_jobs where id = '${job}'`));
        await hardStop(`${s} of ${plan.stops} (same ${plan.stage} job ${job}, claim ${claim})`);
      }
    }

    // Wait until nothing moves: every wave dropped, then no change in the database or the folders for 10 minutes,
    // or everything settled (no open job, no case still being processed, nothing left in the folders).
    while (dropper.exitCode === null) await sleep(5000);
    let last = ''; let since = Date.now();
    for (;;) {
      await sleep(15000);
      const now = sql(`select (select count(*) from pipeline_jobs where status in ('READY','RUNNING','WAITING_RETRY')) || ' '
        || (select count(*) from document_packages where status in ('CREATED','SUBMITTED','PROCESSING')) || ' '
        || coalesce((select max(updated_at)::text from pipeline_jobs), '')`);
      const f = readFolders(join(run, 'watched'));
      const state = `${now} ${f.processing.length} ${f.incoming.length}`;
      if (state !== last) { last = state; since = Date.now(); }
      if (/^0 0 /.test(now) && f.processing.length + f.incoming.length === 0) { say('settled'); break; }
      if (Date.now() - since > 10 * 60000) { say(`nothing moved for 10 minutes: ${state}`); break; }
    }

    const drops = JSON.parse(readFileSync(dropsFile, 'utf8'));
    const db = readDatabase(a.container, drops.drops.map((d) => d.reference));
    const r = { ...reconcile(drops.drops, db, readFolders(join(run, 'watched'))), timing: db.timing };
    writeFileSync(join(run, 'reconciled.json'), JSON.stringify(r, null, 2));
    printSummary(r, say);
    // Task 0301: the jobs whose claim ran out (a stop during them): attempts, claim expiries, status, code.
    const restarted = sql(`select id || ' ' || stage || ' ' || status || ' attempts=' || attempts || ' claimExpiries=' || claim_expiries
      || ' code=' || coalesce(last_lv_code, '-') from pipeline_jobs where claim_expiries > 0 order by stage`);
    writeFileSync(join(run, 'restarted-jobs.txt'), restarted ? `${restarted}\n` : '');
    say(`jobs whose claim ran out: ${restarted ? restarted.split('\n').length : 0} (restarted-jobs.txt)`);
    // Task 0301 (F2 fix): a claim that ran out with its server uses no attempt and no claim expiry, so the database no
    // longer shows it once the job has a result: the app's own lines do (job, stage, status, detail; ids and codes only).
    const expiredLines = claimExpiredLines(readFileSync(join(run, 'app.log'), 'utf8'));
    writeFileSync(join(run, 'claim-expired-lines.txt'), expiredLines.length ? `${expiredLines.join('\n')}\n` : '');
    say(`claims released (app log): ${expiredLines.length}, with their server: ${expiredLines.filter((l) => l.includes('WITH_SERVER')).length} (claim-expired-lines.txt)`);
    const report = render({ r, drops, stages: stageTimes(readFileSync(join(run, 'app.log'), 'utf8')),
      hw: existsSync(join(run, 'hw.jsonl')) ? hardware(readFileSync(join(run, 'hw.jsonl'), 'utf8').split('\n')) : (a.ai === 'mock' ? 'stand-in AI (no model)' : 'not sampled'),
      guide: readGuide(readFileSync(GUIDE, 'utf8')) });
    writeFileSync(join(run, 'morning-report.md'), report);
    say(`morning report: ${join(run, 'morning-report.md')}`);
    process.exitCode = r.ok ? 0 : 1;
  } finally {
    cleanUp();
  }
}

if (process.argv[1]?.endsWith('night.mjs')) main().catch((e) => { console.error(`STOPPED: ${e.message}`); process.exitCode = 2; });
