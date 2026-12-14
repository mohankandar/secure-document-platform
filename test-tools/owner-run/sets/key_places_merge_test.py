"""Tests for key_places_merge.py (made-up values only)."""
import unittest

import key_places_merge as M

BOX_A, BOX_B, BOX_C = [0.1, 0.1, 0.1, 0.02], [0.1, 0.5, 0.1, 0.02], [0.4, 0.3, 0.1, 0.02]


def rebuilt():
    return dict(file='f.pdf',
                expected=[['EIN', '12-3456789', 1], ['SSN', '900-12-3456', 1]],
                must_not=[['date', '01/02/1990', 1], ['date', '01/02/1990', 1]],
                places=[dict(list='expected', i=0, label='EIN', value_box=BOX_C, label_box=None),
                        dict(list='expected', i=1, label='SS#', value_box=BOX_A, label_box=None),
                        dict(list='must_not', i=0, label=None, value_box=BOX_A, label_box=None),
                        dict(list='must_not', i=1, label=None, value_box=BOX_B, label_box=None)])


class Merge(unittest.TestCase):
    def test_a_value_moved_to_must_not_keeps_its_place_under_its_new_list(self):
        key = dict(file='f.pdf', expected=[['SSN', '900-12-3456', 1]],
                   must_not=[['date', '01/02/1990', 1], ['date', '01/02/1990', 1], ['EIN (off)', '12-3456789', 1]])
        places, placed, entries = M.merge_doc(key, rebuilt())
        self.assertEqual((placed, entries), (4, 4))
        ein = next(p for p in places if p['list'] == 'must_not' and p['i'] == 2)
        self.assertEqual(ein['value_box'], BOX_C)
        self.assertEqual(ein['label'], 'EIN')

    def test_the_same_value_twice_takes_the_places_in_order(self):
        key = dict(file='f.pdf', expected=[], must_not=[['date', '01/02/1990', 1], ['date', '01/02/1990', 1]])
        places, _, _ = M.merge_doc(key, rebuilt())
        self.assertEqual([p['value_box'] for p in places], [BOX_A, BOX_B])

    def test_a_hand_added_value_gets_no_place(self):
        key = dict(file='f.pdf', expected=[['SSN', '111-22-3333', 1]], must_not=[])
        self.assertEqual(M.merge_doc(key, rebuilt())[1], 0)

    def test_a_document_missing_from_the_rebuild_is_named(self):
        key = dict(documents=[dict(file='g.pdf', expected=[], must_not=[])])
        missing, _, _ = M.merge(key, dict(documents=[rebuilt()]))
        self.assertEqual(missing, ['g.pdf'])

    def test_other_fields_stay(self):
        key = dict(documents=[dict(file='f.pdf', expected=[['SSN', '900-12-3456', 1]], must_not=[], hard_for_ocr=['x'])])
        M.merge(key, dict(documents=[rebuilt()]))
        self.assertEqual(key['documents'][0]['hard_for_ocr'], ['x'])
        self.assertEqual(key['documents'][0]['expected'], [['SSN', '900-12-3456', 1]])


if __name__ == '__main__':
    unittest.main()
