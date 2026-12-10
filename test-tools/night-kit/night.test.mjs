// Task 0299: tests for the night runner's settings (node --test test-tools/night-kit/night.test.mjs).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { parseArgs, appEnv, killNow, stopAndWait } from './night.mjs';

test('a night has its own throwaway database name; bad names and settings are refused', () => {
  const a = parseArgs(['--set', 's', '--night', 'n1', '--stops', '2', '--keep']);
  assert.equal(a.container, 'lv-night-n1-pg');
  assert.equal(a.keep, true);
  assert.equal(a.coordination, 'on', 'the installed setting by default');
  assert.equal(a.ai, 'mock', 'no GPU by default');
  assert.throws(() => parseArgs(['--set', 's', '--night', 'N 1']), /small letters/);
  assert.throws(() => parseArgs(['--set', 's', '--night', 'n1', '--coordination', 'maybe']), /on or off/);
  assert.throws(() => parseArgs(['--night', 'n1']), /--set is required/);
});

test('the app gets the watched folder, local delivery and staged jobs; coordination is passed through', () => {
  const e = appEnv({ password: 'p', dbPort: 1, appPort: 2, run: 'R', coordination: 'off', ai: { baseUrl: 'http://x', model: 'm' } });
  assert.equal(e.SECUREDOC_WATCHED_FOLDER_ENABLED, 'true');
  assert.match(e.SECUREDOC_WATCHED_FOLDER_ROOT_PATH, /watched$/);
  assert.match(e.SECUREDOC_DELIVERY_LOCAL_OUTPUT_PATH, /export$/);
  assert.equal(e.SECUREDOC_PROCESSING_PIPELINE_MODE, 'staged');
  assert.equal(e.SECUREDOC_AI_VISION_BASE_URL, 'http://x');
  assert.equal(e.COORDINATION, 'off');
  assert.equal('SECUREDOC_AI_API_KEY' in e, false);
});

test('a hard stop uses taskkill on Windows and SIGKILL elsewhere (Linux has no taskkill)', () => {
  const calls = [];
  const fake = () => ({ pid: 42, exitCode: null, signalCode: null, kill: (sig) => calls.push(`kill ${sig}`) });
  assert.equal(killNow(fake(), 'win32', (cmd, args) => calls.push(`${cmd} ${args.join(' ')}`)), 'taskkill');
  assert.equal(killNow(fake(), 'linux', () => calls.push('never')), 'SIGKILL');
  assert.deepEqual(calls, ['taskkill /PID 42 /T /F', 'kill SIGKILL']);
  assert.equal(killNow({ pid: 42, exitCode: 0, signalCode: null }, 'linux'), 'not running');
  assert.equal(killNow(null, 'linux'), 'not running');
});

test('a hard stop waits until the process is really gone', async () => {
  const child = spawn(process.execPath, ['-e', 'setInterval(() => {}, 1000)'], { stdio: 'ignore' });
  await new Promise((r) => child.once('spawn', r));
  await stopAndWait(child);
  assert.ok(child.exitCode !== null || child.signalCode !== null, 'stopped');
});

test('0301: the stop plan: timed, one stop per listed stage, or the same job again', () => {
  const base = ['--set', 's', '--night', 'n1'];
  assert.deepEqual(parseArgs([...base, '--stops', '2']).plan, { kind: 'timed', stops: 2 });
  assert.deepEqual(parseArgs([...base, '--stop-at', 'text,FIND,REDACT,EXPORT']).plan,
    { kind: 'stages', stages: ['TEXT', 'FIND', 'REDACT', 'EXPORT'] });
  assert.deepEqual(parseArgs([...base, '--stop-at', 'PICKUP']).plan, { kind: 'stages', stages: ['PICKUP'] });
  assert.deepEqual(parseArgs([...base, '--stop-at', 'REDACT', '--same-job', '3']).plan, { kind: 'same-job', stage: 'REDACT', stops: 3 });
  assert.throws(() => parseArgs([...base, '--stop-at', 'VISION']), /--stop-at: one of/);
  assert.throws(() => parseArgs([...base, '--stops', '2', '--stop-at', 'TEXT']), /one or the other/);
  assert.throws(() => parseArgs([...base, '--same-job', '3']), /needs --stop-at/);
  assert.throws(() => parseArgs([...base, '--stop-at', 'TEXT,FIND', '--same-job', '3']), /one stage/);
  assert.throws(() => parseArgs([...base, '--stop-at', 'EXPORT', '--same-job', '3']), /one stage/);
  assert.throws(() => parseArgs([...base, '--stop-at', 'REDACT', '--same-job', '9']), /1 to 5/);
});

test('0301: the same job counts as running again only under a new claim, not the stopped process\'s', async () => {
  const { isClaimedAgain } = await import('./night.mjs');
  assert.equal(isClaimedAgain('RUNNING 4', 4), false, 'still the stopped process\'s claim');
  assert.equal(isClaimedAgain('READY 4', 4), false);
  assert.equal(isClaimedAgain('READY 5', 4), false, 'released, not claimed yet');
  assert.equal(isClaimedAgain('RUNNING 5', 4), true);
  assert.equal(isClaimedAgain('DONE 5', 4), false);
});

test('0301: the app\'s claim-expired lines are kept, plain or inside a JSON log line', async () => {
  const { claimExpiredLines } = await import('./night.mjs');
  const log = [
    'x WARN PIPELINE_JOB_CLAIM_EXPIRED job=a stage=REDACT package=p attempts=0 status=READY detail=CLAIM_EXPIRED_WITH_SERVER:1',
    '{"message":"EXPORT_JOB_CLAIM_EXPIRED job=b package=p status=READY attempts=1","level":"WARN"}',
    'x INFO something else',
  ].join('\n');
  assert.deepEqual(claimExpiredLines(log), [
    'PIPELINE_JOB_CLAIM_EXPIRED job=a stage=REDACT package=p attempts=0 status=READY detail=CLAIM_EXPIRED_WITH_SERVER:1',
    'EXPORT_JOB_CLAIM_EXPIRED job=b package=p status=READY attempts=1']);
});

test('0301: the next stop follows the same job once claimed again, or a reclaimed job when it finished', async () => {
  const { nextTarget } = await import('./night.mjs');
  const other = () => 'job-b';
  const none = () => '';
  assert.equal(nextTarget('RUNNING 1', 1, other, 'job-a'), null, 'still the stopped process\'s claim: wait');
  assert.equal(nextTarget('RUNNING 2', 1, other, 'job-a'), 'job-a');
  assert.equal(nextTarget('READY 1', 1, other, 'job-a'), 'job-b', 'released, not claimed yet: follow a reclaimed one');
  assert.equal(nextTarget('DONE 1', 1, other, 'job-a'), 'job-b', 'it finished in the stop');
  assert.equal(nextTarget('DONE 1', 1, none, 'job-a'), null, 'nothing reclaimed yet: wait');
});
