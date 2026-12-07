package tv.canli.basit

import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId

/** Mac ozeti girisleri icin saf mantik (Android'siz). */

/** site: bolumun yayincinin kendi sayfasi (site oynaticisinda); null ise YouTube'da acilir. */
data class OzetVideo(
    val id: String,
    val baslik: String,
    val alt: String,
    val tarih: String,
    val site: String? = null,
)

data class OzetLig(
    val ad: String,
    val logo: String?,
    val videolar: List<OzetVideo>,
    val dizi: Boolean = false,
)

data class OzetVeri(val ligler: List<OzetLig>) {
    /** Videosu olmayan lig gizli. */
    fun gorunen(): List<OzetLig> = ligler.filter { it.videolar.isNotEmpty() }
}

object OzetAyristirici {
    private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")
    private val SITE_ID = Regex("[A-Za-z0-9_-]{1,40}")
    private val LOGO = Regex("[A-Za-z0-9_-]+")
    private const val LIG_BASINA = 20

    /** Katı: bozuk video/lig atlanir; JSON bozuksa ya da surum 1 degilse null. */
    fun ayristir(metin: String?): OzetVeri? {
        if (metin.isNullOrBlank()) return null
        return try {
            val kok = JSONObject(metin)
            if (kok.getInt("surum") != 1) return null
            val dizi = kok.getJSONArray("ligler")
            val ligler = ArrayList<OzetLig>()
            for (i in 0 until dizi.length()) {
                val o = dizi.optJSONObject(i) ?: continue
                val ad = o.optString("ad", "").trim()
                val vd = o.optJSONArray("videolar")
                if (ad.isEmpty() || vd == null) continue
                val logo = o.optString("logo", "").takeIf { LOGO.matches(it) }
                val videolar = ArrayList<OzetVideo>()
                for (j in 0 until vd.length()) {
                    val v = vd.optJSONObject(j) ?: continue
                    val id = v.optString("id", "")
                    val baslik = v.optString("baslik", "").trim()
                    if (baslik.isEmpty()) continue
                    val site = (v.opt("site") as? String)?.trim().orEmpty()
                    if (site.isEmpty()) {
                        // Site yok: yalniz gercek YouTube kimligi.
                        if (!YOUTUBE_ID.matches(id)) continue
                        videolar.add(OzetVideo(id, baslik, v.optString("alt", "").trim(), v.optString("tarih", "")))
                    } else {
                        // Bolum sayfasi: izinli https adres + site kimligi.
                        val izinli = SiteIzni.gecerli(site) ?: continue
                        if (!SITE_ID.matches(id)) continue
                        videolar.add(
                            OzetVideo(id, baslik, v.optString("alt", "").trim(), v.optString("tarih", ""), izinli),
                        )
                    }
                    if (videolar.size >= LIG_BASINA) break
                }
                ligler.add(OzetLig(ad, logo, videolar, o.optString("tur", "") == "dizi"))
            }
            OzetVeri(ligler)
        } catch (e: Exception) {
            null
        }
    }
}

object Birlesim {
    /** TV kanallarinin sonuna, son numara+1, +2... ile gorunen ozet ligleri eklenir. */
    fun yap(tv: Liste, ozet: OzetVeri?): Liste {
        val son = tv.kanallar.maxOfOrNull { it.no } ?: 0
        val ek = ozet?.gorunen().orEmpty().mapIndexed { i, l -> Kanal(son + 1 + i, l.ad, emptyList(), l.logo, i) }
        return Liste(tv.kanallar + ek)
    }
}

object SonKanal {
    /** Kayitli numaraya gore gercek TV kanalinin indeksi; yoksa ilk TV kanali. Ozet girisi asla donmez. */
    fun indeks(liste: Liste, no: Int): Int {
        val i = liste.kanallar.indexOfFirst { it.no == no && !it.ozetMi() }
        return if (i >= 0) i else liste.kanallar.indexOfFirst { !it.ozetMi() }.coerceAtLeast(0)
    }
}

/** Ozet ekraninda secili mac, onizleme/secim durumu ve gorunur pencere. */
class OzetGezgin(var n: Int = 0) {
    var secili = 0
    var secimde = false

    fun yukari() {
        secili = dairesel(secili, n, -1)
    }

    fun asagi() {
        secili = dairesel(secili, n, 1)
    }

    /** Gorunen ilk satir: secili satir ortada, uclarda kayma durur. */
    fun ilk(gorunen: Int = SATIR): Int = (secili - gorunen / 2).coerceIn(0, maxOf(0, n - gorunen))

    companion object {
        const val SATIR = 7
    }
}

private val AYLAR = arrayOf(
    "Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran",
    "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık",
)

/** "14. Hafta · 6 Aralık" (hafta yoksa yalniz tarih; tarih okunamazsa yalniz hafta). */
fun altYazi(v: OzetVideo, zone: ZoneId = ZoneId.systemDefault()): String {
    val tarih = try {
        val t = OffsetDateTime.parse(v.tarih).atZoneSameInstant(zone)
        "${t.dayOfMonth} ${AYLAR[t.monthValue - 1]}"
    } catch (e: Exception) {
        ""
    }
    return listOf(v.alt, tarih).filter { it.isNotEmpty() }.joinToString(" · ")
}
