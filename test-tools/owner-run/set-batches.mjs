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
  // Owner 14 Dec 08:56: the fixed working set (local runs are 10 contracts only) is a name for one batch, never a
  // batch of its own, so its runs stay comparable with that batch's baselines. Fail closed on an unknown batch.
  for (const [name, batch] of Object.entries(batchFile.working ?? {})) {
    if (!sets[batch]) throw new Error(`working set ${name} names ${batch}, which is not a batch`);
    if (sets[name]) throw new Error(`working set ${name} has a batch's name`);
    sets[name] = { ...sets[batch], workingOf: batch };
  }
  // NOW B5 (design chat 14 Dec 12:36): a held-out set, 10 contracts picked like a working set's batch but from the other
  // batches, kept untouched: never run while tuning, never tuned on. It is held back (held-back.mjs): owner-run refuses
  // it without --held-back; with it, it may run beside the earlier sets (design chat 14 Dec 22:50); its scorecard shows the scores only.
  for (const [name, { of, only }] of Object.entries(batchFile.held_out ?? {})) {
    if (sets[name]) throw new Error(`held-out set ${name}: the name is taken`);
    const working = sets[of];
    if (!working?.workingOf) throw new Error(`held-out set ${name} names ${of}, which is not a working set`);
    for (const f of only) {
      if (working.only.includes(f)) throw new Error(`held-out set ${name}: ${f} is in ${of}`);
      if (!seen.has(f)) throw new Error(`held-out set ${name}: ${f} is in no batch`);
    }
    sets[name] = { ...limited(only), heldBack: true, heldOutOf: of };
  }
  return sets;
}

/** Whether a folder belongs to the set: every folder when the set has no `only` list. */
export function inSet(set, folder) {
  return !set.only || set.only.includes(folder);
}
