# Redaction catalog and regulation packs

Source of truth: `RedactionCatalog` and `RegulationPack` (tasks 0062 and 0069). Task 0064's signature and face kinds are in the catalog too; see report 0064.

| Kind | Found by | Check | Off or on for a new entity |
|---|---|---|---|
| Social Security Number | AI and pattern; with an SSN label, or by its shape in the issued ranges | A number never issued (000, 666, group 00, serial 0000, 123-45-6789, 078-05-1120): with an SSN label it is still found, with less confidence, so a person looks at it; without one it is not an SSN. Area 9NN is not on that list (owner 30 Nov: an ITIN is treated as an SSN): since task 0138 a 9NN value follows the normal SSN rules on every path (rules, AI, vision, final check), and an ITIN label counts as its SSN label. A never-issued value a business label owns ("Form Reference 123-45-6789") with no SSN wording on its line is not an SSN (task 0130); an issued-range value under a business label goes to a person (owner 30 Nov) | On |
| Date of birth | AI and pattern, with a birth label | A real date, not in the future. A date in the future, or one an expiry or issue word owns (EXP, Expires, Expiration, Valid until, Issued, ISS), is never a date of birth, on any path, not even for a person to look at (task 0147) | On |
| Credit card number | AI and pattern; with a card label, or by its shape (issuer digits and check digit) | Luhn check digit; a number that fails it and that no card label names is not a card (task 0130) | Always on (locked) |
| Credit score | AI and pattern, with a score label | 300 to 850 | On |
| Bank routing number | AI and pattern: Routing, ABA, RTN, or a check's bottom line | ABA checksum; a number that fails it is not a routing number unless its routing label owns it (then a person looks). Only on a page with bank words (account, routing, ABA, checking, savings, bank, credit union, deposit, ACH, a check or its bottom line …); with none, no number on the page is a routing number. A phone number (Phone/Tel/Mobile label, an area code in brackets, or a phone's shape) is never one (task 0147) | Off |
| Bank account number | AI and pattern: Account, Acct, A/C, or a check's bottom line ("Account Owner", "Account Holder", "Account Type", "Name on Account" are not its label) | 4 to 17 digits. Only on a page with bank words, as for routing numbers; with none, no number on the page is an account, labelled or not. A phone number is never one (task 0147) | Off |
| ITIN | AI and pattern: ITIN or SSN label, or by its shape | Any 9NN value, under an ITIN label, an SSN label or none; never an SSN. With ITIN off the value stays visible (task 0188, owner 3 Dec 15:25; replaces task 0138) | Off |
| EIN | AI and pattern: EIN, FEIN, tax ID label | Issued prefixes | Off |
| Driver's license number | AI and pattern: driver's license, DL, DL# label | Common US state formats, below | Off |
| Passport number | AI and pattern: Passport label | Up to 2 letters and 6 to 9 digits | Off |
| Card security code, PIN | AI and pattern: their label | 3 or 4 digits; 4 to 6 digits | Always on (locked) |

Since task 0103 the AI reads every page for every enabled kind, and the patterns also find SSNs, cards, dates of birth and some opt-in kinds by their shape; a value found only by the AI goes to a person, unless its own label stands before it on its line and its kind's check supports it (task 0130). A value equal to one of the case's own field values (not marked Sensitive) is never an account, routing, licence, passport or SSN finding (task 0130). Since task 0147 this holds on every path (rules, AI, vision, final check) and the value is matched as OCR reads it: letters and digits only, spaces, line breaks and - . / between the pieces ignored, and from 6 characters one character may be off (an OCR look-alike such as O for 0, or one other character); it never matches inside a longer number. Since task 0147 an account or routing number also needs bank words on its page; this replaces task 0103's account and routing numbers found with no label on pages without bank words.

**Driver's license formats** (checked on the value without its dashes; a dashed value whose three parts make a real calendar date, month-day-year, year-month-day or day-month-year, is a date and not a licence, so Indiana's NNNN-NN-NNNN is a licence, task 0130): 5 to 14 digits; a letter and 4 to 14 digits; two letters and 4 to 7 digits; two letters, 6 digits and a letter (ID); three letters and 6 digits (ND); 3 digits, two letters, 4 digits (IA); 2 digits, three letters, 5 digits (NH); 7 digits and a letter (VT); Washington's two forms, five letters of the last name (short names padded with `*`), two initials, 3 digits and 2 check characters, or `WDL` and 9 letters or digits. Not covered: other formats that mix letters and digits freely, and other countries.

| Pack | Kinds |
|---|---|
| GLBA / financial | SSN, ITIN, EIN, date of birth, bank account, bank routing, card, credit score, driver's license, passport, CVV, PIN |
| PCI DSS | card, CVV, PIN |
| HIPAA | SSN, ITIN, date of birth, bank account, card, driver's license, passport |
| FRCP 5.2 | SSN, ITIN, EIN, date of birth, bank account, card |

**Digitally signed PDFs** are processed as any other. The audit trail says "Original was digitally signed; the signature no longer applies to the redacted copy", without the signer; the compliance report counts them. Nothing is added to the page.
