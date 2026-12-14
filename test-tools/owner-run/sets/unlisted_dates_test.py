"""Tests of unlisted_dates.card_line_dates (python3 -B unlisted_dates_test.py). Values are made up."""
import os, sys, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from unlisted_dates import card_line_dates  # noqa: E402

CARD = '4111 1111 1111 1111'


class CardLineDates(unittest.TestCase):
    def test_an_unlisted_date_after_a_card_number_is_reported(self):
        line = f'Deposit paid by card {CARD} on 03/14/1987.'
        self.assertEqual(card_line_dates(line, [CARD], [CARD]), ['03/14/1987'])

    def test_a_listed_date_is_not(self):
        line = f'Deposit paid by card {CARD} on 03/14/1987.'
        self.assertEqual(card_line_dates(line, [CARD], [CARD, '03/14/1987']), [])

    def test_an_expiry_beside_its_label_is_reported_until_listed(self):
        line = 'Card Number  XXXX XXXX XXXX 1111      Exp.  07/29'
        self.assertEqual(card_line_dates(line, [], []), ['07/29'])
        self.assertEqual(card_line_dates(line, [], ['07/29']), [])

    def test_a_masked_card_counts_as_the_card(self):
        line = 'Paid by ****1111 on 1987-03-14'
        self.assertEqual(card_line_dates(line, ['****1111'], ['****1111']), ['1987-03-14'])

    def test_a_date_on_a_line_without_a_card_is_left_alone(self):
        self.assertEqual(card_line_dates('Signed on March 14, 1987 at Orlando.', [CARD], []), [])

    def test_the_word_card_alone_is_not_a_card_line(self):
        self.assertEqual(card_line_dates('03/14 Debit card purchase, Main St Grocery 42.10', [CARD], []), [])

    def test_long_dates_are_found(self):
        line = f'Card {CARD} authorized March 14, 1987'
        self.assertEqual(card_line_dates(line, [CARD], [CARD]), ['March 14, 1987'])


if __name__ == '__main__':
    unittest.main()
