package tv.canli.basit

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Tam ekran koyu mac ozeti ekrani: logo + ad, son maclar, ipucu. Satirlar bir kez kurulur, yeniden kullanilir. */
class OzetEkrani(act: Activity, private val logolar: LogoOnbellegi) {
    private val kok: View = act.findViewById(R.id.ozet)
    private val logo: ImageView = act.findViewById(R.id.ozetLogo)
    private val ad: TextView = act.findViewById(R.id.ozetAd)
    private val ipucu: TextView = act.findViewById(R.id.ozetIpucu)
    private val d = act.resources.displayMetrics.density
    private val diziPrefs = act.getSharedPreferences("dizi", Activity.MODE_PRIVATE)

    private class Satir(val kok: LinearLayout, val baslik: TextView, val alt: TextView)

    private val satirlar: List<Satir>
    val gezgin = OzetGezgin()
    var lig: OzetLig? = null
        private set

    init {
        val kap: LinearLayout = act.findViewById(R.id.ozetSatirlar)
        satirlar = (0 until OzetGezgin.SATIR).map {
            val baslik = TextView(act).apply {
                textSize = 30f
                setTextColor(Color.WHITE)
                setSingleLine(true)
            }
            val alt = TextView(act).apply {
                textSize = 20f
                setTextColor(0xFFB0BEC5.toInt())
                setSingleLine(true)
                setPadding(px(16), 0, 0, 0)
            }
            val s = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(20), 0, px(20), 0)
                visibility = View.GONE
                addView(baslik, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(alt, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            kap.addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(50)))
            Satir(s, baslik, alt)
        }
    }

    private fun px(dp: Int) = (dp * d).toInt()

    /** koru: ayni lig yenilenirken/YouTube'dan donerken secili mac ve durum korunur. */
    fun goster(l: OzetLig, koru: Boolean, secimde: Boolean) {
        val seciliId = if (koru) seciliVideo()?.id else null
        lig = l
        gezgin.n = l.videolar.size
        gezgin.secili = seciliId?.let { id -> l.videolar.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        if (!koru) gezgin.secimde = secimde
        ad.text = l.ad
        val b = logolar.al(l.logo)
        logo.setImageBitmap(b)
        logo.visibility = if (b != null) View.VISIBLE else View.INVISIBLE
        kok.visibility = View.VISIBLE
        ciz()
    }

    /** tut: bolum oynarken secili satir ve lig korunur (donuste ayni satir). */
    fun gizle(tut: Boolean = false) {
        kok.visibility = View.GONE
        if (!tut) lig = null
    }

    fun seciliVideo(): OzetVideo? = lig?.videolar?.getOrNull(gezgin.secili)

    fun ciz() {
        val l = lig ?: return
        val ilk = gezgin.ilk()
        satirlar.forEachIndexed { r, s ->
            val v = l.videolar.getOrNull(ilk + r)
            if (v == null) {
                s.kok.visibility = View.GONE
            } else {
                s.kok.visibility = View.VISIBLE
                s.baslik.text = v.baslik
                val kalan = if (l.dizi) diziPrefs.getInt("v_" + v.id, 0) else 0
                s.alt.text = if (kalan > BolumMantik.EN_AZ_KONUM) {
                    "kaldığınız yer " + BolumMantik.sureYazi(kalan)
                } else {
                    altYazi(v)
                }
                val secili = gezgin.secimde && ilk + r == gezgin.secili
                s.kok.setBackgroundColor(if (secili) 0xFF1565C0.toInt() else Color.TRANSPARENT)
            }
        }
        ipucu.text = if (gezgin.secimde) {
            "İzlemek için OK · Geri dönmek için GERİ"
        } else if (lig?.dizi == true) {
            "Bölüm seçmek için OK tuşuna basın"
        } else {
            "Maç seçmek için OK tuşuna basın"
        }
    }
}
