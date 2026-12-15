/**
 * Task 0289: a held-back set (SETS[x].heldBack) is the January final score's set (R3). Nobody tunes on it: it is scored
 * only when asked for by name with --held-back, and alone (never combined with a working set, whose detail would sit beside
 * it). Its scorecard shows the scores only (owner-run's markdown leaves out the per-case and per-file lines).
 *
 * Returns why the round must stop, or null when it may run.
 */
export function heldBackRefusal(names, sets, asked) {
  const held = names.filter((n) => sets[n]?.heldBack);
  if (!held.length) return asked ? '--held-back given, but no held-back set was named' : null;
  if (!asked) return `${held.join(', ')} is held back (task 0289): score it only on purpose, with --held-back`;
  // Design chat 14 Dec 22:50 (owner's go): a held-out working 10 (heldOutOf, set-batches.mjs) runs with every earlier set
  // replayed beside it, each set on its own line. Only the January final sets (held back without heldOutOf) stay alone.
  const final = held.filter((n) => !sets[n].heldOutOf);
  if (final.length && names.length > 1) return `${final.join(', ')} is held back: run it alone, not with ${names.filter((n) => !final.includes(n)).join(', ')}`;
  return null;
}
