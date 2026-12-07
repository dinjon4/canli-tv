import json, unittest
import guncelle as g

A, B, C, D = ('https://%s.example.com/x.m3u8' % h for h in 'abcd')

class Karar(unittest.TestCase):
    def test_calisan_ilk_link_degismez(self):
        self.assertEqual(g.karar([A], [B], {A: 'OK', B: 'OK'}), [A, B])
    def test_belirsiz_ilk_link_yerinde_kalir(self):
        # GitHub yurt disinda: 403/zaman asimi Turkiye'de calismiyor demek degil
        self.assertEqual(g.karar([A], [B], {A: 'BELIRSIZ', B: 'OK'})[0], A)
    def test_olu_ilk_link_calisanla_degisir(self):
        self.assertEqual(g.karar([A], [B, C], {A: 'OLU', B: 'BELIRSIZ', C: 'OK'}), [C, B])
    def test_olu_ve_yalniz_belirsiz_varsa_belirsize_gecer(self):
        self.assertEqual(g.karar([A], [B], {A: 'OLU', B: 'BELIRSIZ'}), [B])
    def test_hepsi_oluyse_kanal_kaybolmaz(self):
        self.assertEqual(g.karar([A], [B], {A: 'OLU', B: 'OLU'}), [A])
    def test_en_cok_uc_link_ve_tekrar_yok(self):
        r = g.karar([A, B], [B, C, D, A], {u: 'OK' for u in (A, B, C, D)})
        self.assertEqual(r, [A, B, C])
    def test_mevcut_bossa_adaydan_secer(self):
        self.assertEqual(g.karar([], [A, B], {A: 'OLU', B: 'OK'}), [B])
    def test_calisan_belirsizden_once_yedek_olur(self):
        self.assertEqual(g.karar([A], [B, C], {A: 'OK', B: 'BELIRSIZ', C: 'OK'}), [A, C, B])

class Guvenli(unittest.TestCase):
    def test_kabul(self):
        self.assertTrue(g.guvenli('https://tv-trt1.medya.trt.com.tr/master.m3u8'))
    def test_ret(self):
        for u in ('http://a.com/x.m3u8', 'https://1.2.3.4/x.m3u8', 'https://[::1]/x.m3u8', 'https://localhost/x.m3u8',
                  'https://a.workers.dev/x.m3u8', 'https://a.onrender.com/x.m3u8', 'https://a.alwaysdata.net/x.m3u8',
                  'https://raw.githubusercontent.com/a/b/x.m3u8', 'https://u:p@a.com/x.m3u8', 'file:///etc/passwd', '', None):
            self.assertFalse(g.guvenli(u), u)

class Sinif(unittest.TestCase):
    def test_kodlar(self):
        for k in (404, 410): self.assertEqual(g.siniflandir(k, ''), 'OLU')
        for k in (0, 401, 403, 429, 451, 500, 503): self.assertEqual(g.siniflandir(k, ''), 'BELIRSIZ')
        self.assertEqual(g.siniflandir(200, '#EXTM3U\n#EXTINF'), 'OK')
        self.assertEqual(g.siniflandir(200, '<html>'), 'OLU')

class Uret(unittest.TestCase):
    KANALLAR = [dict(no=1, ad='Bir', kaynak_id='Bir.tr', adaylar=[A]), dict(no=2, ad='İki', kaynak_id='Iki.tr', adaylar=['http://85.117.61.84/x.m3u8'])]
    def test_sira_ve_sayi_korunur(self):
        yayin = [dict(channel='Bir.tr', url=B), dict(channel='Bir.tr', url='http://kotu.com/x.m3u8'), dict(channel='Baska.tr', url=C)]
        denenen = []
        def dene(u): denenen.append(u); return 'OK'
        r = g.uret(self.KANALLAR, {}, yayin, dene)
        self.assertEqual([(k['no'], k['ad']) for k in r['kanallar']], [(1, 'Bir'), (2, 'İki')])
        self.assertEqual(r['kanallar'][0]['uris'], [A, B])
        self.assertEqual(r['kanallar'][1]['uris'], ['http://85.117.61.84/x.m3u8'])  # elle secilen aday guvenli() suzgecine girmez
        self.assertNotIn('http://kotu.com/x.m3u8', denenen); self.assertNotIn(C, denenen)
    def test_onceki_liste_kullanilir(self):
        eski = {'kanallar': [dict(no=1, ad='Bir', uris=[D])]}
        r = g.uret(self.KANALLAR, eski, [], lambda u: 'OK')
        self.assertEqual(r['kanallar'][0]['uris'], [D, A])
    def test_site_alani_tasinir(self):
        kanallar = [dict(self.KANALLAR[0], site='https://www.atv.com.tr/canli-yayin'), self.KANALLAR[1]]
        r = g.uret(kanallar, {}, [], lambda u: 'OK')
        self.assertEqual(r['kanallar'][0]['site'], 'https://www.atv.com.tr/canli-yayin')
        self.assertNotIn('site', r['kanallar'][1])
    def test_yayin_kaynagi_yoksa_da_calisir(self):
        r = g.uret(self.KANALLAR, {}, [], lambda u: 'OLU')
        self.assertEqual(len(r['kanallar']), 2)
        self.assertTrue(all(k['uris'] for k in r['kanallar']))
        json.dumps(r)

    def test_numara_degisince_linkler_karismaz(self):
        # kanal cikarilip numaralar kayarsa eski linkler AD ile eslesmeli
        eski = {'kanallar': [dict(no=1, ad='Silinen', uris=[C]), dict(no=2, ad='Bir', uris=[D])]}
        r = g.uret(self.KANALLAR, eski, [], lambda u: 'OK')
        self.assertEqual(r['kanallar'][0]['uris'], [D, A])
        self.assertNotIn(C, r['kanallar'][1]['uris'])
    def test_logo_aktarilir(self):
        r = g.uret([dict(self.KANALLAR[0], logo='Bir'), self.KANALLAR[1]], {}, [], lambda u: 'OK')
        self.assertEqual(r['kanallar'][0]['logo'], 'Bir')
        self.assertNotIn('logo', r['kanallar'][1])

if __name__ == '__main__':
    unittest.main()
