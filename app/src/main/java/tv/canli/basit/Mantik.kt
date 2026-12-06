package tv.canli.basit

import org.json.JSONObject

/** Android'siz saf mantik: liste ayristirma/dogrulama, dairesel gezinme, link sirasi, rakam girisi. */

data class Kanal(val no: Int, val ad: String, val uris: List<String>)

data class Liste(val kanallar: List<Kanal>) {
    fun indeksNo(no: Int): Int = kanallar.indexOfFirst { it.no == no }
}

object ListeAyristirici {
    private fun httpMi(u: String) =
        u.startsWith("https://", ignoreCase = true) || u.startsWith("http://", ignoreCase = true)

    /** Gecerliyse Liste, degilse null: surum==1, en az 5 kanal, her kanalda ad ve http/https uri. */
    fun ayristir(metin: String?): Liste? {
        if (metin.isNullOrBlank()) return null
        return try {
            val kok = JSONObject(metin)
            if (kok.getInt("surum") != 1) return null
            val dizi = kok.getJSONArray("kanallar")
            if (dizi.length() < 5) return null
            val kanallar = ArrayList<Kanal>()
            for (i in 0 until dizi.length()) {
                val o = dizi.getJSONObject(i)
                val no = o.getInt("no")
                val ad = o.getString("ad").trim()
                val u = o.getJSONArray("uris")
                val uris = (0 until u.length()).map { u.getString(it).trim() }
                if (ad.isEmpty() || uris.isEmpty() || !uris.all { httpMi(it) }) return null
                if (kanallar.any { it.no == no }) return null
                kanallar.add(Kanal(no, ad, uris))
            }
            Liste(kanallar)
        } catch (e: Exception) {
            null
        }
    }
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
