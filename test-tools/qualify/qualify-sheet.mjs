// Task 0331 (design chat 10 Dec 09:50, OK 11 Dec 20:22): the qualification test every plug-in candidate passes before it
// is used (master plan §7a). Pure parts: the steps to run, and the sheet from their results. Counts only, never a value.
// Tested by qualify-sheet.test.mjs; run by qualify.mjs.
import { resultBlockLines } from '../owner-run/result-block.mjs';

/** The working sets (scored and tuned on) and the held-back sets (only scored, only with --final). */
export const WORKING_SETS = ['v6d', 'v6', 'v6e', 'ts1w', 'fs1w'];
export const HELD_BACK_SETS = ['ts1h', 'fs1h', 'ts2h', 'fs2h'];

/**
 * The steps, in order.
 * @param o { candidate, switches: { key: value }, final: boolean, finalNamed: string|null }
 */
export function planSteps(o) {
  if (!o.candidate || !/^[A-Za-z0-9._-]+$/.test(o.candidate)) throw new Error('STOPPED: --candidate <name> (letters, digits, . _ -)');
  if (o.final && !o.finalNamed) {
    throw new Error('STOPPED: held-back sets are scored only when the owner or the design chat names the run in the queue: '
      + '--final <queue line stamp, e.g. "2026-12-20 09:15">');
  }
  // The never-again library holds the 14 + 15 leak traps and every fixed case since (one replay list per reading).
  const steps = [
    { id: 'never-again', kind: 'library', run: `${o.candidate}-never-again` },
    { id: 'working', kind: 'round', sets: WORKING_SETS },
  ];
  if (o.final) steps.push({ id: 'held-back', kind: 'round', sets: HELD_BACK_SETS });
  return steps;
}

/**
 * owner-run --group-sets' line to groups. Fails closed: every set named exactly once, nothing else.
 */
export function parseSetGroups(stdout, sets) {
  const m = /^SET GROUPS: (.+)$/m.exec(String(stdout ?? ''));
  if (!m) throw new Error('STOPPED: owner-run --group-sets gave no SET GROUPS line');
  const groups = JSON.parse(m[1]);
  const named = groups.flat();
  if (named.length !== sets.length || sets.some((x) => !named.includes(x))) {
    throw new Error(`STOPPED: owner-run grouped ${named.join(',')} for ${sets.join(',')}`);
  }
  return groups;
}

/** A setting name to the environment variable Spring reads (securedoc.a-b.c -> SECUREDOC_AB_C). */
export function envOf(key) {
  if (!/^securedoc\.[a-z0-9.-]+$/.test(key)) throw new Error(`STOPPED: --switch ${key}: only securedoc.* settings`);
  return key.replace(/-/g, '').replace(/\./g, '_').toUpperCase();
}

/**
 * The sheet's lines per set, from a set's score-before-review.json (owner-run).
 * Stops: leaks and must-not wrongly covered (R1, R2). Stated: system review per 1,000, found but asked, seconds a page.
 */
export function setLine(set, score) {
  const t = score.totals ?? {};
  const v = score.v6 ?? {};
  const pages = (score.files ?? []).reduce((n, f) => n + (f.pages || 0), 0);
  const seconds = score.timing?.roundSeconds ?? null;
  return {
    set, cases: t.accepted ?? 0, leaks: t.leaks ?? 0, wronglyCovered: v.wronglyCovered ?? 0, mustNot: v.mustNot ?? 0,
    missed: v.missed ?? 0,
    systemPerThousand: v.reviewSplit?.systemPerThousand ?? null, truePerThousand: v.reviewSplit?.truePerThousand ?? null,
    stoppedPerThousand: v.reviewSplit?.stoppedPerThousand ?? null,
    foundButAsked: v.foundButAsked ? { items: v.foundButAsked.items, cases: v.foundButAsked.cases } : null,
    pages, secondsPerPage: seconds != null && pages ? Math.round((10 * seconds) / pages) / 10 : null,
  };
}

/** The trap line, from run-leak-traps' summary.json. Held = every trap held (a verification stop counts as held, 0289). */
export function trapLine(id, summary) {
  return { id, traps: summary.traps ?? 0, held: summary.held ?? 0, kept: (summary.kept ?? []).length,
    failed: (summary.failed ?? []).length, allHeld: (summary.traps ?? 0) > 0 && summary.held === summary.traps };
}

/** PASS only when every trap is held and no set leaks or wrongly covers a must-not value. A missing result is a FAIL. */
export function verdict(sheet) {
  const why = [];
  for (const t of sheet.traps) if (!t.allHeld) why.push(`${t.id}: ${t.held} of ${t.traps} held`);
  for (const s of sheet.sets) {
    if (s.leaks) why.push(`${s.set}: ${s.leaks} leaks`);
    if (s.wronglyCovered) why.push(`${s.set}: ${s.wronglyCovered} must-not values wrongly covered`);
  }
  for (const m of sheet.missing ?? []) why.push(`${m}: no result`);
  return { pass: why.length === 0, why };
}

/** The sheet as markdown. */
export function sheetMarkdown(sheet) {
  const v = verdict(sheet);
  const n = (x) => (x == null ? 'n/a' : String(x));
  return [
    `# Qualification: ${sheet.candidate}`, '',
    `Commit ${sheet.commit}; machine ${sheet.machine}; settings: ${Object.entries(sheet.switches).map(([k, x]) => `${k}=${x}`).join(', ') || 'as shipped'}${sheet.finalCheckVision === 'off' ? '; **final check vision OFF (test run, task 0338)**' : ''}.`,
    '', `**${v.pass ? 'PASS' : 'FAIL'}**${v.why.length ? `: ${v.why.join('; ')}` : ''} (stops: leaks and over-redaction; the rest is stated).`, '',
    '| Never again (traps and fixed cases) | Held | Kept | Failed |', '|---|---|---|---|',
    ...sheet.traps.map((t) => `| ${t.id} | ${t.held} of ${t.traps} | ${t.kept} | ${t.failed} |`), '',
    '| Set | Cases | Leaks | Must-not wrongly covered | Missed | System review per 1,000 (target ≤ 30) | True review per 1,000 | Stopped: IT per 1,000 | Found but asked (items / cases) | Seconds a page |',
    '|---|---|---|---|---|---|---|---|---|---|',
    ...sheet.sets.map((s) => `| ${s.set} | ${s.cases} | ${s.leaks} | ${s.wronglyCovered} of ${s.mustNot} | ${s.missed} | ${n(s.systemPerThousand)} | `
      + `${n(s.truePerThousand)} | ${n(s.stoppedPerThousand)} | ${s.foundButAsked ? `${s.foundButAsked.items} / ${s.foundButAsked.cases}` : 'n/a'} | ${n(s.secondsPerPage)} |`),
    '', 'Seconds a page = the round\'s time over its pages (all sets share one app run); per page class comes with C\'s stage 5 tool.',
    ...((sheet.blocks ?? []).length ? ['', '## Result block (owner 12 Dec)', '', ...sheet.blocks.flatMap((b) => resultBlockLines(b, true))] : []),
  ];
}
