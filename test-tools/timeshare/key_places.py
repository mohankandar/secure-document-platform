"""Design chat 13 Dec 10:47 (owner 10:27-10:44, item 2): the answer key gains the printed label and the places.

Each document of a made set gets a `places` list beside `expected` and `must_not` (both left exactly as they were):
one entry per value found on the clean page, {list, i, label, value_box, label_box}. `list` is 'expected' or
'must_not', `i` the value's index in that list, `label` the label printed with it (a grid cell or caption the
generator drew beside, above or before it; null for a value in running text), and the boxes are [x0, y0, w, h] as
parts of the page, as the leak traps use. Places come from the clean vector page (before any scan), so on a scanned
page they are where the value was printed, not where skew moved it. Picture pages (photo copies, handwriting) have no
text layer: they get no places yet.

Pure functions on word lists [(text, x0, y0, x1, y1), ...]; places_for() reads a PDF with pdftotext.
"""
import re

PAD = 0.002


def norm(s):
    return re.sub(r'[^0-9A-Za-z]', '', str(s)).upper()


def _box(run):
    x0, y0 = min(r[1] for r in run), min(r[2] for r in run)
    x1, y1 = max(r[3] for r in run), max(r[4] for r in run)
    x0, y0 = max(0.0, x0 - PAD), max(0.0, y0 - PAD)
    return [round(x0, 4), round(y0, 4), round(min(1.0, x1 + PAD) - x0, 4), round(min(1.0, y1 + PAD) - y0, 4)]


def occurrences(words, text, start=0):
    """Every run of words (up to 8, on one line) whose characters are exactly the text's, in reading order, without
    overlap. Returns [(first word index, last word index, box)]."""
    want = norm(text)
    if not want:
        return []
    out, i = [], start
    while i < len(words):
        got, hit = '', None
        for j in range(i, min(i + 8, len(words))):
            if j > i and abs(words[j][2] - words[i][2]) > 0.01:
                break
            got += norm(words[j][0])
            if got == want:
                hit = j
                break
            if not want.startswith(got):
                break
        if hit is None and ('<' in words[i][0] or len(words[i][0]) >= 28):  # a machine-readable line
            hit = _inside(words[i], want)
            if hit:
                out.append((i, i, hit))
                i += 1
                continue
            hit = None
        if hit is not None:
            out.append((i, hit, _box(words[i:hit + 1])))
            i = hit + 1
        else:
            i += 1
    return out


def _inside(word, want):
    """A value inside one word of a machine-readable line ('<' fillers): its box cut out by character position."""
    t = word[0].upper()
    k = t.find(want)
    if k < 0 or len(want) < 6:
        return None
    step = (word[3] - word[1]) / max(1, len(t))
    return _box([(want, word[1] + k * step, word[2], word[1] + (k + len(want)) * step, word[4])])


def drawn_together(words, text):
    """Picture pages: the value as a run of the words one text call drew, in the order drawn, whatever way the page
    was turned since (a turned page's words no longer read along one line). Words carry their call and place in it as
    their 6th and 7th parts (DrawLog); words without them are skipped. Returns [(first, last, box)] like occurrences."""
    want = norm(text)
    if not want:
        return []
    calls = {}
    for w in words:
        if len(w) >= 7:
            calls.setdefault(w[5], {}).setdefault(w[6], w)  # a word logged twice (an image kept twice) counts once
    calls = {c: list(ws.values()) for c, ws in calls.items()}
    out = []
    for call in calls.values():
        call.sort(key=lambda w: w[6])
        for i in range(len(call)):
            got = ''
            for j in range(i, len(call)):
                got += norm(call[j][0])
                if got == want:
                    out.append((0, 0, _box(call[i:j + 1])))
                    break
                if not want.startswith(got):
                    break
    return sorted(out, key=lambda o: (round(o[2][1], 2), o[2][0]))


def label_place(words, label, value_box):
    """The box of the printed label nearest the value: on its line before it, above it, or anywhere on the page
    (a header row), the nearest by distance from the label's end to the value's start. None when not printed."""
    best, best_d = None, None
    vx, vy = value_box[0], value_box[1]
    for _, _, b in occurrences(words, label):
        dx = max(0.0, vx - (b[0] + b[2]))
        dy = abs(vy - b[1])
        d = dx + 2 * dy
        if best_d is None or d < best_d:
            best, best_d = b, d
    return best


def places_for_page(words, entries, labels):
    """entries: [(list name, index, value)] on this page, in the generator's order. labels: [(label, value cell)] the
    generator drew on this page. Entries with the same characters take that value's occurrences in reading order.
    Returns the places list (entries not found are left out)."""
    taken = {}
    found = {}
    out = []
    for name, i, value in entries:
        key = norm(value)
        if key not in found:
            found[key] = occurrences(words, value) or drawn_together(words, value)
        k = taken.get(key, 0)
        if k >= len(found[key]):
            continue
        taken[key] = k + 1
        box = found[key][k][2]
        label = next((l for l, cell in labels if norm(value) and norm(value) in norm(cell) and norm(l)), None)
        lbox = label_place(words, label, box) if label else None
        out.append(dict(list=name, i=i, label=label if lbox else None, value_box=box, label_box=lbox))
    return out


def places_from_pages(page_words, expected, must_not, labels):
    """places_for() on words already known: {page: words as parts of the page}."""
    return places_for(None, max(page_words, default=0), expected, must_not, labels, lambda _, pg: page_words.get(pg, []))


def places_for(pdf_path, pages, expected, must_not, labels, read_words):
    """All places of one document. labels: [[page, label, value cell]] from Doc.labels; read_words(pdf, page)."""
    out = []
    for page in range(1, pages + 1):
        entries = [('expected', i, e[1]) for i, e in enumerate(expected) if e[2] == page] + \
                  [('must_not', i, e[1]) for i, e in enumerate(must_not) if e[2] == page]
        if not entries:
            continue
        words = read_words(pdf_path, page)
        out += places_for_page(words, entries, [(l, v) for p, l, v in labels if p == page])
    return out


# ---- picture pages: the words a builder drew with PIL, followed onto the page images it returns -----------------
class DrawLog:
    """While open, every ImageDraw.text call records its words with their pixel boxes on the image drawn on, and those
    words follow the image through convert, copy, filter, resize, rotate, crop, blend and paste (a card drawn apart,
    turned and pasted onto a page lands where it was pasted). It changes no drawing and draws no random numbers."""

    def __enter__(self):
        from PIL import Image, ImageDraw
        self.words, self._alive, self._orig, self._calls, self.pictures = {}, [], {}, 0, []
        log = self

        def keep(im, words):
            if words:
                log.words.setdefault(id(im), []).extend(words)
                log._alive.append(im)
            return im

        def moved(words, f):
            out = []
            for t, x0, y0, x1, y1, *rest in words:
                pts = [f(x, y) for x, y in ((x0, y0), (x1, y0), (x0, y1), (x1, y1))]
                out.append((t, min(p[0] for p in pts), min(p[1] for p in pts), max(p[0] for p in pts), max(p[1] for p in pts), *rest))
            return out

        def patch(owner, name, make):
            log._orig[(owner, name)] = getattr(owner, name)
            setattr(owner, name, make(getattr(owner, name)))

        def text(orig):
            def run(draw, xy, text, *args, **kwargs):
                out = orig(draw, xy, text, *args, **kwargs)
                s = str(text)
                if '\n' not in s and s.strip():
                    font = kwargs.get('font', args[1] if len(args) > 1 else None)
                    try:
                        x0, y0, x1, y1 = draw.textbbox(xy, s, font=font, anchor=kwargs.get('anchor'))
                        words, k = [], 0
                        log._calls += 1
                        for w in s.split(' '):
                            if w:
                                a = font.getlength(s[:k]) if font is not None else 0
                                b = font.getlength(s[:k + len(w)]) if font is not None else x1 - x0
                                words.append((w, x0 + a, y0, x0 + b, y1, log._calls, len(words)))
                            k += len(w) + 1
                        keep(draw._image, words)
                    except Exception:  # noqa: BLE001  a draw we can't measure gets no place
                        pass
                return out
            return run

        def same(orig):
            def run(im, *args, **kwargs):
                return keep(orig(im, *args, **kwargs), log.words.get(id(im), []))
            return run

        def rotate(orig):
            def run(im, angle, *args, **kwargs):
                out = orig(im, angle, *args, **kwargs)
                import math
                w, h = im.size
                W, H = out.size
                a = math.radians(angle)
                ca, sa = math.cos(a), math.sin(a)
                return keep(out, moved(log.words.get(id(im), []), lambda x, y: (
                    W / 2 + ca * (x - w / 2) + sa * (y - h / 2), H / 2 - sa * (x - w / 2) + ca * (y - h / 2))))
            return run

        def resize(orig):
            def run(im, size, *args, **kwargs):
                out = orig(im, size, *args, **kwargs)
                fx, fy = out.size[0] / im.size[0], out.size[1] / im.size[1]
                return keep(out, moved(log.words.get(id(im), []), lambda x, y: (x * fx, y * fy)))
            return run

        def crop(orig):
            def run(im, box=None, *args, **kwargs):
                out = orig(im, box, *args, **kwargs)
                dx, dy = (box[0], box[1]) if box else (0, 0)
                return keep(out, moved(log.words.get(id(im), []), lambda x, y: (x - dx, y - dy)))
            return run

        def paste(orig):
            def run(im, src, box=None, *args, **kwargs):
                out = orig(im, src, box, *args, **kwargs)
                if hasattr(src, 'size') and id(src) in log.words:
                    dx, dy = (box[0], box[1]) if box else (0, 0)
                    keep(im, moved(log.words[id(src)], lambda x, y: (x + dx, y + dy)))
                return out
            return run

        def blend(orig):
            def run(a, b, *args, **kwargs):
                return keep(orig(a, b, *args, **kwargs), log.words.get(id(a), []) + log.words.get(id(b), []))
            return run

        patch(ImageDraw.ImageDraw, 'text', text)
        def merge(orig):
            def run(mode, bands, *args, **kwargs):
                return keep(orig(mode, bands, *args, **kwargs), log.words.get(id(bands[0]), []) if bands else [])
            return run

        for name in ('convert', 'copy', 'filter', 'point'):
            patch(Image.Image, name, same)
        patch(Image.Image, 'rotate', rotate)
        patch(Image.Image, 'resize', resize)
        patch(Image.Image, 'crop', crop)
        patch(Image.Image, 'paste', paste)
        patch(Image, 'blend', blend)
        patch(Image, 'composite', blend)
        patch(Image, 'merge', merge)

        def draw_image(orig):
            def run(canvas, image, x, y, width=None, height=None, *args, **kwargs):
                im = getattr(image, '_image', image)
                if hasattr(im, 'size') and id(im) in log.words and width and height:
                    log.pictures.append((canvas.getPageNumber(), canvas._pagesize, im, x, y, width, height))
                return orig(canvas, image, x, y, width, height, *args, **kwargs)
            return run
        try:
            from reportlab.pdfgen.canvas import Canvas
            patch(Canvas, 'drawImage', draw_image)
        except ImportError:  # a builder without ReportLab draws no pictures on typed pages
            pass
        return self

    def follow_scan(self, gen, words_by_page):
        """A typed page about to be scanned: the pages gen.raster makes start with the clean page's words (as parts of
        the page), the scan's turns and shrinks move them, and the images gen.images_to_pdf writes are kept in .final."""
        log = self

        def raster(orig):
            def run(pdf_bytes, dpi, *args, **kwargs):
                pages = orig(pdf_bytes, dpi, *args, **kwargs)
                for k, im in enumerate(pages):
                    w, h = im.size
                    words = [(t, x0 * w, y0 * h, x1 * w, y1 * h, *rest) for t, x0, y0, x1, y1, *rest in words_by_page.get(k + 1, [])]
                    if words:
                        log.words.setdefault(id(im), []).extend(words)
                        log._alive.append(im)
                return pages
            return run

        def to_pdf(orig):
            def run(images, *args, **kwargs):
                log.final = list(images)
                return orig(images, *args, **kwargs)
            return run
        self.final = []
        for name, make in (('raster', raster), ('images_to_pdf', to_pdf)):
            self._orig[(gen, name)] = getattr(gen, name)
            setattr(gen, name, make(getattr(gen, name)))

    def __exit__(self, *exc):
        for (owner, name), orig in self._orig.items():
            setattr(owner, name, orig)
        return False

    def with_pictures(self, page_words):
        """A typed page's words (parts of the page) with the words of every picture placed on it with drawImage, moved
        to where the picture sits on the page, in reading order. Changes nothing when no picture holds words."""
        out = {pg: list(ws) for pg, ws in page_words.items()}
        for page, (pw, ph), im, x, y, w, h in self.pictures:
            iw, ih = im.size
            top = ph - (y + h)  # ReportLab measures from the bottom; the key from the top
            moved = [(t, (x + x0 / iw * w) / pw, (top + y0 / ih * h) / ph, (x + x1 / iw * w) / pw, (top + y1 / ih * h) / ph, *rest)
                     for t, x0, y0, x1, y1, *rest in self.words.get(id(im), [])]
            out[page] = sorted(out.get(page, []) + moved, key=lambda r: (round(r[2], 2), r[1]))
        return out

    def page_words(self, images):
        """{page: words as parts of the page, in reading order} for the page images a builder returned."""
        pages = {}
        for k, im in enumerate(images):
            w, h = im.size
            words = [(t, x0 / w, y0 / h, x1 / w, y1 / h, *rest) for t, x0, y0, x1, y1, *rest in self.words.get(id(im), [])
                     if x1 > 0 and y1 > 0 and x0 < w and y0 < h]
            pages[k + 1] = sorted(words, key=lambda r: (round(r[2], 2), r[1]))
        return pages
