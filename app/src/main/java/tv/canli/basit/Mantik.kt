package tv.canli.basit

import org.json.JSONObject
import java.net.URI

/** Android'siz saf mantik: liste ayristirma/dogrulama, dairesel gezinme, link sirasi, rakam girisi. */

/**
 * ozet >= 0: TV kanali degil, Birlesim ile eklenen "Mac Ozeti" girisi (OzetVeri.gorunen() sirasi).
 * site: yayincinin kendi canli yayin sayfasi (izinli alan adli https), yoksa null; uris yedek olarak kalir.
 */
data class Kanal(
    val no: Int,
    val ad: String,
    val uris: List<String>,
    val logo: String? = null,
    val ozet: Int = -1,
    val site: String? = null,
) {
    fun ozetMi() = ozet >= 0
}

data class Liste(val kanallar: List<Kanal>) {
    fun indeksNo(no: Int): Int = kanallar.indexOfFirst { it.no == no }
}

object ListeAyristirici {
    private val LOGO = Regex("[A-Za-z0-9_-]+")

    private fun httpsMi(u: String) = u.startsWith("https://", ignoreCase = true)

    /**
     * Gecerliyse Liste, degilse null: surum==1, her kanalda ad; https olmayan uri'ler yalniz atlanir,
     * https uri'si kalmayan kanal atlanir; sonuc en az 5 kanal. logo yalniz [A-Za-z0-9_-]+ ise alinir.
     */
    fun ayristir(metin: String?): Liste? {
        if (metin.isNullOrBlank()) return null
        return try {
            val kok = JSONObject(metin)
            if (kok.getInt("surum") != 1) return null
            val dizi = kok.getJSONArray("kanallar")
            val kanallar = ArrayList<Kanal>()
            val numaralar = HashSet<Int>()
            for (i in 0 until dizi.length()) {
                val o = dizi.getJSONObject(i)
                val no = o.getInt("no")
                val ad = o.getString("ad").trim()
                val u = o.getJSONArray("uris")
                if (ad.isEmpty() || !numaralar.add(no)) return null
                val uris = (0 until u.length()).map { u.getString(it).trim() }.filter { httpsMi(it) }
                if (uris.isEmpty()) continue
                val logo = o.optString("logo", "").takeIf { LOGO.matches(it) }
                val site = SiteIzni.gecerli(o.optString("site", "").trim())
                kanallar.add(Kanal(no, ad, uris, logo, -1, site))
            }
            if (kanallar.size < 5) null else Liste(kanallar)
        } catch (e: Exception) {
            null
        }
    }
}

/** Uygulamaya gomulu izinli yayinci alan adlari: liste dosyasi bunlarin disina cikaramaz. */
object SiteIzni {
    private val IZINLI = setOf(
        "www.atv.com.tr", "atv.com.tr", "www.nowtv.com.tr", "nowtv.com.tr",
        "www.kanald.com.tr", "kanald.com.tr",
    )

    private fun host(url: String?): String? {
        if (url.isNullOrEmpty()) return null
        return try {
            val u = URI(url)
            if (!"https".equals(u.scheme, ignoreCase = true) || u.rawUserInfo != null) return null
            if (u.port != -1 && u.port != 443) return null
            u.host?.lowercase()?.takeIf { it in IZINLI }
        } catch (e: Exception) {
            null
        }
    }

    /** https + izinli alan adi ise url'nin kendisi, degilse null. */
    fun gecerli(url: String?): String? = if (host(url) != null) url else null

    /** hedef, sitenin kendi alan adlarinda mi (www'li/wwwsiz esdeger)? Ana cerceve gezintisi icin. */
    fun ayniSite(site: String, hedef: String?): Boolean {
        val a = host(site)?.removePrefix("www.") ?: return false
        val b = host(hedef)?.removePrefix("www.") ?: return false
        return a == b
    }

    /** Gunluk icin: sorgu ve parca olmadan https://alanadi/yol. */
    fun kisa(url: String?): String {
        if (url.isNullOrEmpty()) return "-"
        return try {
            val u = URI(url)
            "${u.scheme}://${u.host}${u.rawPath.orEmpty()}"
        } catch (e: Exception) {
            "?"
        }
    }
}

/** Sayfadaki betigin (site_oynatici.js) verdigi durum: {v,oyn,rek,t,tam,hata,rza,tik,sure,konum,bitti}. */
data class SiteDurumu(
    val oynuyor: Boolean,   // icerik ya da reklam oynuyor (duraklamamis, veri var)
    val reklam: Boolean,
    val t: Double,          // icerik + reklam oynatma konumu (ilerleme olcusu)
    val tam: Boolean,       // oynatici kutusu tum goruntu alanini kapliyor
    val hata: String,
    val cerezReddedildi: Boolean,
    val oynatTiklandi: Boolean,
    val sure: Double = 0.0,  // icerik suresi (sn); bilinmiyorsa 0
    val konum: Double = 0.0, // yalniz icerik konumu (reklam suresi haric)
    val bitti: Boolean = false,
) {
    companion object {
        fun ayristir(metin: String?): SiteDurumu? {
            if (metin.isNullOrBlank()) return null
            return try {
                val o = JSONObject(metin)
                SiteDurumu(
                    o.optBoolean("oyn"), o.optBoolean("rek"), o.optDouble("t", 0.0), o.optBoolean("tam"),
                    o.optString("hata", ""), o.optBoolean("rza"), o.optBoolean("tik"),
                    o.optDouble("sure", 0.0), o.optDouble("konum", 0.0), o.optBoolean("bitti"),
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

/**
 * Site oynaticisinin sagligi. Zaman (ms, monoton) parametreyle gelir.
 * Yuklemeden 45 sn icinde hic ilerleme yoksa ya da oynarken 30 sn ilerleme durursa: bir kez yeniden yukle,
 * tekrar olursa yedege (ExoPlayer linkleri) gec. 30 sn kesintisiz oynadiktan sonraki durma yeniden hak kazandirir.
 */
class SiteSagligi {
    enum class Karar { BEKLE, YENIDEN_YUKLE, YEDEGE_GEC }

    private var yuklemeBasi = 0L
    private var yenidenYuklendi = false
    private var oynadi = false
    private var oynamaBasi = 0L
    private var sonIlerleme = 0L
    private var sonT = 0.0

    /** Sayfa yuklenmeye baslarken (ilk yukleme ve yeniden yukleme). */
    fun yuklemeBasladi(simdi: Long) {
        yuklemeBasi = simdi
        oynadi = false
        sonT = 0.0
    }

    /** Yeni bir site kanali acilirken tum durumu sifirlar (yeniden yukleme hakki dahil). */
    fun sifirla(simdi: Long) {
        yenidenYuklendi = false
        oynamaBasi = 0L
        sonIlerleme = 0L
        yuklemeBasladi(simdi)
    }

    /** Her yoklamada. oynuyor: duraklamamis; t: konum. */
    fun olcum(simdi: Long, oynuyor: Boolean, t: Double): Karar {
        if (oynuyor && Math.abs(t - sonT) > 0.01) {
            if (!oynadi) {
                oynadi = true
                oynamaBasi = simdi
            }
            sonIlerleme = simdi
        }
        sonT = t
        val kesinti = if (oynadi) simdi - sonIlerleme >= DURMA_MS else simdi - yuklemeBasi >= ACILIS_MS
        if (!kesinti) return Karar.BEKLE
        if (oynadi && sonIlerleme - oynamaBasi >= KARARLI_MS) yenidenYuklendi = false
        if (yenidenYuklendi) return Karar.YEDEGE_GEC
        yenidenYuklendi = true
        yuklemeBasladi(simdi)
        return Karar.YENIDEN_YUKLE
    }

    /** Kullanici duraklatti: bekleme suresine sayilmaz; devam edince yeniden 30 sn hak. */
    fun mola(simdi: Long) {
        if (oynadi) {
            oynamaBasi = simdi
            sonIlerleme = simdi
        } else {
            yuklemeBasi = simdi
        }
    }

    companion object {
        const val ACILIS_MS = 45_000L
        const val DURMA_MS = 30_000L
        const val KARARLI_MS = 30_000L
    }
}

/**
 * Sayfa hic yuklenmediyse (15 sn boyunca hicbir durum gelmediyse) WebView'i yenileme karari.
 * En fazla iki kez; her yeni yuklemede 15 sn yeniden baslar, saglik saati etkilenmez.
 */
class SiteTazeleme(private val esikMs: Long = 15_000L, private val enFazla: Int = 2) {
    private var baslangic = 0L
    private var deneme = 0
    private var durumGeldi = false

    /** Yeni kanal/bolum acildi: sayaclar sifirlanir. */
    fun basla(simdi: Long) {
        baslangic = simdi
        deneme = 0
        durumGeldi = false
    }

    /** Ayni acilis icinde yeni WebView: yalniz 15 sn penceresi yeniden baslar. */
    fun yeniYukleme(simdi: Long) {
        baslangic = simdi
        durumGeldi = false
    }

    fun durumGeldi() {
        durumGeldi = true
    }

    /** true: yeni WebView acilmali. Karar verildiginde sonraki pencere baslar. */
    fun karar(simdi: Long): Boolean {
        if (durumGeldi || deneme >= enFazla) return false
        if (simdi - baslangic < esikMs) return false
        deneme++
        baslangic = simdi
        return true
    }
}

/** Beklemede tutulan bolum penceresi ve reklam sirasinda GERI penceresi kararlari. */
object BeklemeMantik {
    const val BEKLEME_MS = 15 * 60_000L
    const val REKLAM_GERI_MS = 4_000L

    fun beklemeDoldu(baslangic: Long, simdi: Long): Boolean = simdi - baslangic >= BEKLEME_MS

    /** Ilk GERI'den sonraki 4 sn icinde ikinci GERI cikis yapar. */
    fun ikinciGeriGecerli(ilk: Long, simdi: Long): Boolean = simdi - ilk < REKLAM_GERI_MS
}

/**
 * Dizi bolum oynatmasinin saf kararlari: kaldigi yerden devam, sarma siniri, sure yazisi,
 * kayitli konum sirasinin siniri.
 */
object BolumMantik {
    const val EN_AZ_KONUM = 60          // bundan kisa kayit yok sayilir
    const val SON_KORUMA = 120          // bitise bu kadar kalmissa devam edilmez
    const val GERI_SN = 10              // devam ederken 10 sn geri
    const val ADIM_SN = 30.0
    const val ADIM_ARALIK_MS = 300L      // tus tekrarinda en sik sarma adimi
    const val SAR_GECIKME_MS = 400L      // son adimdan sonra tek sar komutu
    const val DEVAM_TEKRAR_MS = 4_000L   // basarisiz devam sarmasini yeniden dene
    const val DEVAM_EN_COK = 3
    const val EN_FAZLA_KAYIT = 60

    /** Kayitli konumdan devam edilecek saniye; kurala uymuyorsa null. */
    fun devamKonumu(kayit: Int, sure: Double): Int? {
        if (kayit <= EN_AZ_KONUM) return null
        if (sure <= 0.0) return null
        if (kayit >= sure - SON_KORUMA) return null
        return (kayit - GERI_SN).coerceAtLeast(0)
    }

    /** Ileri/geri sarma: 0 ile icerik suresinin 10 sn oncesi arasinda kalir (kisa videoda 1 sn). */
    fun sarKonum(konum: Double, fark: Double, sure: Double): Double {
        val ust = when {
            sure > 10.0 -> sure - 10.0
            sure > 0.0 -> (sure - 1.0).coerceAtLeast(0.0)
            else -> Double.MAX_VALUE
        }
        return (konum + fark).coerceIn(0.0, ust)
    }

    /** Tus tekrari kabul edilsin mi? Ilk basista hemen, tekrarda en cok 300 ms'de bir. */
    fun adimKabul(simdi: Long, sonAdim: Long, tekrar: Boolean): Boolean =
        !tekrar || simdi - sonAdim >= ADIM_ARALIK_MS

    /**
     * Kaydedilecek konum: devam sarmasi henuz uygulanmadiysa null (eski kayit korunur);
     * sarma hedefi varsa hedef (kucuk konum buyuk kaydi ezmez); yoksa konum.
     */
    fun kayitKonumu(
        konum: Double,
        sarHedef: Double,
        devamHedef: Double,
        bekleyenDevam: Int,
        devamUygulandi: Boolean,
    ): Double? {
        if (bekleyenDevam > 0 && !devamUygulandi) return null
        val h = when {
            sarHedef >= 0.0 -> sarHedef
            devamHedef >= 0.0 -> devamHedef
            else -> konum
        }
        return if (h > 0.0) h else null
    }

    /** 1:12:05 / 2:17:24 bicimi; saat yoksa 12:05. */
    fun sureYazi(sn: Int): String {
        val t = sn.coerceAtLeast(0)
        val saat = t / 3600
        val dakika = (t / 60) % 60
        val saniye = t % 60
        fun iki(x: Int) = x.toString().padStart(2, '0')
        return if (saat > 0) "$saat:${iki(dakika)}:${iki(saniye)}" else "$dakika:${iki(saniye)}"
    }

    /** Duraklatildiysa "❚❚ "; sure biliniyorsa "konum / sure". */
    fun konumYazi(konum: Double, sure: Double, duraklat: Boolean): String {
        val k = sureYazi(konum.toInt())
        val metin = if (sure > 0.0) "$k / ${sureYazi(sure.toInt())}" else k
        return if (duraklat) "❚❚ $metin" else metin
    }

    /** Liste icin saat:dakika: 1440 -> "0:24", 4325 -> "1:12". */
    fun saatDakikaYazi(sn: Int): String {
        val t = sn.coerceAtLeast(0)
        return "${t / 3600}:${((t / 60) % 60).toString().padStart(2, '0')}"
    }

    /** id'yi siranin sonuna tasir (en yeni); en fazla [enFazla] tutar. */
    fun sira(sira: List<String>, id: String, enFazla: Int = EN_FAZLA_KAYIT): List<String> {
        val yeni = sira.filter { it != id } + id
        return if (yeni.size > enFazla) yeni.takeLast(enFazla) else yeni
    }

    /** Sinaradan dusen (konumu silinecek) kimlikler. */
    fun dusenler(eski: List<String>, yeni: List<String>): List<String> = eski.filter { it !in yeni }
}

/** n kanalli listede i'den yon (+1/-1) kadar git, sondan basa dairesel. */
fun dairesel(i: Int, n: Int, yon: Int): Int = if (n <= 0) 0 else ((i + yon) % n + n) % n

/** Bir kanalin linklerini sirayla dener. */
class UriSirasi(uris: List<String>) {
    var uris: List<String> = uris
        private set
    private var i = 0

    fun simdiki(): String = uris[i]

    /** Hata aninda: kanalin guncel linkleri degistiyse onlarla bastan basla; yoksa siradakine gec. Biten: null. */
    fun hataSonrasi(guncel: List<String>?): String? {
        if (!guncel.isNullOrEmpty() && guncel != uris) {
            uris = guncel
            i = 0
            return uris[0]
        }
        i++
        return if (i < uris.size) uris[i] else null
    }

    /** Hepsi bitince 15 sn sonra: guncel linklerle bastan. */
    fun bastan(guncel: List<String>?) {
        if (!guncel.isNullOrEmpty()) uris = guncel
        i = 0
    }
}

/** En cok 2 haneli kanal numarasi girisi. */
class RakamGirdisi {
    private var metin = ""

    fun ekle(d: Int): String {
        if (metin.length >= 2) metin = ""
        metin += d
        return metin
    }

    fun al(): Int? = metin.toIntOrNull()

    fun sifirla() {
        metin = ""
    }
}

/**
 * Yeniden deneme geri cekilmesi ve yayin sagligi. Zaman (ms, monoton) hep parametreyle gelir.
 * Geri cekilme sayaci ancak 30 sn kesintisiz oynadiktan sonra sifirlanir (cirpinan linke karsi).
 */
class Saglik {
    private var deneme = 0
    private var oynamaBasi = -1L
    private var yokBasi = -1L
    private val degisimler = ArrayDeque<Long>()

    /** Kanal degisimi / yeniden baslatma. */
    fun sifirla() {
        deneme = 0
        oynamaBasi = -1
        yokBasi = -1
        degisimler.clear()
    }

    /** Tusa basildi: 10 dk "yayin yok" sayaci yeniden baslar. */
    fun tusBasildi() {
        yokBasi = -1
    }

    fun yayinGeldi(simdi: Long) {
        if (oynamaBasi < 0) oynamaBasi = simdi
    }

    private fun kararli(simdi: Long) = oynamaBasi >= 0 && simdi - oynamaBasi >= KARARLI_MS

    /** Oynatma hatasi / takilma. */
    fun kesildi(simdi: Long) {
        if (kararli(simdi)) {
            deneme = 0
            yokBasi = -1
        }
        oynamaBasi = -1
        if (yokBasi < 0) yokBasi = simdi
    }

    fun internetYok(simdi: Long) {
        if (yokBasi < 0) yokBasi = simdi
    }

    /** Link/BehindLiveWindow degisimi kaydi; son 60 sn'de 6'dan fazlaysa true (vazgec, beklemeye gec). */
    fun degisimli(simdi: Long): Boolean {
        while (degisimler.isNotEmpty() && simdi - degisimler.first() > PENCERE_MS) degisimler.removeFirst()
        degisimler.addLast(simdi)
        return degisimler.size > EN_COK_DEGISIM
    }

    /** 10 dk boyunca (kararli yayin olmadan) yayin gelmediyse ekran uykuya birakilabilir. */
    fun uykuyaGit(simdi: Long): Boolean = !kararli(simdi) && yokBasi >= 0 && simdi - yokBasi >= UYKU_MS

    fun uykuKalan(simdi: Long): Long =
        if (yokBasi < 0) UYKU_MS else (yokBasi + UYKU_MS - simdi).coerceAtLeast(1000L)

    /** Hepsi basarisiz olduktan sonraki bekleme: 15, 30, 60 sn...; uyku modunda 5 dk. */
    fun bekleme(simdi: Long): Long {
        val b = if (uykuyaGit(simdi)) 300_000L else ADIMLAR[minOf(deneme, ADIMLAR.size - 1)]
        deneme++
        return b
    }

    companion object {
        const val KARARLI_MS = 30_000L
        const val PENCERE_MS = 60_000L
        const val EN_COK_DEGISIM = 6
        const val UYKU_MS = 600_000L
        private val ADIMLAR = longArrayOf(15_000L, 30_000L, 60_000L)
    }
}

/** Unutulma korumasi: 4 saat tus yok -> soru; 2 dk daha yok -> durdur. */
class Unutulma(private val izlemeMs: Long = 4 * 3_600_000L, private val soruMs: Long = 120_000L) {
    enum class Durum { IZLIYOR, SORUYOR, DURDU }

    var durum = Durum.IZLIYOR
        private set
    private var damga = 0L

    fun basla(simdi: Long) {
        durum = Durum.IZLIYOR
        damga = simdi
    }

    /** Tus basildi. Durdurulmustuysa true doner: tus yutulmali, yayin yeniden baslamali. */
    fun tus(simdi: Long): Boolean {
        val yut = durum == Durum.DURDU
        durum = Durum.IZLIYOR
        damga = simdi
        return yut
    }

    fun ilerle(simdi: Long): Durum {
        when (durum) {
            Durum.IZLIYOR -> if (simdi - damga >= izlemeMs) {
                durum = Durum.SORUYOR
                damga = simdi
            }
            Durum.SORUYOR -> if (simdi - damga >= soruMs) durum = Durum.DURDU
            Durum.DURDU -> {}
        }
        return durum
    }

    /** Bir sonraki gecise kalan sure (en az 1 sn). */
    fun kalan(simdi: Long): Long = when (durum) {
        Durum.IZLIYOR -> izlemeMs - (simdi - damga)
        Durum.SORUYOR -> soruMs - (simdi - damga)
        Durum.DURDU -> Long.MAX_VALUE
    }.coerceAtLeast(1000L)
}
