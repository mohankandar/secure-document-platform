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
