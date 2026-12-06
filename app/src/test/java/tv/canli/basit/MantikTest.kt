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
        assertNull(ListeAyristirici.ayristir(json(5).replace("\"K1\"", "\" \"")))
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
}
