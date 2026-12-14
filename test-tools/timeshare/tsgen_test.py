"""Task 0289: tests of tsgen.py's own parts (run in the build container: python3 -B tsgen_test.py). Values are made up."""
import os, re, shutil, sys, tempfile, unittest

sys.argv = [sys.argv[0], os.path.join(tempfile.mkdtemp(), 'out'), '7']
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tsgen as T  # noqa: E402

ABA = [3, 7, 1, 3, 7, 1, 3, 7, 1]


def luhn_ok(n):
    s = 0
    for i, ch in enumerate(reversed(n)):
        v = int(ch) * (2 if i % 2 else 1)
        s += v - 9 if v > 9 else v
    return s % 10 == 0


class LookAlikes(unittest.TestCase):
    def test_batch_number_fails_the_routing_check(self):
        for _ in range(200):
            v = T.not_routing()
            self.assertRegex(v, r'^\d{9}$')
            self.assertNotEqual(sum(int(x) * y for x, y in zip(v, ABA)) % 10, 0)

    def test_routing_numbers_pass_it(self):
        for _ in range(50):
            v = T.G.routing()
            self.assertEqual(sum(int(x) * y for x, y in zip(v, ABA)) % 10, 0)

    def test_rewards_number_fails_the_card_check(self):
        for _ in range(200):
            v = T.not_card()
            self.assertRegex(v, r'^\d{4} \d{4} \d{4} \d{4}$')
            self.assertFalse(luhn_ok(v.replace(' ', '')))

    def test_confirmation_is_ssn_shaped(self):
        self.assertRegex(T.confirmation_324(), r'^\d{3}-\d{2}-\d{4}$')


class ForeignIds(unittest.TestCase):
    def setUp(self):
        self.case = dict(b=T.Person(), co=None, contract='731234567890', member='12345678901', cn_style='plain',
                         date=T.dt.date(2026, 5, 4))

    def test_passport_page_covers_number_dob_and_their_mrz_forms(self):
        for nat in sorted(T.FOREIGN):
            self.case['nation'] = nat
            imgs, cover, keep, kind = T.foreign_passport(self.case, T.TS_COS[0])
            labels = [c[0] for c in cover]
            self.assertEqual(labels, ['Passport number', 'Date of birth', 'Passport number (MRZ line)', 'Date of birth (MRZ, YYMMDD)'])
            self.assertIn(nat, kind)
            for c in cover:
                self.assertIn(c[0], LABELS_KNOWN)
            self.assertEqual(['contract number', 'passport expiry'], [k[0] for k in keep])

    def test_mrz_check_digit(self):
        # ICAO 9303's own example document number and its check digit.
        self.assertEqual(T.G.mrz_check('L898902C3'), '6')

    def test_td3_composite_check_digit(self):
        # ICAO 9303's own TD3 line 2; its last character is the composite check digit.
        line = 'L898902C36UTO7408122F1204159ZE184226B<<<<<10'
        self.assertEqual(T.G.td3_composite(line[:43]), line[43])

    def test_passport_zones_carry_their_real_composite_here_and_v6b_keeps_its_old_ending(self):
        self.assertTrue(T.G.TD3_COMPOSITE)
        first42 = 'X12345678' + T.G.mrz_check('X12345678') + 'DEU' + '7408122' + 'F' + '3001015'
        first42 = first42.ljust(42, '<')
        line = first42 + T.G.td3_tail(first42)
        self.assertEqual(len(line), 44)
        self.assertEqual(line[42], '<')
        self.assertEqual(line[43], T.G.td3_composite(line[:43]))
        try:
            T.G.TD3_COMPOSITE = False
            self.assertEqual(T.G.td3_tail(first42), '<0')
        finally:
            T.G.TD3_COMPOSITE = True

    def test_licence_covers_number_and_dob_only(self):
        for nat in sorted(T.FOREIGN):
            self.case['nation'] = nat
            _, cover, keep, _ = T.foreign_dl(self.case, T.TS_COS[1])
            self.assertEqual(sorted(c[0] for c in cover), ["Date of birth", "Driver's license number"])
            self.assertIn('licence expiry date', [k[0] for k in keep])


class TypedDocuments(unittest.TestCase):
    def case(self, joint=True):
        b = T.Person()
        return dict(b=b, co=T.Person(last=b.last) if joint else None, contract='731234567890', member='12345678901',
                    entity='001', date=T.dt.date(2026, 5, 4), cn_style='dash444', price=30000.0, rt=T.G.routing(),
                    acct=T.G.account(), card=T.G.card(), employer='Summit Electric Co.', traded='739876543210')

    def test_every_label_is_one_the_scorer_knows(self):
        for builder in (T.ts_points_contract, T.ts_credit_app, T.ts_ach_down_payment, T.ts_maint_fee_statement, T.ts_deed,
                        T.disclosure_for('NV', 'property'), T.federal_disclosure, T.id_payment_verification):
            d, _ = builder(self.case(), T.TS_COS[2])
            d.finish()
            for c in d.cover:
                self.assertIn(c[0], LABELS_KNOWN, f'{builder.__name__}: {c[0]}')

    def test_controls_have_nothing_to_cover_but_have_look_alikes(self):
        d, kind = T.ts_maint_fee_statement(self.case(), T.TS_COS[0])
        d.finish()
        self.assertEqual(d.cover, [])
        self.assertIn('control', kind)
        self.assertTrue(any(k[0].startswith('look-alike') for k in d.keep))
        d, _ = T.ts_deed(self.case(), T.TS_COS[3])
        d.finish()
        self.assertEqual(d.cover, [])

    def test_credit_app_covers_both_applicants(self):
        d, _ = T.ts_credit_app(self.case(joint=True), T.TS_COS[0])
        d.finish()
        kinds = [c[0] for c in d.cover]
        self.assertEqual(kinds.count('SSN'), 2)
        self.assertEqual(kinds.count("Driver's license number"), 2)
        self.assertEqual(kinds.count('Credit score'), 1)


class Plans(unittest.TestCase):
    def test_a_plan_has_one_main_contract_its_states_and_the_right_ids(self):
        for i in range(300):
            foreign = i % 3 == 0
            states = T.deal_states(None if foreign else 'OH')
            plan = T.plan_for(states, foreign, joint=not foreign and i % 2 == 0)
            names = [b.__name__ for b in plan]
            self.assertEqual(sum(b in T.MAIN for b in plan), 1)
            self.assertEqual(len(names), len(set(names)))
            self.assertIn('federal_disclosure', names)
            for role in ('signed', 'property'):
                self.assertTrue(any(n.startswith(f'state_disclosure_{states[role].lower()}_') for n in names))
            if foreign:
                self.assertTrue(any(b in T.FOREIGN_IDS for b in plan))
                self.assertFalse(any(b in (T.us_dl, T.us_dl_co, T.G.passport, T.id_payment_verification) for b in plan))
            else:
                self.assertIn(T.us_dl, plan)
                self.assertEqual(T.us_dl_co in plan, i % 2 == 0)

    def test_the_states_go_round_all_51_first(self):
        T.ROUND.clear()
        self.assertEqual(sorted(T.next_state() for _ in range(51)), sorted(T.STATES))
        self.assertEqual(len(T.STATES), 51)


class StatesAndCards(unittest.TestCase):
    def test_the_round_holds_every_state_and_dc_before_repeats(self):
        saved = list(T.ROUND)
        T.ROUND.clear()
        try:
            got = [T.next_state() for _ in range(len(T.STATES))]
        finally:
            T.ROUND[:] = saved
        self.assertEqual(set(got), set(T.STATES))
        self.assertEqual(len(T.STATES), 51)

    def test_each_state_draws_its_own_licence_shape(self):
        for st, (_, _, z3, shape) in T.STATES.items():
            p = T.us_person(st)
            self.assertEqual(p.state, st)
            self.assertTrue(p.zip.startswith(z3))
            self.assertEqual(len(p.dl), len(shape))
            im, values = T.us_dl_card(p, T.dt.date(2026, 5, 4))
            self.assertIn(("Driver's license number", p.dl), values)
            self.assertIn(('Date of birth', T.mdy(p.dob)), values)

    def test_td1_zone_matches_icao_example(self):
        # ICAO 9303 part 5's specimen ID card: document number check 7, composite check 6.
        p = T.Person()
        p.dob, p.sex, p.last, p.first = T.dt.date(1974, 8, 12), 'F', 'ERIKSSON', 'ANNA'
        l1, l2, l3, mrz_num, db = T.td1_lines('UTO', 'D23145890', p, T.dt.date(2012, 4, 15))
        self.assertEqual(l1, 'I<UTOD231458907<<<<<<<<<<<<<<<')
        self.assertEqual(l2, '7408122F1204159UTO<<<<<<<<<<<6')
        self.assertEqual((len(l1), len(l2), len(l3)), (30, 30, 30))
        self.assertEqual(mrz_num, 'D231458907')
        self.assertEqual(db, '740812')

    def test_national_id_card_covers_its_number_dob_and_zone(self):
        for nat in sorted(T.NATIONAL):
            case = dict(b=T.Person(), contract='731234567890', cn_style='plain', date=T.dt.date(2026, 5, 4), id_nation=nat)
            _, cover, keep, kind = T.national_id(case, T.TS_COS[0])
            self.assertEqual([c[0] for c in cover], ['National ID number', 'Date of birth', 'National ID number (MRZ line)',
                                                     'Date of birth (MRZ, YYMMDD)'])
            self.assertIn(nat, kind)
            self.assertIn('ID card expiry', [k[0] for k in keep])

    def test_spain_dni_letter_follows_its_number(self):
        for _ in range(50):
            v = T.NATIONAL['ESP']['num']()
            self.assertEqual(v[8], 'TRWAGMYFPDXBNJZSQVHLCKE'[int(v[:8]) % 23])


class Rendering(unittest.TestCase):
    def test_pictures_inside_a_typed_page_are_not_marked_plain_typed(self):
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'tsgen.py'), encoding='utf-8') as f:
            src = f.read()
        self.assertIn("'typed, pictures inside' if builder is id_payment_verification", src)


class Eras(unittest.TestCase):
    def tearDown(self):
        T.ERA.update(name='2006-2026', old=False, typewriter=False)

    def test_a_recent_card_is_masked_and_must_stay_an_old_one_is_full_and_covered(self):
        num = T.G.card()[0]
        d = T.Doc()
        v = T.masked_or_full(d, num)
        self.assertTrue(v.endswith(num[-4:]) and v != num)
        self.assertEqual(d.keep[-1][0], 'already-masked card (must stay)')
        T.ERA.update(name='1975-1989', old=True)
        d = T.Doc()
        self.assertEqual(T.masked_or_full(d, num), num)
        self.assertEqual(d.cover[-1][:2], ['Credit card number', num])

    def test_old_licences_of_some_states_carry_the_ssn(self):
        T.ERA.update(name='1975-1989', old=True)
        seen = 0
        for _ in range(60):
            p = T.us_person('VA')
            self.assertLess(p.dob.year, 1975 - 20)
            if p.dl.replace('-', '') == p.ssn.replace('-', ''):
                seen += 1
        self.assertGreater(seen, 10)
        p = T.us_person('OH')
        self.assertNotEqual(p.dl.replace('-', ''), p.ssn.replace('-', ''))

    def test_typewriter_pages_before_1990(self):
        T.ERA.update(name='1975-1989', old=True, typewriter=True)
        self.assertEqual((T.Doc().f, T.Doc().fb), ('mono', 'mono-b'))

    def test_imprint_slip_covers_the_full_card(self):
        case = dict(b=T.Person(), contract='731234567890', cn_style='plain', card=T.G.card(), date=T.dt.date(1983, 5, 4))
        _, cover, keep, kind = T.card_imprint_slip(case, T.TS_COS[0])
        self.assertEqual(cover, [['Credit card number', case['card'][0], 1]])
        self.assertIn('card expiry', [k[0] for k in keep])

    def test_the_date_a_deposit_was_paid_by_card_is_a_must_not(self):
        # Design chat 13 Dec 10:18 (A 07:51): the date printed after the card on the state disclosure was in no list.
        said, para = [], T.Doc.para
        T.Doc.para = lambda self, text, *a, **k: (said.append(text), para(self, text, *a, **k))[1]
        try:
            seen = 0
            for era in (dict(name='2006-2026', old=False), dict(name='1975-1989', old=True)):
                T.ERA.update(**era)
                for _ in range(40):
                    case = dict(b=T.Person(), contract='731234567890', cn_style='plain', card=T.G.card(),
                                date=T.dt.date(1983, 5, 4))
                    said.clear()
                    d, _ = T.state_disclosure(case, T.TS_COS[0], 'OH', 'home')
                    if any(t.startswith('Deposit paid by card') for t in said):
                        seen += 1
                        self.assertIn(['card deposit date', T.mdy(case['date'])], [k[:2] for k in d.keep])
        finally:
            T.Doc.para = para
        self.assertGreater(seen, 10)

    def test_archive_scans_keep_the_page_size(self):
        im = T.Image.new('L', (400, 500), 255)
        T.G.ImageDraw.Draw(im).text((20, 20), 'TEST 123', fill=0)
        for kind in ('microfilm', 'carbon', 'faded', 'dotmatrix'):
            out = T.era_profile(im.copy(), kind)
            self.assertEqual((out.mode, out.size), ('RGB', (400, 500)), kind)


class Manifests(unittest.TestCase):
    def test_xml_and_customer_json_name_the_case_and_its_files_in_order(self):
        import json, xml.etree.ElementTree as ET
        folder = tempfile.mkdtemp()
        p = T.Person()
        case = dict(b=p, contract='731234567890', member='12345678901', entity='002', date=T.dt.date(2026, 5, 4))
        T.write_customer_manifests(folder, case, ['a.pdf', 'b & c.pdf'])
        root = ET.parse(os.path.join(folder, 'manifest.xml')).getroot()
        self.assertEqual(root.findtext('Transaction/ContractNumber'), '731234567890')
        self.assertEqual(root.findtext('Transaction/LastName'), p.last)
        self.assertEqual([d.findtext('FileName') for d in root.findall('Documents/Document')], ['a.pdf', 'b & c.pdf'])
        with open(os.path.join(folder, 'manifest-customer.json'), encoding='utf-8') as f:
            j = json.load(f)
        self.assertEqual(j['transaction']['memberNumber'], '12345678901')
        self.assertEqual([d['fileName'] for d in j['documents']], ['a.pdf', 'b & c.pdf'])


# The labels the scorer reads (test-tools/owner-run/labels.mjs V6_KINDS); a new label must be added there first.
LABELS_KNOWN = {'SSN', 'Date of birth', 'Bank routing number', 'Bank account number', 'Credit card number',
                "Driver's license number", 'Credit score', 'EIN', 'ITIN', 'CVV', 'Passport number',
                'Passport number (MRZ line)', 'Date of birth (MRZ, YYMMDD)', 'National ID number',
                'National ID number (MRZ line)',
                'SSN (labelled last four; covered because "Treat labeled last-four SSNs as sensitive" is on)'}

class NotHumanReadable(unittest.TestCase):
    """Owner 9 Dec 01:19: a value damaged on purpose is listed apart; nothing else is (when in doubt: readable)."""

    def test_damage_covers_most_of_the_value(self):
        from PIL import Image
        im = Image.new('L', (1000, 1000), 255)
        box = [0.30, 0.40, 0.20, 0.02]
        for how in T.DAMAGE_HOW:
            lo, hi = T.damage(im, box, how).crop((310, 402, 460, 418)).getextrema()
            if how == 'smudge':
                self.assertLess(hi, 120)  # all dark
            else:
                self.assertGreater(lo, 230)  # no ink left

    def test_only_the_chosen_page_is_damaged(self):
        from PIL import Image
        pages = [Image.new('L', (100, 100), 255) for _ in range(3)]
        out = T.damaged(pages, dict(page=2, box=[0.1, 0.1, 0.5, 0.1], how='smudge'))
        self.assertEqual(out[0].getextrema(), (255, 255))
        self.assertLess(out[1].getextrema()[0], 100)
        self.assertEqual(out[2].getextrema(), (255, 255))
        self.assertIs(T.damaged(pages, None), pages)

    @unittest.skipUnless(shutil.which('pdftotext'), 'needs poppler (the build container has it)')
    def test_picked_value_is_a_page_value_found_once(self):
        d, _ = T.ts_credit_app(TypedDocuments().case(joint=True), T.TS_COS[0])
        pdf = d.finish()
        dmg = T.pick_damage(d.cover, pdf)
        self.assertIsNotNone(dmg)
        self.assertEqual(d.cover[dmg['index']][:2], [dmg['label'], dmg['value']])
        self.assertTrue(all(0 <= v <= 1 for v in dmg['box']))

    def test_damage_has_its_own_random_stream(self):
        self.assertIsNot(T.DAMAGE_R, T.R)


if __name__ == '__main__':
    unittest.main(argv=[sys.argv[0]], verbosity=1)
