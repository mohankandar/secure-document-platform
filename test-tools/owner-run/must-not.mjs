// Task 0235 (design chat 5 Dec 23:18; A's v6e analysis 22:52): how the scorer judges a must-not value (a value that must
// stay readable). Three changes from B's overnight benchmark:
//  - look-alike folding: OCR of the delivered page reads a generated VIN's 0 as O, 1 as I or l, 5 as S; a must-not value
//    is read and placed with those folded (must-not only: a value to cover is never read more loosely, so no leak hides);
//  - one place per occurrence: two must-not values with the same characters on one page (two signing dates) are judged
//    each at its own place, in reading order, never both at the first;
//  - 'reading differs': a value OCR places nowhere on the original page, that no reader reads on the delivered page and
//    that no finding covers is not "wrongly covered"; it has its own count in the scorecard (never counted as kept).
import { placeNear } from './review-cost.mjs';

const condense = (s) => String(s ?? '').toLowerCase().replace(/[^a-z0-9]/g, '');

/** Letters and digits only, lower case, with OCR's look-alikes made one: o → 0, i and l → 1, s → 5. */
export function foldLookAlikes(s) {
  return condense(s).replace(/o/g, '0').replace(/[il]/g, '1').replace(/s/g, '5');
}

/** The must-not value is in the text, look-alikes folded. Values under 4 letters and digits are never matched so. */
export function readableFolded(value, text) {
  const v = foldLookAlikes(value);
  return v.length >= 4 && foldLookAlikes(text).includes(v);
}

// B 15 Dec (design chat 09:02): a masked must-not ("**** **** **** 1234", "XXX-XX-1234") condenses to its visible
// digits, which also sit at the end of the full value they hide, often on the same page (ts1w-36: the full card
// printed sideways in the margin, read first). Such a value is placed only on a word whose digits stand alone: no
// digit right before or after them in the word, and no digits ending the word before it.
const MASK = /[*•●]|[xX]{2,}/;
function standAlone(words, v) {
  return (words ?? []).filter((x, i) => {
    const c = condense(x.text);
    const at = c.indexOf(v);
    if (at < 0) return true;
    if (/[0-9]/.test(c[at - 1] ?? '') || /[0-9]/.test(c[at + v.length] ?? '')) return false;
    return at > 0 || !/[0-9]$/.test(condense(words[i - 1]?.text));
  });
}

const overlaps = (a, b) => a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];

/**
 * The places of a value among the page's OCR words ({text, box}, in reading order), each once: the first place, then the
 * next among the words that place does not touch, and so on. With no place read exactly, the same with look-alikes
 * folded in both the words and the value.
 */
export function placesOf(words, value) {
  if (MASK.test(String(value ?? ''))) words = standAlone(words, condense(value));
  const all = (list, v) => {
    const out = [];
    let left = list ?? [];
    for (let guard = 0; guard < 20 && left.length; guard++) {
      const p = placeNear(left, v);
      if (!p) break;
      out.push(p);
      left = left.filter((w) => !overlaps(w.box, p));
    }
    return out;
  };
  const exact = all(words, value);
  if (exact.length) return exact;
  const folded = (words ?? []).map((w) => ({ ...w, text: foldLookAlikes(w.text) }));
  return all(folded, foldLookAlikes(value));
}

/** The place of the {@code k}-th (0-based) must-not value with these characters on the page, or null. */
export function placeOfOccurrence(words, value, k) {
  return placesOf(words, value)[k] ?? null;
}

/**
 * B 15 Dec (design chat 00:17 (2)): the place of the k-th must-not value, as {@link placeOfOccurrence}, except that a place
 * found only by a near match (one character off, review-cost.mjs placeNear) that misses the answer key's place for the
 * value is another value on the page (OCR skipped the real one; a birth date one dropped digit from the expiry date):
 * then null, so the value is judged at the key's place. A place whose words hold the value exactly is always kept.
 */
export function placeOfOccurrenceWithKey(words, value, k, keyBox) {
  const place = placeOfOccurrence(words, value, k);
  if (!place || !keyBox || overlaps(place, keyBox)) return place;
  const text = (words ?? []).filter((w) => overlaps(w.box, place)).map((w) => w.text).join(' ');
  const exact = condense(text).includes(condense(value)) || foldLookAlikes(text).includes(foldLookAlikes(value));
  return exact ? place : null;
}

/**
 * The state of one must-not value. {@code there}/{@code still}: read on the original / delivered page; {@code place}: its
 * place on the original (null: none); {@code coveredThere}: a delivered cover lies over that place; {@code finding}: the
 * finding at its place (only asked when it has none); {@code keyPlace}/{@code coveredAtKey}: the answer key's place and
 * whether a delivered cover lies over it (used only when OCR places it nowhere).
 */
export function mustNotState({ there, still, place, coveredThere, finding, keyPlace = null, coveredAtKey = false }) {
  if (place) return coveredThere ? 'wrongly covered' : 'kept';
  if (still) return 'kept';
  if (there && finding) return 'wrongly covered';
  // B 14 Dec (NOW B4, the "not scored" items): a value OCR places nowhere on a scanned page (dot matrix, fax, skew) is
  // judged at the answer key's place for it (the generator's clean page), as a placed value is; without one, as before.
  if (keyPlace) return coveredAtKey ? 'wrongly covered' : 'kept';
  if (!there) return 'unknown';
  return 'reading differs';
}

/** The answer key's place ([x0, y0, w, h], parts of the page) of each of a document's must-not values, or null. */
export function mustNotKeyPlaces(d) {
  return (d.must_not ?? []).map((_, i) =>
    (d.places ?? []).find((p) => p.list === 'must_not' && p.i === i)?.value_box ?? null);
}
