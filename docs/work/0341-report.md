# 0341: the same page, round 14's mark vs round 15's, asked 20 times each (report)

Asked by the design chat (QUEUE-C, 12 Dec 12:13), after 0340. 0340 found two held pages, v6d-16 p1 and v6-09 p1, whose image differs between rounds 14 and 15 **only in the test mark**: 0326 clips the mark out of the two routing scan regions. This test asks whether the clipped mark changes the final check's answer. It is read only; nothing was fixed.

## How

- **The model call:** the app's own `VisionModelAdapter`, built the way the final check's is built (`ManagerConfig`):
  - prompt `SECOND_CHECK_VERSION` (second-check-vision-v3);
  - reasoning effort `none` and answer cap 4,096;
  - timeout 180 s;
  - `http://localhost:11434`, `qwen3-vl:8b-instruct` (round 16's STARTUP_SETTINGS).
- **The classes:** taken from the built app jar. The vision adapter, the vision reading, the final check and `PdfPageImageAdapter` have no diff between round 14 (`9a2d331b`) and `83e33d78`.
- **The images:** 0340's renders of each round's delivered page. PDFBox 3.0.8, the app's version; RGB; long side 1,400 px, as `PdfPageImageAdapter.render` makes them for the model. In each pair the only difference is the mark's two clipped ends: "TEST –" bottom left and "ON USE" top right.
- **The asks:** 4 images, asked in turn, 20 rounds: 80 asks, 12:23-12:45, laptop GPU alone (MERGE-SLOT claim and release).
- **What is counted per ask, from the adapter's result and its log lines** (`AI_REQUEST` at DEBUG; the harness is `Repeat.java`):
  - **held:** the page not read, or read in part (READ_IN_PART), as the final check holds it (UNREAD / READ_IN_PART);
  - **6-token answers:** a request with at most 8 tokens out;
  - **runaways:** a request with `finish=length`.
- **Files:** the log, harness and settings file are in `C:\dev\lexavault\queue\0341-repeat\`.

## Result

| Image | Asks | Held | 6-token answers | Runaways | First answer (tokens out) | Items kept |
|---|---|---|---|---|---|---|
| v6d-16 p1, round 14 mark | 20 | **0** | 0 | 0 | 173 every time | SSN, 2× credit score |
| v6d-16 p1, round 15 mark | 20 | **20** (all READ_IN_PART) | **20** | 0 | 2,097 or 2,200 | SSN, credit score |
| v6-09 p1, round 14 mark | 20 | **0** | 0 | 0 | 259 every time | SSN, gov. ID, 2× card |
| v6-09 p1, round 15 mark | 20 | **20** (all READ_IN_PART) | **20** | 0 | 344 every time | SSN, gov. ID |

**What happens on every round-15 ask, in the adapter's own lines:**
1. The first answer lists items that **march** (`VISION_ITEMS_MARCHED`: v6d-16 39 or 42 items, v6-09 6 items, 2 kept each time).
2. The adapter asks again (`VISION_ASKED_AGAIN cause=REPEATED_ITEM frequencyPenalty=0.3`).
3. The second answer is **6 tokens**: nothing.
4. The page is then READ_IN_PART, which the final check holds.

On the round-14 image the first answer is clean every time, with no second ask.

## What this shows

1. **The clipped mark changes the model's answer on these pages, every time.** The image pair differs only in the mark's two clipped ends. The answers are fully repeatable: 20 of 20 each way, and the same token counts.
2. **The 6-token answers B saw from round 15 on are this second ask.** It follows a marching first answer. They are not random failures of the server.
3. **No runaways (`finish=length`) on these two pages.** B's 2 runaways a round come from other pages; this test does not explain them.
4. **0340's point 3 still stands.** v6e-20's identical image was held in round 16 only. So some of the rise from 9 to 11 is answers varying on other pages. These two pages are not among them.

**For A (no fix here):** the measured cause on these pages is the clipped mark → a marching answer → the second ask → READ_IN_PART. Two kinds of lever would act on it: how the mark keeps off the scan regions, and how the final check treats a marching first answer. Which one is a design decision.

## Proof

- `java -Dlogback.configurationFile=logback.xml -cp "classes;<BOOT-INF/lib of the built app jar>" Repeat http://localhost:11434 qwen3-vl:8b-instruct 20 <4 images>`: 80 RESULT lines, exit 0.
- The counts above were made from `run.log` with a short Python summary: per image, held, READ_IN_PART, not read, asks with a request of 8 tokens or fewer, asks with `finish=length`, and the first answer's tokens.
- No Maven, no app and no change to the AI server. The GPU was used alone, 12:23-12:45.

No other product's name or behaviour in code (no code changed).
