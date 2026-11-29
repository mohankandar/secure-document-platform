import assert from 'node:assert/strict';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';
import test from 'node:test';

/**
 * The frontend's build guardrails. Task 0117 (owner 2026-11-28) removed the old screens and the old UI framework
 * (PageScaffold, components/ui), and with them the checks that only covered those. What stays covers every screen.
 */
const frontendRoot = resolve(process.cwd());
const source = (relative: string) => readFileSync(resolve(frontendRoot, relative), 'utf8');

/** CSS custom properties cannot be @media thresholds, so the breakpoints are governed here. */
const BREAKPOINTS_PX = [640, 768, 900, 1024, 1200, 1280, 1400] as const;

test('tokens.css is the only CSS file allowed to contain raw hex colors', () => {
  const cssRoots = [resolve(frontendRoot, 'src')];
  const offenders: string[] = [];
  const walk = (dir: string) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = resolve(dir, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (entry.name.endsWith('.css') && entry.name !== 'tokens.css') {
        if (/#[0-9a-fA-F]{3,8}\b/.test(readFileSync(full, 'utf8'))) offenders.push(full);
      }
    }
  };
  cssRoots.forEach(walk);
  assert.deepEqual(offenders, [], `Raw colors must be replaced with SecureDocs tokens: ${offenders.join(', ')}`);
});

test('visual tokens load before application CSS', () => {
  const main = source('src/main.tsx');
  const tokens = main.indexOf("import './tokens.css'");
  const appCss = main.indexOf("import './index.css'");
  assert.ok(tokens >= 0 && appCss > tokens, 'tokens.css must be imported before index.css.');
});

test('OIDC session continuity acceptance script ships identically in root and testing scripts', () => {
  const rootScript = resolve(frontendRoot, '..', '..', 'Test-LexaVault-OidcSessionContinuity.ps1');
  const testScript = resolve(frontendRoot, '..', '..', 'scripts', 'testing', 'Test-LexaVault-OidcSessionContinuity.ps1');
  assert.ok(existsSync(rootScript), 'Root OIDC session continuity script must be packaged.');
  assert.ok(existsSync(testScript), 'Testing OIDC session continuity script must be packaged.');
  assert.equal(readFileSync(rootScript, 'utf8'), readFileSync(testScript, 'utf8'), 'OIDC script copies must not drift.');
});

test('responsive CSS uses only the documented breakpoint set', () => {
  const allowed = new Set(BREAKPOINTS_PX.map(String));
  const offenders: string[] = [];
  const walk = (dir: string) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = resolve(dir, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (entry.name.endsWith('.css')) {
        const css = readFileSync(full, 'utf8');
        for (const match of css.matchAll(/@media\s*\([^)]*(?:max|min)-width\s*:\s*(\d+)px/g)) {
          if (!allowed.has(match[1])) offenders.push(`${full}:${match[1]}px`);
        }
      }
    }
  };
  walk(resolve(frontendRoot, 'src'));
  assert.deepEqual(offenders, [], `Use only the SecureDocs breakpoint contract: ${offenders.join(', ')}`);
});

test('framework guardrail is wired into the normal repository build', () => {
  const buildScript = resolve(frontendRoot, '..', '..', 'Build-LexaVault-All.ps1');
  assert.ok(existsSync(buildScript), 'Build-LexaVault-All.ps1 must be packaged.');
  const body = readFileSync(buildScript, 'utf8');
  assert.match(body, /npm run test:ui-framework/, 'Normal LexaVault build must execute the UI framework contract.');
});

test('standalone framework verification scripts ship identically in root and scripts/testing', () => {
  const rootScript = resolve(frontendRoot, '..', '..', 'Test-LexaVault-UiFramework.ps1');
  const testScript = resolve(frontendRoot, '..', '..', 'scripts', 'testing', 'Test-LexaVault-UiFramework.ps1');
  assert.ok(existsSync(rootScript), 'Root UI framework verification script must be packaged.');
  assert.ok(existsSync(testScript), 'Testing UI framework verification script must be packaged.');
  assert.equal(readFileSync(rootScript, 'utf8'), readFileSync(testScript, 'utf8'), 'UI framework verification script copies must not drift.');
});
