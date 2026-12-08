# Proposal 0283-P1: place a vision value by its characters only (per profile)

Date: 2026-12-08. For: the design chat and the owner. Status: proposal, no code written.

## The problem
Both non-Chinese models tried so far read the values well but box them badly. On the 12-page probe panel, matched against the page's own word positions:

| Model | Values read exactly (of 35) | Boxes on their value |
|---|---|---|
| Today's model | 32 | 27 of 29 |
| Gemma 4 12B (own profile) | 32 | 5 of 24 |
| Granite Vision 4.1 (its own key-value form) | 33 in bands | none: its form has no boxes |

In detection this already does no harm: task 0225 moves a box onto the item's own characters on the page's words, and the box only picks the row. The **final check** reads the finished page, where a covered value has no words. There, a box that is off its cover lands on blank space or another row. The page is held (CHARACTERS_UNSURE, `reader=VISION place=BOX`). Gemma 4: 20 of 30 cases to Review on v6d and on v6, with 0 leaks.

## The proposal
A new profile field, `placement=box|characters`. Today's profile keeps `box`, so nothing changes for it.

With `characters`, for every item that carries characters (at least 3, with a digit):
1. **Detection.** The value is placed on **every** place its characters stand on the page's words: one word, or a run of up to 4 words on one row (today's 0225 matching). It is not placed only on the row nearest the box. The box is ignored, or kept only to order several places in the trace. Characters found nowhere: the page goes to a person, as now.
2. **Final check, readable.** The item's characters stand somewhere on the finished page's words: a value still readable. It is held, or covered as today. This is unchanged and goes first.
3. **Final check, covered.** The characters stand nowhere on the finished page's words. **They equal the characters of a finding covered on this same page, of the same kind or one that stands in for it (licence/ID/passport): that covered value, no hold.** The covered findings' own characters are already in memory for 0225(c). Equal means the same characters after today's normalisation (`VisionFindings.characters`); one character off is not equal.
4. **Final check, otherwise.** Characters nowhere and matching no covered value of this page: held, as today (fail closed). An item without characters keeps today's box rules, because a box is the only place it has. That covers signatures, face photos and items written with no digit.

Only the model's own characters can let an item go. A box never can, under `characters`. Today, a box on a cover can let an item go (0225(c), 0197, 0242).

## What it changes in the fail-closed rule
- **One way to let an item go is added:** equal characters to a value this page covered. All of these still hold, as today: a value readable anywhere on the finished page, characters nowhere and covered nowhere, a different kind, another page's covered value, and characters one off.
- **Ways that no longer apply under `characters`:** the box-based exits (onACoveredValue, onItsOwnCover, the label-beside-a-cover rules R2 and R7) for items **with** characters. Items without characters keep them.
- **Risk:** the model writes a covered value's characters without seeing them. It cannot read under a cover, so equal characters mean it read them elsewhere on the page. That copy is readable and caught by step 2, or it matched a value the cover hides imperfectly, which the burn check catches. A chance equal match of 9+ characters is negligible.
- **Granite** (values without boxes): its items carry no box at all. Pictures (faces, signatures) would need a separate short ask for picture boxes, or such pages go to a person. That is a second step, decided after this one.

## How it is tested
- **Unit tests** (VisionFindings, SecondCheck), each in both positions of `placement`:
  - every place of a value covered in detection;
  - nowhere: to a person;
  - the final check: equal to a covered value on this page → no hold;
  - one character off → held;
  - another page's covered value → held;
  - a readable copy elsewhere on the page → held;
  - another kind → held;
  - without characters → today's box rules.
- **Look-alike pages** (made up, added to the leak traps or a small set):
  - the same value twice, one covered and one left readable;
  - two near-identical values (one digit apart), one covered;
  - an SSN covered and a different SSN readable on the same row;
  - a covered value whose characters the model misreads by one.
- **Proof, as for any profile:** the 14 traps; then v6d/v6/v6e python with 0 leaks and 0 over-redaction, Review, s/call; today's profile again to show nothing changed for it.

## Size
- **Code:** one profile field. A characters-only branch in `VisionFindings` (detection placement) and in `SecondCheck` (the covered match), both behind the profile's `placement`.
- **Tests:** about 12 unit tests and 4 look-alike pages.
- **Effort:** about half a day, then the proof round for Gemma 4 with `placement=characters`.
