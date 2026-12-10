#!/usr/bin/env node
// Task 0333 (owner 10 Dec 10:15): the demo install. A copy of LexaVault on this machine that shares nothing with
// development or the owner's test install: its own folder, its own database container, its own ports. The reading
// service and the AI server are used as they are (read-only). Made-up documents only.
//
//   node demo/demo.mjs start      starts the database, the app and the screens (first start: install steps, set-up)
//   node demo/demo.mjs drop       puts the demo set's cases into the watched folder, one case every few seconds
//   node demo/demo.mjs status     what runs, and where
//   node demo/demo.mjs stop       stops the screens, the app and the database (the data stays)
//   node demo/demo.mjs reset --yes  stops and removes the demo's database and folders (next start is a new install)
//
// Never touches the protected containers (securedoc-postgres, sdv-*, lexa-keycloak*) or the owner's folders.
import { execFileSync, spawn, spawnSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { cpSync, existsSync, mkdirSync, openSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { aiSettings } from '../test-tools/lib/ai-settings.mjs';
import { setUpEntity } from './setup.mjs';

const repo = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const home = process.env.LEXAVAULT_DEMO_HOME || join(repo, 'demo-data');
const container = 'lexavault-demo-pg';
const PROTECTED = ['securedoc-postgres', 'sdv-postgres', 'sdv-vault', 'lexa-keycloak', 'lexa-keycloak-db'];
const ports = { db: 55480, app: 18480, screen: 15480 };
const jar = join(repo, 'backend', 'securedoc-api', 'target', 'securedoc-api-0.1.0-SNAPSHOT.jar');
const ui = join(repo, 'frontend', 'securedoc-ui');
const readingUrl = 'http://127.0.0.1:8765';
const dirs = {
  db: join(home, 'db'), logs: join(home, 'logs'), watched: join(home, 'watched'), export: join(home, 'export'),
  splits: join(home, 'splits'), storage: join(home, 'db', 'storage'), eraseLog: join(home, 'db', 'erase-log'),
  tmp: join(home, 'tmp'),
};
const passwordFile = join(dirs.db, 'password');
const stateFile = join(home, 'state.json');
const base = `http://localhost:${ports.app}`;

const say = (line) => console.log(line);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const state = () => (existsSync(stateFile) ? JSON.parse(readFileSync(stateFile, 'utf8')) : {});
const keep = (s) => { mkdirSync(home, { recursive: true }); writeFileSync(stateFile, JSON.stringify(s, null, 2)); };

if (PROTECTED.includes(container)) throw new Error('refused: a protected container');

function containerState() {
  const r = spawnSync('docker', ['inspect', '-f', '{{.State.Status}}', container], { encoding: 'utf8' });
  return r.status === 0 ? r.stdout.trim() : null;
}

function portBusy(port) {
  const r = spawnSync('powershell.exe', ['-NoProfile', '-Command',
    `if (Get-NetTCPConnection -State Listen -LocalPort ${port} -ErrorAction SilentlyContinue) { exit 1 } else { exit 0 }`]);
  return r.status === 1;
}

function alive(pid) {
  if (!pid) return false;
  const r = spawnSync('tasklist', ['/FI', `PID eq ${pid}`, '/NH'], { encoding: 'utf8' });
  return r.stdout.includes(String(pid));
}

function stopProcess(pid) {
  if (pid && alive(pid)) spawnSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore' });
}

async function until(what, check, seconds) {
  for (let i = 0; i < seconds; i++) {
    if (await check()) return;
    await sleep(1000);
  }
  throw new Error(`waited ${seconds} s for ${what}`);
}

/** The database: made once with a password of its own (kept in the demo's folder, never printed), then started. */
async function database() {
  const now = containerState();
  if (now) {
    if (!existsSync(passwordFile)) throw new Error(`${container} exists but its password is not in ${dirs.db}: run reset`);
    if (now !== 'running') execFileSync('docker', ['start', container], { stdio: 'ignore' });
    await ready();
    return { password: readFileSync(passwordFile, 'utf8').trim(), fresh: false };
  }
  if (portBusy(ports.db)) throw new Error(`port ${ports.db} is in use: the demo's database needs it`);
  rmSync(dirs.db, { recursive: true, force: true });
  mkdirSync(dirs.db, { recursive: true });
  const password = randomUUID().replaceAll('-', '');
  writeFileSync(passwordFile, password);
  execFileSync('docker', ['run', '-d', '--name', container, '--restart', 'no', '-e', 'POSTGRES_DB=securedoc',
    '-e', 'POSTGRES_USER=securedoc', '-e', 'POSTGRES_PASSWORD', '-p', `127.0.0.1:${ports.db}:5432`, 'postgres:16-alpine'],
  { stdio: 'ignore', env: { ...process.env, POSTGRES_PASSWORD: password } });
  await ready();
  return { password, fresh: true };
}

async function ready() {
  await until('the database', () => spawnSync('docker', ['exec', container, 'psql', '-h', '127.0.0.1', '-U', 'securedoc',
    '-d', 'securedoc', '-Atc', 'select 1'], { stdio: 'ignore' }).status === 0, 90);
}

/** The product's own install steps (schema, the app's database user), as an IT person runs them. */
function install(password) {
  const r = spawnSync('powershell.exe', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command',
    `. '${join(repo, 'scripts', 'lib', 'LexaVaultTools.ps1')}'; Initialize-LexaVaultDatabase -Jar '${jar}' `
    + `-DbUrl 'jdbc:postgresql://localhost:${ports.db}/securedoc' -DbUser 'securedoc' -DbPassword $env:DEMO_DB_PASSWORD `
    + `-StateDir '${join(home, 'install')}'`], { env: { ...process.env, DEMO_DB_PASSWORD: password }, encoding: 'utf8' });
  writeFileSync(join(dirs.logs, 'install.log'), `${r.stdout}\n${r.stderr}`);
  if (r.status !== 0) throw new Error(`the install steps failed (${join(dirs.logs, 'install.log')})`);
}

async function readingEngine() {
  try {
    const res = await fetch(`${readingUrl}/v1/health`, { signal: AbortSignal.timeout(3000) });
    if (res.ok) return 'PYTHON';
  } catch { /* not running */ }
  say(`The reading service on ${readingUrl} does not answer: the demo reads with the built-in reader.`);
  return 'STANDARD';
}

async function startApp(password) {
  const ai = aiSettings();
  if (!ai.model || !ai.visionModel) throw new Error(`name the AI models in ${ai.file} (securedoc.ai.model, securedoc.ai.vision.model)`);
  const reading = await readingEngine();
  const out = openSync(join(dirs.logs, 'app.log'), 'a');
  const err = openSync(join(dirs.logs, 'app.err'), 'a');
  const app = spawn('java', [`-Djava.io.tmpdir=${dirs.tmp}`, '-jar', jar, '--spring.profiles.active=local',
    `--securedoc.storage.local.root-path=${dirs.storage}`, `--platform.erase-log.location=${dirs.eraseLog}`], {
    cwd: home, detached: true, stdio: ['ignore', out, err],
    env: { ...process.env, SPRING_DATASOURCE_URL: `jdbc:postgresql://localhost:${ports.db}/securedoc`,
      SPRING_DATASOURCE_USERNAME: 'securedoc', SPRING_DATASOURCE_PASSWORD: password, SERVER_PORT: String(ports.app),
      SECUREDOC_NODE_ID: 'node-demo', SECUREDOC_AI_PROVIDER: 'openai-compatible', SECUREDOC_AI_BASE_URL: ai.baseUrl || 'http://localhost:11434',
      SECUREDOC_AI_VISION_BASE_URL: ai.visionBaseUrl || ai.baseUrl || 'http://localhost:11434', SECUREDOC_AI_MODEL: ai.model,
      SECUREDOC_AI_VISION_MODEL: ai.visionModel, ...(ai.apiKey ? { SECUREDOC_AI_API_KEY: ai.apiKey } : {}),
      SECUREDOC_AI_REASONING_EFFORT: ai.reasoningEffort, SECUREDOC_AI_WARMUP_ENABLED: 'true',
      SECUREDOC_WATCHED_FOLDER_ENABLED: 'true', SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED: 'true',
      SECUREDOC_WATCHED_FOLDER_SCAN_INTERVAL_MS: '3000', SECUREDOC_WATCHED_FOLDER_ROOT_PATH: dirs.watched,
      SECUREDOC_PROCESSING_PIPELINE_MODE: 'staged', SECUREDOC_PROCESSING_EXPORT_MODE: 'job',
      SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH: dirs.export, SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH: join(dirs.logs, 'telemetry.jsonl'),
      SECUREDOC_READING_ENGINE: reading, SECUREDOC_READING_PYTHON_URL: reading === 'PYTHON' ? readingUrl : '' },
  });
  app.unref();
  await until('the app to start (logs\\app.log)', async () => {
    if (!alive(app.pid)) throw new Error(`the app stopped while starting (${join(dirs.logs, 'app.log')})`);
    try { return (await fetch(`${base}/actuator/health`)).ok; } catch { return false; }
  }, 240);
  return app.pid;
}

/** The screens, built once, served by Vite's preview server with the demo's own port and API target. */
async function startScreens() {
  if (!existsSync(join(ui, 'dist', 'index.html'))) {
    say('Building the screens (first start only)...');
    const b = spawnSync('npm.cmd', ['run', 'build'], { cwd: ui, encoding: 'utf8', shell: true });
    writeFileSync(join(dirs.logs, 'screens-build.log'), `${b.stdout}\n${b.stderr}`);
    if (b.status !== 0) throw new Error(`building the screens failed (${join(dirs.logs, 'screens-build.log')})`);
  }
  const out = openSync(join(dirs.logs, 'screens.log'), 'a');
  const p = spawn('node', [join(ui, 'node_modules', 'vite', 'bin', 'vite.js'), 'preview', '--config', join(repo, 'demo', 'vite.demo.config.ts'),
    '--port', String(ports.screen), '--strictPort'], { cwd: ui, detached: true, stdio: ['ignore', out, out],
    env: { ...process.env, LEXAVAULT_DEMO_API: base } });
  p.unref();
  await until('the screens', async () => {
    try { return (await fetch(`http://127.0.0.1:${ports.screen}/`)).ok; } catch { return false; }
  }, 60);
  return p.pid;
}

async function start() {
  for (const d of Object.values(dirs)) mkdirSync(d, { recursive: true });
  if (!existsSync(jar)) throw new Error(`no built app at ${jar} (cd backend; mvn -Pdev-build clean install -DskipTests)`);
  const s = state();
  if (alive(s.appPid) || alive(s.screenPid)) throw new Error('the demo already runs (node demo/demo.mjs status)');
  for (const p of [ports.app, ports.screen]) if (portBusy(p)) throw new Error(`port ${p} is in use: the demo needs it`);
  const db = await database();
  if (db.fresh) { say('New demo database; install steps...'); install(db.password); }
  say('Starting the app...');
  const appPid = await startApp(db.password);
  keep({ ...s, appPid });
  if (!s.setUp) {
    say('Setting up the demo entity...');
    await setUpEntity({ base, dirs, say });
    keep({ ...state(), setUp: new Date().toISOString() });
  }
  say('Starting the screens...');
  const screenPid = await startScreens();
  keep({ ...state(), screenPid });
  say(`\nThe demo runs. Screens: http://localhost:${ports.screen}   Drop the cases: node demo/demo.mjs drop`);
}

function stop() {
  const s = state();
  stopProcess(s.screenPid);
  stopProcess(s.appPid);
  if (containerState() === 'running') execFileSync('docker', ['stop', container], { stdio: 'ignore' });
  keep({ ...s, appPid: null, screenPid: null });
  say('The demo is stopped (its data stays; start it again with Start-Demo).');
}

function reset() {
  if (!process.argv.includes('--yes')) throw new Error('reset removes the demo database and folders: run it with --yes');
  stop();
  spawnSync('docker', ['rm', '-f', container], { stdio: 'ignore' });
  for (const d of [dirs.db, dirs.watched, dirs.export, dirs.splits, dirs.tmp, join(home, 'install')]) {
    rmSync(d, { recursive: true, force: true });
  }
  rmSync(stateFile, { force: true });
  say('The demo is reset: the next start is a new install.');
}

function status() {
  const s = state();
  say(`Demo folder: ${home}`);
  say(`Database ${container} (port ${ports.db}): ${containerState() ?? 'not made'}`);
  say(`App (port ${ports.app}): ${alive(s.appPid) ? 'running' : 'stopped'}`);
  say(`Screens: ${alive(s.screenPid) ? `http://localhost:${ports.screen}` : 'stopped'}`);
  say(`Set up: ${s.setUp ?? 'not yet'}`);
}

/** The demo set's cases, one every few seconds, into the entity's watched folder (trigger file moved in last). */
async function drop() {
  const set = join(repo, 'demo', 'set');
  if (!existsSync(set)) throw new Error(`no demo set at ${set}`);
  const target = join(dirs.watched, 'demo-contracts');
  mkdirSync(target, { recursive: true });
  for (const name of readdirSync(set).filter((n) => !n.startsWith('_')).sort()) {
    const from = join(set, name);
    const staging = join(dirs.tmp, `drop-${name}`);
    rmSync(staging, { recursive: true, force: true });
    cpSync(from, staging, { recursive: true });
    const trigger = readdirSync(staging).find((f) => f.toLowerCase().endsWith('.xml'));
    const caseDir = join(target, name);
    mkdirSync(caseDir, { recursive: true });
    for (const f of readdirSync(staging).filter((f) => f !== trigger)) cpSync(join(staging, f), join(caseDir, f));
    if (trigger) cpSync(join(staging, trigger), join(caseDir, trigger));
    rmSync(staging, { recursive: true, force: true });
    say(`Dropped ${name}`);
    await sleep(5000);
  }
}

const command = process.argv[2];
const commands = { start, stop, reset, status, drop };
if (!commands[command]) {
  say('Usage: node demo/demo.mjs start | drop | status | stop | reset --yes');
  process.exit(2);
}
try {
  await commands[command]();
} catch (e) {
  console.error(`Demo: ${e.message}`);
  process.exit(1);
}
