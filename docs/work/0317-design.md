# 0317 design: the kinds list as data, with presets

Session A, 9 Dec 2026, for the design chat and C (0322). Builds on `queue/docs/Detection-Strategy-Design.md` §3 and §13. Branch `feature/0317-kinds-list`, taken from `feature/0313-other-label-date-role` (0313's language files become the first language pack; 0313 is not merged yet).

## 1. What ships

One versioned data file, `detection/kinds/kinds.properties` (domain module, beside `RedactionCatalog`; no new dependency), plus the language packs `detection/labels/<language>.properties` (0313's files, extended). A kind is one block of keys:

```
list.version=2026.12.1
kind.SSN.group=identity
kind.SSN.finder=pattern|labeller
kind.SSN.proof=ssn-rules
kind.SSN.shapes=NNN-NN-NNNN|NNN NN NNNN|NNNNNNNNN
kind.SSN.whose=person
kind.SSN.suggested=on
kind.SSN.presets=GLBA|HIPAA|FRCP_5_2
kind.SSN.style=remove|last-four
kind.DATE_OF_BIRTH.dates=US:MDY|IN:DMY|GB:DMY|NL:DMY|DE:DMY|ES:DMY|PT:DMY|MRZ:YMD
preset.PCI_DSS.kinds=CREDIT_CARD_NUMBER|CVV|PIN
preset.GLBA.kinds=SSN|ITIN|EIN|DATE_OF_BIRTH|BANK_ACCOUNT_NUMBER|BANK_ROUTING_NUMBER|CREDIT_CARD_NUMBER|CREDIT_SCORE|DRIVERS_LICENSE_NUMBER|PASSPORT_NUMBER|NATIONAL_ID_NUMBER|CVV|PIN
```

A language pack holds what is said in words, per kind: `kind.SSN.name`, `kind.SSN.words-for`, `kind.SSN.words-against`, `preset.PCI_DSS.name`, its covers and not-covered sentences, number formats. English first; 0313's de/es/nl/pt files carry their lists.

- **Finders** (`pattern`, `labeller`, `picture`) and **proof checks** (`luhn`, `aba`, `ssn-rules`, `itin-rules`, `mrz-zone`, `valid-date`, `label-only`, `none`) are plug-ins: one interface each, found by name. A name the code does not know refuses startup (fail closed); it is never skipped.
- **Shapes** use a small, closed notation (N digit, A letter, X letter or digit, literal separators, `{4,17}` counts), not raw regular expressions, so a patch cannot add a slow or broken pattern.
- **Version:** `list.version` is written in each redaction record. A patch is a new file version; rolling back means shipping the earlier file. The customer's settings are stored per kind key, apart from the list, so an upgrade never wipes them. A kind new in a patch takes its suggested setting until the customer saves (0291's "on when not stored", generalised).

**Presets are today's regulation packs** (`RegulationPack`: GLBA, PCI_DSS, HIPAA, FRCP_5_2, task 0062), moved into the list with the same stored keys and the same contents, so no entity's stored packs change. The strategy's "Card (PCI)" is PCI_DSS and "Financial (GLBA)" is GLBA. Today's GLBA also holds routing, EIN, credit score and PIN, which the strategy's list leaves out. Card expiry joins PCI_DSS only if question 2 says yes.

## 2. Kind identity

Today a kind is the Java enum `EntityType`; storage already keeps it as text (`findings.entity_type` VARCHAR(50), the catalog table by key). So that a kind can be added as data only (plug-in test), the **kind key** (a string, as stored) becomes the identity in the list, the settings and the API. Built-in kinds keep their enum names as keys, so no stored data changes. A data-only kind is read back as `EntityType.CUSTOM` carrying its key. **No schema change** for findings or settings.

## 3. What C's screen (0322) reads

`GET /api/v1/business-admin/kinds` (read only; settings are saved through today's policy endpoint, by key):

```json
{ "listVersion": "2026.12.1",
  "kinds":   [ { "key": "SSN", "name": "Social Security Number", "group": "identity",
                 "suggested": true, "locked": false, "whose": "person",
                 "styles": ["remove", "last-four"], "presets": ["GLBA", "HIPAA", "FRCP_5_2"] } ],
  "presets": [ { "key": "PCI_DSS", "name": "PCI DSS", "covers": "...", "notCovered": "...", "kinds": ["CREDIT_CARD_NUMBER", "CVV", "PIN"] } ] }
```

Names come from the language pack in the user's language (English fallback). The screen draws every kind from this answer, so a new kind appears with its switch without a UI change.

## 4. Switch

`securedoc.detection.kinds-list.enabled` (default off, STARTUP_SETTINGS `kindsList=`). Off: the rules use their built-in facts, as today. On: the rules read their facts (shapes, proofs, words, date orders) from the list, and data-only kinds are found. The list is loaded and checked in both positions, so a broken file is caught at startup either way. Tests run in both positions. The default is chosen by measurement on ts1h.

## 5. Questions for the design chat

1. **Locked kinds vs "nothing enforced" (rule 7).** Card number, CVV and PIN are locked (always on) since 0062. Should they become switches with "on" suggested, or stay locked?
2. **New kinds in this list:** CARD_EXPIRY (customer choice) is new. Routing number is "off" as suggested, which matches today's opt-in. EIN stays in the list as a business number. Presets keep today's pack contents. Agreed?
3. **The list version in the redaction record:** if it is written in the stored record, that needs one new column (a schema change). Otherwise it goes in the redaction report only. Which do you want?

## 6. Order of work

1. The list, its loader and checks, finder and proof interfaces (wrapping today's Luhn, ABA, SSN/ITIN, MRZ and date checks); RedactionCatalog reads names, suggestions and presets from the list (the same answers as today, proven by tests).
2. The language pack interface over 0313's files; the rules read their words and date orders from it when the switch is on.
3. The read-only endpoint for 0322.
4. The plug-in test: a made-up "Medical record number" kind and a tiny test language, as data in test resources only: it appears in the endpoint, is found, scored and covered, and passes its small set with no code change. (Scoring arrives with 0319; until then "scored" means the finding carries the list's confidence.)
