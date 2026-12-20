# P1-C D2: a split with a file name or marker in any script is sent

Branch `p1/C-D2-split-header-names`, from next `f36583b3`. Finding: delivery must 2 in `docs/work/P1-C-delivery.md` (branch `p1/C-delivery-sweep`).

## What was wrong

A split sent over HTTP puts its original file name, routing marker and destination label in headers. Only CR and LF were replaced. Java's HTTP client refuses any header character above U+00FF, so a file name in Cyrillic, Greek, Chinese or Japanese threw an `IllegalArgumentException` while the request was being built, after the attempt had been recorded. The delivery service took that as an unexpected error, so the split was left UNCONFIRMED ("maybe received") although nothing had been sent, and it was never sent again.

## What changed

- `DerivedDestinationDeliveryAdapter.headerValue`: a value of printable ASCII is sent unchanged. Any other value is sent as an RFC 8187 extended value: `UTF-8''` followed by the percent-encoded UTF-8 bytes. That covers non-Latin-1 names, accented letters and line breaks. An ASCII value that itself starts with `UTF-8''` is encoded too, so it is never mistaken for an encoded one.
- `splitRequest` builds the whole request before anything is sent. If the HTTP client still refuses a value, the split is a clear "not sent": DELIVERY_DESTINATION_INVALID, no retry, ATTENTION_REQUIRED for IT. The message never contains the value.
- **A change on the wire for destinations:** names with Latin-1 accents used to go out as raw Latin-1 bytes; they now go out RFC 8187-encoded. Printable-ASCII names are unchanged. The design chat may want to name this in the destination guide.
- Map 06: the split HTTP request line, and line references shifted once from the base.

## Tests (written first)

`DerivedDestinationDeliveryAdapterTest`:
- `aFileNameOrMarkerInAnyScriptIsSentAsAnExtendedValue`: a Cyrillic and CJK file name, a marker with an accented letter and a label with CR/LF are all sent; each is encoded exactly; no header is injected; ASCII stays as it was.
- `headerValuesKeepPrintableAsciiAndEncodeTheRest`
- `aRequestThatCannotBeBuiltIsNotSentAndNotRetried`: a checksum value containing a line break is refused before sending; the refusal is not retryable and does not contain the value; the client is never called.

## Proof

All from `backend/`, offline, on a throwaway copy of the branch:

- Before the fix (adapter temporarily given the old behaviour: CR/LF replaced only, a refused header thrown as before): `mvn -o -q -Pdev-build -pl securedoc-infrastructure,securedoc-api -am clean test -Dtest=DerivedDestinationDeliveryAdapterTest -Dsurefire.failIfNoSpecifiedTests=false`: 12 run, 2 failures, 1 error, all three the new tests (`invalid header value` on the Cyrillic name; the refused value thrown as `IllegalArgumentException`; the `UTF-8''` prefix not encoded). The probe was then removed (checked: no probe line left).
- After: the same command, 12/12.
- Suites: `mvn -o -Pdev-build -pl securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS (6 min 7 s); domain 257, application 1763, infrastructure 744 (134 skipped), api 1827 (237 skipped), 0 failures. The skips are PostgreSQL tests without a test database and classes that need a local tool or an opt-in setting.
- After A's look on D1: the finding id was removed from the code comments here too. `DerivedDestinationDeliveryAdapterTest` was run again and passes.
- After A's second look: the ids came out of the three comment lines the change moved, and a value with a space at either end is now encoded too (HTTP drops such a space). `headerValuesKeepPrintableAsciiAndEncodeTheRest` gained both cases. `mvn -o -q -Pdev-build -pl securedoc-infrastructure,securedoc-api -am clean test -Dtest=DerivedDestinationDeliveryAdapterTest,DerivedDeliveryReceivedOrNotTest -Dsurefire.failIfNoSpecifiedTests=false`: 12/12 and 12/12.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
