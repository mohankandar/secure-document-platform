// BACKLOG B 8: checks that every page of each traced run given carries its KEY block; exit 1 if any does not.
//   node test-tools/owner-run/trace/check-keys.mjs <trace folder> [...]
// Writes key-check.txt in each folder (trace-run.mjs keyCheck). Page names only, never a value.
import { keyCheck } from './trace-run.mjs';

const dirs = process.argv.slice(2);
if (!dirs.length) {
  console.error('usage: check-keys.mjs <trace folder> [...]');
  process.exit(2);
}
let failed = 0;
for (const dir of dirs) {
  const r = keyCheck(dir);
  console.log(`${r.ok ? 'PASS' : 'FAIL'} ${dir}: ${r.pages - r.unkeyed.length} of ${r.pages} pages keyed`);
  for (const u of r.unkeyed.slice(0, 20)) console.log(`  without KEY: ${u}`);
  if (!r.ok) failed++;
}
process.exit(failed ? 1 : 0);
