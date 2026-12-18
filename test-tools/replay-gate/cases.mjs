// The replay gate's case set: each page of a kept trace, with the test PDF it came from and the folder holding
// the AI's and the vision model's recorded answers for it. A file that is not found exactly once is refused.
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';

function pdfsUnder(dir) {
  const found = new Map();
  const walk = (d) => {
    for (const name of readdirSync(d)) {
      const p = join(d, name);
      if (statSync(p).isDirectory()) walk(p);
      else if (name.toLowerCase().endsWith('.pdf')) found.set(name, [...(found.get(name) ?? []), p]);
    }
  };
  walk(dir);
  return found;
}

/** The trace run's file folders (<run>/installed_<id>/<file>.pdf/) with their page numbers. */
export function tracedFiles(runDir) {
  const files = [];
  for (const worker of readdirSync(runDir).filter((d) => d.startsWith('installed_'))) {
    for (const file of readdirSync(join(runDir, worker)).filter((f) => f.toLowerCase().endsWith('.pdf'))) {
      const dir = join(runDir, worker, file);
      const pages = readdirSync(dir)
        .filter((d) => /^page-\d+$/.test(d) && existsSync(join(dir, d, 'trace.json')))
        .map((d) => Number(d.slice(5)))
        .sort((a, b) => a - b);
      if (pages.length) files.push({ file, answers: dir, pages });
    }
  }
  return files;
}

/**
 * The cases for the corpus: config.runs is a list of { trace: <run folder>, pdfs: <set's test-pdfs folder> };
 * config.files adds single files as { pdf: <path under test-pdfs>, answers: <bundle file folder>, pages }.
 * A file traced by more than one run is replayed once, from the first run listed.
 */
export function corpusCases(config, testPdfsRoot) {
  const cases = new Map();
  const refused = [];
  for (const run of config.runs) {
    const setDir = join(testPdfsRoot, run.pdfs);
    const pdfs = pdfsUnder(setDir);
    for (const t of tracedFiles(run.trace)) {
      const matches = pdfs.get(t.file) ?? [];
      if (matches.length !== 1) {
        refused.push(`${t.file}: ${matches.length} matches in ${run.pdfs}`);
        continue;
      }
      const pdf = relative(testPdfsRoot, matches[0]).replace(/\\/g, '/');
      if (!cases.has(pdf)) cases.set(pdf, { pdf, pages: t.pages, answers: t.answers });
    }
  }
  for (const f of config.files ?? []) {
    if (cases.has(f.pdf)) continue;
    if (!existsSync(join(testPdfsRoot, f.pdf))) refused.push(`${f.pdf}: not in the test PDFs`);
    else if (!existsSync(f.answers)) refused.push(`${f.pdf}: its answers folder is gone`);
    else cases.set(f.pdf, { pdf: f.pdf, pages: f.pages, answers: f.answers });
  }
  return { cases: [...cases.values()].sort((a, b) => a.pdf.localeCompare(b.pdf)), refused };
}

export function loadCorpus(path) {
  const config = JSON.parse(readFileSync(path, 'utf8'));
  if (!Array.isArray(config.runs) || config.runs.some((r) => !r.trace || !r.pdfs)) {
    throw new Error(`a corpus lists runs as { trace, pdfs }: ${path}`);
  }
  if ((config.files ?? []).some((f) => !f.pdf || !f.answers || !Array.isArray(f.pages))) {
    throw new Error(`a corpus lists files as { pdf, answers, pages }: ${path}`);
  }
  return config;
}
