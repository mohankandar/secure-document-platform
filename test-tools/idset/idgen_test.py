"""Tests for idgen.py (the made-up ID set), run in the build container (build-id1.sh) before the build."""
import os, sys, tempfile, unittest

OUT = tempfile.mkdtemp()
sys.argv = ['idgen.py', os.path.join(OUT, 'watched-drops-idtest'), '7', '7']
os.environ['SETNAME'] = 'idtest'
import idgen as I  # noqa: E402


class IdGen(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        I.build()
        import json
        cls.key = json.load(open(os.path.join(OUT, 'watched-drops-idtest', '_index.json'), encoding='utf-8'))

    def test_every_zone_case_is_in_the_first_seven(self):
        self.assertEqual(sorted(c['zone'] for c in self.key['contracts']), sorted(I.ZONES))

    def test_every_id_page_has_its_licence_or_passport_number_to_cover(self):
        for d in self.key['documents']:
            if d['file'].endswith('-01-federal-disclosure.pdf') or '-02-' in d['file']:
                continue
            kinds = {e[0] for e in d['expected']}
            self.assertTrue(kinds & {"Driver's license number", 'Passport number'}, d['type'])

    def test_the_back_repeats_the_licence_number_and_two_ids_hold_two(self):
        for d in self.key['documents']:
            n = sum(1 for e in d['expected'] if e[0] == "Driver's license number")
            if 'front and back' in d['type']:
                self.assertEqual(n, 2)
                self.assertEqual(d['expected'][0][1], [e for e in d['expected'] if e[0] == "Driver's license number"][-1][1])
            if 'Two owners' in d['type']:
                self.assertEqual(n, 2)

    def test_the_back_carries_a_pdf417_that_is_a_value_to_cover_with_its_place(self):
        # B17: ZXing reads the barcode on the finished page; its text holds the licence number, its box is on the page.
        backs = [d for d in self.key['documents'] if 'front and back' in d['type']]
        self.assertTrue(backs)
        for d in backs:
            bars = [e for e in d['expected'] if e[0] == 'ID barcode']
            self.assertEqual(len(bars), 1, d['file'])
            dl = [e for e in d['expected'] if e[0] == "Driver's license number"][0][1]
            self.assertIn('DAQ' + dl + '\n', bars[0][1])
            box = bars[0][3]
            # Where it was drawn on the back (front_back pastes the back at the same place every time): id1w-08's scan
            # once gave ZXing's partial corners, a sliver, as the box.
            self.assertTrue(0.25 < box[0] < 0.28 and 0.43 < box[1] < 0.45 and 0.38 < box[2] < 0.42 and 0.06 < box[3] < 0.1, box)
            i = d['expected'].index(bars[0])
            self.assertEqual([p['value_box'] for p in d['places'] if p['list'] == 'expected' and p['i'] == i], [box])

    def test_no_other_zone_case_has_a_barcode(self):
        for d in self.key['documents']:
            if 'front and back' not in d['type']:
                self.assertFalse([e for e in d['expected'] if e[0] == 'ID barcode'], d['file'])

    def test_most_values_to_cover_are_placed_on_the_pages_written(self):
        docs = [d for d in self.key['documents'] if d['expected']]
        total = sum(len(d['expected']) for d in docs)
        placed = sum(1 for d in docs for p in d['places'] if p['list'] == 'expected')
        self.assertGreaterEqual(placed / total, 0.8, f'{placed} of {total}')

    def test_turned_pages_are_turned(self):
        from PIL import Image
        for d in self.key['documents']:
            if 'turned 90' in d['type']:
                import subprocess
                info = subprocess.run(['pdfinfo', os.path.join(OUT, 'watched-drops-idtest', d['folder'], d['file'])],
                                      capture_output=True, text=True).stdout
                w, h = [float(x) for x in info.split('Page size:')[1].split('pts')[0].split(' x ')]
                self.assertGreater(w, h, d['type'])


if __name__ == '__main__':
    unittest.main(argv=['idgen_test'])
