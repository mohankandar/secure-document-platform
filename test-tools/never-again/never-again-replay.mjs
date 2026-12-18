#!/usr/bin/env node
/**
 * The never-again library's COVERED and PERSON cases, replayed: each case's page goes through the product's own steps
 * with the AI and vision answers its trace run recorded (the replay gate's tool, no GPU, no app, no database), and
 * the replay must cover the case's value (COVERED) or bring it to a person first (PERSON).
 *
 *   node test-tools/never-again/never-again-replay.mjs [--test-pdfs <folder>] [--trace <folder>]
 *   node test-tools/never-again/never-again-replay.mjs --record <replay gate record.json>
 *
 * --record judges the cases against a replay gate record that is already made (no replay; a page the record lacks
 * fails as "page not replayed"). Without it, the cases are replayed: one Maven run per reading and kinds.
 * Prints one line per case and "NEVER_AGAIN_REPLAY passed=<n> of <n> failed=<n> open=<n>". Exit 0: no case failed
 * (an open case's failure is shown, not counted); 1: a case failed;
 * 2: the run could not be made (a bad case, a missing page or answers, a replay that failed).
 * The console holds no value; the replay's own folder does (development only, test pages only).
 */
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { loadCases, replayGroups, verdicts } from './never-again.mjs';
import { tracedFiles } from '../replay-gate/cases.mjs';
import { replayList } from '../replay-gate/replay-gate.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));

function option(args, name, fallback) {
  const i = args.indexOf(name);
  if (i < 0) return fallback;
  if (i + 1 >= args.length) throw new Error(`${name} needs a value`);
  return args[i + 1];
}

/** The list file for one group: each case's page with its trace run's recorded answers; a missing one stops the run. */
export function listFor(cases, testPdfs, traceRoot, traced = tracedFiles) {
  return cases.map((c) => {
    const pdf = join(testPdfs, c.page.pdf);
    if (!existsSync(pdf)) throw new Error(`${c.id}: no page ${pdf}`);
    const file = c.page.pdf.split('/').pop();
    const answers = traced(join(traceRoot, c.page.answers)).find((f) => f.file === file);
    if (!answers || !answers.pages.includes(c.page.page)) {
      throw new Error(`${c.id}: trace run ${c.page.answers} has no answers for ${file} page ${c.page.page}`);
    }
    return [pdf, String(c.page.page), answers.answers].join('\t');
  }).join('\n') + '\n';
}

function main(args) {
  const cases = loadCases(join(HERE, 'cases'));
  const recordPath = option(args, '--record', null);
  let record;
  if (recordPath) {
    const doc = JSON.parse(readFileSync(recordPath, 'utf8'));
    record = { pages: doc.pages, stopped: doc.stopped ?? [] };
  } else {
    const testPdfs = option(args, '--test-pdfs', 'C:/dev/lexavault/test-pdfs');
    const traceRoot = option(args, '--trace', 'C:/dev/lexavault/trace');
    record = { pages: [], stopped: [] };
    for (const g of replayGroups(cases)) {
      console.log(`${g.cases.length} cases, ${g.reading} reading, kinds ${g.kinds}`);
      const r = replayList(listFor(g.cases, testPdfs, traceRoot), 'never-again',
        { REPLAY_READING: g.reading, REPLAY_KINDS: g.kinds });
      record.pages.push(...r.pages);
      record.stopped.push(...r.stopped);
    }
  }
  const v = verdicts(cases, record);
  for (const line of v.lines) console.log(line);
  console.log(`NEVER_AGAIN_REPLAY passed=${v.passed} of ${v.of} failed=${v.failed} open=${v.open}`);
  return v.failed === 0 ? 0 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    process.exitCode = main(process.argv.slice(2));
  } catch (e) {
    console.error(`NEVER_AGAIN_REPLAY could not run: ${e.message}`);
    process.exitCode = 2;
  }
}
