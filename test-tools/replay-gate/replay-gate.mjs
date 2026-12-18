#!/usr/bin/env node
// The replay gate: what Find decided on a fixed case set, compared between two builds.
//
//   node test-tools/replay-gate/replay-gate.mjs record <replay case folder> <record.json>
//       Reads every page trace the page replay wrote under the case folder (<case>/<file>/page-<n>/trace.json)
//       and writes one value-free record: per page, each value seen with kind, outcome, reason, reader and place.
//   node test-tools/replay-gate/replay-gate.mjs compare <before.json> <after.json>
//       Lists every added, removed, moved or changed cover. Exit 0: no change. Exit 1: changes listed.
//       Exit 2: a record could not be read.
import { existsSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { compareRuns, lineOf, pageRecord } from './covers.mjs';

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
  return doc.pages;
}

function main([command, a, b]) {
  if (command === 'record' && a && b) {
    const pages = recordCase(a);
    if (pages.length === 0) throw new Error(`no page traces under ${a}`);
    writeFileSync(b, JSON.stringify({ format: 1, pages }, null, 1));
    console.log(`recorded ${pages.length} pages, ${pages.reduce((n, p) => n + p.entries.length, 0)} entries -> ${b}`);
    return 0;
  }
  if (command === 'compare' && a && b) {
    const changes = compareRuns(readRecord(a), readRecord(b));
    for (const c of changes) console.log(lineOf(c));
    console.log(changes.length === 0 ? 'no change' : `${changes.length} changes`);
    return changes.length === 0 ? 0 : 1;
  }
  console.error('usage: replay-gate.mjs record <case folder> <record.json> | compare <before.json> <after.json>');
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
