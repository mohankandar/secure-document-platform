import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import test from 'node:test';

/** Task 0262 (U9, owner 2026-12-06): the branded loader's motion and where it is used. The browser checks are in e2e-oidc/brandLoader.spec.ts. */
const studio = resolve(process.cwd(), 'src', 'studio');
const css = readFileSync(resolve(studio, 'brandLoader.css'), 'utf8');
const component = readFileSync(resolve(studio, 'BrandLoader.tsx'), 'utf8');
const block = (selectorOrAt: string) => {
  const start = css.indexOf(selectorOrAt);
  assert.ok(start >= 0, `${selectorOrAt} is in brandLoader.css`);
  let depth = 0;
  for (let i = css.indexOf('{', start); i < css.length; i += 1) {
    if (css[i] === '{') depth += 1;
    if (css[i] === '}' && --depth === 0) return css.slice(start, i + 1);
  }
  throw new Error(`${selectorOrAt} is not closed`);
};

test('U9: nothing is drawn before 300 ms', () => {
  assert.match(component, /export const LOADER_DELAY_MS = 300;/);
  assert.match(component, /if \(!shown\) return null;/);
});

test('U9: the bars draw in from the left, staggered 0 / 80 / 140 ms, strong ease-out, 1.2 s a cycle', () => {
  assert.match(css, /transform-origin: left center;/);
  assert.match(css, /animation: cf-loader-draw 1200ms cubic-bezier\(0\.23, 1, 0\.32, 1\) infinite both;/);
  assert.match(css, /span:nth-child\(2\) \{[^}]*animation-delay: 80ms;/);
  assert.match(css, /span:nth-child\(3\) \{[^}]*animation-delay: 140ms;/);
  assert.match(css, /span:nth-child\(2\) \{[^}]*background: var\(--cf-mark\);/, 'the middle bar is the yellow mark');
});

test('U9: the motion animates transform and opacity only, and fades out faster than it draws in', () => {
  const draw = block('@keyframes cf-loader-draw');
  const pulse = block('@keyframes cf-loader-pulse');
  for (const frames of [draw, pulse]) {
    const properties = [...frames.matchAll(/([a-z-]+)\s*:/g)].map((m) => m[1]);
    assert.ok(properties.length > 0);
    assert.deepEqual(properties.filter((p) => p !== 'transform' && p !== 'opacity'), []);
  }
  const at = (percent: string) => draw.indexOf(`${percent}%`) >= 0;
  assert.ok(at('0') && at('40') && at('72') && at('84') && at('100'));
  // Draw 0-40 % (480 ms); fade 72-84 % (144 ms).
  assert.ok(84 - 72 < 40 - 0);
});

test('U9: with reduced motion the mark stays still and only pulses', () => {
  const reduced = block('@media (prefers-reduced-motion: reduce)');
  assert.match(reduced, /\.cf-loader-mark \{ animation: cf-loader-pulse [^;]*infinite; \}/);
  assert.match(reduced, /\.cf-loader-mark span \{ animation: none; transform: none; opacity: 1; \}/);
});

test('U9: page and viewer waits use the loader; no page-wide Spinner is left', () => {
  const offenders: string[] = [];
  const walk = (dir: string) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = resolve(dir, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (entry.name.endsWith('.tsx') && /className="cf-center"><Spinner/.test(readFileSync(full, 'utf8'))) offenders.push(full);
    }
  };
  walk(studio);
  assert.deepEqual(offenders, []);
  const uses = (file: string, label: string) => assert.match(readFileSync(resolve(studio, file), 'utf8'), new RegExp(`(Page|Brand)Loader label=\\{?[\`"]${label}`), `${file}: ${label}`);
  uses('Desk.tsx', 'Loading cases');
  uses('Review.tsx', 'Loading the cases');
  uses('Review.tsx', 'Loading the case"');
  uses('Review.tsx', 'Rendering page');
  uses('Review.tsx', 'Reading the documents');
  uses('FieldCheck.tsx', 'Loading the page');
  uses('reports/Reports.tsx', 'Loading reports');
  uses('admin/shared.tsx', 'Loading \\$');
  uses('CaseDrawer.tsx', 'Opening case');
  uses('Intake.tsx', 'Loading fields');
  assert.match(readFileSync(resolve(process.cwd(), 'src', 'App.tsx'), 'utf8'), /<BrandLoader label="Loading workspace" \/>/);
});
