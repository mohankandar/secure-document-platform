import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { profileFor, profileLine, trialSwitches } from './candidate-profile.mjs';

const LIST = `# Trial switches

## Trial switches

| Switch (property) | What it does | Task | Owner | Default | Status | Bar |
|---|---|---|---|---|---|---|
| \`securedoc.detection.checksum-run.enabled\` | a | 0344 | A | off | **PASSED** | bar |
| \`securedoc.detection.clerk.enabled\` (keep = hint only) | b | 0336 | A | off | OPEN | bar |
| \`securedoc.detection.same-value.enabled\` | c | 0298 | A | off | FAILED | bar |
| \`securedoc.detection.mrz-check.enabled\` | d | 0291 | A | on | ON BY DEFAULT | x |

## Found in the code, to be classified

| Switch | Default | What it does | C's suggestion |
|---|---|---|---|
| \`securedoc.labeller.engine\` | OFF | e | PASSED |
`;
const file = () => { const d = mkdtempSync(join(tmpdir(), 'profile-')); const f = join(d, 'trial-switches.md'); writeFileSync(f, LIST); return f; };

test('only the trial-switch table is read, each row with its switch and status', () => {
  const rows = trialSwitches(LIST);
  assert.deepEqual(rows.map((r) => r.property), ['securedoc.detection.checksum-run.enabled', 'securedoc.detection.clerk.enabled',
    'securedoc.detection.same-value.enabled', 'securedoc.detection.mrz-check.enabled']);
  assert.equal(rows[0].status, 'PASSED');
});

test('the candidate profile switches on every PASSED switch and names the ones already on', () => {
  const p = profileFor('candidate', file());
  assert.deepEqual(p.args, ['--securedoc.detection.checksum-run.enabled=true']);
  assert.deepEqual(p.alreadyOn, ['securedoc.detection.mrz-check.enabled']);
  assert.match(profileLine(p), /profile candidate: on securedoc\.detection\.checksum-run\.enabled; already on by default securedoc\.detection\.mrz-check\.enabled/);
});

test('fails closed: a missing list, a list without its table, or an unknown profile stops the run', () => {
  assert.throws(() => profileFor('candidate', join(tmpdir(), 'no-such-dir-0350', 'x.md')), /is not there/);
  const d = mkdtempSync(join(tmpdir(), 'profile-')); const f = join(d, 'empty.md'); writeFileSync(f, '# nothing\n');
  assert.throws(() => profileFor('candidate', f), /no trial-switch table/);
  assert.throws(() => profileFor('best', f), /candidate or default/);
});

test('the default profile adds nothing', () => {
  const p = profileFor('default');
  assert.deepEqual(p.args, []);
  assert.equal(profileLine(p), 'profile default (no trial switch added)');
});
