/**
 * Owner 15 Dec 16:07: every proof also runs with a narrow kind list, not only with every kind on.
 * --kinds-only SSN,CREDIT_CARD_NUMBER saves the round's entity policy with exactly these kinds on and every other kind
 * off, the way a Business Admin would. Kinds the server keeps on whatever the policy says (card, CVV, PIN) stay on; the
 * round says so instead of failing, since no entity can turn them off.
 */

/** The kinds the option names, or null when the option is absent. An empty list is refused: it would switch every kind off. */
export function kindsOnlyOf(args) {
  const i = args.indexOf('--kinds-only');
  if (i < 0) return null;
  const kinds = String(args[i + 1] ?? '').split(',').map((k) => k.trim()).filter(Boolean);
  if (!kinds.length || kinds.some((k) => k.startsWith('--'))) throw new Error('--kinds-only needs a list of kinds, e.g. SSN,CREDIT_CARD_NUMBER');
  return [...new Set(kinds)];
}

/** The policy to save: the entity's own, with only these kinds enabled. The server's locked list is never sent back. */
export function kindsOnlyPolicy(policy, kinds) {
  const { lockedItemsOn, ...rest } = policy;
  return { ...rest, enabledEntityTypes: [...kinds] };
}

/**
 * What the catalog says after saving, against what was asked: kinds asked for but still off, and kinds on that were not
 * asked for and are not locked. The round stops on either.
 */
export function kindsOnlyMismatch(asked, on, locked) {
  return {
    missing: asked.filter((k) => !on.includes(k)),
    extra: on.filter((k) => !asked.includes(k) && !locked.includes(k)),
  };
}

/** Plain words for the round's log: which kinds are on, and which of them only because the server locks them. */
export function kindsOnlyLine(asked, locked) {
  const lockedExtra = locked.filter((k) => !asked.includes(k));
  return `Kinds on for the round's entity: only ${asked.join(', ')}`
    + (lockedExtra.length ? ` (and ${lockedExtra.join(', ')}, which the server keeps on)` : '') + '; every other kind off.';
}
