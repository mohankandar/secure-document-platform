/**
 * Speed-up 3 (owner 5 Dec 08:01: "one app start, both sets in one round"). owner-run --sets a,b drops every set's folders
 * into one app together and scores each set against its own expected file. The pure parts, tested by
 * combined-round.test.mjs.
 */

/**
 * Why the sets cannot share one round, or null. They share one entity, so they must switch on the same kinds and need
 * the same settings (kinds off, last four); their folders must not share a name (the drops and reads are named by folder).
 * sets: [{ name, kindsOn, settings, folders }].
 */
export function setsDisagree(sets) {
  if (sets.length < 2) return 'name at least two sets';
  const same = (x) => JSON.stringify(x ?? null);
  const sorted = (list) => [...(list ?? [])].sort();
  const [first, ...rest] = sets;
  for (const s of rest) {
    if (same(sorted(s.kindsOn)) !== same(sorted(first.kindsOn))) return `${s.name} switches on other kinds than ${first.name}`;
    const a = { ...(first.settings ?? {}), kinds_off: sorted(first.settings?.kinds_off) };
    const b = { ...(s.settings ?? {}), kinds_off: sorted(s.settings?.kinds_off) };
    if (same(Object.entries(a).sort()) !== same(Object.entries(b).sort())) return `${s.name} needs other settings than ${first.name}`;
  }
  const seen = new Map();
  for (const s of sets) {
    for (const f of s.folders) {
      if (seen.has(f)) return `${s.name} and ${seen.get(f)} both have a folder ${f}`;
      seen.set(f, s.name);
    }
  }
  return null;
}

/**
 * Sets that can share one round, in groups (design chat 12 Dec 15:36: qualify runs the working sets in kind-groups).
 * In order: each set joins the first group it agrees with (setsDisagree), else starts its own. Names only out.
 */
export function groupSets(sets) {
  const groups = [];
  for (const s of sets) {
    const g = groups.find((x) => !setsDisagree([...x, s]));
    if (g) g.push(s); else groups.push([s]);
  }
  return groups.map((g) => g.map((s) => s.name));
}

/**
 * The app log's lines that belong to the given cases (their packageId field), and the lines of no case (the app's own,
 * such as PIPELINE_STATUS). A line of another case is left out.
 */
export function linesOfCases(log, packageIds) {
  const ids = new Set(packageIds.filter(Boolean));
  return log.split('\n').filter((line) => {
    const id = line.match(/"packageId":"([^"]+)"/)?.[1];
    return !id || ids.has(id);
  }).join('\n');
}
