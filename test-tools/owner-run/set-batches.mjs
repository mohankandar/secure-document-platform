/**
 * Owner 13 Dec 13:42-13:44 (STANDING-RULES 5, the tuning loop): a set split into fixed batches of 10 contracts. Each
 * batch becomes a set of its own (ts1w-b1 ... ts1w-b6) and runs on its own; all six together is the whole set (ts1w),
 * run daily and before every merge. A batch set is the base set (same folder, answer
 * key, kinds, settings) limited to its folders: only those contracts are dropped, and only its own field-check traps are
 * scored. Folder names only.
 */
export function batchSets(baseName, base, batchFile) {
  const batches = Object.entries(batchFile.batches);
  if (batchFile.set !== baseName) throw new Error(`batch file is for ${batchFile.set}, not ${baseName}`);
  const seen = new Set();
  for (const [, folders] of batches) for (const f of folders) {
    if (seen.has(f)) throw new Error(`${f} is in two batches`);
    seen.add(f);
  }
  const limited = (folders) => ({ ...base, only: folders,
    traps: Array.isArray(base.traps) ? base.traps.filter((t) => folders.some((f) => f.startsWith(t))) : base.traps });
  const sets = {};
  for (const [name, folders] of batches) sets[name] = limited(folders);
  return sets;
}

/** Whether a folder belongs to the set: every folder when the set has no `only` list. */
export function inSet(set, folder) {
  return !set.only || set.only.includes(folder);
}
