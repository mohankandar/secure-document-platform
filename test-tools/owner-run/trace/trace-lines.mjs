// Design chat 13 Dec 10:47 (owner 10:27-10:56, worker trace option B): reading the per-page trace files the application
// writes in test runs (A's line format, MERGE-SLOT 13 Dec 10:51). One event per line: a verb, then KEY=value fields;
// values with spaces are in double quotes with \" escaped. Lines between BEGIN-ANSWER and END-ANSWER (the AI's words,
// kept for replay) and between BEGIN-KEY and END-KEY (the answer key, written by trace-key.mjs) are never events.

const VERBS = new Set(['READ', 'WORD', 'ROUTE', 'PROPOSE', 'DROP', 'PROOF', 'DECIDE', 'ASK', 'ANSWER', 'HOLD', 'FINAL', 'KEY']);

/** The fields of one line: { verb, fields }; null for a line that is not an event (header text, blank, unknown verb). */
export function parseLine(line) {
  const m = /^([A-Z]+)(\s|$)/.exec(line);
  if (!m || !VERBS.has(m[1])) return null;
  const fields = {};
  const re = /([a-z_]+)=("((?:[^"\\]|\\.)*)"|\S*)/g;
  let f;
  while ((f = re.exec(line.slice(m[1].length))) !== null) {
    fields[f[1]] = f[3] !== undefined ? f[3].replace(/\\(.)/g, '$1') : f[2];
  }
  return { verb: m[1], fields };
}

/** [x0, y0, w, h] from "x0,y0,w,h"; null when absent or not four numbers. */
export function parseBox(s) {
  if (!s) return null;
  const n = String(s).split(',').map(Number);
  return n.length === 4 && n.every(Number.isFinite) ? n : null;
}

/** A field value as written: quoted when it has a space, a quote or is empty. */
export function quote(v) {
  const s = String(v ?? '');
  return /[\s"]/.test(s) || s === '' ? `"${s.replace(/(["\\])/g, '\\$1')}"` : s;
}

export function boxText(b) {
  return b.map((x) => Number(x).toFixed(4)).join(',');
}

/** The events of a whole file, in order, skipping the answer and key blocks. */
export function parseTrace(text) {
  const events = [];
  let skip = null;
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trimEnd();
    if (skip) {
      if (line.startsWith(skip)) skip = null;
      continue;
    }
    if (line.startsWith('BEGIN-ANSWER')) { skip = 'END-ANSWER'; continue; }
    if (line.startsWith('BEGIN-KEY')) { skip = 'END-KEY'; continue; }
    const e = parseLine(line);
    if (e) events.push(e);
  }
  return events;
}

/** The key lines of a file (between BEGIN-KEY and END-KEY), parsed. */
export function parseKey(text) {
  const m = /^BEGIN-KEY[^\n]*\n([\s\S]*?)^END-KEY/m.exec(text);
  if (!m) return [];
  return m[1].split(/\r?\n/).map(parseLine).filter((e) => e && e.verb === 'KEY');
}
