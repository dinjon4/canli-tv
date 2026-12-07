package tv.canli.basit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BolumTest {
    @Test fun devamKonumuKurallari() {
        assertNull(BolumMantik.devamKonumu(60, 3600.0))      // 60 sn ve alti yok sayilir
        assertEquals(51, BolumMantik.devamKonumu(61, 3600.0))
        assertEquals(90, BolumMantik.devamKonumu(100, 3600.0))
        assertEquals(3469, BolumMantik.devamKonumu(3479, 3600.0))
        assertNull(BolumMantik.devamKonumu(3480, 3600.0))    // bitise 120 sn: devam edilmez
        assertNull(BolumMantik.devamKonumu(3599, 3600.0))
        assertNull(BolumMantik.devamKonumu(1000, 0.0))       // sure bilinmiyor
    }

    @Test fun sarmaSiniri() {
        assertEquals(70.0, BolumMantik.sarKonum(100.0, -30.0, 3600.0), 0.001)
        assertEquals(0.0, BolumMantik.sarKonum(10.0, -30.0, 3600.0), 0.001)
        assertEquals(3590.0, BolumMantik.sarKonum(3590.0, 30.0, 3600.0), 0.001)  // sona 10 sn kalir
        assertEquals(4.0, BolumMantik.sarKonum(2.0, 30.0, 5.0), 0.001)          // kisa video
        assertEquals(130.0, BolumMantik.sarKonum(100.0, 30.0, 0.0), 0.001)
        assertEquals(0.0, BolumMantik.sarKonum(0.0, 0.0, 3600.0), 0.001)
    }

    @Test fun tekrarAdimiSinirlanir() {
        assertTrue(BolumMantik.adimKabul(0, 0, false))
        assertTrue(BolumMantik.adimKabul(101, 100, false))
        assertFalse(BolumMantik.adimKabul(399, 100, true))
        assertTrue(BolumMantik.adimKabul(400, 100, true))
    }

    @Test fun sureYazisi() {
        assertEquals("0:00", BolumMantik.sureYazi(0))
        assertEquals("0:59", BolumMantik.sureYazi(59))
        assertEquals("1:00", BolumMantik.sureYazi(60))
        assertEquals("59:59", BolumMantik.sureYazi(3599))
        assertEquals("1:00:00", BolumMantik.sureYazi(3600))
        assertEquals("1:12:05", BolumMantik.sureYazi(4325))
        assertEquals("2:17:24", BolumMantik.sureYazi(8244))
        assertEquals("0:00", BolumMantik.sureYazi(-5))
    }

    @Test fun konumYazisi() {
        assertEquals("❚❚ 1:12:05 / 2:17:24", BolumMantik.konumYazi(4325.0, 8244.0, true))
        assertEquals("1:12:05 / 2:17:24", BolumMantik.konumYazi(4325.0, 8244.0, false))
        assertEquals("0:10", BolumMantik.konumYazi(10.0, 0.0, false))
    }

    @Test fun saatDakikaYazisi() {
        assertEquals("0:00", BolumMantik.saatDakikaYazi(0))
        assertEquals("0:24", BolumMantik.saatDakikaYazi(1440))
        assertEquals("0:59", BolumMantik.saatDakikaYazi(3599))
        assertEquals("1:00", BolumMantik.saatDakikaYazi(3600))
        assertEquals("1:12", BolumMantik.saatDakikaYazi(4325))
    }

    @Test fun siteTazelemeOnBesSaniyeIkiDeneme() {
        val t = SiteTazeleme()
        t.basla(0)
        assertFalse(t.karar(14_999))
        assertTrue(t.karar(15_000))
        assertFalse(t.karar(29_999))
        assertTrue(t.karar(30_000))
        assertFalse(t.karar(45_000))      // en fazla iki
    }

    @Test fun beklemeOnBesDakika() {
        assertFalse(BeklemeMantik.beklemeDoldu(0, BeklemeMantik.BEKLEME_MS - 1))
        assertTrue(BeklemeMantik.beklemeDoldu(0, BeklemeMantik.BEKLEME_MS))
        assertTrue(BeklemeMantik.beklemeDoldu(1000, 1000 + BeklemeMantik.BEKLEME_MS + 1))
    }

    @Test fun reklamIkinciGeriPenceresi() {
        assertTrue(BeklemeMantik.ikinciGeriGecerli(0, 1))
        assertTrue(BeklemeMantik.ikinciGeriGecerli(0, BeklemeMantik.REKLAM_GERI_MS - 1))
        assertFalse(BeklemeMantik.ikinciGeriGecerli(0, BeklemeMantik.REKLAM_GERI_MS))
        assertFalse(BeklemeMantik.ikinciGeriGecerli(0, BeklemeMantik.REKLAM_GERI_MS + 1))
    }

    @Test fun siteTazelemeDurumVeYeniYukleme() {
        val t = SiteTazeleme()
        t.basla(0)
        t.durumGeldi()
        assertFalse(t.karar(20_000))      // durum geldiyse yenileme yok

        val u = SiteTazeleme()
        u.basla(0)
        assertTrue(u.karar(15_000))
        u.yeniYukleme(20_000)             // deneme sayaci korunur
        assertFalse(u.karar(34_999))
        assertTrue(u.karar(35_000))
        assertFalse(u.karar(50_000))
    }

    @Test fun kayitKonumuSarmaHedefiniKullanir() {
        assertNull(BolumMantik.kayitKonumu(10.0, -1.0, -1.0, 3700, false))     // sarma uygulanmadi
        assertNull(BolumMantik.kayitKonumu(0.0, -1.0, -1.0, 0, false))
        assertEquals(3700.0, BolumMantik.kayitKonumu(10.0, 3700.0, -1.0, 0, true)!!, 0.001)
        assertEquals(3690.0, BolumMantik.kayitKonumu(10.0, -1.0, 3690.0, 3700, true)!!, 0.001)
        assertEquals(100.0, BolumMantik.kayitKonumu(100.0, -1.0, -1.0, 0, false)!!, 0.001)
    }

    @Test fun kayitSirasiEnCok60() {
        val eski = (1..60).map { "v$it" }
        val yeni = BolumMantik.sira(eski, "yeni")
        assertEquals(60, yeni.size)
        assertEquals("v2", yeni.first())       // en eski dustu
        assertEquals("yeni", yeni.last())
        assertEquals(listOf("v1"), BolumMantik.dusenler(eski, yeni))

        val ayni = BolumMantik.sira(listOf("a", "b"), "a")
        assertEquals(listOf("b", "a"), ayni)   // tekrar yok, sona tasinir
        assertEquals(60, BolumMantik.sira((1..100).map { "v$it" }, "x", 60).size)
    }

    @Test fun siteDurumuYeniAlanlar() {
        val d = SiteDurumu.ayristir("""{"v":1,"oyn":true,"rek":false,"t":30,"tam":true,"sure":120.5,"konum":12.25,"bitti":false}""")!!
        assertEquals(120.5, d.sure, 0.0001)
        assertEquals(12.25, d.konum, 0.0001)
        assertFalse(d.bitti)
        val e = SiteDurumu.ayristir("""{"bitti":true}""")!!
        assertTrue(e.bitti)
        assertEquals(0.0, e.sure, 0.0001)
    }

    @Test fun duraklamaSagligiSaymaz() {
        val s = SiteSagligi()
        s.yuklemeBasladi(0)
        assertEquals(SiteSagligi.Karar.BEKLE, s.olcum(5_000, true, 1.0))
        s.mola(34_000)                                  // 29 sn duraklama
        s.mola(35_000)
        assertEquals(SiteSagligi.Karar.BEKLE, s.olcum(36_000, true, 1.0))   // yeniden 30 sn hak
        assertEquals(SiteSagligi.Karar.YENIDEN_YUKLE, s.olcum(66_000, true, 1.0))
    }
}
