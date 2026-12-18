#!/usr/bin/env node
// The replay gate: what Find decided on a fixed case set, compared between two builds.
//
//   node test-tools/replay-gate/replay-gate.mjs record <replay case folder> <record.json>
//       Reads every page trace the page replay wrote under the case folder (<case>/<file>/page-<n>/trace.json)
//       and writes one value-free record: per page, each value seen with kind, outcome, reason, reader and place.
//   node test-tools/replay-gate/replay-gate.mjs run <record.json> [--traps] [--workers <n>] [--test-pdfs <folder>] [--corpus <file>]
//       Replays the case set (corpus.json; --traps: only the leak-trap pages) on this checkout's build in one Maven run,
//       with the recorded answers and the built-in reader, then records it. --workers n (default 1): one build, then the
//       files split over n JVMs side by side; the record is the same as one run's. --saved-readings <folder>: a page
//       image the OCR read before, with the same reader, is read from its saved result (never before next, a milestone
//       or the nightly gate: those read fresh). A heavy CPU job: take the slot.
//   node test-tools/replay-gate/replay-gate.mjs compare <before.json> <after.json>
//       Lists every added, removed, moved or changed cover. Exit 0: no change. Exit 1: changes listed.
//       Exit 2: a record could not be read.
import { spawn, spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { delimiter, dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { corpusCases, loadCorpus } from './cases.mjs';
import { compareRuns, compareStops, lineOf, pageChecksNote, pageRecord, summaryOf } from './covers.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));
const REPO = resolve(HERE, '..', '..');

function option(args, name, fallback) {
  const i = args.indexOf(name);
  return i < 0 ? fallback : args[i + 1];
}

/** The case set as the replay tool's list file: pdf, pages, answers, tab-separated. */
export function listOf(cases, testPdfsRoot) {
  return cases.map((c) => [join(testPdfsRoot, c.pdf), c.pages.join(','), c.answers].join('\t')).join('\n') + '\n';
}

/** The files the redacted copy's safety check stopped, from the replay's REPLAY_STOPPED lines: { file, code }. */
export function stopsOf(log) {
  return log.split('\n').map((l) => /^REPLAY_STOPPED (.+) (\S+)\s*$/.exec(l.trim())).filter(Boolean)
    .map((m) => ({ file: m[1].split(/[\\/]/).pop(), code: m[2] }))
    .sort((a, b) => a.file.localeCompare(b.file));
}

export function trapPdfs() {
  return new Set(JSON.parse(readFileSync(join(HERE, '..', 'leak-traps', 'traps.json'), 'utf8')).traps.map((t) => t.pdf));
}

async function run(recordPath, args) {
  const testPdfs = option(args, '--test-pdfs', 'C:/dev/lexavault/test-pdfs');
  const { cases: all, refused } = corpusCases(loadCorpus(option(args, '--corpus', join(HERE, 'corpus.json'))), testPdfs);
  if (refused.length) throw new Error(`the case set has refused files:\n${refused.join('\n')}`);
  const traps = trapPdfs();
  const cases = args.includes('--traps') ? all.filter((c) => traps.has(c.pdf)) : all;
  console.log(`replaying ${cases.length} files, ${cases.reduce((n, c) => n + c.pages.length, 0)} pages`);
  const workers = workerCount(option(args, '--workers', '1'));
  const env = { REPLAY_READING: 'standard' };
  const saved = option(args, '--saved-readings', '');
  if (args.includes('--saved-readings') && !saved) throw new Error('--saved-readings needs a folder');
  if (saved) env.REPLAY_SAVED_READINGS = resolve(saved);
  const { pages, stopped, minutes } = workers === 1 && !saved
    ? replayList(listOf(cases, testPdfs), 'gate', env)
    : await replayListSideBySide(listOf(cases, testPdfs), 'gate', env, workers);
  writeFileSync(recordPath, JSON.stringify({ format: 1, cases: cases.length, minutes: Number(minutes), stopped, pages }, null, 1));
  if (stopped.length) console.log(`the redacted copy's safety check stopped ${stopped.length} files (in the record)`);
  console.log(`recorded ${pages.length} pages in ${minutes} min -> ${recordPath}`);
  return 0;
}

/**
 * Replays a list file's entries in one Maven run (test-scope PageReplayTool) and records every page replayed:
 * { pages, stopped, minutes, caseDir }. env adds the replay's settings (REPLAY_READING, REPLAY_KINDS, ...).
 * Any replay that fails for another reason than the redacted copy's safety stop fails the whole call.
 */
export function replayList(listText, name, env) {
  const out = join(REPO, '.run', 'replay-gate');
  const caseName = `${name}-${new Date().toISOString().replace(/[-:]/g, '').slice(0, 15)}`;
  mkdirSync(out, { recursive: true });
  const list = join(out, `${caseName}.tsv`);
  writeFileSync(list, listText);
  console.log(`replay -> ${out}/${caseName}`);
  const started = Date.now();
  const mvn = spawnSync('mvn', ['-o', '-B', '-Pdev-build', 'test', '-pl', 'securedoc-api', '-am', '-Dtest=PageReplayTool',
    '-Dsurefire.failIfNoSpecifiedTests=false', '-Dsurefire.useFile=false'], {
    cwd: join(REPO, 'backend'), shell: true, stdio: ['ignore', 'pipe', 'pipe'], maxBuffer: 1 << 30,
    env: { ...process.env, ...env, REPLAY_LIST: list, REPLAY_OUT: out, REPLAY_CASE: caseName },
  });
  const log = `${mvn.stdout ?? ''}${mvn.stderr ?? ''}`;
  writeFileSync(join(out, `${caseName}.log`), log);
  const minutes = ((Date.now() - started) / 60000).toFixed(1);
  for (const line of log.split('\n').filter((l) => /^REPLAY_(FAILED|LIST_DONE)/.test(l))) console.log(line.trim());
  if (mvn.status !== 0) throw new Error(`the replay failed (exit ${mvn.status}) after ${minutes} min; log: ${out}/${caseName}.log`);
  return { pages: recordCase(join(out, caseName)), stopped: stopsOf(log), minutes, caseDir: join(out, caseName) };
}

/**
 * The classes a start class reaches, from jdeps' class-level lines ("a -> b ..."): the start classes (every class whose
 * name begins with the prefix, nested classes included) and everything they use, directly or not, among our own
 * classes. Empty when no class has the prefix.
 */
export function closureOf(jdepsText, prefix) {
  const uses = new Map();
  for (const line of jdepsText.split('\n')) {
    const m = /^\s+(com\.securedoc\.\S+)\s+->\s+(com\.securedoc\.\S+)/.exec(line);
    if (!m) continue;
    if (!uses.has(m[1])) uses.set(m[1], new Set());
    uses.get(m[1]).add(m[2]);
  }
  const start = [...uses.keys()].filter((c) => c === prefix || c.startsWith(`${prefix}$`));
  const seen = new Set(start);
  const todo = [...start];
  while (todo.length) {
    for (const next of uses.get(todo.pop()) ?? []) {
      if (!seen.has(next)) {
        seen.add(next);
        todo.push(next);
      }
    }
  }
  return [...seen].sort();
}

/** Every file under a folder, sorted, with full paths. */
function filesUnder(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) => (e.isDirectory() ? filesUnder(join(dir, e.name)) : [join(dir, e.name)])).sort();
}

function sha256(data) {
  return createHash('sha256').update(data).digest('hex');
}

/**
 * The reader's fingerprint for saved readings: the class files the OCR reader reaches (its own code and every class
 * of ours it uses), the library jars by name, the OCR program's version and its model files. Anything that can't be
 * found stops the run: a reading is never reused on a key that might miss a change.
 */
export function readerFingerprint(classDirs, classpathEntries) {
  const java = (tool) => (process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', tool) : tool);
  const jdeps = spawnSync(java('jdeps'), ['-verbose:class', '-filter:none', '-q', '-cp', classDirs.join(delimiter), ...classDirs],
    { encoding: 'utf8', maxBuffer: 1 << 28 });
  if (jdeps.status !== 0) throw new Error(`jdeps failed (exit ${jdeps.status}): the saved readings' key can't be made`);
  const classes = closureOf(jdeps.stdout, 'com.securedoc.platform.api.debug.SavedReadingsOcr');
  if (!classes.some((c) => c.endsWith('.TesseractOcrAdapter'))) {
    throw new Error('the OCR reader was not found among the classes: the saved readings\' key can\'t be made');
  }
  const parts = [];
  for (const c of classes) {
    const rel = `${c.replace(/\./g, '/')}.class`;
    const dir = classDirs.find((d) => existsSync(join(d, rel)));
    if (!dir) throw new Error(`class file not found for ${c}: the saved readings' key can't be made`);
    parts.push(`${c} ${sha256(readFileSync(join(dir, rel)))}`);
  }
  // Jars by name; a SNAPSHOT jar by its content too, as it can be rebuilt under the same name.
  for (const jar of classpathEntries.filter((e) => e.endsWith('.jar')).sort((a, b) => a.split(/[\\/]/).pop().localeCompare(b.split(/[\\/]/).pop()))) {
    const name = jar.split(/[\\/]/).pop();
    parts.push(name.includes('-SNAPSHOT') ? `jar ${name} ${sha256(readFileSync(jar))}` : `jar ${name}`);
  }
  const version = spawnSync('tesseract', ['--version'], { encoding: 'utf8' });
  const langs = spawnSync('tesseract', ['--list-langs'], { encoding: 'utf8' });
  const dataDir = /"([^"]+)"/.exec(`${langs.stdout}${langs.stderr}`)?.[1];
  if (version.status !== 0 || !dataDir || !existsSync(dataDir)) throw new Error('the OCR program or its model folder was not found: the saved readings\' key can\'t be made');
  parts.push(`ocr ${`${version.stdout}${version.stderr}`.trim()}`);
  // The whole model folder (models, configs, word and pattern lists), so an edited config never reuses a reading.
  for (const f of filesUnder(dataDir)) parts.push(`model ${f.slice(dataDir.length)} ${sha256(readFileSync(f))}`);
  // The environment the OCR program reads that can choose its models or change its output.
  for (const name of ['TESSDATA_PREFIX', 'OMP_THREAD_LIMIT']) parts.push(`env ${name}=${process.env[name] ?? ''}`);
  return { key: sha256(parts.join('\n')), classes: classes.length };
}

/** Each side-by-side JVM's heap cap (one replay JVM held under 4 GB in the one-at-a-time gate). */
const WORKER_HEAP = '4g';

/**
 * True when the test classpath takes every one of our modules from this build's classes folders: the application module
 * is there, and no module of ours comes in as a jar (one installed earlier would replay older code).
 */
export function classpathUsesThisBuild(classpathText) {
  const entries = classpathText.split(delimiter).map((e) => e.trim()).filter(Boolean);
  const ours = entries.filter((e) => /[\\/]securedoc-[^\\/]*$|[\\/]securedoc-[^\\/]+[\\/]target[\\/]classes$/.test(e));
  return entries.some((e) => /securedoc-application[\\/]target[\\/]classes$/.test(e))
    && ours.every((e) => /[\\/]target[\\/]classes$/.test(e));
}

/** The --workers value: a whole number from 1 to 16; anything else is refused, never guessed. */
export function workerCount(text) {
  const n = Number(text);
  if (!Number.isInteger(n) || n < 1 || n > 16) throw new Error(`--workers takes a whole number from 1 to 16, not ${text}`);
  return n;
}

/**
 * A list file's entries dealt out over n shares in turn (entry i to share i mod n), so long and short files mix in
 * every share. No share is empty: there are never more shares than entries.
 */
export function shares(listText, n) {
  const lines = listText.split('\n').filter((l) => l.trim() !== '');
  const out = Array.from({ length: Math.min(n, lines.length) }, () => []);
  lines.forEach((l, i) => out[i % out.length].push(l));
  return out.map((s) => s.join('\n') + '\n');
}

/** The REPLAY_LIST_DONE lines of every share added up: { files, stopped, failed }, or null when a share has none. */
export function listDone(logs) {
  const total = { files: 0, stopped: 0, failed: 0 };
  for (const log of logs) {
    const m = /^REPLAY_LIST_DONE files=(\d+) stopped=(\d+) failed=(\d+)/m.exec(log);
    if (!m) return null;
    total.files += Number(m[1]);
    total.stopped += Number(m[2]);
    total.failed += Number(m[3]);
  }
  return total;
}

/** The shares' REPLAY_SAVED_READINGS lines added up: { saved, reused }, or null when no share printed one. */
export function savedCounts(logs) {
  let found = false;
  const total = { saved: 0, reused: 0 };
  for (const log of logs) {
    const m = /^REPLAY_SAVED_READINGS saved=(\d+) reused=(\d+)/m.exec(log);
    if (!m) continue;
    found = true;
    total.saved += Number(m[1]);
    total.reused += Number(m[2]);
  }
  return found ? total : null;
}

function runJava(argFile, cwd, env, logPath) {
  const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
  return new Promise((done) => {
    const child = spawn(java, [`@${argFile}`], { cwd, env, stdio: ['ignore', 'pipe', 'pipe'] });
    const parts = [];
    child.stdout.on('data', (d) => parts.push(d));
    child.stderr.on('data', (d) => parts.push(d));
    child.on('error', (e) => done({ status: -1, log: `could not start java: ${e.message}` }));
    child.on('close', (status) => {
      const log = Buffer.concat(parts).toString('utf8');
      writeFileSync(logPath, log);
      done({ status, log });
    });
  });
}

/**
 * The same replay as replayList, with the files split over n JVMs side by side. One Maven call compiles the build
 * and writes its test classpath; then each JVM replays its share (PageReplayWorker) into the same case folder, one
 * folder per file, so the record reads exactly as one run's. Any share that fails fails the whole call.
 */
export async function replayListSideBySide(listText, name, envIn, n) {
  let env = envIn;
  const out = join(REPO, '.run', 'replay-gate');
  const caseName = `${name}-${new Date().toISOString().replace(/[-:]/g, '').slice(0, 15)}`;
  mkdirSync(out, { recursive: true });
  writeFileSync(join(out, `${caseName}.tsv`), listText);
  console.log(`replay -> ${out}/${caseName} (${n} JVMs side by side)`);
  const started = Date.now();
  const api = join(REPO, 'backend', 'securedoc-api');
  const build = spawnSync('mvn', ['-o', '-B', '-Pdev-build', 'test-compile', 'dependency:build-classpath', '-pl', 'securedoc-api',
    '-am', '-Dmdep.outputFile=target/replay-classpath.txt', '-Dmdep.includeScope=test'], {
    cwd: join(REPO, 'backend'), shell: true, stdio: ['ignore', 'pipe', 'pipe'], maxBuffer: 1 << 30,
  });
  writeFileSync(join(out, `${caseName}-build.log`), `${build.stdout ?? ''}${build.stderr ?? ''}`);
  if (build.status !== 0) throw new Error(`the build failed (exit ${build.status}); log: ${out}/${caseName}-build.log`);
  // The classpath goes in an argument file: too long for a Windows command line. Forward slashes, as backslashes
  // escape inside an argument file's quotes.
  const built = readFileSync(join(api, 'target', 'replay-classpath.txt'), 'utf8').trim();
  // The other modules must come from this build's own classes, never from a jar installed earlier.
  if (!classpathUsesThisBuild(built)) throw new Error(`the classpath does not take every securedoc module from this build's target/classes: ${out}/${caseName}-build.log`);
  const classpath = [join(api, 'target', 'test-classes'), join(api, 'target', 'classes'), built].join(delimiter).replace(/\\/g, '/');
  if (env.REPLAY_SAVED_READINGS) {
    const backend = join(REPO, 'backend');
    const classDirs = [join(api, 'target', 'test-classes'), join(api, 'target', 'classes'),
      ...['securedoc-infrastructure', 'securedoc-application', 'securedoc-domain', 'securedoc-ai', 'securedoc-worker']
        .map((m) => join(backend, m, 'target', 'classes')).filter((d) => existsSync(d))];
    const cpEntries = readFileSync(join(api, 'target', 'replay-classpath.txt'), 'utf8').trim().split(delimiter);
    const print = readerFingerprint(classDirs, cpEntries);
    env = { ...env, REPLAY_SAVED_READINGS_KEY: print.key };
    console.log(`saved readings: ${env.REPLAY_SAVED_READINGS} (reader key ${print.key.slice(0, 12)}, ${print.classes} classes)`);
  }
  const argFile = join(out, `${caseName}-java.args`);
  // A heap cap per JVM, so n of them side by side can't take the laptop's memory between them.
  writeFileSync(argFile, `-Xmx${WORKER_HEAP}\n-cp "${classpath}"\ncom.securedoc.platform.api.debug.PageReplayWorker\n`);
  const runs = shares(listText, n).map((share, i) => {
    const list = join(out, `${caseName}-w${i + 1}.tsv`);
    writeFileSync(list, share);
    return runJava(argFile, api, { ...process.env, ...env, REPLAY_LIST: list, REPLAY_OUT: out, REPLAY_CASE: caseName },
      join(out, `${caseName}-w${i + 1}.log`));
  });
  const results = await Promise.all(runs);
  const log = results.map((r) => r.log).join('\n');
  writeFileSync(join(out, `${caseName}.log`), log);
  const minutes = ((Date.now() - started) / 60000).toFixed(1);
  for (const line of log.split('\n').filter((l) => /^REPLAY_(FAILED|WORKER_FAILED)/.test(l))) console.log(line.trim());
  const reuse = savedCounts(results.map((r) => r.log));
  if (reuse) console.log(`saved readings: ${reuse.saved} saved, ${reuse.reused} reused`);
  const done = listDone(results.map((r) => r.log));
  if (done) console.log(`REPLAY_LIST_DONE files=${done.files} stopped=${done.stopped} failed=${done.failed}`);
  const bad = results.map((r, i) => (r.status === 0 ? null : `JVM ${i + 1} exit ${r.status}`)).filter(Boolean);
  if (bad.length || !done) {
    throw new Error(`the replay failed (${bad.join(', ') || 'a share did not finish'}) after ${minutes} min; logs: ${out}/${caseName}-w*.log`);
  }
  return { pages: recordCase(join(out, caseName)), stopped: stopsOf(log), minutes, caseDir: join(out, caseName) };
}

export function recordCase(caseDir) {
  const pages = [];
  for (const file of readdirSync(caseDir).sort()) {
    const fileDir = join(caseDir, file);
    if (!existsSync(join(fileDir, 'document'))) continue;
    const documentPath = join(fileDir, 'document', 'trace.json');
    const documentTrace = existsSync(documentPath) ? JSON.parse(readFileSync(documentPath, 'utf8')) : null;
    for (const pageDir of readdirSync(fileDir).filter((d) => /^page-\d+$/.test(d))) {
      const tracePath = join(fileDir, pageDir, 'trace.json');
      if (!existsSync(tracePath)) continue;
      pages.push(pageRecord(file, Number(pageDir.slice(5)), JSON.parse(readFileSync(tracePath, 'utf8')), documentTrace));
    }
  }
  return pages.sort((a, b) => a.file.localeCompare(b.file) || a.page - b.page);
}

function readRecord(path) {
  const doc = JSON.parse(readFileSync(path, 'utf8'));
  if (!Array.isArray(doc.pages)) throw new Error(`not a replay gate record: ${path}`);
  return { pages: doc.pages, stopped: doc.stopped ?? [] };
}

async function main(args) {
  const [command, a, b] = args;
  if (command === 'run' && a) return run(a, args);
  if (command === 'record' && a && b) {
    const pages = recordCase(a);
    if (pages.length === 0) throw new Error(`no page traces under ${a}`);
    writeFileSync(b, JSON.stringify({ format: 1, pages }, null, 1));
    console.log(`recorded ${pages.length} pages, ${pages.reduce((n, p) => n + p.entries.length, 0)} entries -> ${b}`);
    return 0;
  }
  if (command === 'compare' && a && b) {
    const before = readRecord(a);
    const after = readRecord(b);
    const changes = [...compareStops(before.stopped, after.stopped), ...compareRuns(before.pages, after.pages)];
    for (const c of changes) console.log(lineOf(c));
    const note = pageChecksNote(before.pages, after.pages);
    if (note) console.log(note);
    console.log(summaryOf(changes));
    return changes.length === 0 ? 0 : 1;
  }
  console.error('usage: replay-gate.mjs run <record.json> [--traps] [--workers <n>] [--saved-readings <folder>] | record <case folder> <record.json> | compare <before.json> <after.json>');
  return 2;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main(process.argv.slice(2)).then((code) => {
    process.exitCode = code;
  }, (e) => {
    console.error(e.message);
    process.exitCode = 2;
  });
}
