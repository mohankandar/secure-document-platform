# LexaVault — Tenant AI Server / Model Configuration Guide

## Separate the two configurations

### Business redaction policy
Business Admin controls **what the tenant wants detected/redacted**, for example:

- SSN enabled
- DOB enabled
- Credit Score enabled
- Credit Card Number enabled
- `maskSsnLastFour=true`

This policy is stored as tenant business policy and is passed into the provider-neutral prompt builder at runtime.

### AI execution profile
IT/Platform/deployment configuration controls **where/how AI runs**:

- AI link (endpoint)
- model name
- timeout
- concurrency
- page retry
- optional deployment-managed bearer credential

These settings do not change the tenant's masking policy.

## The one connector

Since task 0139 there is one connector: the OpenAI-compatible chat format (`{link}/v1/chat/completions`, text and
page images). The product names no model. IT sets the AI link and the two model names at install in
`lexavault-ai.properties` beside the app (another place can be named with `SECUREDOC_AI_SETTINGS`) or in
`SECUREDOC_AI_*` environment variables, then restarts the app. The file's format and every setting are in the
repository `README.md`, "AI settings".

```properties
securedoc.ai.base-url=<the AI link>
securedoc.ai.model=<text model name, as the AI server names it>
securedoc.ai.vision.model=<vision model name>
# Optional: securedoc.ai.vision.base-url, securedoc.ai.api-key, securedoc.ai.reasoning-effort, securedoc.ai.pin-enabled
```

The vision model name also selects how that model is asked (task 0283): its own profile, shipped with the product
(`vision-profiles/` in the AI module), or, for a model with no profile of its own, the standard one. The startup line
`STARTUP_SETTINGS` shows which (`visionProfile=name/version/qualified`, `not-qualified` or `not-own`).
A profile also says how a value the model read is placed on the page (task 0283b): `placement=box` (the model's box
picks the row of its characters; the standard profile) or `placement=characters` (the box is never used: the value is
placed on every place its characters stand, and the final check lets it go only when its characters equal a value
covered on the same page). The same line shows it as `visionPlacement=box` or `characters`.

`securedoc.ai.provider` defaults to `openai-compatible`; `heuristic` (rules only) is for tests and tools. Any other
value, `ollama` included, is refused at start. With no link or no text model the app starts, the AI shows as "not
configured", and the pages that need it go to a person.

The connector accepts these link forms:

- `http://host:8000` -> `/v1/chat/completions`
- `http://host:8000/v1` -> `/v1/chat/completions`
- a full URL ending `/chat/completions` -> used directly

The API key is optional and is given as a deployment secret when the AI server needs bearer authentication.

Tuning that the connector sends or uses (all in `application.yml` under `securedoc.ai`, each with a `SECUREDOC_AI_*`
variable): `structured-output` (asks for the answer's JSON shape), `max-output-tokens`, `reasoning-effort`,
`page-batch-size`, `page-batch-max-characters`, `parallelism`, `page-max-attempts`, `timeout-seconds`. The context
length and how long a model stays loaded are not part of the chat format: they are set on the AI server itself.

Do not raise batch size or parallelism blindly. Benchmark on the deployment hardware and representative customer
documents using `../testing/AI_PERFORMANCE_BENCHMARK.md`.

## AI server pool

Pool mode is opt-in. A one-server deployment uses `base-url`. For HA/scale, configure servers that all offer the
**same exact model name**:

```text
SECUREDOC_AI_POOL_ENABLED=true
SECUREDOC_AI_POOL_NODE_URLS=ai-1=http://ai-node-1:8000,ai-2=http://ai-node-2:8000
SECUREDOC_AI_POOL_MAX_CONCURRENT_PER_NODE=1
SECUREDOC_AI_POOL_MAX_NODE_ATTEMPTS=2
SECUREDOC_AI_POOL_HEALTH_PROBE_TIMEOUT_MS=1500
SECUREDOC_AI_POOL_HEALTH_CHECK_INTERVAL_MS=5000
SECUREDOC_AI_POOL_CIRCUIT_OPEN_MS=10000
SECUREDOC_AI_POOL_QUEUE_WAIT_MS=5000
```

Pool behavior:

- `/v1/models` is the content-free readiness and model check; a server without the exact configured model is left out before customer text is sent;
- routing prefers the least-busy eligible server, rotating on ties;
- each server has a bounded number of documents at once;
- if all healthy servers are busy, the request waits only for the bounded queue window;
- infrastructure failures (`AI_UNAVAILABLE`, `AI_TIMEOUT`, `AI_RATE_LIMITED`) can fail over to another eligible server;
- a failed server is taken out for a bounded time and probed before it rejoins;
- once the page and pool attempts are used up, the error is marked non-retryable so the whole document is not replayed;
- Platform health reports how many pool servers are configured, reachable and model-ready, without prompts, answers or credentials.

There is **no automatic model substitution**. A reachable server with another model is treated as not ready. The
explicit secondary AI (`securedoc.ai.secondary-*`) is separate and must be deliberately configured.

### Operational ownership

For on-prem deployments, Platform Operations enables/governs the capability and supported provider/model guardrails; `TENANT_IT_ADMIN` owns the tenant/deployment endpoint configuration and day-to-day node operation. Business Admin does not manage infrastructure endpoints. In a future SaaS deployment, this same boundary allows Platform Operations to run shared platform pools while tenant profiles can select approved shared or dedicated capacity.

## Different provider/model per tenant

External deployment YAML/config can define profiles by trusted tenant UUID:

```yaml
securedoc:
  ai:
    tenant-profiles:
      "00000000-0000-0000-0000-000000000001":
        base-url: ${TENANT_A_AI_BASE_URL}
        model: ${TENANT_A_AI_MODEL}
        timeout-seconds: 180
        parallelism: 2

      "11111111-1111-1111-1111-111111111111":
        base-url: ${TENANT_B_AI_BASE_URL}
        model: ${TENANT_B_AI_MODEL}
        api-key: ${TENANT_B_AI_API_KEY:}
        timeout-seconds: 180
        parallelism: 4
```

The profile key comes from trusted tenant identity in the application request, not a production caller-controlled header.

A tenant profile may also override the pool controls. This supports an on-prem dedicated tenant pool now and a future SaaS shared/dedicated routing model without changing the application port:

```yaml
securedoc:
  ai:
    tenant-profiles:
      "00000000-0000-0000-0000-000000000001":
        model: ${TENANT_A_AI_MODEL}
        pool-enabled: true
        pool-node-urls: tenant-a-1=http://tenant-a-ai-1:8000,tenant-a-2=http://tenant-a-ai-2:8000
        pool-max-concurrent-per-node: 1
```

## Fail closed when every tenant must have its own AI

For a multi-tenant deployment where fallback to the default provider is forbidden:

```text
SECUREDOC_AI_REQUIRE_TENANT_PROFILE=true
```

or:

```yaml
securedoc:
  ai:
    require-tenant-profile: true
```

If a tenant does not have an explicit profile, AI processing fails as a technical dependency failure **before its document text is sent to the default endpoint**.

## Credentials

Do:

- inject API keys through environment/secrets management;
- keep credentials deployment-managed;
- restart/redeploy after V1 profile changes.

Do not:

- store AI credentials in Business Admin policy;
- put secrets in browser local/session storage;
- log API keys;
- expose them through Platform Admin payloads;
- add a browser credential editor for V1.

## Customer AI not OpenAI-compatible

If a customer provides an endpoint with a proprietary request/response protocol, implement one dedicated `SensitiveContentAnalysisPort` adapter for that protocol. Tenant redaction policy, prompt policy contract, finding merge, review, redaction and delivery do not need to change.
