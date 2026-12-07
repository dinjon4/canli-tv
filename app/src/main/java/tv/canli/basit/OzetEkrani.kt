package tv.canli.basit

import android.app.Activity
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Iki sutunlu mac ozeti / dizi ekrani: solda logo+ad+ipuclari, sagda bes satir. */
class OzetEkrani(act: Activity, private val logolar: LogoOnbellegi) {
    private val kok: View = act.findViewById(R.id.ozet)
    private val logo: ImageView = act.findViewById(R.id.ozetLogo)
    private val ad: TextView = act.findViewById(R.id.ozetAd)
    private val ipucu: TextView = act.findViewById(R.id.ozetIpucu)
    private val d = act.resources.displayMetrics.density
    private val diziPrefs = act.getSharedPreferences("dizi", Activity.MODE_PRIVATE)

    private val renkYazi = act.getColor(R.color.yazi)
    private val renkIkincil = act.getColor(R.color.yazi_ikincil)
    private val renkVurgu = act.getColor(R.color.vurgu)
    private val renkVurguYazi = act.getColor(R.color.vurgu_yazi)

    private class Satir(
        val kok: LinearLayout,
        val baslik: TextView,
        val alt: TextView,
        val sagEtiket: TextView,
        val cubuk: LinearLayout,
        val cubukDolu: View,
        val cubukKalan: View,
    )

    private val satirlar: List<Satir>
    val gezgin = OzetGezgin()
    var lig: OzetLig? = null
        private set

    init {
        val kap: LinearLayout = act.findViewById(R.id.ozetSatirlar)
        satirlar = (0 until OzetGezgin.SATIR).map {
            val baslik = TextView(act).apply {
                textSize = 30f
                setTextColor(renkYazi)
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
            }
            val alt = TextView(act).apply {
                textSize = 20f
                setTextColor(renkIkincil)
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }
            val sol = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                addView(baslik, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(alt, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val sagEtiket = TextView(act).apply {
                textSize = 22f
                setTextColor(renkYazi)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setSingleLine(true)
            }
            val cubukDolu = View(act).apply { setBackgroundResource(R.drawable.bg_cubuk_dolu) }
            val cubukKalan = View(act)
            val cubuk = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundResource(R.drawable.bg_cubuk)
                visibility = View.GONE
                addView(cubukDolu, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
                addView(cubukKalan, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f))
            }
            val sag = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                addView(sagEtiket, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(cubuk, LinearLayout.LayoutParams(px(210), px(12)).apply { topMargin = px(6) })
            }
            val s = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(22), 0, px(22), 0)
                setBackgroundResource(R.drawable.bg_satir)
                addView(sol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(sag, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = px(18)
                })
                visibility = View.GONE
            }
            kap.addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(78)).apply {
                bottomMargin = px(6)
            })
            Satir(s, baslik, alt, sagEtiket, cubuk, cubukDolu, cubukKalan)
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
                if (l.dizi) {
                    s.baslik.textSize = 30f
                    s.baslik.text = v.baslik
                    s.alt.visibility = View.GONE
                    val kalan = diziPrefs.getInt("v_" + v.id, 0)
                    val sure = diziPrefs.getInt("s_" + v.id, 0)
                    when {
                        kalan > BolumMantik.EN_AZ_KONUM -> {
                            s.sagEtiket.visibility = View.VISIBLE
                            s.sagEtiket.text = "Kaldığınız yer " + BolumMantik.saatDakikaYazi(kalan)
                            if (sure > 0) {
                                s.cubuk.visibility = View.VISIBLE
                                ilerleme(s, kalan.toDouble(), sure.toDouble())
                            } else {
                                s.cubuk.visibility = View.GONE
                            }
                        }
                        v.site == null -> {
                            val tarih = altYazi(v)
                            s.sagEtiket.text = tarih
                            s.sagEtiket.visibility = if (tarih.isEmpty()) View.GONE else View.VISIBLE
                            s.cubuk.visibility = View.GONE
                        }
                        else -> {
                            s.sagEtiket.visibility = View.GONE
                            s.cubuk.visibility = View.GONE
                        }
                    }
                } else {
                    s.baslik.textSize = 28f
                    s.baslik.text = v.baslik
                    val alt = altYazi(v)
                    s.alt.text = alt
                    s.alt.visibility = if (alt.isEmpty()) View.GONE else View.VISIBLE
                    s.sagEtiket.visibility = View.GONE
                    s.cubuk.visibility = View.GONE
                }
                val secili = gezgin.secimde && ilk + r == gezgin.secili
                s.kok.setBackgroundResource(if (secili) R.drawable.bg_satir_secili else R.drawable.bg_satir)
                s.baslik.setTextColor(if (secili) renkVurguYazi else renkYazi)
                s.baslik.setTypeface(null, if (secili) Typeface.BOLD else Typeface.NORMAL)
                s.alt.setTextColor(if (secili) renkVurguYazi else renkIkincil)
                s.alt.setTypeface(null, if (secili) Typeface.BOLD else Typeface.NORMAL)
                s.sagEtiket.setTextColor(if (secili) renkVurguYazi else renkYazi)
                s.cubuk.setBackgroundResource(if (secili) R.drawable.bg_cubuk_secili else R.drawable.bg_cubuk)
                s.cubukDolu.setBackgroundResource(if (secili) R.drawable.bg_cubuk_koyu else R.drawable.bg_cubuk_dolu)
            }
        }
        ipucuCiz()
    }

    private fun ilerleme(s: Satir, konum: Double, sure: Double) {
        val oran = (konum / sure).coerceIn(0.0, 1.0).toFloat()
        (s.cubukDolu.layoutParams as LinearLayout.LayoutParams).let {
            it.weight = oran
            s.cubukDolu.layoutParams = it
        }
        (s.cubukKalan.layoutParams as LinearLayout.LayoutParams).let {
            it.weight = 1f - oran
            s.cubukKalan.layoutParams = it
        }
    }

    private fun ipucuCiz() {
        val metin = when {
            gezgin.secimde -> "OK  izle\nGERİ  geri dön"
            lig?.dizi == true -> "OK  bölüm seç\n▲ ▼  kanal değiştir"
            else -> "OK  maç seç\n▲ ▼  kanal değiştir"
        }
        val sp = SpannableString(metin)
        vurgula(sp, "OK")
        vurgula(sp, "GERİ")
        vurgula(sp, "▲ ▼")
        ipucu.text = sp
    }

    private fun vurgula(sp: SpannableString, kelime: String) {
        var i = sp.indexOf(kelime)
        while (i >= 0) {
            sp.setSpan(ForegroundColorSpan(renkVurgu), i, i + kelime.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(StyleSpan(Typeface.BOLD), i, i + kelime.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = sp.indexOf(kelime, i + kelime.length)
        }
    }
}
