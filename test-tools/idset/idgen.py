"""The made-up ID set (design chat 13 Dec 13:38; NOW 15:27, B item 3): the ID page cases our other sets lack.

Every case is one contract folder holding an ID page of one zone case, and one typed control page. The zone cases are:
  front_back      a licence's front and back on one page (the back repeats the licence number and carries the
                  PDF417 barcode, B17: drawn and read by test-tools/lib/barcode/Barcode.java with ZXing);
  two_ids         two people's licences on one page;
  turned_90       a licence copy whose page is turned a quarter (sideways);
  turned_180      a licence copy whose page is upside down;
  mobile          a phone screenshot of a mobile driver's licence (a digital ID);
  passport_90     a foreign passport page turned a quarter;
  typed_pasted    a typed page with the licence and the card pasted in as pictures (tsgen's ID and payment page).
Each is built as a photo copy or as a scan (the era's scan kinds). The answer key is in tsgen's form (_index.json:
expected, must_not, places), with the places where the values end up on the pages written. Made-up people, companies
and numbers only.

B17 (design chat 13 Dec 19:41): each ID barcode that ZXing reads on the finished page (after the scan) is a value to
cover, label "ID barcode", its value the barcode's text and its box where ZXing found it. One that no longer decodes on
the original is no value (nothing to leak). ZXING_JAR names ZXing core 3.5.3 (build-id1.sh mounts it); no jar stops.

    SETNAME=id1w python3 idgen.py OUT_DIR SEED [CASES]
Runs in the same throwaway container as timeshare/build-ts1.sh (build-id1.sh).
"""
import datetime as dt, json, os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
for p in (os.path.join(HERE, '..', 'timeshare'), os.path.join(HERE, '..', 'v6b')):
    if p not in sys.path:
        sys.path.insert(0, p)
os.environ.setdefault('SETNAME', 'id1w')
import tsgen as T  # noqa: E402  (reads OUT, SEED and CASES from sys.argv)
from PIL import Image  # noqa: E402

G, key_places = T.G, T.key_places
R, RV = T.R, T.RV
SETNAME = os.environ['SETNAME']
CASES = int(sys.argv[3]) if len(sys.argv) > 3 else 28

ZXING_JAR = os.environ.get('ZXING_JAR', '/zxing/core-3.5.3.jar')
BARCODE_JAVA = os.path.join(HERE, '..', 'lib', 'barcode', 'Barcode.java')
DRAWN_BARCODES = []  # the texts of the barcodes drawn for the document being built
DRAWN_BOXES = {}  # text -> its box on the page as drawn (fractions), set by the builder that places the picture


def _java(*args):
    if not os.path.exists(ZXING_JAR):
        raise SystemExit(f'STOPPED: no ZXing core jar at {ZXING_JAR} (set ZXING_JAR)')
    return subprocess.run(['java', '-cp', ZXING_JAR, BARCODE_JAVA, *args], check=True, capture_output=True,
                          text=True).stdout


def pdf417(text, width, height):
    """A PDF417 of text as a picture (white quiet zone), drawn by ZXing; recorded as drawn for this document."""
    with tempfile.TemporaryDirectory() as tmp:
        src, png = os.path.join(tmp, 'text.txt'), os.path.join(tmp, 'bc.png')
        with open(src, 'w', encoding='utf-8', newline='') as f:
            f.write(text)
        _java('encode', src, png, str(width), str(height))
        im = Image.open(png).convert('L')
        im.load()
    DRAWN_BARCODES.append(text)
    return im


def read_barcodes(imgs):
    """{page: [(text, box)]}: what ZXing reads on each finished page image."""
    with tempfile.TemporaryDirectory() as tmp:
        files = []
        for n, im in enumerate(imgs, 1):
            files.append(os.path.join(tmp, f'page-{n}.png'))
            im.convert('RGB').save(files[-1])
        lines = _java('decode', *files).splitlines()
    return {n: [(f['text'], f.get('box')) for f in json.loads(line)['found']] for n, line in enumerate(lines, 1)}


def _inside(inner, outer, slack):
    """Box inner [x, y, w, h] lies within outer grown by slack (page fractions) on every side."""
    return (inner[0] >= outer[0] - slack and inner[1] >= outer[1] - slack
            and inner[0] + inner[2] <= outer[0] + outer[2] + slack and inner[1] + inner[3] <= outer[1] + outer[3] + slack)


def aamva(p):
    """A licence barcode's text in the AAMVA layout (made-up values): number, names, birth date, address."""
    return ('@\n\x1e\rANSI 636000090002DL00410278ZV03190008DL'
            f'DAQ{p.dl}\nDCS{p.last.upper()}\nDAC{p.first.upper()}\nDBB{p.dob.strftime("%m%d%Y")}\n'
            f'DAI{p.city.upper()}\nDAJ{p.state}\nDCF{p.dl[-4:]}{p.state}\n')


ZONES = ['front_back', 'two_ids', 'turned_90', 'turned_180', 'mobile', 'passport_90', 'typed_pasted']


def _header(d, text):
    d.text((90, 60), text, font=G.pil_font('sans-b', 22), fill=20)


def _sort(values, cover, keep, page=1):
    """A licence card's values: the number and the date of birth are covered, the other labelled values kept."""
    for kind, val in values:
        if kind in ("Driver's license number", 'Date of birth'):
            cover.append([kind, val, page])
        elif kind:
            keep.append([kind, val, page])


def dl_back(p):
    """A licence's back (a picture): class, restrictions, endorsements, the licence number printed again, and the
    PDF417 barcode (B17) in its frame."""
    im = Image.new('L', (860, 540), 228)
    d = G.ImageDraw.Draw(im)
    d.rounded_rectangle((0, 0, 859, 539), 26, fill=228, outline=40, width=3)
    d.text((30, 24), 'CLASS D', font=G.pil_font('sans-b', 22), fill=40)
    d.text((30, 60), 'RESTRICTIONS: ' + R.choice(['B', 'NONE', 'B, E']), font=G.pil_font('sans', 20), fill=40)
    d.text((30, 92), 'ENDORSEMENTS: NONE', font=G.pil_font('sans', 20), fill=40)
    d.text((470, 24), 'DL', font=G.pil_font('sans-b', 18), fill=70)
    d.text((510, 20), p.dl, font=G.pil_font('sans', 24), fill=20)
    d.rectangle((30, 150, 830, 400), outline=120, width=2)  # the PDF417 barcode's frame
    bar = pdf417(aamva(p), 780, 230)
    im.paste(bar, (40, 160))
    im.info['barcode'] = (aamva(p), (40, 160) + bar.size)  # its place on the back, for the page's key box
    d.text((30, 440), R.choice(['ORGAN DONOR', 'VETERAN', '']), font=G.pil_font('sans-b', 20), fill=60)
    return im, [("Driver's license number", p.dl)]


def front_back(case, co):
    p = case['b']
    page, d = G.page_canvas()
    cover, keep = [], []
    _header(d, f'Copy of driver license, front and back - {co["name"]} - file {G.cn_print(case)}')
    keep.append(['contract number', G.cn_print(case), 1])
    front, values = T.us_dl_card(p, case['date'])
    if front.size[0] < front.size[1]:  # a tall card is laid on its side so front and back fit one above the other
        front = front.rotate(90, expand=True)
    back, back_values = dl_back(p)
    page.paste(front.resize((660, 415)), (300, 130))
    page.paste(back.resize((660, 415)), (300, 600))
    text, (bx, by, bw, bh) = back.info['barcode']
    sx, sy = 660 / back.size[0], 415 / back.size[1]
    DRAWN_BOXES[text] = [round((300 + bx * sx) / page.size[0], 4), round((600 + by * sy) / page.size[1], 4),
                         round(bw * sx / page.size[0], 4), round(bh * sy / page.size[1], 4)]
    _sort(values, cover, keep)
    _sort(back_values, cover, keep)
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [page], cover, keep, f'US driver license, front and back, {p.state} (image)'


def two_ids(case, co):
    page, d = G.page_canvas()
    cover, keep = [], []
    _header(d, f'Copies of the owners\' driver licenses - {co["name"]} - file {G.cn_print(case)}')
    keep.append(['contract number', G.cn_print(case), 1])
    for who, y in (('b', 130), ('co', 780)):
        card, values = T.us_dl_card(case[who], case['date'])
        w = 560 if card.size[0] > card.size[1] else 340
        page.paste(card.resize((w, int(w * card.size[1] / card.size[0]))), (150 + R.randint(0, 300), y))
        _sort(values, cover, keep)
    d.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [page], cover, keep, 'Two owners\' driver licenses on one page (image)'


def _turned(angle):
    def turned(case, co):
        imgs, cover, keep, kind = T.us_dl(case, co)
        return [im.rotate(angle, expand=True) for im in imgs], cover, keep, f'{kind[:-8]} turned {angle} degrees (image)'
    turned.__name__ = f'turned_{angle}'
    return turned


def mobile(case, co):
    """A phone screenshot of a mobile driver's licence: the card on top, its fields listed below, the phone's bar."""
    p = case['b']
    shot = Image.new('L', (750, 1500), 250)
    d = G.ImageDraw.Draw(shot)
    d.rectangle((0, 0, 750, 60), fill=20)
    d.text((30, 16), f'{R.randint(7, 11)}:{R.randint(10, 59):02d}', font=G.pil_font('sans-b', 24), fill=240)
    d.text((560, 16), '5G  82%', font=G.pil_font('sans-b', 24), fill=240)
    d.text((30, 90), f'{T.STATES[p.state][0]} Mobile ID', font=G.pil_font('sans-b', 34), fill=30)
    card, values = T.us_dl_card(p, case['date'])
    w = 690 if card.size[0] > card.size[1] else 420
    card = card.resize((w, int(w * card.size[1] / card.size[0])))
    shot.paste(card, (30, 160))
    y = 160 + card.size[1] + 40
    cover, keep = [], []
    for label, val, kind in [('License number', p.dl, "Driver's license number"), ('Date of birth', T.mdy(p.dob), 'Date of birth'),
                             ('Name', p.name, None), ('Address', f'{p.city}, {p.state}', None)]:
        d.text((40, y), label, font=G.pil_font('sans', 22), fill=110)
        d.text((40, y + 30), val, font=G.pil_font('sans-b', 30), fill=20)
        y += 90
        if kind:
            cover.append([kind, val, 1])
    _sort(values, cover, keep)
    page, pd = G.page_canvas()
    _header(pd, f'Screenshot of mobile driver license - {co["name"]} - file {G.cn_print(case)}')
    keep.append(['contract number', G.cn_print(case), 1])
    page.paste(shot.resize((600, 1200)), (338, 130))
    pd.text((360, 1560), G.FOOT, font=G.pil_font('sans', 16), fill=110)
    return [page], cover, keep, f'Mobile driver license screenshot, {p.state} (digital ID, image)'


def passport_90(case, co):
    imgs, cover, keep, kind = T.foreign_passport(case, co)
    return [im.rotate(90, expand=True) for im in imgs], cover, keep, kind.replace(' (image)', ' turned 90 degrees (image)')


BUILDERS = dict(front_back=front_back, two_ids=two_ids, turned_90=_turned(90), turned_180=_turned(180), mobile=mobile,
                passport_90=passport_90, typed_pasted=T.id_payment_verification)
IMAGE = {front_back, two_ids, BUILDERS['turned_90'], BUILDERS['turned_180'], mobile, passport_90}


def emit(builder, case, co, scanned, folder, name):
    """Writes one document as tsgen does, the key's places where the values end up. Returns its key entry."""
    out = os.path.join(G.OUT, folder, name)
    DRAWN_BARCODES.clear()
    DRAWN_BOXES.clear()
    if builder in IMAGE:
        with key_places.DrawLog() as drawn:
            imgs, cover, keep, kind = builder(case, co)
            if scanned:
                kinds = T.ERA_SCANS.get(T.ERA['name'], G.SCAN_KINDS)
                imgs = [T.era_profile(im, R.choice(kinds)) for im in imgs]
                render = 'image, scanned'
            else:
                imgs = [im.convert('RGB') for im in imgs]
                render = 'image (photo copy)'
            places = key_places.places_from_pages(drawn.page_words(imgs), cover, keep, [])
            if DRAWN_BARCODES:
                for page, found in read_barcodes(imgs).items():
                    for text, read_at in found:
                        if text not in DRAWN_BARCODES:
                            continue
                        # The key's box is where the barcode was drawn: ZXing's corner points can be partial on a scan
                        # (id1w-08 gave a sliver). ZXing's box must lie inside it, or the build stops.
                        box = DRAWN_BOXES[text]
                        if read_at and not _inside(read_at, box, 0.02):
                            raise SystemExit(f'STOPPED: barcode read at {read_at}, drawn at {box}')
                        places.append(dict(list='expected', i=len(cover), label=None, value_box=box, label_box=None))
                        cover.append(['ID barcode', text, page, box])
        G.images_to_pdf(imgs, out)
        pages = len(imgs)
    else:
        # Values drawn inside a picture placed on the typed page (the ID copy, the card front) are followed onto the page.
        with key_places.DrawLog() as pictures:
            doc, kind = builder(case, co)
            pdf = doc.finish()
        cover, keep, pages = doc.cover, doc.keep, doc.page
        clean = pictures.with_pictures(T.key_words_of(pdf, pages))
        places = key_places.places_from_pages(clean, cover, keep, doc.labels)
        if scanned:
            prof = R.choice(T.ERA_SCANS.get(T.ERA['name'], G.SCAN_KINDS))
            with key_places.DrawLog() as drawn:
                drawn.follow_scan(G, clean)
                if prof in ('microfilm', 'carbon', 'faded', 'dotmatrix'):
                    T.era_scanned(pdf, prof, out)
                else:
                    T.ts_scanned(pdf, prof, out)
                places = key_places.places_from_pages(drawn.page_words(drawn.final), cover, keep, doc.labels)
            render = f'scanned ({prof})'
        else:
            T.write_file(out, pdf)
            render = 'typed, pictures inside' if builder is T.id_payment_verification else 'typed'
    return dict(folder=folder, contract=case['contract'], file=name, type=kind, rendering=render, pages=pages,
                expected=cover, must_not=keep, not_human_readable=[], places=places)


def plan(n):
    """Case n (1-based): its zone case in turn, photo copy or scan in turn per zone, the era in turn."""
    i = n - 1
    zone = ZONES[i % len(ZONES)]
    return zone, (i // len(ZONES)) % 2 == 1, T.ERAS[i % 3]


def build():
    out = G.OUT
    if os.path.exists(out):
        shutil.rmtree(out)
    os.makedirs(out)
    contracts, documents = [], []
    for n in range(1, CASES + 1):
        zone, scanned, era = plan(n)
        T.ERA.update(name=era[0], old=era[2] < 2006, typewriter=era[2] < 1990)
        home = T.next_state()
        b = T.us_person(home)
        j = T.us_person(T.next_state(), last=b.last)
        co = T.TS_COS[(n - 1) % len(T.TS_COS)]
        case = dict(b=b, co=j, contract=T.uniq(lambda: '73' + T.digits(10, False)), member=T.uniq(lambda: T.digits(11)),
                    entity=f'00{R.randint(0, 5)}', date=T.era_date(era), cn_style=R.choice(['plain', 'dash444', 'space444']),
                    price=float(R.randint(18, 60) * 1000), rt=G.routing(), acct=G.account(), card=G.card(),
                    employer=R.choice(G.EMPLOYERS), states=T.deal_states(home))
        if zone == 'passport_90':
            case['nation'] = R.choice(sorted(T.FOREIGN))
        folder = f'{SETNAME}-{n:02d}-id-{zone.replace("_", "-")}-{b.last.lower()}'
        os.makedirs(os.path.join(out, folder))
        files = []
        for k, builder in enumerate([BUILDERS[zone], T.federal_disclosure]):
            name = f'{case["contract"]}-{k + 1:02d}-{builder.__name__.replace("_", "-")}.pdf'
            documents.append(emit(builder, case, co, scanned if k == 0 else False, folder, name))
            files.append(name)
        T.write_json(os.path.join(out, folder, 'manifest.json'), {'businessIdentifiers': {
            'contract_number': case['contract'], 'member_number': case['member'], 'service_entity': case['entity']},
            'metadata': {}, 'files': files}, 2)
        contracts.append(dict(n=n, folder=folder, family='id', company=co['name'], mode='scanned' if scanned else 'photo copy',
                              contract=case['contract'], member=case['member'], entity=case['entity'], borrower=b.name,
                              co_borrower=j.name, foreign=case.get('nation', ''), zone=zone, era=era[0],
                              contract_printed_as=case['cn_style'], field_check_expected='pass',
                              note=f'ID zone case: {zone}', docs=len(files)))
    T.write_json(os.path.join(out, '_index.json'), dict(set=SETNAME, built=dt.datetime.now().isoformat(timespec='seconds'),
                 seed=G.SEED, generator='idgen.py (design chat 13 Dec 13:38)', settings=dict(mask_ssn_last_four=G.LAST_FOUR),
                 contracts=contracts, documents=documents), 1)
    placed = sum(1 for d in documents for p in d['places'] if p['list'] == 'expected')
    print('built', len(contracts), 'cases', len(documents), 'documents',
          sum(len(x['expected']) for x in documents), 'to cover (placed', placed, ')',
          sum(len(x['must_not']) for x in documents), 'must-not')


if __name__ == '__main__':
    build()
