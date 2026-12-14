// Guard (13 Dec, A's 16:41 find): inside one of owner-run.mjs's functions, a local `const`/`let` named after one of the
// module's own top-level functions hides that function for the whole block (JavaScript's temporal dead zone), so a call
// to it above the declaration throws "Cannot access ... before initialization" at run time; node --check misses it.
// This finds such a call before such a declaration in the same top-level function.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

/** [{ fn, name }] for every call to a top-level function above a local declaration of the same name, per function. */
export function hiddenCalls(source) {
  const starts = [...source.matchAll(/^(?:export )?(?:async )?function\s+([A-Za-z_$][\w$]*)/gm)];
  const functions = new Set(starts.map((m) => m[1]));
  const out = [];
  starts.forEach((m, k) => {
    const body = source.slice(m.index, k + 1 < starts.length ? starts[k + 1].index : source.length);
    for (const d of body.matchAll(/^[ \t]+(?:const|let)\s+([A-Za-z_$][\w$]*)\s*=/gm)) {
      if (functions.has(d[1]) && new RegExp(`(?<![\\w$.])${d[1]}\\(`).test(body.slice(0, d.index))) out.push({ fn: m[1], name: d[1] });
    }
  });
  return out;
}

test('owner-run.mjs calls none of its functions above a local of the same name', () => {
  assert.deepEqual(hiddenCalls(readFileSync(new URL('./owner-run.mjs', import.meta.url), 'utf8')), []);
});

test('the guard finds the case that stopped A\'s b1 rerun, and not a local declared before any use', () => {
  const bad = 'function timing(a) { return a; }\nasync function score() {\n  const x = timing(1);\n  const timing = 2;\n}\n';
  assert.deepEqual(hiddenCalls(bad), [{ fn: 'score', name: 'timing' }]);
  const fine = 'function placed(a) { return a; }\nfunction drops() {\n  const placed = (d) => d;\n  return placed(1);\n}\n';
  assert.deepEqual(hiddenCalls(fine), []);
});
