# D-052: real identifiers in test strings

Design chat, 2026-12-20 22:59 (D's finding): four tests used a real company's name and its federal tax ID number.

## What changed

- `SsnLastFourPolicySupportTest` (2 tests) and `SensitiveCandidatePlausibilityPolicyTest` (2 tests) now use a made-up company
  name and a made-up ID. The ID keeps the two-seven shape the rule looks at (`SensitiveCandidatePlausibilityPolicy.java:269`)
  and uses a prefix that is not issued, so each test means what it meant.
- No other file in the repository held either value (searched over every tracked file).
- No history rewrite (owner's decision). The values are not repeated here, in the commit or in the queue.
- The `Contract #` value in `SensitiveCandidatePlausibilityPolicyTest` is a different, invented number, and is unchanged.

## Proof

| Command | Before | After |
|---|---|---|
| `mvn -B -Pdev-build -pl securedoc-api -am test -Dtest=SsnLastFourPolicySupportTest,SensitiveCandidatePlausibilityPolicyTest` | 28 + 6 passed | 28 + 6 passed |

A test-only change, so no test failed before it: there is no rule here that a test could prove. The product-name guard
passes.

No other product's name or behaviour in code.
