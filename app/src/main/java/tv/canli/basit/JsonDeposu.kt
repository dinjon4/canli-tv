package tv.canli.basit

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Bir JSON dosyasi icin: filesDir onbellegi, yoksa assets; indirme + dogrulama + atomik kayit.
 * tv.json ve ozet.json ayni yolu kullanir. [ayristir] gecersiz icerik icin null doner.
 */
class JsonDeposu<T : Any>(
    private val ctx: Context,
    private val ad: String,
    private val adresler: List<String>,
    private val ayristir: (String) -> T?,
) {
    private val dosya = File(ctx.filesDir, ad)

    /** Uygulamanin son kurulum/guncelleme zamani; alinamazsa 0 (davranis degismez). */
    private val kurulumZamani: Long by lazy {
        try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
        } catch (e: Exception) {
            0L
        }
    }

    /** Onbellek gecerliyse o, degilse assets; ikisi de gecersizse null. */
    fun yukle(): T? {
        try {
            if (dosya.exists()) ayristir(dosya.readText(Charsets.UTF_8))?.let { return it }
        } catch (e: Exception) {
            // assets'e dus
        }
        return try {
            ayristir(ctx.assets.open(ad).bufferedReader(Charsets.UTF_8).use { it.readText() })
        } catch (e: Exception) {
            null
        }
    }

    /** Son basarili indirme zamani (dosya yasi); yoksa 0. Dosya guncellemeden eskiyse 0 doner. */
    fun sonIndirme(): Long {
        if (!dosya.exists()) return 0L
        val son = dosya.lastModified()
        return if (son < kurulumZamani) 0L else son
    }

    /** Arka plan is parcacigindan cagrilir. Gecerli icerik inmisse kaydeder ve dondurur; yoksa null. */
    fun indir(): T? {
        for (adres in adresler) {
            try {
                val metin = getir(adres) ?: continue
                val sonuc = ayristir(metin) ?: continue
                kaydet(metin)
                return sonuc
            } catch (e: Exception) {
                // sonraki adresi dene
            }
        }
        return null
    }

    private fun getir(adres: String): String? {
        val c = URL(adres).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (c.responseCode != 200) return null
            val cikti = ByteArrayOutputStream()
            c.inputStream.use { girdi ->
                val tampon = ByteArray(8192)
                while (true) {
                    val n = girdi.read(tampon)
                    if (n < 0) break
                    cikti.write(tampon, 0, n)
                    if (cikti.size() > SINIR) return null
                }
            }
            return cikti.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }

    private fun kaydet(metin: String) {
        val gecici = File(ctx.filesDir, "$ad.tmp")
        gecici.writeText(metin, Charsets.UTF_8)
        Files.move(gecici.toPath(), dosya.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        private const val SINIR = 1_000_000
        private const val DEPO = "https://raw.githubusercontent.com/dinjon4/canli-tv/main/liste/"
        private const val CDN = "https://cdn.jsdelivr.net/gh/dinjon4/canli-tv@main/liste/"

        fun adresler(dosya: String) = listOf(DEPO + dosya, CDN + dosya)

        fun tv(ctx: Context) = JsonDeposu(ctx, "tv.json", adresler("tv.json")) { ListeAyristirici.ayristir(it) }

        fun ozet(ctx: Context) = JsonDeposu(ctx, "ozet.json", adresler("ozet.json")) { OzetAyristirici.ayristir(it) }
    }
}
