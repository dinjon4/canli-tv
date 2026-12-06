package tv.canli.basit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache

/** assets/logo/<logo>.png: ilk ihtiyacta bir kez cozulur; ~3 MB (224x140 icin ~24 logo). Ag yok. */
class LogoOnbellegi(private val ctx: Context) {
    private val onbellek = object : LruCache<String, Bitmap>(3 * 1024) {
        override fun sizeOf(anahtar: String, b: Bitmap) = b.byteCount / 1024
    }
    private val yok = HashSet<String>()

    fun al(logo: String?): Bitmap? {
        if (logo == null) return null
        onbellek.get(logo)?.let { return it }
        if (logo in yok) return null
        val b = try {
            ctx.assets.open("logo/$logo.png").use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            null
        }
        if (b == null) yok.add(logo) else onbellek.put(logo, b)
        return b
    }
}
