"""Task 0321: the made-up general-business test set (financial pack first), with page types as plug-ins.

The core builds cases (people, companies, an era, a date order, the case's numbers) and renders each planned page the
way tsgen.py (0289) does: typed, scanned in its era's way (microfilm, carbon, faded, dot-matrix, fax, skew, noisy),
photographed, now and then with one value damaged on purpose (listed as not human-readable). It never names a page type:
it imports every file of the packs asked for (test-tools/finset/pages/<pack>/*.py), and each file registers its page
types with pagekit.page. A new pack is a new folder.

Usage (Linux fonts and poppler, as tsgen.py; run in a throwaway container, see build-fs1.sh):
    SETNAME=fs1w python3 fsgen.py OUT_DIR SEED [CASES] [--packs financial]
Writes OUT_DIR/_index.json in the v6 expected-file form (as ts1), one manifest.json per case and the customer's XML
trigger file. The held-back part (fs1h) is a second run with its own seed and name. Every value is made up.
"""
import datetime as dt, importlib.util, json, os, random, shutil, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
PACKS = ['financial']
if '--packs' in sys.argv:
    k = sys.argv.index('--packs')
    PACKS = sys.argv[k + 1].split(',')
    del sys.argv[k:k + 2]
import pagekit as K  # noqa: E402  (imports tsgen and v6bgen, which read OUT, SEED and CASES from sys.argv)

T, G, R, RV = K.T, K.G, K.R, K.RV
CASES = int(sys.argv[3]) if len(sys.argv) > 3 else 60
SETNAME = os.environ.get('SETNAME', 'fs1w')
PAGES_DIR = os.path.join(HERE, 'pages')
PROPS = ['1471 Heron Pointe Dr, Tampa, FL 33611', '88 Willow Creek Ln, Boise, ID 83709', '3205 Maple Hollow Ct, Omaha, NE 68135',
         '940 Juniper Ridge Rd, Asheville, NC 28803', '27 Old Orchard Way, Concord, NH 03301', '5150 Cedar Bluff Dr, Austin, TX 78745']


def load_packs(packs, root=PAGES_DIR):
    """Imports every page file of the packs named (sorted, so the order never depends on the file system) and returns
    the page types they registered. A pack with no folder or no page stops the build."""
    found = []
    for pack in packs:
        folder = os.path.join(root, pack)
        files = sorted(f for f in os.listdir(folder) if f.endswith('.py') and not f.startswith('_')) if os.path.isdir(folder) else []
        if not files:
            raise SystemExit(f'STOPPED: pack {pack} has no page files in {folder}')
        before = len(K.PAGES)
        K.LOADING['pack'] = pack
        try:
            for f in files:
                spec = importlib.util.spec_from_file_location(f'finset_{pack}_{f[:-3]}', os.path.join(folder, f))
                spec.loader.exec_module(importlib.util.module_from_spec(spec))
        finally:
            K.LOADING['pack'] = None
        found += K.PAGES[before:]
    names = [p.name for p in found]
    dup = sorted({n for n in names if names.count(n) > 1})
    if dup:
        raise SystemExit(f'STOPPED: page types registered twice: {dup}')
    return found


USED = {}


def plan_for(pages, era, foreign, size):
    """The case's pages: one identity page (a foreign customer often two: a passport and a national ID), then others that fit the era and the customer, the least used first (so
    every page type and kind comes round), with a little chance in the order."""
    fits = [p for p in pages if p.fits(era, foreign)]
    ids = [p for p in fits if p.identity]
    rest = [p for p in fits if p not in ids]
    ranked = sorted(ids, key=lambda p: (USED.get(p.name, 0) / p.weight, RV.random()))
    chosen = ranked[:2 if foreign and RV.random() < .6 else 1]
    pool = sorted(rest, key=lambda p: (USED.get(p.name, 0) / p.weight, RV.random()))
    chosen += pool[:max(0, size - len(chosen))]
    for p in chosen:
        USED[p.name] = USED.get(p.name, 0) + 1
    RV.shuffle(chosen)
    return chosen


def new_case(n, era, foreign):
    home = T.next_state() if not foreign else R.choice(sorted(T.STATES))
    b = T.us_person(home)
    j = T.us_person(home, last=b.last) if R.random() < .4 else None
    case = dict(b=b, co=j, contract=G.uniq(lambda: '61' + G.digits(10, False)), member=G.uniq(lambda: G.digits(11)),
                entity=f'00{R.randint(0, 5)}', date=T.era_date(era), cn_style=R.choice(['plain', 'dash444', 'space444', 'dash363']),
                price=float(R.randint(5, 90) * 1000), rt=G.routing(), acct=G.account(), card=G.card(), ein=G.ein(),
                employer=R.choice(G.EMPLOYERS), traded=G.uniq(lambda: '61' + G.digits(10, False)), prop=R.choice(PROPS),
                states=dict(home=home, signed=home, property=home), cos=K.companies())
    if foreign:
        case['nation'] = R.choice(sorted(T.FOREIGN))
        case['id_nation'] = R.choice(sorted(T.NATIONAL))
    # One date order for the whole case's own papers: day-first for most foreign customers (pagekit.date_order).
    case['order'] = K.date_order(day_first=foreign and R.random() < .8)
    return case


def build():
    pages = load_packs(PACKS)
    out = G.OUT
    if os.path.exists(out):
        shutil.rmtree(out)
    os.makedirs(out)
    contracts, documents = [], []
    for n in range(1, CASES + 1):
        i = n - 1
        mode = RV.choice(['digital', 'mixed', 'scanned'])
        era = T.ERAS[i % 3]
        T.ERA.update(name=era[0], old=era[2] < 2006, typewriter=era[2] < 1990 or (era[2] < 2006 and R.random() < .5))
        if T.ERA['old']:
            mode = RV.choice(['scanned', 'scanned', 'mixed'])
        foreign = R.random() < 0.35
        case = new_case(n, era, foreign)
        plan = plan_for(pages, era[0], foreign, RV.randint(4, 7))
        b = case['b']
        folder = f'{SETNAME}-{n:02d}-financial-{b.last.lower()}'
        os.makedirs(os.path.join(out, folder))
        files = []
        for k, page in enumerate(plan):
            name = f'{case["contract"]}-{k + 1:02d}-{page.name}.pdf'
            path = os.path.join(out, folder, name)
            unreadable = []
            if page.image:
                # Design chat 13 Dec 10:47: the places are where the values end up on the page images written.
                with T.key_places.DrawLog() as drawn:
                    imgs, cover, keep, kind = page.make(case)
                    if mode == 'scanned':
                        imgs = [T.era_profile(im, R.choice(T.ERA_SCANS.get(T.ERA['name'], G.SCAN_KINDS))) for im in imgs]
                        how = 'image, scanned'
                    else:
                        imgs = [im.convert('RGB') for im in imgs]
                        how = 'image (photo copy)'
                    places = T.key_places.places_from_pages(drawn.page_words(imgs), cover, keep, [])
                G.images_to_pdf(imgs, path)
                count = len(imgs)
            else:
                # Values drawn inside a picture placed on the typed page are followed onto the page (13 Dec).
                with T.key_places.DrawLog() as pictures:
                    pdf, kind, cover, keep, count = typed(page, case)
                labels = K.LAST_LABELS
                clean_words = pictures.with_pictures(T.key_words_of(pdf, count))
                places = T.key_places.places_from_pages(clean_words, cover, keep, labels)
                scan = mode == 'scanned' or (mode == 'mixed' and k % 2 == 1)
                if scan:
                    prof = R.choice(T.ERA_SCANS.get(T.ERA['name'], G.SCAN_KINDS))
                    fax_from = f'FAX FROM {case["cos"]["bank"]["phone"]}' if prof == 'fax' else None
                    if fax_from:
                        keep.append(['fax header phone', case['cos']['bank']['phone'], 1])
                    dmg = T.pick_damage(cover, pdf) if T.ERA['old'] and T.DAMAGE_R.random() < T.DAMAGE_SHARE else None
                    with T.key_places.DrawLog() as drawn:
                        drawn.follow_scan(G, clean_words)
                        if prof in ('microfilm', 'carbon', 'faded', 'dotmatrix'):
                            T.era_scanned(pdf, prof, path, dmg)
                        else:
                            T.ts_scanned(pdf, prof, path, fax_from, dmg)
                        places = T.key_places.places_from_pages(drawn.page_words(drawn.final), cover, keep, labels)
                    if dmg:
                        unreadable.append([dmg['label'], dmg['value'], dmg['page'], dmg['box'], dmg['how']])
                    how = f'scanned ({prof})'
                else:
                    T.write_file(path, pdf)
                    how = 'typed'
            files.append(name)
            documents.append(dict(folder=folder, contract=case['contract'], file=name, type=kind, page_type=page.name,
                                  pack=page.pack, rendering=how, pages=count, expected=cover, must_not=keep,
                                  not_human_readable=unreadable, places=places))
        T.write_json(os.path.join(out, folder, 'manifest.json'),
                     {'businessIdentifiers': {'contract_number': case['contract'], 'member_number': case['member'],
                                              'service_entity': case['entity']}, 'metadata': {}, 'files': files}, 2)
        T.write_customer_manifests(os.path.join(out, folder), case, files)
        contracts.append(dict(n=n, folder=folder, family='financial', mode=mode, contract=case['contract'], member=case['member'],
                              entity=case['entity'], borrower=b.name, co_borrower=case['co'].name if case['co'] else '',
                              foreign=(case.get('nation', '') + '/' + case.get('id_nation', '')) if foreign else '',
                              era=era[0], date_order=case['order'], contract_printed_as=case['cn_style'],
                              field_check_expected='pass', docs=len(files)))
    T.write_json(os.path.join(out, '_index.json'),
                 dict(set=SETNAME, built=dt.datetime.now().isoformat(timespec='seconds'), seed=G.SEED, generator='fsgen.py (0321)',
                      packs=PACKS, settings=dict(mask_ssn_last_four=G.LAST_FOUR), contracts=contracts, documents=documents,
                      varied=dict(labels=sorted({tuple(x) for x in G.VARIED_LABELS}))), 1)
    print(summary(contracts, documents))


def typed(page, case):
    """A typed page: its PDF bytes, type, values to cover, values that stay and page count (pagekit.done)."""
    return page.make(case)


# The set's own bar (0321 plan): at least BAR values of each kind covered and of each class of look-alike or kept value.
BAR = 30
MUST_NOT_CLASSES = [('SSN-shaped look-alike', lambda l: '(SSN-shaped)' in l),
                    ('9 digits, not a routing number', lambda l: '(9 digits' in l),
                    ('16 digits, fails the card check', lambda l: 'fails the card check' in l),
                    ('already-masked card', lambda l: l.startswith('already-masked card')),
                    ('routing number alone', lambda l: l.startswith('routing number alone')),
                    ('phone', lambda l: 'phone' in l),
                    ('date that is not a birth date', lambda l: l.endswith(' date') or 'expiry' in l),
                    ('business reference or id', lambda l: l.endswith((' number', ' id', 'ID', ' reference')) and 'phone' not in l)]


def bar(documents):
    """Lines saying, per kind covered and per must-not class, whether the set holds at least BAR of it."""
    kinds, classes = {}, {}
    for doc in documents:
        for e in doc['expected']:
            kinds[e[0]] = kinds.get(e[0], 0) + 1
        for e in doc['must_not']:
            for name, test in MUST_NOT_CLASSES:
                if test(e[0]):
                    classes[name] = classes.get(name, 0) + 1
                    break
    out = []
    for title, counts, names in (('kind', kinds, sorted(kinds)), ('must-not class', classes, [n for n, _ in MUST_NOT_CLASSES])):
        for n in names:
            v = counts.get(n, 0)
            out.append(f'bar {title}: {n} {v} {"ok" if v >= BAR else "BELOW " + str(BAR)}')
    return out


def summary(contracts, documents):
    """Counts only (no values): cases, documents, per era, per date order, per kind covered and per must-not."""
    lines = [f'built {len(contracts)} cases {len(documents)} documents '
             f'{sum(len(x["expected"]) for x in documents)} to cover {sum(len(x["must_not"]) for x in documents)} must-not']
    for title, key in (('era', 'era'), ('date order', 'date_order')):
        c = {}
        for x in contracts:
            c[x[key]] = c.get(x[key], 0) + 1
        lines.append(f'{title}: ' + ', '.join(f'{k} {v}' for k, v in sorted(c.items())))
    for title, field in (('to cover', 'expected'), ('must-not', 'must_not')):
        c = {}
        for doc in documents:
            for e in doc[field]:
                c[e[0]] = c.get(e[0], 0) + 1
        lines.append(f'{title}:')
        lines += [f'  {v:4d}  {k}' for k, v in sorted(c.items())]
    c = {}
    for doc in documents:
        c[doc['page_type']] = c.get(doc['page_type'], 0) + 1
    lines.append('page types: ' + ', '.join(f'{k} {v}' for k, v in sorted(c.items())))
    lines += bar(documents)
    return '\n'.join(lines)


if __name__ == '__main__':
    build()
