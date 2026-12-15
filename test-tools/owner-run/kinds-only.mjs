/**
 * Owner 15 Dec 16:07: every proof also runs with a narrow kind list, not only with every kind on.
 * --kinds-only SSN,CREDIT_CARD_NUMBER saves the round's entity policy the way a Business Admin would, with exactly
 * these kinds on and every other kind off. With --unnamed-kinds-default as well, the named kinds are switched on and
 * every other kind keeps the state the entity's default policy gives it.
 * The check reads the entity's catalog as the product stores it: no kind is assumed to be on.
 */

/** The narrow list and how unnamed kinds are treated, or null when the option is absent. An empty list is refused. */
export function kindsOnlyOf(args) {
  const i = args.indexOf('--kinds-only');
  if (i < 0) return null;
  const kinds = String(args[i + 1] ?? '').split(',').map((k) => k.trim()).filter(Boolean);
  if (!kinds.length || kinds.some((k) => k.startsWith('--'))) throw new Error('--kinds-only needs a list of kinds, e.g. SSN,CREDIT_CARD_NUMBER');
  return { kinds: [...new Set(kinds)], keepDefaults: args.includes('--unnamed-kinds-default') };
}

/** The policy to save: the entity's own, with the kinds enabled as asked. The server's locked list is never sent back. */
export function kindsOnlyPolicy(policy, { kinds, keepDefaults }) {
  const { lockedItemsOn, ...rest } = policy;
  const enabled = keepDefaults ? [...new Set([...(policy.enabledEntityTypes ?? []), ...kinds])] : [...kinds];
  return { ...rest, enabledEntityTypes: enabled };
}

/**
 * The catalog after saving, against what was asked: named kinds still off, and kinds on that should not be (any
 * unnamed kind; with keepDefaults, an unnamed kind that was off before). The round stops on either.
 */
export function kindsOnlyMismatch({ kinds, keepDefaults }, on, onBefore) {
  const allowed = keepDefaults ? new Set([...kinds, ...onBefore]) : new Set(kinds);
  return { missing: kinds.filter((k) => !on.includes(k)), extra: on.filter((k) => !allowed.has(k)) };
}

/** Plain words for the round's log, from the catalog as saved. */
export function kindsOnlyLine({ kinds, keepDefaults }, on) {
  return keepDefaults
    ? `Kinds on for the round's entity: ${kinds.join(', ')} switched on, every other kind at its default (on now: ${on.join(', ')}).`
    : `Kinds on for the round's entity: exactly ${kinds.join(', ')}; every other kind off (catalog: ${on.join(', ')}).`;
}
