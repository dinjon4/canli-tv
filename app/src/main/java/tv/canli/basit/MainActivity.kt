package tv.canli.basit

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.Gravity
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tek ekranli canli TV. Zamanlayicilarin hepsi "kusak" sayisini yakalar: kanal/link degisince
 * kusak artar, eski kanala ait gecikmis is yeni kanali etkilemez.
 */
@OptIn(UnstableApi::class)
class MainActivity : Activity() {
    private lateinit var depo: ListeDeposu
    private lateinit var liste: Liste
    private lateinit var oynaticiView: PlayerView
    private lateinit var bant: View
    private lateinit var bantNo: TextView
    private lateinit var bantLogo: ImageView
    private lateinit var bantAd: TextView
    private lateinit var bantYazi: TextView
    private lateinit var logolar: LogoOnbellegi
    private lateinit var mesaj: TextView
    private lateinit var panel: ListView
    private val adaptor = Adaptor()
    private val h = Handler(Looper.getMainLooper())

    private var player: ExoPlayer? = null
    private var kusak = 0
    private var idx = 0                 // secili (bantta gorunen) kanal
    private var oynayanNo = 0           // gercekten yuklenen kanalin numarasi
    private var sira = UriSirasi(emptyList())
    private var zamanAsimi: Runnable? = null
    private var ekranda = false

    private val saglik = Saglik()
    private val unut = Unutulma()
    private var durumMesaji: String? = null  // hata / internet yok yazisi
    private var bayrakAcik = false

    private var internetVar = true
    private var internetBekliyor = false
    private var agGeriCagrisi: ConnectivityManager.NetworkCallback? = null

    private var panelAcik = false
    private var panelIdx = 0
    private var sonGeri = -10_000L
    private val rakam = RakamGirdisi()

    private val yenileniyor = AtomicBoolean(false)
    private var sonYenilemeDenemesi = -SAAT

    // ---------------------------------------------------------------- yasam dongusu

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        oynaticiView = findViewById(R.id.oynatici)
        bant = findViewById(R.id.bant)
        bantNo = findViewById(R.id.bantNo)
        bantLogo = findViewById(R.id.bantLogo)
        bantAd = findViewById(R.id.bantAd)
        bantYazi = findViewById(R.id.bantYazi)
        logolar = LogoOnbellegi(this)
        mesaj = findViewById(R.id.mesaj)
        panel = findViewById(R.id.panel)
        panel.adapter = adaptor
        depo = ListeDeposu(this)
        liste = depo.yukle()
        val kayitli = getSharedPreferences("ayar", MODE_PRIVATE).getInt("no", 1)
        idx = liste.indeksNo(kayitli).coerceAtLeast(0)
    }

    override fun onStart() {
        super.onStart()
        ekranda = true
        oynaticiyiKur()
        calistir()
    }

    /** Ekran acilinca ve durdurulmus yayin yeniden baslayinca: zamanlayicilar, ag, yayin. */
    private fun calistir() {
        flagAc()
        durumMesaji = null
        mesajCiz()
        internetVar = aktifAgVar()
        agKaydet()
        unut.basla(an())
        h.postDelayed(unutulmaGorevi, unut.kalan(an()))
        oynatBaslat()
        if (System.currentTimeMillis() - depo.sonIndirme() > SAAT) yenile()
        h.postDelayed(periyodikYenileme, 6 * SAAT)
    }

    override fun onStop() {
        ekranda = false
        h.removeCallbacksAndMessages(null)
        kusak++
        zamanAsimi = null
        temizle()
        agKaydiniSil()
        oynaticiView.player = null
        player?.release()
        player = null
        super.onStop()
    }

    private fun an() = SystemClock.elapsedRealtime()

    private fun temizle() {
        rakam.sifirla()
        panelAcik = false
        panel.visibility = View.GONE
        bant.visibility = View.GONE
    }

    private fun flagAc() {
        if (bayrakAcik) return
        bayrakAcik = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun flagKaldir() {
        if (!bayrakAcik) return
        bayrakAcik = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ---------------------------------------------------------------- unutulma korumasi

    private val unutulmaGorevi = object : Runnable {
        override fun run() {
            val d = unut.ilerle(an())
            mesajCiz()
            if (d == Unutulma.Durum.DURDU) {
                durdur()
                return
            }
            h.postDelayed(this, unut.kalan(an()))
        }
    }

    /** Hicbir zamanlayici/deneme/indirme kalmaz; yalniz bir tus bekler. */
    private fun durdur() {
        h.removeCallbacksAndMessages(null)
        kusak++
        zamanAsimi = null
        temizle()
        player?.stop()
        flagKaldir()
        agKaydiniSil()
        mesajCiz()
    }

    private val periyodikYenileme = object : Runnable {
        override fun run() {
            yenile()
            h.postDelayed(this, 6 * SAAT)
        }
    }

    // ---------------------------------------------------------------- oynatici

    private fun oynaticiyiKur() {
        val kaynak = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0")
            .setAllowCrossProtocolRedirects(false)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(10_000)
        val secici = DefaultTrackSelector(this)
        secici.setParameters(secici.buildUponParameters().setMaxVideoSize(1920, 1080).build())
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(kaynak))
            .setTrackSelector(secici)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 25_000, 1_500, 3_000)
                    .setTargetBufferBytes(32 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .setBackBuffer(0, false)
                    .build(),
            )
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .build()
        p.addListener(dinleyici)
        oynaticiView.player = p
        player = p
    }

    private val dinleyici = object : Player.Listener {
        override fun onPlaybackStateChanged(durum: Int) {
            if (!guncelMi()) return
            when (durum) {
                Player.STATE_BUFFERING -> zamanAsimiKur(kusak)
                Player.STATE_READY -> {
                    iptalZamanAsimi()
                    saglik.yayinGeldi(an())
                    flagAc()
                    if (!internetBekliyor) mesajGizle()
                }
                Player.STATE_ENDED -> uriHata()
                else -> {}
            }
        }

        override fun onPlayerError(hata: PlaybackException) {
            if (!guncelMi()) return
            val p = player ?: return
            if (hata.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                if (saglik.degisimli(an())) {
                    iptalZamanAsimi()
                    kusak++
                    hepsiBasarisiz(kusak)
                    return
                }
                p.seekToDefaultPosition()
                p.prepare()
                zamanAsimiKur(kusak)
                return
            }
            if (!aktifAgVar()) {
                internetYok()
                return
            }
            uriHata()
        }
    }

    /** Olay, hala yuklu olan (en son baslatilan) yayina mi ait? Eskiyse yok say. */
    private fun guncelMi(): Boolean = player?.currentMediaItem?.localConfiguration?.tag == kusak

    private fun kanalSayisi() = if (::liste.isInitialized) liste.kanallar.size else 0

    private fun kanalListede(): Kanal? = liste.kanallar.firstOrNull { it.no == oynayanNo }

    private fun oynatBaslat() {
        val kanal = liste.kanallar.getOrNull(idx) ?: return
        kusak++
        saglik.sifirla()
        oynayanNo = kanal.no
        getSharedPreferences("ayar", MODE_PRIVATE).edit().putInt("no", kanal.no).apply()
        mesajGizle()
        if (!internetVar) {
            internetYok()
            return
        }
        internetBekliyor = false
        sira = UriSirasi(kanal.uris)
        yukle(kusak)
    }

    private fun yukle(k: Int) {
        val p = player ?: return
        val oge = MediaItem.Builder()
            .setUri(sira.simdiki())
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setTag(k)
            .build()
        p.setMediaItem(oge)
        p.prepare()
        p.playWhenReady = true
        zamanAsimiKur(k)
    }

    private fun zamanAsimiKur(k: Int) {
        iptalZamanAsimi()
        val r = Runnable { if (k == kusak) uriHata() }
        zamanAsimi = r
        h.postDelayed(r, 12_000)
    }

    private fun iptalZamanAsimi() {
        zamanAsimi?.let { h.removeCallbacks(it) }
        zamanAsimi = null
    }

    /** Oynatma hatasi / 12 sn takilma / yayin bitti: kanalin siradaki linki. */
    private fun uriHata() {
        iptalZamanAsimi()
        val simdi = an()
        saglik.kesildi(simdi)
        kusak++
        val k = kusak
        if (saglik.degisimli(simdi)) {  // cirpinan yayin: sik dongu yerine beklemeye gec
            hepsiBasarisiz(k)
            return
        }
        val sonraki = sira.hataSonrasi(kanalListede()?.uris)
        if (sonraki != null) yukle(k) else hepsiBasarisiz(k)
    }

    private fun hepsiBasarisiz(k: Int) {
        val simdi = an()
        player?.stop()
        durumMesaji = "Bu kanal şu an açılmıyor.\nYukarı/aşağı tuşuyla başka kanala geçebilirsiniz."
        mesajCiz()
        if (simdi - sonYenilemeDenemesi > 5 * 60_000L) yenile()
        val bekle = saglik.bekleme(simdi)  // 15 sn, 30 sn, 60 sn...; 10 dk yayin yoksa 5 dk
        if (saglik.uykuyaGit(simdi)) flagKaldir()
        h.postDelayed({
            if (k != kusak) return@postDelayed
            kusak++
            if (!internetVar) {
                internetYok()
                return@postDelayed
            }
            sira.bastan(kanalListede()?.uris)
            yukle(kusak)  // mesaj, yayin gelene dek kalir (sessiz yeniden deneme)
        }, bekle)
    }

    private fun internetYok() {
        internetVar = false
        internetBekliyor = true
        iptalZamanAsimi()
        kusak++
        val k = kusak
        player?.stop()
        durumMesaji = "İnternet bağlantısı yok"
        mesajCiz()
        saglik.internetYok(an())
        uykuBekle(k)
    }

    /** Internet 10 dk yoksa ekran uykuya birakilir. */
    private fun uykuBekle(k: Int) {
        h.postDelayed({
            if (k != kusak || !internetBekliyor) return@postDelayed
            if (saglik.uykuyaGit(an())) flagKaldir() else uykuBekle(k)
        }, saglik.uykuKalan(an()))
    }

    // ---------------------------------------------------------------- ag

    private fun aktifAgVar(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val ag = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(ag)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun agKaydet() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                h.post {
                    internetVar = true
                    if (internetBekliyor && ekranda && unut.durum != Unutulma.Durum.DURDU) {
                        internetBekliyor = false
                        oynatBaslat()
                    }
                }
            }

            override fun onLost(network: Network) {
                h.post {
                    if (!aktifAgVar() && ekranda && unut.durum != Unutulma.Durum.DURDU) internetYok()
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            agGeriCagrisi = cb
        } catch (e: Exception) {
            agGeriCagrisi = null
        }
    }

    private fun agKaydiniSil() {
        val cb = agGeriCagrisi ?: return
        try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb)
        } catch (e: Exception) {
            // zaten kayitli degil
        }
        agGeriCagrisi = null
    }

    // ---------------------------------------------------------------- liste yenileme

    private fun yenile() {
        if (!yenileniyor.compareAndSet(false, true)) return
        sonYenilemeDenemesi = an()
        Thread {
            val yeni = try {
                depo.indir()
            } catch (e: Exception) {
                null
            } finally {
                yenileniyor.set(false)  // handler'dan bagimsiz
            }
            // onStop sonrasi gelse bile yalniz listeyi gunceller, oynatma baslatmaz
            if (yeni != null) h.post { listeyiUygula(yeni) }
        }.start()
    }

    /** Calan yayina dokunmaz; yeni linkler kanal degisince / hata aninda devreye girer. */
    private fun listeyiUygula(yeni: Liste) {
        val secili = liste.kanallar.getOrNull(idx)?.no
        liste = yeni
        val i = if (secili != null) yeni.indeksNo(secili) else -1
        idx = if (i >= 0) i else idx.coerceIn(0, yeni.kanallar.size - 1)
        panelIdx = panelIdx.coerceIn(0, yeni.kanallar.size - 1)
        adaptor.notifyDataSetChanged()
    }

    // ---------------------------------------------------------------- tuslar

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val kod = e.keyCode
        val sesMi = kod == KeyEvent.KEYCODE_VOLUME_UP || kod == KeyEvent.KEYCODE_VOLUME_DOWN ||
            kod == KeyEvent.KEYCODE_VOLUME_MUTE
        if (e.action == KeyEvent.ACTION_DOWN && !(kod == KeyEvent.KEYCODE_BACK && unut.durum == Unutulma.Durum.DURDU)) {
            val soruydu = unut.durum == Unutulma.Durum.SORUYOR
            if (unut.tus(an())) {  // durdurulmustu: yayini baslat, tusu yut (ses tusu sisteme gider)
                calistir()
                if (!sesMi) return true
            }
            if (soruydu) mesajCiz()
            saglik.tusBasildi()
            flagAc()
        }
        val rakamMi = rakamDegeri(kod) != null
        val yonetilen = rakamMi || kod in YONETILEN
        if (!yonetilen) return super.dispatchKeyEvent(e)  // ses tuslari vb. sisteme
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (panelAcik) {
            panelTusu(kod, e)
        } else {
            when {
                e.repeatCount > 0 -> {}  // basili tutma: yok say
                kod == KeyEvent.KEYCODE_BACK -> geri()
                kod == KeyEvent.KEYCODE_DPAD_UP || kod == KeyEvent.KEYCODE_CHANNEL_UP -> kanalGit(dairesel(idx, liste.kanallar.size, 1))
                kod == KeyEvent.KEYCODE_DPAD_DOWN || kod == KeyEvent.KEYCODE_CHANNEL_DOWN -> kanalGit(dairesel(idx, liste.kanallar.size, -1))
                rakamMi -> rakamGir(rakamDegeri(kod)!!)
                else -> panelAc()
            }
        }
        return true
    }

    private fun rakamDegeri(kod: Int): Int? = when (kod) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> kod - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> kod - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    private fun geri() {
        val simdi = an()
        if (simdi - sonGeri < 3000) {
            finish()
        } else {
            sonGeri = simdi
            bantGoster("Çıkmak için tekrar basın")
        }
    }

    private fun kanalGit(yeniIdx: Int) {
        if (liste.kanallar.isEmpty()) return
        idx = yeniIdx
        kusak++  // eski kanalin gecikmis olaylari/zamanlayicilari gecersiz
        iptalZamanAsimi()
        mesajGizle()
        bantKanal()
        h.removeCallbacks(oynatGorevi)
        h.postDelayed(oynatGorevi, 350)
    }

    private val oynatGorevi = Runnable { oynatBaslat() }

    private val bantGizle = Runnable { bant.visibility = View.GONE }

    /** Yalniz yazi (logo yok): "Cikmak icin tekrar basin", rakam girisi. */
    private fun bantGoster(metin: String) {
        bantNo.visibility = View.GONE
        bantLogo.visibility = View.GONE
        bantAd.visibility = View.GONE
        bantYazi.text = metin
        bantYazi.visibility = View.VISIBLE
        bantAc()
    }

    /** Secili kanal: numara + logo + ad. Logo dosyasi yoksa yer korunur (INVISIBLE). */
    private fun bantKanal() {
        val k = liste.kanallar[idx]
        bantYazi.visibility = View.GONE
        bantNo.text = k.no.toString()
        bantAd.text = k.ad
        val b = logolar.al(k.logo)
        bantLogo.setImageBitmap(b)
        bantLogo.visibility = if (b != null) View.VISIBLE else View.INVISIBLE
        bantNo.visibility = View.VISIBLE
        bantAd.visibility = View.VISIBLE
        bantAc()
    }

    private fun bantAc() {
        bant.visibility = View.VISIBLE
        h.removeCallbacks(bantGizle)
        h.postDelayed(bantGizle, 3000)
    }

    private val rakamGorevi = Runnable {
        val no = rakam.al()
        rakam.sifirla()
        val i = if (no != null) liste.indeksNo(no) else -1
        if (i >= 0 && i != idx) kanalGit(i) else bantKanal()
    }

    private fun rakamGir(d: Int) {
        bantGoster(rakam.ekle(d) + "_")
        h.removeCallbacks(rakamGorevi)
        h.postDelayed(rakamGorevi, 1500)
    }

    // ---------------------------------------------------------------- kanal listesi paneli

    private val panelKapatGorevi = Runnable { panelKapat() }

    private fun panelAc() {
        panelAcik = true
        panelIdx = idx
        panel.visibility = View.VISIBLE
        adaptor.notifyDataSetChanged()
        panel.setSelectionFromTop(panelIdx, ortaUst())
        h.removeCallbacks(panelKapatGorevi)
        h.postDelayed(panelKapatGorevi, 10_000)
    }

    private fun panelKapat() {
        panelAcik = false
        panel.visibility = View.GONE
        h.removeCallbacks(panelKapatGorevi)
    }

    private fun panelTusu(kod: Int, e: KeyEvent) {
        h.removeCallbacks(panelKapatGorevi)
        h.postDelayed(panelKapatGorevi, 10_000)
        val n = liste.kanallar.size
        when (kod) {
            KeyEvent.KEYCODE_BACK -> panelKapat()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> panelGezin(dairesel(panelIdx, n, -1))
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> panelGezin(dairesel(panelIdx, n, 1))
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) {
                    panelKapat()
                    if (panelIdx != idx || internetBekliyor) kanalGit(panelIdx)
                }
            }
            else -> {}
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    /** Secili satir ekranin ortasina yakin dursun. */
    private fun ortaUst() = (resources.displayMetrics.heightPixels - dp(SATIR_DP)) / 2

    /** Yalniz gorunen eski/yeni satirin rengi degisir; liste yeniden kurulmaz. */
    private fun panelGezin(yeni: Int) {
        val eski = panelIdx
        panelIdx = yeni
        for (i in 0 until panel.childCount) {
            val t = panel.getChildAt(i).tag as? Satir ?: continue
            if (t.poz == eski || t.poz == yeni) t.renkle()
        }
        panel.setSelectionFromTop(yeni, ortaUst())
    }

    private inner class Satir(val kok: LinearLayout) {
        var poz = -1
        val no = TextView(this@MainActivity)
        val logo = ImageView(this@MainActivity)
        val ad = TextView(this@MainActivity)

        init {
            kok.orientation = LinearLayout.HORIZONTAL
            kok.gravity = Gravity.CENTER_VERTICAL
            kok.setPadding(dp(20), 0, dp(20), 0)
            kok.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(SATIR_DP))
            no.textSize = 30f
            no.setTextColor(Color.WHITE)
            no.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            logo.scaleType = ImageView.ScaleType.FIT_CENTER
            ad.textSize = 30f
            ad.setTextColor(Color.WHITE)
            ad.setSingleLine(true)
            kok.addView(no, LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))
            kok.addView(logo, LinearLayout.LayoutParams(dp(112), dp(70)).apply { leftMargin = dp(16) })
            kok.addView(ad, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) })
            kok.tag = this
        }

        fun renkle() = kok.setBackgroundColor(if (poz == panelIdx) 0xFF1565C0.toInt() else Color.TRANSPARENT)
    }

    private inner class Adaptor : BaseAdapter() {
        override fun getCount() = kanalSayisi()
        override fun getItem(p: Int) = liste.kanallar[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
            val s = (v?.tag as? Satir) ?: Satir(LinearLayout(this@MainActivity))
            val k = getItem(p)
            s.poz = p
            s.no.text = k.no.toString()
            s.ad.text = k.ad
            val b = logolar.al(k.logo)
            s.logo.setImageBitmap(b)
            s.logo.visibility = if (b != null) View.VISIBLE else View.INVISIBLE  // hiza korunur
            s.renkle()
            return s.kok
        }
    }

    // ---------------------------------------------------------------- yazilar

    /** Gorunecek yazi: once unutulma sorusu/durdu yazisi, yoksa hata/internet yazisi. */
    private fun mesajCiz() {
        val metin = when (unut.durum) {
            Unutulma.Durum.SORUYOR -> "İzlemeye devam ediyor musunuz?\nHerhangi bir tuşa basın"
            Unutulma.Durum.DURDU -> "Yayın durduruldu.\nİzlemek için bir tuşa basın"
            else -> durumMesaji
        }
        if (metin == null) {
            mesaj.visibility = View.GONE
        } else {
            mesaj.text = metin
            mesaj.visibility = View.VISIBLE
        }
    }

    private fun mesajGizle() {
        durumMesaji = null
        mesajCiz()
    }

    companion object {
        private const val SAAT = 3_600_000L
        private const val SATIR_DP = 84
        private val YONETILEN = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK,
        )
    }
}
