import { rmSync } from 'node:fs';
import { join } from 'node:path';

/**
 * Which part of the web scan a run does (WEB_SCAN_PART), so CI can run the parts side by side:
 * - not set, or "all": the baseline scan and the API scan over the whole description, one after the other;
 * - "baseline": the baseline scan only;
 * - "api-<k>of<n>": the API scan over the k-th of n shares of the description's paths.
 * Anything else is refused: a part that matched nothing would scan nothing and pass.
 */
export function scansFor(part) {
  if (part === undefined || part === 'all') return { baseline: true, api: { index: 1, of: 1 } };
  if (part === 'baseline') return { baseline: true, api: null };
  const share = /^api-([1-9][0-9]*)of([1-9][0-9]*)$/.exec(part);
  if (share && Number(share[1]) <= Number(share[2])) {
    return { baseline: false, api: { index: Number(share[1]), of: Number(share[2]) } };
  }
  throw new Error(`WEB_SCAN_PART must be all, baseline or api-<k>of<n> (k from 1 to n), not "${part}"`);
}

/**
 * The description with only the paths of one share: paths in name order, every n-th from the k-th, so the shares
 * together hold every path once. Everything but the paths (schemas, servers) is kept, so every operation still resolves.
 */
export function apiPart(description, { index, of }) {
  const names = Object.keys(description.paths ?? {}).sort();
  if (names.length === 0) throw new Error('the API description has no paths');
  const paths = Object.fromEntries(names.filter((_, i) => i % of === index - 1).map((name) => [name, description.paths[name]]));
  return { ...description, paths };
}

/**
 * A ZAP hook (zap-api-scan.py --hook) that saves, before ZAP shuts down, every active scan and its rules' progress.
 * ZAP's own end of scan cannot tell a scan cut at its time limit (scanner.maxScanDurationInMins) from a whole one: the
 * cut scan still says FINISHED. Its saved progress can.
 */
export const ZAP_STATE_HOOK = `import json

def zap_pre_shutdown(zap):
    state = [{'scan': s, 'progress': zap.ascan.scan_progress(s['id'])} for s in zap.ascan.scans]
    with open('/zap/wrk/ascan-state.json', 'w') as f:
        json.dump(state, f)
`;

/**
 * Whether the active scans in a saved state (ZAP_STATE_HOOK) ran to the end: every scan at 100 and every rule Complete.
 * A rule ZAP did not run says Skipped (the scan's or the rule's time limit), Pending or Running. Returns the lowest
 * progress and the counts of rules and of rules not run. A state with no scan or no rule is refused: nothing in it
 * proves that a scan ran.
 */
export function scanCompleteness(state) {
  if (!Array.isArray(state) || state.length === 0) throw new Error('no active scan in the saved state');
  let progress = 100, rules = 0, notRun = 0;
  for (const { scan, progress: hosts } of state) {
    const p = Number(scan?.progress);
    if (!Number.isInteger(p) || p < 0 || p > 100) throw new Error('an active scan in the saved state has no progress');
    progress = Math.min(progress, p);
    const host = Array.isArray(hosts) ? hosts.find((h) => h && Array.isArray(h.HostProcess)) : undefined;
    if (!host || host.HostProcess.length === 0) throw new Error('an active scan in the saved state has no rules');
    for (const { Plugin } of host.HostProcess) {
      rules += 1;
      if (!Array.isArray(Plugin) || Plugin[3] !== 'Complete') notRun += 1;
    }
  }
  return { complete: progress === 100 && notRun === 0, progress, rules, notRun };
}

/** What a scan leaves in its folder and is judged on: its reports and the saved scan state. */
export const SCAN_RESULT_FILES = ['baseline.json', 'api.json', 'ascan-state.json'];

/** Removes an earlier run's results from the scan folder, so a scan that saved nothing this time is never judged on them. */
export function clearEarlierResults(dir) {
  for (const file of SCAN_RESULT_FILES) rmSync(join(dir, file), { force: true });
}
