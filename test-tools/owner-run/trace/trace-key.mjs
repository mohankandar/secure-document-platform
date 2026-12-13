// Design chat 13 Dec 10:47 item 2: the page's answer-key lines at the top of each trace file, written by owner-run
// after the run (the application never sees the key). One KEY line per value the made set prints on the page:
//   KEY list=cover|must-not|unreadable kind="..." text="..." box=x0,y0,w,h label="..." label_box=x0,y0,w,h
// box and label_box are parts of the page from the generator's `places` (where the value ends up on the page written);
// a value the generator could not place has no box; a value in running text has no label. Values are in the file:
// made-up sets only.
import { readFileSync, writeFileSync } from 'node:fs';
import { boxText, quote } from './trace-lines.mjs';

/** The KEY lines for one page of one document of the set's key (_index.json / expected.json shape). */
export function keyLines(doc, page) {
  const placeOf = new Map((doc.places ?? []).map((p) => [`${p.list}:${p.i}`, p]));
  const lines = [];
  const add = (list, listName, entries) => entries.forEach((e, i) => {
    if (e[2] !== page) return;
    const p = placeOf.get(`${listName}:${i}`);
    let s = `KEY list=${list} kind=${quote(e[0])} text=${quote(e[1])}`;
    if (p?.value_box) s += ` box=${boxText(p.value_box)}`;
    if (p?.label) s += ` label=${quote(p.label)}`;
    if (p?.label_box) s += ` label_box=${boxText(p.label_box)}`;
    lines.push(s);
  });
  add('cover', 'expected', doc.expected ?? []);
  add('must-not', 'must_not', doc.must_not ?? []);
  for (const [kind, value, pg, box] of doc.not_human_readable ?? []) {
    if (pg === page) lines.push(`KEY list=unreadable kind=${quote(kind)} text=${quote(value)}${box ? ` box=${boxText(box)}` : ''}`);
  }
  return lines;
}

/** The text with its key block put at the top (replacing an older key block, so writing twice changes nothing). */
export function withKey(text, header, lines) {
  const block = [`BEGIN-KEY ${header}`, ...lines, 'END-KEY', ''].join('\n');
  const rest = text.replace(/^BEGIN-KEY[^\n]*\n[\s\S]*?^END-KEY\r?\n?/m, '');
  return block + rest;
}

export function writeKey(file, doc, page, setName) {
  const text = readFileSync(file, 'utf8');
  const lines = keyLines(doc, page);
  writeFileSync(file, withKey(text, `set=${setName} document=${quote(doc.file)} page=${page} values=${lines.length}`, lines));
  return lines.length;
}
