// Task 0166: made-up values with the shapes the rules check (issuable SSN, ABA routing number, ICAO MRZ check digits).
// Pure; the caller passes its own seeded digit source, so a set is the same for the same seed.

/** An SSN in the issued ranges (area not 000, 666 or 9xx; group not 00; serial not 0000), never the two sample numbers. */
export function issuableSsn(digits) {
  for (;;) {
    const area = digits(3); const group = digits(2); const serial = digits(4);
    if (['000', '666'].includes(area) || area.startsWith('9') || group === '00' || serial === '0000') continue;
    const ssn = `${area}-${group}-${serial}`;
    if (ssn === '123-45-6789' || ssn === '078-05-1120') continue;
    return ssn;
  }
}

/** ABA check: 3, 7, 1 weights over the nine digits, a multiple of 10. */
export function abaValid(r) {
  const w = [3, 7, 1, 3, 7, 1, 3, 7, 1];
  return /^\d{9}$/.test(r) && [...r].reduce((n, c, i) => n + Number(c) * w[i], 0) % 10 === 0;
}

/** A routing number with a valid ABA check digit and a first-two-digit range banks use (01-12, 21-32). */
export function aba(digits) {
  const first = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32];
  const head = String(first[Number(digits(2)) % first.length]).padStart(2, '0') + digits(6);
  for (let d = 0; d <= 9; d++) if (abaValid(head + d)) return head + d;
  throw new Error('no ABA check digit');
}

/** ICAO 9303 check digit: weights 7, 3, 1; digits as themselves, A-Z as 10-35, "<" as 0. */
export function icaoCheck(s) {
  const value = (c) => (c === '<' ? 0 : /\d/.test(c) ? Number(c) : c.charCodeAt(0) - 55);
  return String([...s].reduce((n, c, i) => n + value(c) * [7, 3, 1][i % 3], 0) % 10);
}

const pad = (s, n) => (s + '<'.repeat(n)).slice(0, n);

/**
 * A passport's two MRZ lines (TD3, 44 characters each). {@code valid} false: the date of birth's check digit is wrong.
 * Line 2: passport number 1-9, check 10, nationality 11-13, date of birth 14-19, check 20, sex 21, expiry 22-27, check 28,
 * personal number 29-42, check 43, overall check 44.
 */
export function mrz(surname, given, passport, born, valid = true) {
  const l1 = pad(`P<USA${surname}<<${given}`, 44);
  const dob = `${String(born.y).slice(2)}${String(born.m).padStart(2, '0')}${String(born.d).padStart(2, '0')}`;
  const expiry = '310101';
  const number = pad(passport, 9);
  const personal = pad('', 14);
  let dobCheck = icaoCheck(dob);
  if (!valid) dobCheck = String((Number(dobCheck) + 1) % 10);
  const body = `${number}${icaoCheck(number)}USA${dob}${dobCheck}F${expiry}${icaoCheck(expiry)}${personal}${icaoCheck(personal)}`;
  const composite = `${number}${icaoCheck(number)}${dob}${dobCheck}${expiry}${icaoCheck(expiry)}${personal}${icaoCheck(personal)}`;
  return [l1, `${body}${icaoCheck(composite)}`];
}
