"""Turned text on a scanned page: a line printed sideways (a card number up the left margin) comes out of an upright
reading as a few tall boxes or loose single characters, so no rule can see the value in it. This pass finds such a
column, reads it again turned a quarter each way, keeps the turn that reads with more confidence, and puts its words
back on the page in place of the upright reading's pieces. Only the page's pixels are used; nothing about the page is
logged."""
import io
import statistics

# A word box this much taller than wide, and this much taller than the page's usual word, is text that runs down the
# page: upright text is wider than tall at any size.
TALL_TO_WIDE = 1.5
TALL_TO_USUAL = 1.8
# The column is grown along its length while there is ink within this many usual word heights, so the parts of the
# line that were read as ordinary small pieces are read again too.
INK_REACH = 3
INK_STEP = 0.5
DARK = 128
# The two quarter turns tried (degrees, counter-clockwise): one reads text that runs up the page, the other text that
# runs down.
TURNS = (-90, 90)


def _usual_height(words):
    """The page's usual word height, from upright-shaped words only (wider than tall), so the turned pieces being
    looked for never set it."""
    heights = [w["height"] for w in words if 0 < w["height"] <= w["width"]]
    return statistics.median(heights) if heights else 0


def turned_columns(words, width, height):
    """The page areas (left, top, right, bottom, in pixels) that hold turned text: tall boxes grouped by the column
    they share, with a margin of two usual word heights."""
    usual = _usual_height(words)
    if usual <= 0:
        return []
    tall = [w for w in words if w["height"] >= TALL_TO_WIDE * w["width"] and w["height"] >= TALL_TO_USUAL * usual]
    columns = []
    for w in sorted(tall, key=lambda w: w["top"]):
        left, right = w["left"], w["left"] + w["width"]
        for c in columns:
            if left < c[2] and right > c[0]:
                c[0], c[1] = min(c[0], left), min(c[1], w["top"])
                c[2], c[3] = max(c[2], right), max(c[3], w["top"] + w["height"])
                break
        else:
            columns.append([left, w["top"], right, w["top"] + w["height"]])
    pad = int(2 * usual)
    return [(max(0, c[0] - pad), max(0, c[1] - pad), min(width, c[2] + pad), min(height, c[3] + pad)) for c in columns]


def grown_by_ink(gray, column, usual):
    """The column lengthened up and down while ink lies within reach in its width."""
    left, top, right, bottom = column
    height = gray.size[1]
    reach = max(1, int(INK_REACH * usual))
    step = max(1, int(INK_STEP * usual))

    def inked(y0, y1):
        y0, y1 = max(0, y0), min(height, y1)
        return y1 > y0 and gray.crop((left, y0, right, y1)).getextrema()[0] < DARK

    while top > 0 and inked(top - reach, top):
        top = max(0, top - step)
    while bottom < height and inked(bottom, bottom + reach):
        bottom = min(height, bottom + step)
    return left, top, right, bottom


def on_page(word, column, turn):
    """A word read on the column turned by `turn` degrees (counter-clockwise, with the image enlarged to fit), put back
    on the page: its box in page pixels."""
    left, top, right, bottom = column
    w, h = right - left, bottom - top
    x0, y0, x1, y1 = word["left"], word["top"], word["left"] + word["width"], word["top"] + word["height"]
    if turn == 90:  # page point (x, y) was read at (y, w - x)
        px0, px1, py0, py1 = w - y1, w - y0, x0, x1
    else:  # -90: page point (x, y) was read at (h - y, x)
        px0, px1, py0, py1 = y0, y1, h - x1, h - x0
    px0, px1 = max(0, min(w, px0)), max(0, min(w, px1))
    py0, py1 = max(0, min(h, py0)), max(0, min(h, py1))
    return dict(word, left=left + px0, top=top + py0, width=px1 - px0, height=py1 - py0)


def _png(image):
    buffer = io.BytesIO()
    image.save(buffer, "PNG")
    return buffer.getvalue()


def _confidence(words):
    known = [w["confidence"] for w in words if w["confidence"] >= 0]
    return statistics.mean(known) if known else -1


def reread(image_bytes, words, read):
    """The page's words with each turned column read again: `read` reads a PNG and answers its words. A column whose
    turned readings both come back empty keeps the upright reading. The turned words come after the page's own, one
    block for each column, in the order read."""
    from PIL import Image
    page = Image.open(io.BytesIO(image_bytes))
    page.load()
    width, height = page.size
    columns = turned_columns(words, width, height)
    if not columns:
        return words
    gray = page.convert("L")
    usual = _usual_height(words)
    kept = list(words)
    block = max((w["block"] for w in words), default=0)
    for column in columns:
        column = grown_by_ink(gray, column, usual)
        crop = page.crop(column).convert("RGB")
        best, best_turn = [], None
        for turn in TURNS:
            found = read(_png(crop.rotate(turn, expand=True, fillcolor="white")))
            if found and (best_turn is None or _confidence(found) > _confidence(best)):
                best, best_turn = found, turn
        if best_turn is None:
            continue
        left, top, right, bottom = column
        kept = [w for w in kept if not (left <= w["left"] + w["width"] / 2 <= right
                                        and top <= w["top"] + w["height"] / 2 <= bottom)]
        block += 1
        for i, w in enumerate(best, start=1):
            kept.append(dict(on_page(w, column, best_turn), block=block, paragraph=1, line=1, word=i))
    return kept
