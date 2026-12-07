import unittest
import ozet as o

K = o.KANAL


def feed(*girdi, kanal=K):
    e = ''.join('<entry><yt:videoId>%s</yt:videoId><yt:channelId>%s</yt:channelId><title>%s</title>'
                '<published>%s</published></entry>' % (i, kanal, t, d) for i, t, d in girdi)
    return ('<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015">%s</feed>' % e).encode()


class Baslik(unittest.TestCase):
    def test_kabul(self):
        self.assertEqual(o.siniflandir('Tottenham - Arsenal | 14. Hafta MAÇ ÖZETİ | Premier League - 2026/27'),
                         ('premier', 'Tottenham - Arsenal', '14. Hafta'))
        self.assertIsNone(o.siniflandir('Trabzonspor - Çorum FK - Highlights/Özet | Trendyol Süper Lig - 2026/27'))
        self.assertEqual(o.siniflandir('Beşiktaş - Gençlerbirliği | 11. HAFTA MAÇ ÖZETİ | Trendyol Süper Lig - 2026/27'),
                         ('super', 'Beşiktaş - Gençlerbirliği', '11. Hafta'))
        self.assertEqual(o.siniflandir('Galatasaray - Çaykur Rizespor | 14. HAFTA MAÇ ÖZETİ | Trendyol Süper Lig - 2026/27'),
                         ('super', 'Galatasaray - Çaykur Rizespor', '14. Hafta'))

    def test_kucuk_harf_ve_noktali_i(self):
        s = o.siniflandir('Aston Villa - Everton | 3. hafta maç özeti | premier league')
        self.assertEqual(s[0], 'premier')
        self.assertEqual(s[2], '3. Hafta')

    def test_ret(self):
        for b in ("Fenerbahçe - Rizespor | Maç ÖZETİ | Trendyol 1. Lig",
                  "Lyon - PSG | MAÇ ÖZETİ | Ligue 1 McDonald's",
                  "ÖZET | Biotekno Bursaspor - Anadolu Efes | Türkiye Sigorta Basketbol Süper Ligi",
                  "Mohamed Salah'ın Klas Golü! | Trabzonspor - Çorum FK | Trendyol Süper Lig",
                  "Maç Sonu Teknik Direktör Açıklamaları | Trendyol Süper Lig",
                  "Trabzonspor - Çorum FK - Highlights/Özet | Trendyol Süper Lig - 2026/27",
                  "Tottenham - Arsenal ÖZET | Premier League #shorts", '', None):
            self.assertIsNone(o.siniflandir(b), b)


class Feed(unittest.TestCase):
    def test_ayristir(self):
        v = o.ayristir_feed(feed(('abcdefghijk', 'A - B | ÖZET | Premier League', '2026-12-06T18:00:00+00:00'),
                                 ('kisa', 'x', '2026-12-06T18:00:00+00:00')))
        self.assertEqual([x['id'] for x in v], ['abcdefghijk'])

    def test_baska_kanal_atlanir(self):
        self.assertEqual(o.ayristir_feed(feed(('abcdefghijk', 't', '2026-12-06T18:00:00+00:00'), kanal='UCbaska')), [])

    def test_doctype_ve_entity_reddi(self):
        with self.assertRaises(ValueError):
            o.ayristir_feed(b'<!DOCTYPE x [<!ENTITY a "b">]><feed/>')
        with self.assertRaises(ValueError):
            o.ayristir_feed(b'x' * (o.SINIR + 1))


class Uret(unittest.TestCase):
    def g(self, i, baslik, tarih):
        return {'id': i, 'baslik': baslik, 'tarih': tarih}

    def test_birlestir_tekrarsiz_sirali_sinirli(self):
        eski = {'ligler': [{'ad': 'x', 'logo': 'PremierLig', 'videolar': [
            {'id': 'aaaaaaaaaaa', 'baslik': 'Eski - Mac', 'alt': '', 'tarih': '2026-11-01T10:00:00+00:00'}]}]}
        yeni = [self.g('bbbbbbbbbbb', 'A - B | 1. Hafta ÖZET | Premier League', '2026-12-01T10:00:00+00:00'),
                self.g('aaaaaaaaaaa', 'Eski - Mac | ÖZET | Premier League', '2026-11-01T10:00:00+00:00'),
                self.g('ccccccccccc', 'C - D | ÖZET | Trendyol Süper Lig', '2026-12-02T10:00:00+00:00')]
        r = o.uret(eski, yeni)
        self.assertEqual([v['id'] for v in r['ligler'][0]['videolar']], ['bbbbbbbbbbb', 'aaaaaaaaaaa'])
        self.assertEqual(r['ligler'][1]['videolar'][0]['baslik'], 'C - D')
        many = [self.g('%011d' % i, 'A - B | ÖZET | Premier League', '2026-12-%02dT10:00:00+00:00' % (i % 28 + 1)) for i in range(40)]
        self.assertEqual(len(o.uret({}, many)['ligler'][0]['videolar']), 20)

    def test_yasakli_super_lig_idleri_atilir(self):
        eski = {'ligler': [{'ad': 'x', 'logo': 'SuperLig', 'videolar': [
            {'id': 'C0N1om-V5pI', 'baslik': 'Trabzonspor - Çorum FK', 'alt': '', 'tarih': '2026-12-01T10:00:00+00:00'},
            {'id': 'nNI6V7pZblY', 'baslik': 'Kasımpaşa - Göztepe', 'alt': '', 'tarih': '2026-12-02T10:00:00+00:00'},
            {'id': 'abcdefghijk', 'baslik': 'A - B', 'alt': '', 'tarih': '2026-12-03T10:00:00+00:00'},
        ]}]}
        yeni = [self.g('C0N1om-V5pI', 'A - B | ÖZET | Trendyol Süper Lig', '2026-12-04T10:00:00+00:00')]
        r = o.uret(eski, yeni)
        self.assertEqual([v['id'] for v in r['ligler'][1]['videolar']], ['abcdefghijk'])


if __name__ == '__main__':
    unittest.main()
