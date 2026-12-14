/*
 * Task 0139: the product names no AI model. A test tool that talks to a REAL AI server takes the server's link and the
 * model names from, in this order:
 *   1. the tool's own command-line option (the caller passes it in `overrides`),
 *   2. the app's environment variables SECUREDOC_AI_BASE_URL, SECUREDOC_AI_MODEL, SECUREDOC_AI_VISION_MODEL,
 *      SECUREDOC_AI_VISION_BASE_URL, SECUREDOC_AI_API_KEY,
 *   3. lexavault-ai.properties at the repository root (git-ignored; the keys securedoc.ai.base-url, securedoc.ai.model,
 *      securedoc.ai.vision.model, securedoc.ai.vision.base-url), the same file Start-LexaVault-Local.ps1 reads.
 * There is no built-in model name: a tool that needs one and finds none stops with a clear message (requireModel).
 *
 * The AI server is spoken to in the OpenAI-compatible chat format the app uses: POST {link}/v1/chat/completions and
 * GET {link}/v1/models. Server tuning (how long a model stays loaded, its context length) is the server's own setting.
 */
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const REPO_ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
export const AI_SETTINGS_FILE = join(REPO_ROOT, 'lexavault-ai.properties');

/** The key=value lines of lexavault-ai.properties (empty when the file is missing). */
export function readAiSettingsFile(file = AI_SETTINGS_FILE) {
  const settings = {};
  if (!existsSync(file)) return settings;
  for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
    if (line.trimStart().startsWith('#')) continue;
    const m = /^\s*([A-Za-z0-9.\-]+)\s*[=:]\s*(.*?)\s*$/.exec(line);
    if (m) settings[m[1]] = m[2];
  }
  return settings;
}

const first = (...values) => values.find((v) => typeof v === 'string' && v.trim() !== '')?.trim() ?? '';

/** The AI link and model names; a value not given anywhere is ''. */
export function aiSettings(overrides = {}, env = process.env, file = AI_SETTINGS_FILE) {
  const f = readAiSettingsFile(file);
  const baseUrl = first(overrides.baseUrl, env.SECUREDOC_AI_BASE_URL, f['securedoc.ai.base-url']);
  return {
    baseUrl,
    model: first(overrides.model, env.SECUREDOC_AI_MODEL, f['securedoc.ai.model']),
    visionModel: first(overrides.visionModel, env.SECUREDOC_AI_VISION_MODEL, f['securedoc.ai.vision.model']),
    visionBaseUrl: first(overrides.visionBaseUrl, env.SECUREDOC_AI_VISION_BASE_URL, f['securedoc.ai.vision.base-url'], baseUrl),
    apiKey: first(env.SECUREDOC_AI_API_KEY),
    // Task 0149: the standard reasoning_effort; local runs turn a thinking model's thinking off ("none"), as before 0139.
    reasoningEffort: first(overrides.reasoningEffort, env.SECUREDOC_AI_REASONING_EFFORT, f['securedoc.ai.reasoning-effort'], 'none'),
    file,
  };
}

/** The value, or a stop with a message that says where to name it. */
export function requireSetting(value, what, option) {
  if (value) return value;
  throw new Error(`No ${what} is named. Pass ${option}, set ${envName(what)}, or set ${propertyName(what)} in ${AI_SETTINGS_FILE}`
    + ' (not committed; see README.md, "AI settings"). The product and its test tools name no model.');
}
const envName = (what) => (what.includes('vision') ? 'SECUREDOC_AI_VISION_MODEL'
  : what.includes('link') ? 'SECUREDOC_AI_BASE_URL' : 'SECUREDOC_AI_MODEL');
const propertyName = (what) => (what.includes('vision') ? 'securedoc.ai.vision.model'
  : what.includes('link') ? 'securedoc.ai.base-url' : 'securedoc.ai.model');

/** The chat link of an AI link, as the app makes it. */
export function chatUrl(baseUrl) {
  const b = baseUrl.trim().replace(/\/+$/, '');
  if (b.endsWith('/chat/completions')) return b;
  return b.endsWith('/v1') ? `${b}/chat/completions` : `${b}/v1/chat/completions`;
}

/** The server's root (where /v1/models is asked). */
export function serverRoot(baseUrl) {
  return baseUrl.trim().replace(/\/+$/, '').replace(/\/chat\/completions$/, '').replace(/\/v1$/, '');
}

/**
 * One chat call in the OpenAI-compatible format. `body` holds model, messages and any of temperature, max_tokens,
 * response_format, seed. Returns the answer text, whether it was cut short (finish_reason "length") and the token counts.
 */
export async function chat(baseUrl, body, { apiKey = '', signal, reasoningEffort = '' } = {}) {
  const res = await fetch(chatUrl(baseUrl), {
    method: 'POST', signal,
    headers: { 'Content-Type': 'application/json', ...(apiKey ? { Authorization: `Bearer ${apiKey}` } : {}) },
    // Task 0149: sent when set, as the app does.
    body: JSON.stringify({ stream: false, ...(reasoningEffort ? { reasoning_effort: reasoningEffort } : {}), ...body }),
  });
  if (!res.ok) throw Object.assign(new Error(`AI server answered HTTP ${res.status}`), { status: res.status });
  const r = await res.json();
  const choice = r.choices?.[0] ?? {};
  return {
    content: choice.message?.content ?? '',
    cut: choice.finish_reason === 'length',
    promptTokens: r.usage?.prompt_tokens ?? null,
    completionTokens: r.usage?.completion_tokens ?? null,
  };
}

/**
 * Runs {@code fn} again after a server error (HTTP 5xx), at most {@code tries} times in all, waiting {@code waitMs}
 * between. {@code fn(n)} is told which try it is (1, 2, 3), so a retry may ask differently. Any other error, or the
 * last server error, is thrown. {@code onRetry(n, error)} is told of each retry.
 * The server's error text is never kept: it may quote the page.
 */
export async function retrying(fn, { tries = 3, waitMs = 20000, onRetry = () => {},
  sleep = (ms) => new Promise((r) => setTimeout(r, ms)) } = {}) {
  for (let n = 1; ; n++) {
    try {
      return await fn(n);
    } catch (e) {
      if (!(e?.status >= 500) || n >= tries) throw e;
      onRetry(n, e);
      await sleep(waitMs);
    }
  }
}

/** The answer-schema field of a chat request (the app's own form: name "answer", strict). */
export const jsonSchemaFormat = (schema) => ({ type: 'json_schema', json_schema: { name: 'answer', strict: true, schema } });

/** The model ids the server offers (GET /v1/models). */
export async function listModels(baseUrl, { apiKey = '' } = {}) {
  const res = await fetch(`${serverRoot(baseUrl)}/v1/models`, { headers: apiKey ? { Authorization: `Bearer ${apiKey}` } : {} });
  if (!res.ok) throw new Error(`AI server model list answered HTTP ${res.status}`);
  return ((await res.json()).data ?? []).map((m) => m.id);
}

/* ---------- stand-in AI server answers (for mocks) ---------- */

/** A chat answer in the OpenAI-compatible format, its content the given text. */
export const chatAnswer = (content, finishReason = 'stop') => JSON.stringify({
  choices: [{ index: 0, message: { role: 'assistant', content }, finish_reason: finishReason }],
  usage: { prompt_tokens: 100, completion_tokens: 50 },
});

/** A model list in the OpenAI-compatible format. */
export const modelList = (...ids) => JSON.stringify({ object: 'list', data: ids.map((id) => ({ id, object: 'model' })) });
