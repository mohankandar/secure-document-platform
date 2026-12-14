import { strict as assert } from 'node:assert';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { deflateSync } from 'node:zlib';
import { coverState, inkHidden } from './ink-cover.mjs';

const CRC = Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
const crc32 = (buf) => { let c = 0xffffffff; for (const b of buf) c = CRC[(c ^ b) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
function chunk(type, data) {
  const len = Buffer.alloc(4); len.writeUInt32BE(data.length);
  const body = Buffer.concat([Buffer.from(type), data]);
  const crc = Buffer.alloc(4); crc.writeUInt32BE(crc32(body));
  return Buffer.concat([len, body, crc]);
}

/** A white page w x h with black rectangles [x, y, width, height] (pixels), written as a PNG. */
function page(dir, name, w, h, rects) {
  const raw = Buffer.alloc((w * 3 + 1) * h, 255);
  for (let y = 0; y < h; y++) raw[y * (w * 3 + 1)] = 0;
  for (const [rx, ry, rw, rh] of rects)
    for (let y = ry; y < ry + rh; y++) for (let x = rx; x < rx + rw; x++) raw.fill(0, y * (w * 3 + 1) + 1 + x * 3, y * (w * 3 + 1) + 1 + x * 3 + 3);
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 2;
  const png = Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
  const path = join(dir, name); writeFileSync(path, png); return path;
}

const scale = (rects, k) => rects.map((r) => r.map((v) => v * k));
/** Ten printed characters on a 400 x 400 page: hollow 12 x 20 boxes, 2-pixel strokes, at x 44 + 15 i, y 96. */
const DIGITS = Array.from({ length: 10 }, (_, i) => [[44 + 15 * i, 96, 12, 2], [44 + 15 * i, 114, 12, 2], [44 + 15 * i, 96, 2, 20], [54 + 15 * i, 96, 2, 20]]).flat();
/** The value's OCR word box (shares of the page): taller than its ink, with 16 empty rows above it (y 80 to 120). */
const PLACE = [40 / 400, 80 / 400, 160 / 400, 40 / 400];
const dir = mkdtempSync(join(tmpdir(), 'ink-cover-'));
const original = page(dir, 'original.png', 400, 400, DIGITS);
const stateOf = (copy, place = PLACE) => coverState(inkHidden(original, copy, [place])[0]);

test('a copy with no cover: kept', () => {
  assert.equal(stateOf(page(dir, 'same.png', 400, 400, DIGITS)), 'kept');
});

test('a cover from the line above that reaches only the empty top of the word box: kept (the owner v7x loan number)', () => {
  // Rows 60 to 93: 14 of the place's 40 rows turn black (the old box share, 0.35, called this covered); no ink is hidden.
  assert.equal(stateOf(page(dir, 'margin.png', 400, 400, [...DIGITS, [30, 60, 200, 34]])), 'kept');
});

test('a cover over one character of the ten: wrongly covered', () => {
  assert.equal(stateOf(page(dir, 'one.png', 400, 400, [...DIGITS, [41, 93, 18, 26]])), 'wrongly covered');
});

test('a cover over the whole value: wrongly covered, also when the copy is rendered at twice the size', () => {
  assert.equal(stateOf(page(dir, 'all.png', 400, 400, [...DIGITS, [38, 90, 168, 32]])), 'wrongly covered');
  assert.equal(stateOf(page(dir, 'all-2x.png', 800, 800, scale([...DIGITS, [38, 90, 168, 32]], 2))), 'wrongly covered');
});

test('a black bar the original already has is not counted again', () => {
  const bar = [200, 90, 30, 30];
  const withBar = page(dir, 'bar-original.png', 400, 400, [...DIGITS, bar]);
  const place = [40 / 400, 80 / 400, 200 / 400, 40 / 400];
  const copy = page(dir, 'bar-copy.png', 400, 400, [...DIGITS, bar]);
  const counts = inkHidden(withBar, copy, [place])[0];
  assert.ok(counts.before > 0 && counts.after === counts.before);
  assert.equal(coverState(counts), 'kept');
});

test('a place with no ink on the original: unknown, never kept', () => {
  assert.equal(stateOf(page(dir, 'empty.png', 400, 400, DIGITS), [300 / 400, 300 / 400, 50 / 400, 20 / 400]), 'unknown');
  assert.equal(coverState({ ink: 0, before: 0, after: 0 }), 'unknown');
});
