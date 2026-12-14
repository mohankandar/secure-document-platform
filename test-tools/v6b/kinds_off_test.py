"""Task 0170: tests for kinds_off.py (python -m unittest test-tools/v6b/kinds_off_test.py). Made-up values only."""
import os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kinds_off import turn_off


def index():
    return {'settings': {'mask_ssn_last_four': True}, 'documents': [
        {'expected': [['SSN', '000-00-0001', 1], ['EIN', '00-0000001', 1], ['Passport number (MRZ line)', 'X0000001', 2]],
         'must_not': [['phone', '(000) 555-0100', 1]], 'hard_for_ocr': ['00-0000001', '000-00-0001']},
        {'expected': [['ITIN', '900-70-0001', 1]], 'must_not': []}]}


class KindsOffTest(unittest.TestCase):
    def test_values_of_kinds_off_become_must_not(self):
        idx = index()
        self.assertEqual(turn_off(idx, ['EIN', 'PASSPORT_NUMBER']), 2)
        d = idx['documents'][0]
        self.assertEqual(d['expected'], [['SSN', '000-00-0001', 1]])
        self.assertEqual(d['must_not'], [['phone', '(000) 555-0100', 1], ['EIN (kind off)', '00-0000001', 1],
                                         ['Passport number (MRZ line) (kind off)', 'X0000001', 2]])
        self.assertEqual(idx['documents'][1]['expected'], [['ITIN', '900-70-0001', 1]], 'ITIN was not named')

    def test_hard_for_ocr_keeps_only_values_to_cover(self):
        idx = index()
        turn_off(idx, ['EIN'])
        self.assertEqual(idx['documents'][0]['hard_for_ocr'], ['000-00-0001'])
        self.assertNotIn('hard_for_ocr', idx['documents'][1])

    def test_the_setting_is_written_beside_the_last_four_setting(self):
        idx = index()
        turn_off(idx, ['ITIN', 'EIN'])
        turn_off(idx, ['EIN'])
        self.assertEqual(idx['settings'], {'mask_ssn_last_four': True, 'kinds_off': ['EIN', 'ITIN']})

    def test_an_unknown_kind_stops(self):
        with self.assertRaises(SystemExit):
            turn_off(index(), ['NAME'])


if __name__ == '__main__':
    unittest.main()
