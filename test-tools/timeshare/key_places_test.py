"""Tests for key_places.py (pure functions; no PDF, no container). Made-up words only."""
import unittest

import key_places as P


def line(y, *texts, x=0.1, step=0.12):
    return [(t, x + k * step, y, x + k * step + 0.1, y + 0.015) for k, t in enumerate(texts)]


class Occurrences(unittest.TestCase):
    def test_a_value_split_over_words_is_one_run(self):
        words = line(0.2, 'SSN', '123-45', '-6789')
        (i, j, box), = P.occurrences(words, '123-45-6789')
        self.assertEqual((i, j), (1, 2))
        self.assertAlmostEqual(box[0], 0.22 - P.PAD, 4)

    def test_the_same_value_twice_gives_two_places_in_reading_order(self):
        words = line(0.2, 'Date', '01/02/1999') + line(0.5, 'Signed', '01/02/1999')
        hits = P.occurrences(words, '01/02/1999')
        self.assertEqual([h[0] for h in hits], [1, 3])

    def test_words_on_another_line_never_join(self):
        words = line(0.2, '123') + line(0.3, '456')
        self.assertEqual(P.occurrences(words, '123456'), [])

    def test_a_longer_number_holding_the_value_is_not_it(self):
        self.assertEqual(P.occurrences(line(0.2, '9123456789'), '12345678'), [])


class Places(unittest.TestCase):
    def test_label_beside_the_value_is_found_with_its_place(self):
        words = line(0.2, 'Social', 'Security', '123-45-6789')
        out = P.places_for_page(words, [('expected', 0, '123-45-6789')], [('Social Security', '123-45-6789')])
        self.assertEqual(out[0]['label'], 'Social Security')
        self.assertAlmostEqual(out[0]['label_box'][0], 0.1 - P.PAD, 4)

    def test_the_nearest_printing_of_the_label_is_taken(self):
        words = line(0.1, 'Account', 'number', 'terms') + line(0.6, 'Account', 'number', '55512345')
        out = P.places_for_page(words, [('expected', 0, '55512345')], [('Account number', '55512345')])
        self.assertAlmostEqual(out[0]['label_box'][1], 0.6 - P.PAD, 4)

    def test_value_in_running_text_has_no_label(self):
        words = line(0.2, 'paid', 'on', '03/04/1988')
        out = P.places_for_page(words, [('must_not', 2, '03/04/1988')], [])
        self.assertEqual(out[0]['list'], 'must_not')
        self.assertEqual(out[0]['i'], 2)
        self.assertIsNone(out[0]['label'])
        self.assertIsNone(out[0]['label_box'])

    def test_same_value_listed_twice_takes_each_occurrence_in_order(self):
        words = line(0.2, 'Sale', '03/04/1988') + line(0.4, 'Signed', '03/04/1988')
        out = P.places_for_page(words, [('must_not', 0, '03/04/1988'), ('must_not', 1, '03/04/1988')], [])
        self.assertEqual([o['value_box'][1] for o in out], [round(0.2 - P.PAD, 4), round(0.4 - P.PAD, 4)])

    def test_a_value_not_printed_is_left_out(self):
        self.assertEqual(P.places_for_page(line(0.2, 'nothing'), [('expected', 0, '123456')], []), [])

    def test_a_label_not_printed_is_none(self):
        out = P.places_for_page(line(0.2, '123456'), [('expected', 0, '123456')], [('Member', '123456')])
        self.assertIsNone(out[0]['label'])

    def test_places_for_reads_only_pages_with_values(self):
        asked = []

        def read(pdf, page):
            asked.append(page)
            return line(0.2, 'ID', 'A1234567')
        out = P.places_for('x.pdf', 3, [['passport', 'A1234567', 2, None]], [], [[2, 'ID', 'A1234567']], read)
        self.assertEqual(asked, [2])
        self.assertEqual(out[0]['label'], 'ID')


class Pictures(unittest.TestCase):
    def test_drawn_words_get_places_on_their_page_and_cards_drawn_apart_do_not(self):
        from PIL import Image, ImageDraw, ImageFont
        font = ImageFont.load_default()
        with P.DrawLog() as log:
            page = Image.new('L', (1000, 1000), 255)
            card = Image.new('L', (300, 200), 255)
            d = ImageDraw.Draw(page)
            d.text((100, 500), 'Passport No.', font=font)
            d.text((100, 520), 'X1234567', font=font)
            ImageDraw.Draw(card).text((10, 10), '4111111111111111', font=font)
        words = log.page_words([page])
        out = P.places_for(None, 1, [['Passport number', 'X1234567', 1], ['Credit card number', '4111111111111111', 1]], [],
                           [], lambda _, pg: words.get(pg, []))
        self.assertEqual(len(out), 1)
        self.assertAlmostEqual(out[0]['value_box'][0], 0.1 - P.PAD, 3)
        self.assertTrue(0.51 < out[0]['value_box'][1] < 0.53)

    def test_a_card_turned_and_pasted_lands_where_it_was_pasted(self):
        from PIL import Image, ImageDraw, ImageFont
        font = ImageFont.load_default()
        with P.DrawLog() as log:
            page = Image.new('L', (1000, 1000), 255)
            card = Image.new('L', (300, 200), 255)
            ImageDraw.Draw(card).text((10, 90), 'D1234567', font=font)
            card = card.convert('L').rotate(0.5, expand=True, fillcolor=255)
            page.paste(card, (400, 300))
        out = P.places_for(None, 1, [['Driver license', 'D1234567', 1]], [], [], lambda _, pg: log.page_words([page])[pg])
        self.assertTrue(0.40 < out[0]['value_box'][0] < 0.42, out)
        self.assertTrue(0.38 < out[0]['value_box'][1] < 0.40, out)

    def test_a_value_inside_a_machine_readable_line_gets_its_part_of_the_word(self):
        words = [('P<MEXDOE<<JOHN', 0.1, 0.8, 0.5, 0.82), ('X1234567<1MEX8001015M', 0.1, 0.85, 0.31, 0.87)]
        (i, j, box), = P.occurrences(words, '800101')
        self.assertEqual(i, 1)
        self.assertAlmostEqual(box[0], 0.1 + 13 * 0.01 - P.PAD, 3)

    def test_a_number_inside_an_ordinary_longer_word_is_still_not_it(self):
        self.assertEqual(P.occurrences([('ref9123456789', 0.1, 0.2, 0.3, 0.22)], '12345678'), [])

    def test_the_log_puts_draw_text_back(self):
        from PIL import ImageDraw
        before = ImageDraw.ImageDraw.text
        with P.DrawLog():
            self.assertIsNot(ImageDraw.ImageDraw.text, before)
        self.assertIs(ImageDraw.ImageDraw.text, before)


if __name__ == '__main__':
    unittest.main()
