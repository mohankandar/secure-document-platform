"""Task 0321: tests of the general-business set's core and its financial pack (run in the build container:
python3 -B fsgen_test.py). Values are made up."""
import datetime as dt, os, sys, tempfile, textwrap, unittest

sys.argv = [sys.argv[0], os.path.join(tempfile.mkdtemp(), 'out'), '11']
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fsgen as F  # noqa: E402

K, T, G = F.K, F.T, F.G
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'timeshare'))
import ts_traps  # noqa: E402

PAGES = F.load_packs(['financial'])
BY_NAME = {p.name: p for p in PAGES}


def era(name):
    e = next(x for x in T.ERAS if x[0] == name)
    T.ERA.update(name=e[0], old=e[2] < 2006, typewriter=e[2] < 1990)
    return e


def a_case(era_name='2006-2026', foreign=False):
    return F.new_case(1, era(era_name), foreign)


def text_of(pdf_bytes):
    with tempfile.NamedTemporaryFile(suffix='.pdf', delete=False) as f:
        f.write(pdf_bytes)
        path = f.name
    try:
        pages = int(os.popen(f'pdfinfo {path}').read().split('Pages:')[1].split()[0])
        return {pg: ts_traps.norm(''.join(w[0] for w in ts_traps.text_words(path, pg))) for pg in range(1, pages + 1)}
    finally:
        os.unlink(path)


class Plugins(unittest.TestCase):
    def test_the_financial_pack_registers_its_page_types_from_its_own_folder(self):
        self.assertGreaterEqual(len(PAGES), 20)
        self.assertTrue(all(p.pack == 'financial' for p in PAGES))

    def test_a_new_pack_is_a_new_folder_and_no_core_change(self):
        root = tempfile.mkdtemp()
        os.makedirs(os.path.join(root, 'health'))
        with open(os.path.join(root, 'health', 'clinic_letter.py'), 'w') as f:
            f.write(textwrap.dedent('''
                from pagekit import page, done, Doc
                @page('clinic-letter', kinds=['Date of birth'], must_not=['visit date'])
                def make(case):
                    d = Doc()
                    return done(d, '', 'clinic letter')
            '''))
        found = F.load_packs(['health'], root=root)
        self.assertEqual([(p.name, p.pack) for p in found], [('clinic-letter', 'health')])
        K.PAGES[:] = [p for p in K.PAGES if p.pack != 'health']

    def test_a_pack_with_no_pages_stops_the_build(self):
        root = tempfile.mkdtemp()
        os.makedirs(os.path.join(root, 'empty'))
        with self.assertRaises(SystemExit):
            F.load_packs(['empty'], root=root)

    def test_a_page_with_a_label_the_scorer_does_not_know_is_refused(self):
        with self.assertRaises(ValueError):
            K.page('x', kinds=['Social security'], must_not=['date'])

    def test_a_page_that_keeps_nothing_is_refused(self):
        with self.assertRaises(ValueError):
            K.page('x', kinds=['SSN'], must_not=[])


class Dates(unittest.TestCase):
    D = dt.date(1987, 3, 4)

    def test_every_order(self):
        want = {'us': '03/04/1987', 'us-short': '3/4/87', 'us-dash': '03-04-1987', 'day-first': '04/03/1987',
                'day-first-dots': '04.03.1987', 'day-first-short': '04/03/87', 'iso': '1987-03-04', 'long': 'March 4, 1987',
                'long-day-first': '4 March 1987', 'abbr': '04-MAR-1987'}
        self.assertEqual({k: K.show(self.D, k) for k in K.ORDERS}, want)

    def test_a_foreign_sender_writes_day_first(self):
        era('2006-2026')
        for _ in range(50):
            self.assertIn(K.date_order(day_first=True), K.DAY_FIRST_ORDERS)


class TypedPages(unittest.TestCase):
    """Every typed page in every era it fits: each value to cover and each value that stays is on its page's text, and
    every label is one the scorer knows."""

    def test_every_value_is_printed_on_its_page(self):
        for p in PAGES:
            if p.image:
                continue
            for e in T.ERAS:
                if not p.fits(e[0], False):
                    continue
                with self.subTest(page=p.name, era=e[0]):
                    pdf, kind, cover, keep, pages = p.make(a_case(e[0]))
                    text = text_of(pdf)
                    self.assertTrue(keep, 'a page keeps something visible')
                    for label, value, pg in cover + keep:
                        self.assertIn(ts_traps.norm(value), text[pg], f'{label} not on page {pg}')
                    for label, _, _ in cover:
                        self.assertIn(label, K.LABELS_KNOWN)
                        self.assertIn(label, p.kinds, 'a page covers only the kinds it declares')

    def test_a_recent_card_statement_masks_the_card_and_an_old_one_covers_it(self):
        _, _, cover, keep, _ = BY_NAME['card-statement'].make(a_case('2006-2026'))
        self.assertNotIn('Credit card number', [c[0] for c in cover])
        self.assertIn('already-masked card (must stay)', [k[0] for k in keep])
        _, _, cover, _, _ = BY_NAME['card-statement'].make(a_case('1975-1989'))
        self.assertIn('Credit card number', [c[0] for c in cover])

    def test_the_mortgage_note_covers_nothing(self):
        _, _, cover, keep, _ = BY_NAME['mortgage-note'].make(a_case())
        self.assertEqual(cover, [])
        self.assertGreaterEqual(len(keep), 4)

    def test_a_routing_number_alone_stays(self):
        _, _, cover, keep, _ = BY_NAME['payoff-letter'].make(a_case())
        self.assertNotIn('Bank routing number', [c[0] for c in cover])
        alone = [k[1] for k in keep if k[0] == 'routing number alone (no account)']
        self.assertEqual(len(alone), 1)
        self.assertEqual(sum(int(x) * y for x, y in zip(alone[0], [3, 7, 1, 3, 7, 1, 3, 7, 1])) % 10, 0, 'a real routing number')

    def test_the_customer_letter_puts_the_numbers_in_sentences_and_labels_none(self):
        _, _, cover, _, _ = BY_NAME['customer-letter'].make(a_case())
        self.assertEqual(sorted(c[0] for c in cover), ['Bank account number', 'Bank routing number', 'Date of birth', 'SSN'])


class ImagePages(unittest.TestCase):
    def test_id_pages_cover_only_declared_kinds(self):
        for p in PAGES:
            if not p.image:
                continue
            for e in T.ERAS:
                for foreign in (False, True):
                    if not p.fits(e[0], foreign):
                        continue
                    with self.subTest(page=p.name, era=e[0], foreign=foreign):
                        imgs, cover, keep, kind = p.make(a_case(e[0], foreign))
                        self.assertTrue(imgs)
                        for label, _, _ in cover:
                            self.assertIn(label, p.kinds)


class Plans(unittest.TestCase):
    def test_every_case_has_one_id_and_every_page_type_comes_round(self):
        F.USED.clear()
        seen = set()
        for n in range(60):
            e = T.ERAS[n % 3]
            foreign = n % 4 == 0
            plan = F.plan_for(PAGES, e[0], foreign, 5)
            self.assertEqual(sum(1 for p in plan if p.identity), 1) if not foreign else self.assertIn(sum(1 for p in plan if p.identity), (1, 2))
            self.assertTrue(all(p.fits(e[0], foreign) for p in plan))
            seen |= {p.name for p in plan}
        self.assertEqual(seen, set(BY_NAME))

    def test_the_bar_names_each_kind_and_class_below_it(self):
        docs = [dict(expected=[['SSN', 'x', 1]] * 30 + [['CVV', 'y', 1]], must_not=[['phone', 'z', 1]] * 31)]
        lines = F.bar(docs)
        self.assertIn('bar kind: SSN 30 ok', lines)
        self.assertIn('bar kind: CVV 1 BELOW 30', lines)
        self.assertIn('bar must-not class: phone 31 ok', lines)
        self.assertIn('bar must-not class: routing number alone 0 BELOW 30', lines)

    def test_foreign_customers_get_foreign_ids_only(self):
        for _ in range(20):
            plan = F.plan_for(PAGES, '2006-2026', True, 6)
            self.assertFalse([p.name for p in plan if p.name in ('drivers-license', 'us-passport', 'voided-check')])


if __name__ == '__main__':
    unittest.main(argv=[sys.argv[0]], verbosity=1)
