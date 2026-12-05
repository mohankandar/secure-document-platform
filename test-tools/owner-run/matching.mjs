// Task 0183 follow-up (B, 3 Dec): how the scorer decides that a value is readable in a page's reading. Moved out of
// owner-run.mjs so it can be tested (matching.test.mjs). Values are synthetic test data.

/** Lower case, letters and digits only. */
export const condense = (s) => s.toLowerCase().replace(/[^a-z0-9]/g, '');

/**
 * Is this value readable in this text, and how often? Dashes, other marks and case don't matter, nor spaces inside the
 * value. A number must not run into other digits: a digit right before or after it, or with only marks between (no
 * space), makes it part of a longer number. A space ends a number: "WI 96584557 16" reads the state id 96584557 (16 is
 * the W-2's next box). Before this, spaces were taken out first and that line read as 9658455716, so a value still on
 * the page was scored covered; a leak written that way would have been missed too.
 */
export function occurrences(expected, text) {
  const v = condense(expected.value);
  if (!v) return 0;
  // A short number (a CVV, a score) counts only next to its label.
  if (expected.label) return (text.match(new RegExp(`${expected.label}\\W{0,4}${v}(?!\\d)`, 'gi')) ?? []).length;
  if (expected.inside) return condense(text).split(v).length - 1;
  // A condensed value has letters and digits only, so it needs no escaping.
  const pattern = new RegExp(v.split('').join('[^a-z0-9]*'), 'gi');
  const number = /^\d/.test(v) || /\d$/.test(v);
  let n = 0;
  for (const line of text.split(/\r?\n/)) {
    pattern.lastIndex = 0;
    for (let m = pattern.exec(line); m; m = pattern.exec(line)) {
      pattern.lastIndex = m.index + 1;
      const before = line.slice(0, m.index);
      const after = line.slice(m.index + m[0].length);
      const runsIn = (/^\d/.test(v) && /\d[^\sa-z0-9]*$/i.test(before)) || (/\d$/.test(v) && /^[^\sa-z0-9]*\d/i.test(after));
      if (!number || !runsIn) n++;
    }
  }
  return n;
}

export const readable = (expected, text) => occurrences(expected, text) > 0;
