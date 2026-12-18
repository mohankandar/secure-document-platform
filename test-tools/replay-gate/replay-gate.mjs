#!/usr/bin/env node
// The replay gate: what Find decided on a fixed case set, compared between two builds.
//
//   node test-tools/replay-gate/replay-gate.mjs record <replay case folder> <record.json>
//       Reads every page trace the page replay wrote under the case folder (<case>/<file>/page-<n>/trace.json)
//       and writes one value-free record: per page, each value seen with kind, outcome, reason, reader and place.
//   node test-tools/replay-gate/replay-gate.mjs run <record.json> [--traps] [--test-pdfs <folder>] [--corpus <file>]
//       Replays the case set (corpus.json; --traps: only the leak-trap pages) on this checkout's build in one Maven run,
//       with the recorded answers and the built-in reader, then records it. A heavy CPU job: take the slot.
//   node test-tools/replay-gate/replay-gate.mjs compare <before.json> <after.json>
//       Lists every added, removed, moved or changed cover. Exit 0: no change. Exit 1: changes listed.
//       Exit 2: a record could not be read.
import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { corpusCases, loadCorpus } from './cases.mjs';
import { compareRuns, compareStops, lineOf, pageRecord, summaryOf } from './covers.mjs';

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

function run(recordPath, args) {
  const testPdfs = option(args, '--test-pdfs', 'C:/dev/lexavault/test-pdfs');
  const { cases: all, refused } = corpusCases(loadCorpus(option(args, '--corpus', join(HERE, 'corpus.json'))), testPdfs);
  if (refused.length) throw new Error(`the case set has refused files:\n${refused.join('\n')}`);
  const traps = trapPdfs();
  const cases = args.includes('--traps') ? all.filter((c) => traps.has(c.pdf)) : all;
  console.log(`replaying ${cases.length} files, ${cases.reduce((n, c) => n + c.pages.length, 0)} pages`);
  const { pages, stopped, minutes } = replayList(listOf(cases, testPdfs), 'gate', { REPLAY_READING: 'standard' });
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

export function recordCase(caseDir) {
  const pages = [];
  for (const file of readdirSync(caseDir).sort()) {
    const fileDir = join(caseDir, file);
    if (!existsSync(join(fileDir, 'document'))) continue;
    for (const pageDir of readdirSync(fileDir).filter((d) => /^page-\d+$/.test(d))) {
      const tracePath = join(fileDir, pageDir, 'trace.json');
      if (!existsSync(tracePath)) continue;
      pages.push(pageRecord(file, Number(pageDir.slice(5)), JSON.parse(readFileSync(tracePath, 'utf8'))));
    }
  }
  return pages.sort((a, b) => a.file.localeCompare(b.file) || a.page - b.page);
}

function readRecord(path) {
  const doc = JSON.parse(readFileSync(path, 'utf8'));
  if (!Array.isArray(doc.pages)) throw new Error(`not a replay gate record: ${path}`);
  return { pages: doc.pages, stopped: doc.stopped ?? [] };
}

function main(args) {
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
    console.log(summaryOf(changes));
    return changes.length === 0 ? 0 : 1;
  }
  console.error('usage: replay-gate.mjs run <record.json> [--traps] | record <case folder> <record.json> | compare <before.json> <after.json>');
  return 2;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    process.exitCode = main(process.argv.slice(2));
  } catch (e) {
    console.error(e.message);
    process.exitCode = 2;
  }
}
