# Report 0245: reading fallbacks were answers cut short

Date: 2026-12-06
Branch: `feature/0245-reading-truncated`, from `feature/0244-labels-after` (`bb046530`). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight).
Source: design chat 6 Dec 03:38 (QUEUE-C), after B 03:16: the reading fallbacks are now `IOException: fixed content-length: N, bytes received: M`, answers that end before their stated length.

## Cause
- Reproduced without docTR: the service with a fake engine that answers 40,000 words (5.7 MB), and a client that reads one second late (as a busy app does).
- On Windows the service's write returned at once: the whole answer went into the system's send buffer before the client had read anything. The client then received all but some kilobytes; the rest stalled, and the connection was reset about 20 s later. With and without bytes left unread by the service, every run: 5,654,017 to 5,696,346 of 5,701,936 bytes.
- A gentle close alone (end our side, read what is left, then close) did not change it, nor did a 64 KB send buffer. With no send buffer (`SO_SNDBUF` 0) Windows hands the answer over as the client reads it: the whole answer, the connection ended normally after 1.1 s.

## Change
- `reading-service/reading_service.py`, `ReadingServer`:
  - `get_request`: each connection gets no send buffer, on Windows only (other systems keep theirs).
  - `shutdown_request`: closes gently: ends its side, reads and drops what the client still sends for at most `LINGER_SECONDS` (2 s), then closes (a socket closed with unread bytes is reset on Windows).
- `ReadingServiceClient.sendWithOneRetry`: a read that fails with an IOException is sent once more before the page falls back (a read is idempotent), logged `READING_SERVICE_RETRY cause=<class>/<class>:<safe message>`. A timeout is not retried (the page already waited its time). The fallback after a second failure is as before (`CONNECT_FAILED` with the cause).
- Neither changes what is read or covered.
- The running docTR service (B's, port 8765) still runs the old file until it is restarted. The client retry works without that.

## Tests
- Python `test_reading_service.WholeAnswerTest` (1): the whole 5.7 MB answer arrives to a client that reads late and sent bytes past its length. **Red** on the old service (5,696,992 of 5,701,936 bytes), green now. `python -m unittest test_reading_service`: 16 passed. `python -m unittest test_doctr_engine`: 13 passed (3 skipped: no docTR models in the test).
- Java `ReadingRetry0245Test` (3), a fake service on a plain socket: an answer cut once is read on the retry; cut twice, the fallback as before (`CONNECT_FAILED`, `IOException...`, two requests); a whole answer is sent once. The first two **red** on the old client (its file put back from git, run, the new one copied back), the third green both ways.
- `Task0236SafeMessageTest` (3) unchanged and green.
- `mvn -o -B -Pdev-build test -pl securedoc-api -am` (below-normal priority): domain 176, application 998, infrastructure 390 (107 skipped: database tests without a Postgres), API 1263 (168 skipped), 0 failed.

**Maps:** `01-detection/04-ocr-vision.md` (0245 line under 0218). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
