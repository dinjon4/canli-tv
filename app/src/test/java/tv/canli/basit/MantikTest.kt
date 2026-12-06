package tv.canli.basit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MantikTest {
    private fun json(adet: Int, uri: String = "https://a.example.com/x.m3u8", surum: Int = 1): String {
        val k = (1..adet).joinToString(",") { """{"no":$it,"ad":"K$it","uris":["$uri"]}""" }
        return """{"surum":$surum,"kanallar":[$k]}"""
    }

    @Test fun gecerliListe() {
        val l = ListeAyristirici.ayristir(json(5))
        assertNotNull(l)
        assertEquals(5, l!!.kanallar.size)
        assertEquals(2, l.indeksNo(3))
    }

    @Test fun bozukListeler() {
        assertNull(ListeAyristirici.ayristir(null))
        assertNull(ListeAyristirici.ayristir("{bozuk"))
        assertNull(ListeAyristirici.ayristir(json(4)))
        assertNull(ListeAyristirici.ayristir(json(5, surum = 2)))
        assertNull(ListeAyristirici.ayristir(json(5, uri = "ftp://a/x")))
        assertNull(ListeAyristirici.ayristir(json(5, uri = "http://a.example.com/x.m3u8")))
        assertNull(ListeAyristirici.ayristir(json(5).replace("\"K1\"", "\" \"")))
    }

    @Test fun httpUriAtlanirKanalKalir() {
        val k = (1..6).joinToString(",") {
            """{"no":$it,"ad":"K$it","uris":["http://a.example.com/x","https://b.example.com/$it"]}"""
        }
        val l = ListeAyristirici.ayristir("""{"surum":1,"kanallar":[$k]}""")!!
        assertEquals(listOf("https://b.example.com/1"), l.kanallar[0].uris)
    }

    @Test fun httpsiOlmayanKanalAtlanir() {
        val iyi = (1..5).joinToString(",") { """{"no":$it,"ad":"K$it","uris":["https://a.example.com/x"]}""" }
        val kotu = """{"no":9,"ad":"Kotu","uris":["http://a.example.com/x"]}"""
        val l = ListeAyristirici.ayristir("""{"surum":1,"kanallar":[$iyi,$kotu]}""")!!
        assertEquals(5, l.kanallar.size)
        assertEquals(-1, l.indeksNo(9))
        // atlayinca 5'in altina duserse gecersiz
        val dort = (1..4).joinToString(",") { """{"no":$it,"ad":"K$it","uris":["https://a.example.com/x"]}""" }
        assertNull(ListeAyristirici.ayristir("""{"surum":1,"kanallar":[$dort,$kotu]}"""))
    }

    @Test fun logoAyristirma() {
        fun liste(logo: String): Liste {
            val k = (1..5).joinToString(",") {
                val l = if (it == 1) ",\"logo\":\"$logo\"" else ""
                """{"no":$it,"ad":"K$it","uris":["https://a.example.com/x"]$l}"""
            }
            return ListeAyristirici.ayristir("""{"surum":1,"kanallar":[$k]}""")!!
        }
        assertEquals("TRT_1-a", liste("TRT_1-a").kanallar[0].logo)
        assertNull(liste("../etc/passwd").kanallar[0].logo)
        assertNull(liste("a b").kanallar[0].logo)
        assertNull(liste("").kanallar[0].logo)
        assertNull(liste("TRT1").kanallar[1].logo)  // alan yok
    }

    @Test fun dairesel() {
        assertEquals(0, dairesel(2, 3, 1))
        assertEquals(2, dairesel(0, 3, -1))
        assertEquals(1, dairesel(0, 3, 1))
    }

    @Test fun uriSirasi() {
        val s = UriSirasi(listOf("a", "b"))
        assertEquals("a", s.simdiki())
        assertEquals("b", s.hataSonrasi(listOf("a", "b")))
        assertNull(s.hataSonrasi(listOf("a", "b")))
        assertEquals("c", s.hataSonrasi(listOf("c", "a")))  // liste degisti: yeni linklerle bastan
        assertEquals("a", s.hataSonrasi(null))
    }

    @Test fun rakamlar() {
        val r = RakamGirdisi()
        assertEquals("1", r.ekle(1))
        assertEquals("12", r.ekle(2))
        assertEquals(12, r.al())
        assertEquals("3", r.ekle(3))  // uc. hane yeni giris baslatir
        r.sifirla()
        assertNull(r.al())
    }

    @Test fun geriCekilme() {
        val s = Saglik()
        s.kesildi(0)
        assertEquals(15_000L, s.bekleme(1000))
        assertEquals(30_000L, s.bekleme(2000))
        assertEquals(60_000L, s.bekleme(3000))
        assertEquals(60_000L, s.bekleme(4000))
    }

    @Test fun sayacYalnizKararliOynamadanSonraSifirlanir() {
        val s = Saglik()
        s.bekleme(0); s.bekleme(0)
        s.yayinGeldi(1000); s.kesildi(6000)          // 5 sn: cirpinan link, sifirlanmaz
        assertEquals(60_000L, s.bekleme(7000))
        s.yayinGeldi(10_000); s.kesildi(45_000)      // 35 sn kesintisiz: sifirlanir
        assertEquals(15_000L, s.bekleme(46_000))
    }

    @Test fun onDakikaYayinYoksaUykuVeBesDakika() {
        val s = Saglik()
        s.kesildi(0)
        assertEquals(false, s.uykuyaGit(599_000))
        assertEquals(true, s.uykuyaGit(600_000))
        assertEquals(300_000L, s.bekleme(600_000))
        s.tusBasildi()
        assertEquals(false, s.uykuyaGit(700_000))
    }

    @Test fun hizliLinkDegisimi() {
        val s = Saglik()
        for (i in 1..6) assertEquals(false, s.degisimli(i * 1000L))
        assertEquals(true, s.degisimli(7000))
        val t = Saglik()
        for (i in 1..20) assertEquals(false, t.degisimli(i * 20_000L))
    }

    @Test fun unutulma() {
        val u = Unutulma(1000, 500)
        u.basla(0)
        assertEquals(Unutulma.Durum.IZLIYOR, u.ilerle(999))
        assertEquals(Unutulma.Durum.SORUYOR, u.ilerle(1000))
        assertEquals(false, u.tus(1200))               // soru sirasinda tus: izliyor, yutulmaz
        assertEquals(Unutulma.Durum.SORUYOR, u.ilerle(2200))
        assertEquals(Unutulma.Durum.DURDU, u.ilerle(2700))
        assertEquals(true, u.tus(3000))                // durdurulmustu: yut
        assertEquals(Unutulma.Durum.IZLIYOR, u.durum)
    }
}
