// Task 0350 (design chat 13 Dec 11:22): owner-run --profile candidate. The candidate profile is every trial switch the
// list marks PASSED, switched on (STANDING-RULES §4); ON BY DEFAULT rows are already on and are only named. The list is
// kept by C outside the repository: C:\dev\lexavault\queue\docs\trial-switches.md (LV_TRIAL_SWITCHES overrides).
import { existsSync, readFileSync } from 'node:fs';

export const DEFAULT_TRIAL_SWITCHES = 'C:\\dev\\lexavault\\queue\\docs\\trial-switches.md';

export function trialSwitchesFile(env = process.env) {
  return env.LV_TRIAL_SWITCHES?.trim() || DEFAULT_TRIAL_SWITCHES;
}

/** The rows of the "Trial switches" table: the switch (first `property` in its cell) and its status. */
export function trialSwitches(markdown) {
  const rows = [];
  let inTable = false;
  for (const line of markdown.split(/\r?\n/)) {
    if (/^##\s/.test(line)) inTable = /^##\s+Trial switches\s*$/.test(line);
    if (!inTable || !line.startsWith('|')) continue;
    const cells = line.split('|').slice(1, -1).map((c) => c.trim());
    const property = cells[0]?.match(/`([a-z0-9.-]+)`/)?.[1];
    if (!property || cells.length < 6) continue;
    rows.push({ property, status: cells[5].replace(/\*/g, '').trim().toUpperCase() });
  }
  return rows;
}

/**
 * The profile for a run: 'default' (nothing added) or 'candidate' (every PASSED switch on). Fails closed: asked for
 * the candidate profile, a missing list or one without its table stops the run.
 */
export function profileFor(name, file = trialSwitchesFile()) {
  if (name === 'default') return { profile: 'default', switchesOn: [], alreadyOn: [], args: [] };
  if (name !== 'candidate') throw new Error(`--profile must be candidate or default, not ${name}`);
  if (!existsSync(file)) throw new Error(`--profile candidate: the trial-switch list ${file} is not there`);
  const rows = trialSwitches(readFileSync(file, 'utf8'));
  if (rows.length === 0) throw new Error(`--profile candidate: no trial-switch table found in ${file}`);
  const switchesOn = rows.filter((r) => r.status === 'PASSED').map((r) => r.property);
  const alreadyOn = rows.filter((r) => r.status === 'ON BY DEFAULT').map((r) => r.property);
  return { profile: 'candidate', file, switchesOn, alreadyOn, args: switchesOn.map((p) => `--${p}=true`) };
}

/** One scorecard line naming the profile and its switches. */
export function profileLine(p) {
  if (!p || p.profile === 'default') return 'profile default (no trial switch added)';
  return `profile candidate: on ${p.switchesOn.length ? p.switchesOn.join(', ') : '(no PASSED switch yet)'}`
    + `; already on by default ${p.alreadyOn.length ? p.alreadyOn.join(', ') : 'none'}`;
}
