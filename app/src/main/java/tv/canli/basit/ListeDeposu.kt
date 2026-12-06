package tv.canli.basit

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Kanal listesi: filesDir onbellegi, yoksa assets; indirme + atomik kayit. */
class ListeDeposu(private val ctx: Context) {
    private val dosya = File(ctx.filesDir, "tv.json")

    fun yukle(): Liste {
        val onbellek = try {
            if (dosya.exists()) ListeAyristirici.ayristir(dosya.readText(Charsets.UTF_8)) else null
        } catch (e: Exception) {
            null
        }
        if (onbellek != null) return onbellek
        val metin = ctx.assets.open("tv.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return ListeAyristirici.ayristir(metin) ?: error("assets/tv.json gecersiz")
    }

    fun sonIndirme(): Long = if (dosya.exists()) dosya.lastModified() else 0L

    /** Arka plan is parcacigindan cagrilir. Gecerli liste inmisse kaydeder ve dondurur; yoksa null. */
    fun indir(): Liste? {
        for (adres in ADRESLER) {
            try {
                val metin = getir(adres) ?: continue
                val liste = ListeAyristirici.ayristir(metin) ?: continue
                kaydet(metin)
                return liste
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
        val gecici = File(ctx.filesDir, "tv.json.tmp")
        gecici.writeText(metin, Charsets.UTF_8)
        Files.move(gecici.toPath(), dosya.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        private const val SINIR = 1_000_000
        private val ADRESLER = listOf(
            "https://raw.githubusercontent.com/dinjon4/canli-tv/main/liste/tv.json",
            "https://cdn.jsdelivr.net/gh/dinjon4/canli-tv@main/liste/tv.json",
        )
    }
}
