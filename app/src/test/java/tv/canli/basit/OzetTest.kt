package tv.canli.basit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class OzetTest {
    private fun video(id: String, baslik: String = "A - B") =
        """{"id":"$id","baslik":"$baslik","alt":"14. Hafta","tarih":"2026-12-06T18:49:18+00:00"}"""

    private fun lig(ad: String, logo: String, vararg v: String) =
        """{"ad":"$ad","logo":"$logo","videolar":[${v.joinToString(",")}]}"""

    private fun json(vararg l: String, surum: Int = 1) = """{"surum":$surum,"ligler":[${l.joinToString(",")}]}"""

    @Test fun gecerliOzet() {
        val v = OzetAyristirici.ayristir(json(lig("Premier Lig Özetleri", "PremierLig", video("HyQNwcYk8o8"), video("-hSIMXMXE3I"))))!!
        assertEquals(1, v.ligler.size)
        assertEquals("PremierLig", v.ligler[0].logo)
        assertEquals(2, v.ligler[0].videolar.size)
    }

    @Test fun katiAyristirma() {
        assertNull(OzetAyristirici.ayristir(null))
        assertNull(OzetAyristirici.ayristir("{bozuk"))
        assertNull(OzetAyristirici.ayristir(json(surum = 2)))
        val v = OzetAyristirici.ayristir(
            json(lig("L", "../x", video("kisa"), video("abcdefghijk", " "), video("abcdefghijk"), video("abc defghij"))),
        )!!
        assertEquals(1, v.ligler[0].videolar.size)   // yalniz gecerli id + dolu baslik
        assertNull(v.ligler[0].logo)                  // desene uymayan logo yok sayilir
    }

    @Test fun videosuzLigGizli() {
        val v = OzetAyristirici.ayristir(json(lig("Bos", "SuperLig"), lig("Dolu", "PremierLig", video("abcdefghijk"))))!!
        assertEquals(listOf("Dolu"), v.gorunen().map { it.ad })
    }

    @Test fun lig_basina_en_cok_20() {
        val vs = (1..30).map { video("%011d".format(it)) }.toTypedArray()
        assertEquals(20, OzetAyristirici.ayristir(json(lig("L", "SuperLig", *vs)))!!.ligler[0].videolar.size)
    }

    @Test fun siteVideolariVeDiziLigi() {
        val v = OzetAyristirici.ayristir(
            """{"surum":1,"ligler":[{"ad":"Güller ve Günahlar","logo":"KanalD","tur":"dizi","videolar":[""" +
                """{"id":"kd-44","baslik":"44. Bölüm","site":"https://www.kanald.com.tr/embed/6b1442b9e528f5cae8b0082c"},""" +
                """{"id":"now-25","baslik":"25. Bölüm","site":"https://www.nowtv.com.tr/Yeralti/bolum/25"},""" +
                """{"id":"kd-45","baslik":"45. Bölüm","site":"https://evil.example.com/x"},""" +
                """{"id":"a b","baslik":"Bozuk","site":"https://www.kanald.com.tr/embed/x"},""" +
                """{"id":"kd-46","baslik":"46. Bölüm"},""" +
                """{"id":"abcdefghijk","baslik":"YouTube"},""" +
                """{"id":"abcdefghijl","baslik":"Site null","site":null}]}]}""",
        )!!
        val l = v.ligler[0]
        assertTrue(l.dizi)
        assertEquals(listOf("kd-44", "now-25", "abcdefghijk", "abcdefghijl"), l.videolar.map { it.id })
        assertEquals("https://www.kanald.com.tr/embed/6b1442b9e528f5cae8b0082c", l.videolar[0].site)
        assertNull(l.videolar[2].site)
        assertNull(l.videolar[3].site)
        assertFalse(OzetAyristirici.ayristir(json(lig("L", "PremierLig", video("abcdefghijk"))))!!.ligler[0].dizi)
    }

    private fun tv(vararg no: Int) = Liste(no.map { Kanal(it, "K$it", listOf("https://a.example.com/x")) })

    @Test fun numaralarSonaEklenir() {
        val ozet = OzetAyristirici.ayristir(
            json(lig("Premier", "PremierLig", video("abcdefghijk")), lig("Bos", "x"), lig("Super", "SuperLig", video("abcdefghijl"))),
        )
        val l = Birlesim.yap(tv(1, 2, 19), ozet)
        assertEquals(listOf(1, 2, 19, 20, 21), l.kanallar.map { it.no })
        assertEquals(listOf(-1, -1, -1, 0, 1), l.kanallar.map { it.ozet })
        assertEquals("Super", l.kanallar[4].ad)
        assertEquals(3, Birlesim.yap(tv(1, 2, 19), null).kanallar.size)  // ozet yoksa TV aynen
    }

    @Test fun sonKanalYalnizTv() {
        val ozet = OzetAyristirici.ayristir(json(lig("P", "PremierLig", video("abcdefghijk"))))
        val l = Birlesim.yap(tv(1, 2, 3), ozet)
        assertEquals(1, SonKanal.indeks(l, 2))
        assertEquals(0, SonKanal.indeks(l, 4))   // kayitli no ozet girisinin numarasi olsa bile TV
        assertEquals(0, SonKanal.indeks(l, 99))
    }

    @Test fun gezgin() {
        val g = OzetGezgin(10)
        assertEquals(0, g.ilk())
        repeat(3) { g.asagi() }
        assertEquals(0, g.ilk())      // 3: ortada, henuz kayma yok
        repeat(4) { g.asagi() }       // 7
        assertEquals(3, g.ilk())      // son satirlar ekranda
        g.secili = 9
        assertEquals(3, g.ilk())
        g.asagi()
        assertEquals(0, g.secili)     // dairesel
        g.yukari()
        assertEquals(9, g.secili)
        assertFalse(g.secimde)
        assertEquals(0, OzetGezgin(3).ilk())
    }

    @Test fun altYazisi() {
        val utc = ZoneId.of("UTC")
        assertEquals("14. Hafta · 6 Aralık", altYazi(OzetVideo("abcdefghijk", "A - B", "14. Hafta", "2026-12-06T18:49:18+00:00"), utc))
        assertEquals("6 Aralık", altYazi(OzetVideo("abcdefghijk", "A - B", "", "2026-12-06T18:49:18+00:00"), utc))
        assertEquals("14. Hafta", altYazi(OzetVideo("abcdefghijk", "A - B", "14. Hafta", "bozuk"), utc))
        assertTrue(altYazi(OzetVideo("abcdefghijk", "A - B", "", "bozuk"), utc).isEmpty())
        assertNotNull(altYazi(OzetVideo("abcdefghijk", "x", "", "2026-12-06T23:30:00+00:00"), ZoneId.of("Europe/Istanbul")))
    }
}
