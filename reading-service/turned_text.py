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
# Ink no word box covers, in a column this much taller than wide, and about one line of text wide (a thin rule line is
# narrower, a picture wider; a margin note is often smaller than the body), is a turned line the upright reading did
# not see at all.
INK_CELL = 0.5
INK_TALL_TO_WIDE = 3
INK_WIDE_MIN, INK_WIDE_MAX = 0.25, 3
INK_TALL_MIN = 3
# A turned reading is kept only when it reads with at least this confidence (0 to 100): ink that is no text (a stamp, a
# signature) reads as little or nothing, and the upright reading stays.
MIN_CONFIDENCE = 60
# At most this many columns are read again on one page (two reads each), so a page of thick rules or stamps stays quick;
# the rest keep the upright reading.
MAX_COLUMNS = 4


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


def unread_columns(gray, words, usual):
    """Page areas (left, top, right, bottom) of ink outside every word box, shaped as a turned line: the page is cut
    into cells half a usual word high; inked cells that no word box touches are joined with their neighbours, and a
    group taller than wide by INK_TALL_TO_WIDE and about one line wide is answered, with a margin of one usual height."""
    try:
        import numpy
    except ImportError:
        return []
    if usual <= 0:
        return []
    width, height = gray.size
    cell = max(2, int(INK_CELL * usual))
    ink = numpy.asarray(gray) < DARK
    rows, cols = height // cell, width // cell
    if rows == 0 or cols == 0:
        return []
    inked = ink[:rows * cell, :cols * cell].reshape(rows, cell, cols, cell).any(axis=(1, 3))
    for w in words:
        inked[max(0, w["top"] // cell - 1):(w["top"] + w["height"]) // cell + 2,
              max(0, w["left"] // cell - 1):(w["left"] + w["width"]) // cell + 2] = False
    seen = numpy.zeros_like(inked)
    found = []
    for r0, c0 in zip(*numpy.nonzero(inked)):
        if seen[r0, c0]:
            continue
        stack, cells = [(r0, c0)], []
        seen[r0, c0] = True
        while stack:
            r, c = stack.pop()
            cells.append((r, c))
            for dr in (-1, 0, 1):
                for dc in (-1, 0, 1):
                    rr, cc = r + dr, c + dc
                    if 0 <= rr < rows and 0 <= cc < cols and inked[rr, cc] and not seen[rr, cc]:
                        seen[rr, cc] = True
                        stack.append((rr, cc))
        top, bottom = min(r for r, _ in cells) * cell, (max(r for r, _ in cells) + 1) * cell
        left, right = min(c for _, c in cells) * cell, (max(c for _, c in cells) + 1) * cell
        # the ink's own extent, not the cells': a thin rule fills a whole cell but is only a few pixels wide
        ys, xs = numpy.nonzero(ink[top:bottom, left:right])
        left, right = int(left + xs.min()), int(left + xs.max() + 1)
        top, bottom = int(top + ys.min()), int(top + ys.max() + 1)
        wide, tall = right - left, bottom - top
        if (tall >= INK_TALL_TO_WIDE * wide and tall >= INK_TALL_MIN * usual
                and INK_WIDE_MIN * usual <= wide <= INK_WIDE_MAX * usual):
            pad = int(usual)
            found.append((max(0, left - pad), max(0, top - pad), min(width, right + pad), min(height, bottom + pad)))
    return found


def _overlap(a, b):
    return a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3]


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
    """Mean confidence weighed by characters, so one short word read confidently in the wrong turn does not outweigh a
    long number read a little less surely in the right one."""
    known = [(w["confidence"], max(1, len(w["text"]))) for w in words if w["confidence"] >= 0]
    return sum(c * n for c, n in known) / sum(n for _, n in known) if known else -1


def _piece(word, usual):
    """A piece of turned text in the upright reading: a box taller than wide, or one narrower than a usual height. An
    upright word (wider than tall, a label or a value beside the column) is never one, so it is never replaced."""
    return word["height"] > word["width"] or word["width"] < usual


def reread(image_bytes, words, read):
    """The page's words with each turned column read again: `read` reads a PNG and answers its words. A column is a
    group of tall word boxes, or ink no word box covers shaped as a turned line. A column whose better turned reading
    is not confident enough keeps the upright reading. Only the turned text's own pieces in a column are replaced; an
    upright word there stays. The turned words come after the page's own, one block for each column, in the order
    read."""
    from PIL import Image
    page = Image.open(io.BytesIO(image_bytes))
    page.load()
    width, height = page.size
    gray = page.convert("L")
    usual = _usual_height(words)
    columns = [grown_by_ink(gray, c, usual) for c in turned_columns(words, width, height)]
    columns += [c for c in unread_columns(gray, words, usual) if not any(_overlap(c, o) for o in columns)]
    columns = columns[:MAX_COLUMNS]
    if not columns:
        return words
    kept = list(words)
    block = max((w["block"] for w in words), default=0)
    for column in columns:
        crop = page.crop(column).convert("RGB")
        best, best_turn = [], None
        for turn in TURNS:
            found = read(_png(crop.rotate(turn, expand=True, fillcolor="white")))
            if found and (best_turn is None or _confidence(found) > _confidence(best)):
                best, best_turn = found, turn
        left, top, right, bottom = column
        inside = [w for w in kept if left <= w["left"] + w["width"] / 2 <= right
                  and top <= w["top"] + w["height"] / 2 <= bottom and _piece(w, usual)]
        if best_turn is None or _confidence(best) < MIN_CONFIDENCE:
            continue
        kept = [w for w in kept if not any(w is i for i in inside)]
        block += 1
        for i, w in enumerate(best, start=1):
            kept.append(dict(on_page(w, column, best_turn), block=block, paragraph=1, line=1, word=i))
    return kept
