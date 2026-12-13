# 0351 design note: Platform Operations "Engine settings"

For the design chat's OK before any code. Task from the design chat on 13 Dec at 10:56 (owner 10:51-10:54, DECISIONS 13 Dec 10:54). The design chat called it 0350, but A already uses 0350 for the worker trace, so this note uses **0351** (QUEUE-C 11:1x question).

Branch `feature/0351-engine-settings`, from `next` `831e6c64`. This note is the branch's only content so far.

## 1. What the page is

A page for the **7 real choices**, the parts of the engine that can be swapped. It never shows a trial switch or a safety check.

| # | Choice | Values | Default | One sentence (as shown) |
|---|---|---|---|---|
| 1 | Scan text reader | docTR (through the reading service) | docTR | Reads the words on scanned pages. |
| 2 | Sideways reader | Tesseract | Tesseract | Reads text printed sideways or upside down. |
| 3 | Picture AI model | the models the picture AI server offers | the install's model | Looks at each page picture and proposes what is sensitive. |
| 4 | Text AI model | the models the text AI server offers | the install's model | Reads the page text and proposes what is sensitive. |
| 5 | Docling page understanding | on / off | off | Finds tables and form fields so each value is read with its own label. |
| 6 | The clerk | on / off | off (until proven) | Asks the picture AI about items that would otherwise go to a person, and covers only with our own proof. |
| 7 | The manager's picture re-read | Full read / Flagged items / off | Full read | Reads the finished file's pages again before delivery. "Off" is offered only under a test licence. |

**Each row shows:**
- the current value;
- the default;
- the sentence;
- **the date the value was last proven.** This is the last merge proof that ran with that value, a release fact shipped with the build (section 5).
- one line: "Changes apply to new cases. Cases already processing finish on the settings they started with."

**Never on the page:**
- the burn check, the manager's checklist and the ID code-line check, which are always on (STANDING-RULES §4);
- any trial switch (`docs/trial-switches.md`);
- AI server addresses and keys. Those stay install settings, as today.

**Who sees it:**
- Viewing: Platform Operations and Technical Admin view (`TECHNICAL_ADMIN_VIEW`), as the Capacity section is.
- Changing: **Platform Operations only** (`PLATFORM_OPERATIONS`).
- Never shown to Business Admin, nor to any entity's users.

## 2. Screen (in the LexaVault look)

A new section **"Engine settings"** in Admin › Health, beside "Capacity" (`studio/admin/HealthArea.tsx` → a new `EngineSettingsSection.tsx`, built the way `CapacitySection.tsx` is).
- Each choice is one row: name, current value (a select for changers, plain text for viewers), default, sentence, last proven.
- Change, then a confirm line that names the effect, then save.
- Under the rows: the last 10 changes (who, when, from, to), read from the audit.

**Frozen area:** `src/studio` is frozen (CLAUDE.md). This adds a section inside the existing Admin › Health area and does not change any Case File screen. The owner's 10:54 decision asks for this page, but I read that as a yes to the page, not to the area. Please confirm it covers the new section (question (b) below).

## 3. Where the settings live: a schema change (needs the owner's word)

**Recommended:** profiles that never change once written. A case records the profile it started with, the same way it already records its kinds-list version (`document_packages.kinds_list_version`, changelog 119).

- **New table `engine_profiles`:**
  - `id` (uuid);
  - `values` (text, JSON: the 7 choices by fixed names);
  - `created_at`;
  - `created_by` (actor id).
  - Rows are only added, never changed or deleted. Each change writes a new row, and the newest row is the current profile.
- **New column `document_packages.engine_profile_id`** (uuid, nullable).
  - It is stamped once, when the case first starts processing, in the same transaction as today's start.
  - Cases from before this change have no profile and are processed with the install's settings, as today.
- **The redaction record** gets the profile's values in its body (format_version stays; a new optional field), as the kinds-list version is copied today. So each delivered file says which engine made it.
- **First start after the upgrade:** with no profile row yet, one profile is written from today's install properties. Nothing changes on the day of the upgrade.
- **Comments** for both, in the changelog (`remarks`), then the data dictionary.

**Not chosen: one mutable settings row plus restart.** It is simpler, but a restart would move cases that are already processing to the new settings, against "new cases only".

## 4. Live or restart

The page applies changes to new cases **without a restart** wherever the code allows it. Each stage asks for the case's profile (one read per job, kept with the job; no cache to go stale between servers).

| Choice | Live for new cases? | What the build needs |
|---|---|---|
| 5 Docling, 6 the clerk, 7 the manager's mode | **Yes** | Each is already decided per job or per check; it reads the case's profile instead of the start-time switch |
| 3 Picture AI model, 4 Text AI model | **Yes** | The adapters hold one model name each, fixed at start (`VisionModelAdapter`, `OpenAiCompatibleSensitiveContentAnalysisAdapter`, the pool adapter). The build keeps one adapter per model, made when first asked, on the same server link. The models offered are the ones the server lists; a model it does not offer is refused on save (the same check as the AI pin check, LV-AI-008) |
| 1 Scan text reader, 2 Sideways reader | **Shown, not changeable yet** | Each has one value today. The scan reader's engine runs inside the reading service, which LexaVault only checks (`securedoc.reading.python.engine`, task C1). A second value appears when a second reader is proven; until then the row is read-only and says why |

**Several servers:** every server reads the same profile from the database, so there is nothing to sync. A server that has not got a newly chosen model will make that model's adapter when first asked.

## 5. "Date last proven"

The date is a fact about the release, not something an operator enters.
- It ships in a versioned resource in the jar, `engine-choices.json`: per choice and value, the date and round id of the last merge proof that ran with it.
- B updates it in each round's merge report; a value with no proof shows "not proven".
- The page reads it and never writes it.

## 6. API

- `GET /api/v1/platform-admin/engine-settings` (`TECHNICAL_ADMIN_VIEW`) returns, per choice:
  - the current value, the default, the values on offer, the sentence key and the last proven date;
  - whether it can be changed, and why not;
  - the profile id and when it was written.
- `PUT /api/v1/platform-admin/engine-settings` (`PLATFORM_OPERATIONS`) takes `{ profileId (the one the page read), values: {name: value} }`.
  - If another change was saved meanwhile, it answers 409 and the page re-reads.
  - It writes one new profile.
  - It refuses (LV codes, fail closed, nothing saved):
    - a value not on offer;
    - "off" for the manager without a test licence (`PlatformLicence.testEnvironment()`, as 0338 asks it);
    - a model the server does not offer.
- **Audit:** one record per change, action `ENGINE_SETTING_CHANGED`, detail `choice=<name> from=<old> to=<new> profile=<id>` (codes and model names only), recorded as `PROCESSING_MAXIMUMS_CHANGED` is today. It is also logged once, `ENGINE_SETTINGS_CHANGED`.
- `STARTUP_SETTINGS` adds `engineProfile=<id>`.

## 7. What stays as it is

- The install properties for the AI links, keys and the reading service's address.
- Every trial switch.
- The safety checks.
- The existing switches for the clerk (`securedoc.detection.clerk.enabled`) and the test-only manager setting (`securedoc.test.final-check-vision.enabled`) are read **once**, to write the first profile. After that the profile decides, and the two properties are deleted in the cleanup round. This avoids having two ways to do one thing (STANDING-RULES §3).

## 8. Tests (planned)

- **Postgres:**
  - a profile is written on save and never changed;
  - a case keeps its profile through a change made while it is processing;
  - a new case takes the new profile;
  - a 409 on a stale profile id;
  - the first start writes a profile from the properties;
  - the redaction record carries the profile.
- **API:**
  - who may view and who may change (Platform Operations only for PUT; Business Admin refused);
  - each refusal, with nothing saved;
  - the audit record's detail.
- **Per choice:**
  - Docling, the clerk and the manager's mode follow the case's profile, not the property;
  - two AI models side by side on one server link.
- **Frontend:** the section renders for viewers read-only and for changers editable; the confirm line; the change list. Then `test:standalone`, including tablet and a11y.
- The maps (09, 12, 13b) and the data dictionary in the same commits.

## 9. Order of the build (after the OK)

1. Changelog (profiles table, case column), the repository and its Postgres tests.
2. The API with its audit and refusals.
3. Docling, the clerk and the manager's mode read the case's profile.
4. One adapter per AI model.
5. The screen.
6. The redaction record field and the `engine-choices.json` resource.

Each step gets a full verify. The whole build is behind no switch: it is a setting page, not a trial.

## Questions for the design chat (and the owner where marked)

- **(a) Owner: the schema change.** A new table `engine_profiles` and a new column `document_packages.engine_profile_id`, each with its comments, in one changelog. Recommended yes, for "new cases only".
- **(b) Owner: the frozen area.** May the new "Engine settings" section go into Admin › Health (`src/studio/admin`)? Recommended yes, a new section only.
- **(c)** Scan and sideways readers read-only until a second reader is proven. Recommended yes.
- **(d)** Models: only what the server lists, refused otherwise. Recommended yes.
- **(e)** The clerk and the test-only manager properties are read once to seed the first profile, then deleted in the cleanup round. Recommended yes.
- **(f)** Task number 0351 (A keeps 0350 for the worker trace). Recommended yes.

No other product's name or behaviour in this note.
