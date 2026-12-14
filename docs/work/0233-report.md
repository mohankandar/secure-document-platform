# Report 0233: connector fit check (Encompass, SharePoint, Box)

Date: 2026-12-05
Branch: `feature/0233-connectors-fit` from `next` `27dd2e7d`. Not merged (design chat 22:33).
Source: design chat 22:33 (owner 08:44: the three are required). No code; public vendor API docs only (no sign-ups, no keys).

## Done
- `docs/design/connectors-fit-check.md`: for each system, whether a destination profile (push) and a pull source fit today, what's missing (sign-in, folder/library/loan mapping, size limits, retries, audit), and what a dedicated connector would add. Gaps are written as general capabilities of the profile engine (independence rule), never as product code.
- Read: export and intake maps, `DestinationProfiles` (one run of per-document calls `:261-271`; sign-in passed on `:275-292`), `HttpPollingSourceAdapter` (own contract `:31`, no redirects `:45`, no OAuth2 `:149-151`), platform-integration 1.3.0's profile classes (multipart body, certificate credential and directory id, accepted-check-later, limits, inbound `API_POLL`), the 21 Nov integration decision. The design chat's `claude/Integration-Module-Design.md` is not on this machine.

## Result in short
- **SharePoint push fits today** with a client secret (folder, upload, columns in one per-document run); gaps: certificate sign-in pass-through, quickXorHash integrity (size-only until then).
- **Box push fits partly** (multipart fits); gaps: extra token-request parameters (`box_subject_type`/`id`), a second listed host (upload host), SHA-1 integrity.
- **Encompass push doesn't fit yet**: needs a step whose address and authorisation come from an earlier answer (media-server upload), possibly a password grant (to confirm), and an eFolder placeholder setting; the loan lookup by loan number fits as a once-per-case call.
- **Pull fits for none**: polling speaks only LexaVault's pickup contract; all three need inbound profiles (switch-over part 3) with OAuth2, a kept position, redirects to listed hosts, a "taken" step.
- Points marked *(confirm)* in the document need the vendor's current docs or a sandbox before building.

**Maps:** none changed (no code). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code (the document names the three systems as the task asks; nothing is built).
