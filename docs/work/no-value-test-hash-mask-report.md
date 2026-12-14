# NoRedactedValueSavedTest: a report's hashes no longer trip the last-4 search (test only)

Design chat order 14 Dec 11:52 (2), after queue A's note at 11:45. Branch `fix/no-value-test-hash-mask`, from next `bfa948b5`.

## The flake

`aComplianceReportOfTheseRecordsHoldsNoValue` failed once in A's full suite: a fake value's last four digits ("7531", "5556" or "1962") turned up by chance inside a compliance report's random SHA-256. The test already left out random ids and times for the last-4 search, but not hashes. The report prints its content fingerprint in four ways: whole in the audit record and log ("fingerprint=…, fileSha256=…"), in groups of 4 wrapped over lines in the fingerprint block, without white space in the test's stripped copy of the PDF text, and as the footer's short form ("cacc 4c84 … d0a7"). Each 64-character hash holds a given 4-digit run with a chance of about 1 in 1,000, and each run checks two hashes per edition against three needles in several texts. That gives a failure every few dozen runs.

## The change (test code only)

- The test collects the `fingerprint` and `fileSha256` of each report it creates.
- For the last-4 needles only, `assertNoValueIn` also masks those known hashes in each printed form (`printed(hash)`: the hash's characters with any white space between them, or the footer's short form). Only these exact hashes are masked; no other hex text is, so a value printed beside a hash, or inside some other hash, is still found.
- New test `theLastFourAreStillFoundOutsideTheReportsKnownHashes`: the four printed forms pass; "last4=7531" beside the hash and an unknown hash holding 7531 still fail. Without the masking, its passing cases fail by construction (the hash holds "7531").

## Run

`mvn -o -B -q -T1 -Pdev-build -pl securedoc-api -am test -Dtest=NoRedactedValueSavedTest -Dsurefire.failIfNoSpecifiedTests=false`: 6 tests, 0 failures, 0 errors.

No product code and no map changed. No other product's name or behaviour in code.
