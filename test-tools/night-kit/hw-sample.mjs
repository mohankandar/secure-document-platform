#!/usr/bin/env node
// Task 0299: samples what the AI server runs on during a night, because the product does not record it (finding F4).
//   node test-tools/night-kit/hw-sample.mjs --ai http://127.0.0.1:11434 --out hw.jsonl [--every 60]
// One JSON line a sample: the GPU's use (nvidia-smi, when there is one) and how many loaded models sit in GPU memory
// (the AI server's list of running models). Never a document or a value. Stop it with Ctrl+C.
import { execFileSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';

export function parseGpu(csv) {
  const first = csv.trim().split('\n')[0];
  if (!first) return null;
  const [util, mem] = first.split(',').map((x) => Number(x.trim()));
  return Number.isFinite(util) ? { gpuUtil: util, gpuMemMb: Number.isFinite(mem) ? mem : null } : null;
}

export function modelsInVram(ps) {
  const models = ps?.models ?? [];
  return { modelsLoaded: models.length, modelsInVram: models.filter((m) => (m.size_vram ?? 0) > 0).length };
}

async function sample(ai) {
  let gpu = null;
  try { gpu = parseGpu(execFileSync('nvidia-smi', ['--query-gpu=utilization.gpu,memory.used', '--format=csv,noheader,nounits'], { encoding: 'utf8' })); } catch { /* no GPU tool */ }
  let models = { modelsLoaded: null, modelsInVram: null };
  try { models = modelsInVram(await (await fetch(`${ai}/api/ps`)).json()); } catch { /* AI server not answering */ }
  return { at: new Date().toISOString(), ...(gpu ?? { gpuUtil: null, gpuMemMb: null }), ...models };
}

if (process.argv[1]?.endsWith('hw-sample.mjs')) {
  const a = { every: '60' };
  const argv = process.argv.slice(2);
  for (let i = 0; i < argv.length; i += 2) a[argv[i].replace(/^--/, '')] = argv[i + 1];
  if (!a.ai || !a.out) { console.error('STOPPED: --ai and --out are required'); process.exit(1); }
  for (;;) {
    appendFileSync(a.out, `${JSON.stringify(await sample(a.ai))}\n`);
    await new Promise((r) => setTimeout(r, Number(a.every) * 1000));
  }
}
