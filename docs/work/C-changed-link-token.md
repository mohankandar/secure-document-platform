# Approval-link test: change a token so it is always a different token

Not from a task file: a CI failure on A's slant-chain branch (run 50412706504, 18 Dec), in a test of C's area.

## Cause

`NotificationsAppPostgresTest.approvingThroughTheLinkIsTheNormalApprovalOnceAndOnlyForThatPerson` checks that a
changed token is refused (LINK_INVALID). It changed the token by replacing its last two characters with "AA". When a
token already ends in "AA", or when its last base64 character carries bits a decoder ignores, the "changed" token is
the same token: the decision is taken and the assertion fails. That happens about once in a thousand runs, on any
branch.

## Change

The test changes the token's first character instead (`changed(token)`): it always carries six bits of the token, so
the result is always a different token. Test code only; the server is unchanged, and so are the other checks.

## Proof

- CPU is booked: no local Maven. GitHub CI on this branch (run id in the queue post).
- No map holds this test's lines or describes this check; no map change needed (check-refs run before commit).

No other product's name or behaviour in code.
