import unittest
from unittest import mock

import dizi
import ozet as o

KANALD = '''
<a href="/guller-ve-gunahlar/bolumler/guller-ve-gunahlar-son-bolum" data-saved-id="6b1442b9e528f5cae8b0082c" class="story-card">
  <img alt="G&#xFC;ller ve G&#xFC;nahlar 44. B&#xF6;l&#xFC;m">
  <h3 class="title">G&#xFC;ller ve G&#xFC;nahlar 44. B&#xF6;l&#xFC;m</h3>
</a>
<a href="/guller-ve-gunahlar/bolumler/guller-ve-gunahlar-43-bolum" data-saved-id="6b08157dfc482f725259eec8" class="story-card">
  <h3 class="title">G&#xFC;ller ve G&#xFC;nahlar 43. B&#xF6;l&#xFC;m (Son B&#xF6;l&#xFC;m)</h3>
</a>
<a href="/guller-ve-gunahlar/bolumler/guller-ve-gunahlar-42-bolum" data-saved-id="6b01d426db6b70dfad8cccbc" class="story-card">
  <h3>G&#xFC;ller ve G&#xFC;nahlar 42. B&#xF6;l&#xFC;m Fragman&#x131;</h3>
</a>
<a href="/guller-ve-gunahlar/bolumler/guller-ve-gunahlar-41-bolum" data-saved-id="kisa" class="story-card">
  <h3>G&#xFC;ller ve G&#xFC;nahlar 41. B&#xF6;l&#xFC;m</h3>
</a>
<a href="/baska/bolumler/x" data-saved-id="6af8bc838e6adc761812dbd6" class="story-card">
  <h3>G&#xFC;ller ve G&#xFC;nahlar 40. B&#xF6;l&#xFC;m</h3>
</a>
'''

NOW_SAYFA = '''
<a href="https://www.nowtv.com.tr/Yeralti/bolum/24">onceki</a>
"url": "https://www.nowtv.com.tr/Yeralti/bolum/25"
<a href="https://www.facebook.com/sharer/sharer.php?u=https://www.nowtv.com.tr/Yeralti/bolum/25">paylas</a>
<a href="https://www.nowtv.com.tr/Yeralti/bolumler">bolumler</a>
'''


def feed(*girdi, kanal=dizi.YT_KANAL):
    e = ''.join('<entry><yt:videoId>%s</yt:videoId><yt:channelId>%s</yt:channelId><title>%s</title>'
                '<published>%s</published></entry>' % (i, kanal, t, d) for i, t, d in girdi)
    return ('<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015">%s</feed>'
            % e).encode()


class KanalD(unittest.TestCase):
    def test_yalniz_bolum_kartlari(self):
        v = dizi.ayristir_kanald(KANALD)
        self.assertEqual([x['id'] for x in v], ['kd-44', 'kd-43'])
        self.assertEqual(v[0]['baslik'], '44. Bölüm')
        self.assertEqual(v[0]['site'], 'https://www.kanald.com.tr/embed/6b1442b9e528f5cae8b0082c')
        self.assertEqual(v[1]['tarih'], '')
        self.assertEqual(v[1]['alt'], '')

    def test_baska_seri_ve_son_bolum_eki(self):
        self.assertEqual(dizi.ayristir_kanald(KANALD, 'Başka'), [])
        self.assertEqual(len(dizi.ayristir_kanald(KANALD.replace('(Son B&#xF6;l&#xFC;m)', '(Final)'))), 2)

    def test_sezon_finali_ekleri(self):
        for ek in ('- Sezon Finali', '- Final', '(Sezon Finali)', 'Sezon Finali', 'Final'):
            sayfa = KANALD.replace('44. B&#xF6;l&#xFC;m', '44. B&#xF6;l&#xFC;m ' + ek)
            self.assertIn('kd-44', [x['id'] for x in dizi.ayristir_kanald(sayfa)], ek)
        # ekten sonra gelen clip/fragman kabul edilmez
        sayfa = KANALD.replace('44. B&#xF6;l&#xFC;m', '44. B&#xF6;l&#xFC;m - Sezon Finali Fragman&#x131;')
        self.assertNotIn('kd-44', [x['id'] for x in dizi.ayristir_kanald(sayfa)])


class NOW(unittest.TestCase):
    def test_tekrarsiz_ve_https(self):
        v = dizi.ayristir_now(NOW_SAYFA)
        self.assertEqual([x['id'] for x in v], ['now-25', 'now-24'])
        self.assertEqual(v[0]['site'], 'https://www.nowtv.com.tr/Yeralti/bolum/25')
        self.assertEqual(v[0]['tarih'], '')
        self.assertTrue(all(x['site'].startswith('https://www.nowtv.com.tr/') for x in v))


class YouTube(unittest.TestCase):
    def test_kabul_ve_red(self):
        veri = feed(
            ('abcdefghijk', 'Evlilik Güzeldir 12. Bölüm @trt1\u200b', '2026-12-01T10:00:00+00:00'),
            ('abcdefghijl', 'Evlilik Güzeldir 13. Bölüm', '2026-12-02T10:00:00+00:00'),
            ('abcdefghijm', 'Klip - Evlilik Güzeldir 13. Bölüm', '2026-12-02T10:00:00+00:00'),
            ('abcdefghijn', 'Evlilik Güzeldir 2. Bölüm Fragmanı @trt1', '2026-12-02T10:00:00+00:00'),
            ('abcdefghijo', 'Evlilik Güzeldir | İlk Teaser @trt1', '2026-12-02T10:00:00+00:00'),
            ('kisa', 'Evlilik Güzeldir 14. Bölüm', '2026-12-02T10:00:00+00:00'),
        )
        v = dizi.ayristir_youtube(veri)
        self.assertEqual([x['id'] for x in v], ['abcdefghijl', 'abcdefghijk'])
        self.assertEqual(v[0]['baslik'], '13. Bölüm')
        self.assertEqual(v[1]['tarih'], '2026-12-01T10:00:00+00:00')
        self.assertNotIn('site', v[0])

    def test_baska_kanal(self):
        veri = feed(('abcdefghijk', 'Evlilik Güzeldir 1. Bölüm', '2026-12-01T10:00:00+00:00'), kanal='UCbaska')
        self.assertEqual(dizi.ayristir_youtube(veri), [])

    def test_feed_kanal_parametresi(self):
        veri = feed(('abcdefghijk', 'x', '2026-12-01T10:00:00+00:00'), kanal='UCbaska')
        self.assertEqual(o.ayristir_feed(veri, 'UCbaska')[0]['id'], 'abcdefghijk')


class Birlestir(unittest.TestCase):
    def kd(self, n, site_id='0' * 24):
        return {'id': 'kd-%d' % n, 'baslik': '%d. Bölüm' % n, 'alt': '', 'tarih': '',
                'site': 'https://www.kanald.com.tr/embed/%s' % site_id}

    def test_onceki_ile_birlesir_siralanir(self):
        eski = {'videolar': [self.kd(43), self.kd(44), self.kd(42)]}
        yeni = [self.kd(44, '1' * 24), self.kd(45, '2' * 24)]
        v = dizi.birlestir(eski, yeni)
        self.assertEqual([x['id'] for x in v], ['kd-45', 'kd-44', 'kd-43', 'kd-42'])
        self.assertEqual(v[1]['site'], 'https://www.kanald.com.tr/embed/' + '1' * 24)

    def test_gecersiz_onceki_atilir(self):
        eski = {'videolar': [
            self.kd(1, '0' * 24),
            {'id': 'kd-2', 'baslik': '2. Bölüm', 'site': 'https://evil.example.com/x'},
            {'id': 'kd-3', 'baslik': '3. Bölüm', 'site': 'http://www.kanald.com.tr/embed/x'},
            {'id': 'abcdefghij', 'baslik': '4. Bölüm'},
            'bozuk',
        ]}
        self.assertEqual([x['id'] for x in dizi.birlestir(eski, [])], ['kd-1'])

    def test_en_cok_20(self):
        yeni = [self.kd(n) for n in range(1, 31)]
        v = dizi.birlestir(None, yeni)
        self.assertEqual(len(v), 20)
        self.assertEqual(v[0]['id'], 'kd-30')
        self.assertEqual(v[-1]['id'], 'kd-11')

    def test_kaynak_bos_sa_eski_kalir(self):
        eski = {'ligler': [{'ad': 'Yeraltı', 'logo': 'NOW', 'tur': 'dizi', 'videolar': [self.kd(7)]}]}
        with mock.patch.object(dizi, '_kaynak', return_value=[]):
            ligler = dizi.uret(eski)
        self.assertEqual([l['ad'] for l in ligler], ['Güller ve Günahlar', 'Yeraltı', 'Evlilik Güzeldir'])
        self.assertEqual(ligler[1]['videolar'][0]['id'], 'kd-7')
        self.assertEqual(ligler[0]['tur'], 'dizi')

    def test_kaynak_hatasi_digerlerini_bozmaz(self):
        eski = {'ligler': [{'ad': 'Yeraltı', 'logo': 'NOW', 'tur': 'dizi', 'videolar': [self.kd(7)]}]}
        def kaynak(seri):
            if seri['kaynak'] == 'kanald':
                raise OSError('yok')
            return []
        with mock.patch.object(dizi, '_kaynak', side_effect=kaynak):
            ligler = dizi.uret(eski)
        self.assertEqual(ligler[1]['videolar'][0]['id'], 'kd-7')


if __name__ == '__main__':
    unittest.main()
