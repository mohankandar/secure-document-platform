// The scorer's two rules for "is this a true value", shared by score-c.mjs (design chat 12 Dec 09:10: fix the scorer,
// not the rule). Made-up documents only.

export const comparable = (s) => String(s ?? '').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');

export const share = (a, b) => {
  const ix = Math.max(0, Math.min(a[0] + a[2], b[0] + b[2]) - Math.max(a[0], b[0]));
  const iy = Math.max(0, Math.min(a[1] + a[3], b[1] + b[3]) - Math.max(a[1], b[1]));
  return a[2] * a[3] > 0 ? (ix * iy) / (a[2] * a[3]) : 0;
};
export const over = (a, b) => share(a, b) >= 0.5 || share(b, a) >= 0.5;

/** The catalog kind an answer key's description names, for the kinds a set can switch off; null for the others. */
export function kindOfWhat(what) {
  const w = String(what).toLowerCase();
  if (/\bein\b|employer identification/.test(w)) return 'EIN';
  if (/\bitin\b/.test(w)) return 'ITIN';
  if (/passport/.test(w)) return 'PASSPORT_NUMBER';
  return null;
}

/** The set's switched-off kinds: its index settings, or the ones given on the command line (owner-run's expected file). */
export function kindsOff(index, given) {
  return new Set([...(index?.settings?.kinds_off ?? []), ...String(given ?? '').split(',').filter(Boolean)]);
}

/** The answer key's values that must be covered on this page: a switched-off kind is never one. */
export function trueValues(expected, off) {
  return expected.filter(([what]) => !off.has(kindOfWhat(what)));
}

/**
 * Is the text under an item a true value? Equal to one; or a piece (4+ characters) of a longer one only when the item
 * stands at that value's own place (placesOf gives the value's boxes on the page).
 */
export function isTrue(under, box, values, placesOf) {
  if (!under) return false;
  return values.some(([, v]) => {
    const c = comparable(v);
    if (c === under) return true;
    return under.length >= 4 && c.includes(under) && placesOf(v).some((b) => over(b, box));
  });
}
