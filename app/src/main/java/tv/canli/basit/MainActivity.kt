package tv.canli.basit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.Gravity
import android.widget.BaseAdapter
import android.widget.FrameLayout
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
    private lateinit var tvDepo: JsonDeposu<Liste>
    private lateinit var ozetDepo: JsonDeposu<OzetVeri>
    private lateinit var tvListe: Liste     // yalniz TV kanallari
    private var ozetVeri: OzetVeri? = null
    private lateinit var liste: Liste       // TV kanallari + sonuna mac ozeti girisleri (Birlesim)
    private lateinit var ozetEkrani: OzetEkrani
    private lateinit var oynaticiView: PlayerView
    private lateinit var siteKap: FrameLayout
    private lateinit var siteKapak: View
    private lateinit var siteKapakLogo: ImageView
    private lateinit var siteKapakAd: TextView
    private lateinit var siteKapakBolum: TextView
    private lateinit var bant: View
    private lateinit var bantNo: TextView
    private lateinit var bantLogo: ImageView
    private lateinit var bantAd: TextView
    private lateinit var bantYazi: TextView
    private lateinit var bolumBar: View
    private lateinit var bolumBaslik: TextView
    private lateinit var bolumKonum: TextView
    private lateinit var bolumSure: TextView
    private lateinit var bolumCubukDolu: View
    private lateinit var bolumCubukKalan: View
    private lateinit var bolumIpuclari: TextView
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

    // Site (WebView) oynatma: en fazla bir ornek; ExoPlayer ayni anda calismaz.
    private var siteOyn: SiteOynatici? = null
    private val siteSaglik = SiteSagligi()
    private var siteEtiket = ""             // gunluge yalniz degisimler yazilir
    private var siteSonDurum: SiteDurumu? = null
    private var siteSonCevap = 0L
    private var siteOynadi = false
    private var siteCerezYazildi = false
    private var siteTikYazildi = false
    private var siteUrl = ""
    private val siteTazeleme = SiteTazeleme()

    // Dizi bolumu: ozet ekranindaki bir video "site" ile acilinca bolum modu.
    private var bolumAcik = false
    private var bolumLig: OzetLig? = null
    private var bolumVideo: OzetVideo? = null
    private var bolumDuraklat = false
    private var bolumSonDurum: SiteDurumu? = null
    private var bolumBekleyenDevam = 0       // acilista uygulanacak kayitli konum (sn)
    private var bolumDevamUygulandi = false
    private var bolumHedef = -1.0            // devam sarmanin hedefi (yansiyana dek kaydetme)
    private var bolumDevamDeneme = 0         // devam sarmasi kac kez yeniden gonderildi (en cok 3)
    private var bolumSonDevam = 0L
    private var bolumSarHedef = -1.0         // tus tekrarinda ust uste sarma icin
    private var bolumSarBekliyor = false     // gecikmeli tek sar komutu bekliyor
    private var bolumSonAdim = 0L
    private var bolumSonSar = 0L
    private var bolumSonKayit = 0L
    private val bolumSarGorevi = Runnable { bolumSarGonder() }
    private val bolumBarGizle = Runnable { bolumBar.visibility = View.GONE }

    // BACK ile listeye donerken duraklatilip gizlenen sayfa (en fazla bir tane).
    private var bekleyenOyn: SiteOynatici? = null
    private var bekleyenVideo: OzetVideo? = null
    private var bekleyenUrl = ""
    private var bekleyenDurum: SiteDurumu? = null
    private var bekleyenLigAd: String? = null
    private var bekleyenZaman = 0L
    private val bekleyenKontrol = Runnable { bekleyenGuvenlik() }
    private val bekleyenSureGorevi = Runnable {
        if (bekleyenOyn != null && BeklemeMantik.beklemeDoldu(bekleyenZaman, an())) bekleyenKapat()
    }

    // Reklam sirasinda ilk BACK uyarisi.
    private var reklamGeriMesaj = false
    private var reklamGeriIlk = 0L
    private val reklamGeriGorevi = Runnable {
        reklamGeriSifirla()
        mesajCiz()
    }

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

    private var ozetAcik = false            // ozet ekrani gorunuyor: yayin yok, ekran uyuyabilir
    private var ozetSecimIstegi = false     // panelden OK ile secildi: dogrudan secim durumu
    private var youtubeDonus = false        // YouTube'a gidildi; geri donunce ayni ozet ekrani
    private var bolumDonus = false          // bolumden ana ekrana gidildi; donunce ayni dizi listesi
    private val ozetYenileniyor = AtomicBoolean(false)
    private var sonOzetDenemesi = -SAAT

    private val yenileniyor = AtomicBoolean(false)
    private var sonYenilemeDenemesi = -SAAT

    // ---------------------------------------------------------------- yasam dongusu

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        oynaticiView = findViewById(R.id.oynatici)
        siteKap = findViewById(R.id.siteKap)
        siteKapak = findViewById(R.id.siteKapak)
        siteKapakLogo = findViewById(R.id.siteKapakLogo)
        siteKapakAd = findViewById(R.id.siteKapakAd)
        siteKapakBolum = findViewById(R.id.siteKapakBolum)
        bant = findViewById(R.id.bant)
        bantNo = findViewById(R.id.bantNo)
        bantLogo = findViewById(R.id.bantLogo)
        bantAd = findViewById(R.id.bantAd)
        bantYazi = findViewById(R.id.bantYazi)
        bolumBar = findViewById(R.id.bolumBar)
        bolumBaslik = findViewById(R.id.bolumBaslik)
        bolumKonum = findViewById(R.id.bolumKonum)
        bolumSure = findViewById(R.id.bolumSure)
        bolumCubukDolu = findViewById(R.id.bolumCubukDolu)
        bolumCubukKalan = findViewById(R.id.bolumCubukKalan)
        bolumIpuclari = findViewById(R.id.bolumIpuclari)
        logolar = LogoOnbellegi(this)
        mesaj = findViewById(R.id.mesaj)
        panel = findViewById(R.id.panel)
        panel.adapter = adaptor
        tvDepo = JsonDeposu.tv(this)
        ozetDepo = JsonDeposu.ozet(this)
        tvListe = tvDepo.yukle() ?: error("tv.json gecersiz")
        ozetVeri = ozetDepo.yukle()  // bozuk/yoksa null: TV aynen calisir, ozet girisleri gorunmez
        liste = Birlesim.yap(tvListe, ozetVeri)
        ozetEkrani = OzetEkrani(this, logolar)
        idx = SonKanal.indeks(liste, sonNo())
    }

    private fun sonNo() = getSharedPreferences("ayar", MODE_PRIVATE).getInt("no", 1)

    override fun onStart() {
        super.onStart()
        ekranda = true
        // Ozet ekranindayken YouTube'a gitmeden (ana ekran/simge/uyku) donuldu: son TV kanali.
        // Bolumden donulduyse ayni dizi listesi ve secili satir korunur.
        if (ozetAcik && !youtubeDonus && !bolumDonus) idx = SonKanal.indeks(liste, sonNo())
        youtubeDonus = false
        bolumDonus = false
        calistir()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action != Intent.ACTION_MAIN) return
        youtubeDonus = false  // simgeyle acildi (onStart'tan once ya da sonra gelebilir)
        bolumDonus = false    // simgeyle acildi: TV kanalina donulur
        if (ekranda && ozetAcik) {
            idx = SonKanal.indeks(liste, sonNo())
            oynatBaslat()
        }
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
        if (System.currentTimeMillis() - tvDepo.sonIndirme() > SAAT) yenile()
        if (System.currentTimeMillis() - ozetDepo.sonIndirme() > SAAT) ozetYenile()
        h.postDelayed(periyodikYenileme, 6 * SAAT)
    }

    override fun onStop() {
        ekranda = false
        bekleyenKapat()
        if (bolumAcik) {
            bolumKonumKaydet(zorla = true)
            bolumTemizle()
            kusak++
            ozetAcik = true          // donuste liste (ayni satir korunur)
            bolumDonus = true
        }
        h.removeCallbacksAndMessages(null)
        kusak++
        zamanAsimi = null
        siteKapat()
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
        if (bayrakAcik || ozetAcik) return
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
            if (ozetAcik) {  // ozet ekraninda yayin yok: unutulma sorusu sorulmaz
                unut.basla(an())
                h.postDelayed(this, unut.kalan(an()))
                return
            }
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
        bekleyenKapat()
        if (bolumAcik) {
            bolumKonumKaydet(zorla = true)
            bolumListeyeDon()
        }
        h.removeCallbacksAndMessages(null)
        kusak++
        zamanAsimi = null
        siteKapat()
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

    private fun kanalListede(): Kanal? = liste.kanallar.firstOrNull { it.no == oynayanNo && !it.ozetMi() }

    private fun oynatBaslat() {
        bekleyenKapat()
        reklamGeriSifirla()
        val kanal = liste.kanallar.getOrNull(idx) ?: return
        if (bolumAcik) bolumTemizle()
        kusak++
        siteKapat()
        saglik.sifirla()
        mesajGizle()
        if (kanal.ozetMi()) {
            ozetGoster(kanal)
            return
        }
        ozetAcik = false
        ozetSecimIstegi = false
        ozetEkrani.gizle()
        flagAc()
        oynayanNo = kanal.no
        getSharedPreferences("ayar", MODE_PRIVATE).edit().putInt("no", kanal.no).apply()  // yalniz gercek TV kanali
        if (!internetVar) {
            internetYok()
            return
        }
        internetBekliyor = false
        sira = UriSirasi(kanal.uris)
        kanalBaslat(kusak, kanal)
    }

    /** Kanalin sitesi varsa once site oynatici, yoksa (ya da site dustuyse) ExoPlayer linkleri. */
    private fun kanalBaslat(k: Int, kanal: Kanal?) {
        val site = kanal?.site
        if (kanal != null && site != null) {
            siteBaslat(k, kanal, site)
        } else {
            if (player == null) oynaticiyiKur()
            yukle(k)
        }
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
            val kanal = kanalListede()
            sira.bastan(kanal?.uris)
            kanalBaslat(kusak, kanal)  // mesaj, yayin gelene dek kalir (sessiz yeniden deneme); site varsa yine siteden basla
        }, bekle)
    }

    private fun internetYok() {
        bekleyenKapat()
        if (bolumAcik) {   // bolumde canli yayin gibi yeniden deneme yok: listeye don
            bolumKonumKaydet(zorla = true)
            bolumListeyeDon()
            internetVar = false
            internetBekliyor = false
            iptalZamanAsimi()
            kusak++
            durumMesaji = "İnternet bağlantısı yok"
            mesajCiz()
            h.postDelayed({ if (ozetAcik && durumMesaji == "İnternet bağlantısı yok") mesajGizle() }, 4000)
            return
        }
        internetVar = false
        internetBekliyor = true
        iptalZamanAsimi()
        kusak++
        val k = kusak
        siteKapat()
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

    // ---------------------------------------------------------------- site oynatici (WebView)

    /** Siteyi acar; ExoPlayer birakilir (kodek tutmasin), kapak sayfa oynayana dek gorunur. */
    private fun siteBaslat(k: Int, kanal: Kanal, url: String) {
        siteAc(k, kanal.ad, kanal.logo, url, null)
    }

    /** Bolum: ayni site oynaticisi, kapakta dizi adi + bolum basligi. */
    private fun bolumBaslat(k: Int, lig: OzetLig, v: OzetVideo) {
        siteAc(k, lig.ad, lig.logo, v.site ?: return, v)
    }

    private fun siteAc(k: Int, ad: String, logo: String?, url: String, bolum: OzetVideo?) {
        bekleyenKapat()
        siteKapat()
        iptalZamanAsimi()
        oynaticiView.player = null
        player?.release()
        player = null
        siteUrl = url
        siteKapakAd.text = ad
        siteKapakBolum.text = bolum?.baslik.orEmpty()
        siteKapakBolum.visibility = if (bolum == null) View.GONE else View.VISIBLE
        val b = logolar.al(logo)
        siteKapakLogo.setImageBitmap(b)
        siteKapakLogo.visibility = if (b != null) View.VISIBLE else View.GONE
        siteKap.visibility = View.VISIBLE
        siteKapak.visibility = View.VISIBLE
        siteTazeleme.basla(an())
        if (!siteWebViewKur(k)) return
        siteSaglik.sifirla(an())
        siteYokla(k)
    }

    /** Yeni bir SiteOynatici kurar; siteYokla zincirini baslatmaz. Basarisizsa yedege/hataya gecer. */
    private fun siteWebViewKur(k: Int): Boolean {
        val ref = arrayOfNulls<SiteOynatici>(1)
        val o = try {
            SiteOynatici(this, siteKap, object : SiteOynatici.Dinleyici {
                override fun surecGitti() {
                    // Eski ornegin gecikmis cagrisi yeni WebView'i etkilemez.
                    h.post {
                        val ben = ref[0] ?: return@post
                        when {
                            siteOyn === ben -> siteYedege(kusak)   // aktif: guncel kusak
                            bekleyenOyn === ben -> bekleyenKapat()  // beklemede: sessizce kapat
                            else -> {}
                        }
                    }
                }
            })
        } catch (e: Throwable) {
            SiteOynatici.gunluk("WebView olusturulamadi: " + e.javaClass.simpleName)
            null
        }
        if (o == null) {
            siteYedege(k)
            return false
        }
        ref[0] = o
        siteOyn = o
        siteEtiket = ""
        siteSonDurum = null
        siteOynadi = false
        siteCerezYazildi = false
        siteTikYazildi = false
        siteSonCevap = an()
        siteKap.visibility = View.VISIBLE
        siteKapak.visibility = View.VISIBLE
        o.ac(siteUrl)
        return true
    }

    /** Ayni kusak altinda yeni WebView; mevcut siteYokla zinciri devam eder. Saglik saati sifirlanmaz. */
    private fun siteYenidenAc(k: Int) {
        if (k != kusak) return
        SiteOynatici.gunluk("yeni WebView aciliyor")
        siteOyn?.kapat()
        siteOyn = null
        siteTazeleme.yeniYukleme(an())
        siteWebViewKur(k)
    }

    /** WebView ve kapagi tamamen kaldirir. Birden fazla cagrilabilir. */
    private fun siteKapat() {
        siteOyn?.kapat()
        siteOyn = null
        siteKap.visibility = View.GONE
        siteKapak.visibility = View.GONE
    }

    /** Site oynamadi / coktu: ExoPlayer linklerine gec. Hepsi de olmazsa Saglik beklemesi, sonra yine site. */
    private fun siteYedege(k: Int) {
        if (bolumAcik) {   // bolumde ExoPlayer yedegi yok: listeye don
            bolumHata(k)
            return
        }
        SiteOynatici.gunluk("yedege geciliyor (ExoPlayer)")
        siteKapat()
        saglik.kesildi(an())
        kusak++
        val yeni = kusak
        sira = UriSirasi(kanalListede()?.uris ?: sira.uris)
        if (player == null) oynaticiyiKur()
        yukle(yeni)
    }

    /** Kapak gorunurken 1.5 sn, oynarken 5 sn'de bir; her tur sonrakini kendi kurar (zincir kopmaz). */
    private fun siteYokla(k: Int) {
        h.postDelayed({
            if (k != kusak) return@postDelayed
            val o = siteOyn ?: return@postDelayed
            if (!aktifAgVar()) {
                internetYok()
                return@postDelayed
            }
            siteYokla(k)
            if (siteTazeleme.karar(an())) {
                siteYenidenAc(k)   // hic durum gelmedi: WebView'i degistir
                return@postDelayed
            }
            if (an() - siteSonCevap > 15_000L) siteDurumu(k, o, null)  // WebView yanit vermiyor: oynamiyor say
            o.durumSor { d ->
                if (k == kusak && siteOyn === o) {
                    siteSonCevap = an()
                    siteDurumu(k, o, d)
                }
            }
        }, if (bolumAcik || siteKapak.visibility == View.VISIBLE) 1500L else 5000L)
    }

    private fun siteDurumu(k: Int, o: SiteOynatici, d: SiteDurumu?) {
        if (d != null) siteTazeleme.durumGeldi()
        val simdi = an()
        if (d != null && d.oynuyor) siteOynadi = true
        val etiket = when {
            d == null -> "betik bekleniyor"
            d.oynuyor && d.reklam -> "reklam oynuyor"
            d.oynuyor -> "icerik oynuyor"
            siteOynadi -> "takildi"
            else -> "oynamiyor"
        }
        if (etiket != siteEtiket) {
            siteEtiket = etiket
            SiteOynatici.gunluk(etiket)
        }
        if (d != null) {
            if (d.cerezReddedildi && !siteCerezYazildi) {
                siteCerezYazildi = true
                SiteOynatici.gunluk("cerez reddedildi")
            }
            if (d.oynatTiklandi && !siteTikYazildi) {
                siteTikYazildi = true
                SiteOynatici.gunluk("oynat tiklandi")
            }
            siteSonDurum = d
            if (reklamGeriMesaj && d.oynuyor && !d.reklam) {
                reklamGeriSifirla()   // icerik basladi: reklam uyarisi kalksin
                mesajCiz()
            }
            if (d.oynuyor && d.tam) {  // kapak ancak oynatici tam ekranda gercekten oynarken kalkar
                siteKapak.visibility = View.GONE
                saglik.yayinGeldi(simdi)
                if (!(bolumAcik && bolumDuraklat)) flagAc()
                if (!internetBekliyor) mesajGizle()
            }
            if (bolumAcik) {
                bolumDurumGuncelle(d)
                if (!bolumAcik) return   // bolum bitti: listeye donuldu
            }
        }
        val karar = if (bolumAcik && bolumDuraklat) {
            siteSaglik.mola(simdi)   // kullanici duraklatti: saglik zaman asimi saymaz
            SiteSagligi.Karar.BEKLE
        } else {
            siteSaglik.olcum(simdi, d?.oynuyor == true, d?.t ?: 0.0)
        }
        when (karar) {
            SiteSagligi.Karar.BEKLE -> {}
            SiteSagligi.Karar.YENIDEN_YUKLE -> {
                SiteOynatici.gunluk("zaman asimi, yeniden yukleniyor; son durum: $siteSonDurum")
                siteKapak.visibility = View.VISIBLE
                siteEtiket = ""
                siteOynadi = false
                siteCerezYazildi = false
                siteTikYazildi = false
                if (bolumAcik) {
                    // Konum kaydet (d null/0 olsa bile kayitli deger korunur), sonra ondan devam et.
                    bolumKonumKaydet(zorla = true)
                    val id = bolumVideo?.id
                    val kayit = if (id == null) 0 else diziPrefs().getInt(KONUM + id, 0)
                    bolumBekleyenDevam = if (kayit > BolumMantik.EN_AZ_KONUM) kayit else 0
                    bolumDevamUygulandi = false
                    bolumHedef = -1.0
                    bolumDevamDeneme = 0
                    bolumSarHedef = -1.0
                    bolumSarBekliyor = false
                    h.removeCallbacks(bolumSarGorevi)
                    bolumSonDurum = null
                }
                siteYenidenAc(k)
            }
            SiteSagligi.Karar.YEDEGE_GEC -> {
                SiteOynatici.gunluk("zaman asimi, son durum: $siteSonDurum")
                siteYedege(k)
            }
        }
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
                    if (internetBekliyor && ekranda && !ozetAcik && unut.durum != Unutulma.Durum.DURDU) {
                        internetBekliyor = false
                        oynatBaslat()
                    }
                }
            }

            override fun onLost(network: Network) {
                h.post {
                    val varMi = aktifAgVar()
                    if (!varMi) bekleyenKapat()
                    if (!varMi && ekranda && !ozetAcik && unut.durum != Unutulma.Durum.DURDU) internetYok()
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
                tvDepo.indir()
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
        tvListe = yeni
        yenidenBirlestir()
    }

    private fun ozetUygula(yeni: OzetVeri) {
        ozetVeri = yeni
        yenidenBirlestir()
    }

    /** TV listesi ya da ozet verisi degisti: secili giris kimligiyle (TV: no, ozet: ad) yeniden bulunur. */
    private fun yenidenBirlestir() {
        val eski = liste.kanallar.getOrNull(idx)
        liste = Birlesim.yap(tvListe, ozetVeri)
        val i = when {
            eski == null -> -1
            eski.ozetMi() -> liste.kanallar.indexOfFirst { it.ozetMi() && it.ad == eski.ad }
            else -> liste.kanallar.indexOfFirst { !it.ozetMi() && it.no == eski.no }
        }
        idx = if (i >= 0) i else idx.coerceIn(0, liste.kanallar.size - 1)
        panelIdx = panelIdx.coerceIn(0, liste.kanallar.size - 1)
        adaptor.notifyDataSetChanged()
        if (ozetAcik) {
            val k = liste.kanallar.getOrNull(idx)
            val lig = if (k != null && k.ozetMi()) ozetVeri?.gorunen()?.getOrNull(k.ozet) else null
            if (lig != null) ozetEkrani.goster(lig, true, false) else if (ekranda) oynatBaslat()
        }
    }

    private fun ozetYenile() {
        if (an() - sonOzetDenemesi < 5 * 60_000L) return
        if (!ozetYenileniyor.compareAndSet(false, true)) return
        sonOzetDenemesi = an()
        Thread {
            val yeni = try {
                ozetDepo.indir()
            } catch (e: Exception) {
                null
            } finally {
                ozetYenileniyor.set(false)
            }
            if (yeni != null) h.post { ozetUygula(yeni) }
        }.start()
    }

    // ---------------------------------------------------------------- mac ozeti ekrani

    /** Ozet girisine gelindi: yayin ve butun yayin zamanlayicilari durur (kusak artti), ekran uyuyabilir. */
    private fun ozetGoster(kanal: Kanal) {
        val lig = ozetVeri?.gorunen()?.getOrNull(kanal.ozet)
        if (lig == null) {  // veri kayboldu: son TV kanalina don
            idx = SonKanal.indeks(liste, sonNo())
            oynatBaslat()
            return
        }
        if (bekleyenOyn != null && bekleyenLigAd != lig.ad) bekleyenKapat()
        val koru = ozetAcik && ozetEkrani.lig?.ad == lig.ad
        ozetAcik = true
        iptalZamanAsimi()
        internetBekliyor = false
        siteKapat()
        player?.stop()
        player?.clearMediaItems()
        flagKaldir()
        ozetEkrani.goster(lig, koru, ozetSecimIstegi)
        ozetSecimIstegi = false
        if (System.currentTimeMillis() - ozetDepo.sonIndirme() > 30 * 60_000L) ozetYenile()
    }

    private fun ozetSecimde() = ozetAcik && ozetEkrani.gezgin.secimde

    private fun ozetGez(yon: Int) {
        if (yon < 0) ozetEkrani.gezgin.yukari() else ozetEkrani.gezgin.asagi()
        ozetEkrani.ciz()
    }

    private fun ozetSecimeGec() {
        ozetEkrani.gezgin.secimde = true
        ozetEkrani.ciz()
    }

    private fun ozetOnizlemeyeDon() {
        ozetEkrani.gezgin.secimde = false
        ozetEkrani.ciz()
    }

    /** Secilen video: sitesi varsa bolum modu (site oynatici), yoksa YouTube. */
    private fun videoAc() {
        val v = ozetEkrani.seciliVideo() ?: return
        if (v.site != null) bolumAc(v) else youtubeAc()
    }

    // ---------------------------------------------------------------- dizi bolumu

    private fun diziPrefs() = getSharedPreferences("dizi", MODE_PRIVATE)

    private fun bolumAc(v: OzetVideo) {
        val lig = ozetEkrani.lig ?: return
        if (bekleyenOyn != null && bekleyenVideo?.id == v.id && bekleyenLigAd == lig.ad) {
            bolumBekleyendenAl(v)
            return
        }
        if (bekleyenOyn != null) bekleyenKapat()
        if (!internetVar) {
            durumMesaji = "İnternet bağlantısı yok"
            mesajCiz()
            h.postDelayed({ if (ozetAcik && durumMesaji == "İnternet bağlantısı yok") mesajGizle() }, 4000)
            return
        }
        reklamGeriSifirla()
        bolumAcik = true
        bolumLig = lig
        bolumVideo = v
        bolumDuraklat = false
        bolumSonDurum = null
        bolumHedef = -1.0
        bolumDevamDeneme = 0
        bolumSonDevam = 0L
        bolumSarHedef = -1.0
        bolumSarBekliyor = false
        bolumSonAdim = 0L
        bolumDevamUygulandi = false
        bolumBekleyenDevam = diziPrefs().getInt(KONUM + v.id, 0)
        if (bolumBekleyenDevam <= BolumMantik.EN_AZ_KONUM) bolumBekleyenDevam = 0
        bolumSonKayit = an()
        internetBekliyor = false
        ozetAcik = false
        ozetSecimIstegi = false
        youtubeDonus = false
        ozetEkrani.gizle(tut = true)   // liste gorunmez, secili satir korunur
        mesajGizle()
        iptalZamanAsimi()
        bant.visibility = View.GONE
        h.removeCallbacks(bantGizle)
        bolumBar.visibility = View.GONE
        h.removeCallbacks(bolumBarGizle)
        h.removeCallbacks(bolumSarGorevi)
        flagAc()
        val k = ++kusak
        bolumBaslat(k, lig, v)
        SiteOynatici.gunluk("bolum aciliyor " + v.id)
    }

    /** Bolum modunu kapatir; site/WebView ve gecikmis isler kalir. */
    private fun bolumTemizle() {
        siteKapat()
        bolumDurumSifirla()
    }

    /** Bolum durumunu sifirlar; siteOyn'e dokunmaz (beklemede tutma icin). */
    private fun bolumDurumSifirla() {
        h.removeCallbacks(bantGizle)
        h.removeCallbacks(bolumSarGorevi)
        h.removeCallbacks(bolumBarGizle)
        reklamGeriSifirla()
        bant.visibility = View.GONE
        bolumBar.visibility = View.GONE
        bolumAcik = false
        bolumDuraklat = false
        bolumSonDurum = null
        bolumVideo = null
        bolumLig = null
        bolumBekleyenDevam = 0
        bolumDevamUygulandi = false
        bolumHedef = -1.0
        bolumDevamDeneme = 0
        bolumSarHedef = -1.0
        bolumSarBekliyor = false
        bolumSonAdim = 0L
    }

    private fun reklamGeriSifirla() {
        reklamGeriMesaj = false
        reklamGeriIlk = 0L
        h.removeCallbacks(reklamGeriGorevi)
    }

    /** Beklemedeki WebView'i (ve zamanlayicilarini) kapatir. Birden fazla cagrilabilir. */
    private fun bekleyenKapat() {
        h.removeCallbacks(bekleyenKontrol)
        h.removeCallbacks(bekleyenSureGorevi)
        bekleyenOyn?.kapat()
        bekleyenOyn = null
        bekleyenVideo = null
        bekleyenUrl = ""
        bekleyenDurum = null
        bekleyenLigAd = null
        bekleyenZaman = 0L
    }

    /** 2 sn sonra tek kontrol: hala oynuyorsa ya da yanit yoksa beklemedekini kapat. */
    private fun bekleyenGuvenlik() {
        val o = bekleyenOyn ?: return
        o.durumSor { d ->
            if (bekleyenOyn === o) {
                if (d == null || d.oynuyor || d.reklam) bekleyenKapat() else bekleyenDurum = d
            }
        }
    }

    /** BACK: icerik oynuyorsa sayfayi kapatmadan duraklat/gizle ve beklemede tut. */
    private fun bolumBeklet() {
        val o = siteOyn
        val v = bolumVideo
        val lig = bolumLig
        if (o == null || v == null || lig == null) {
            bolumKonumKaydet(zorla = true)
            bolumListeyeDon()
            return
        }
        bolumKonumKaydet(zorla = true)
        if (!bolumDuraklat) o.komut("duraklat")
        val son = bolumSonDurum
        bekleyenKapat()
        siteOyn = null
        bekleyenOyn = o
        bekleyenVideo = v
        bekleyenUrl = siteUrl
        bekleyenDurum = son
        bekleyenLigAd = lig.ad
        bekleyenZaman = an()
        siteKap.visibility = View.GONE
        siteKapak.visibility = View.GONE
        kusak++
        bolumDurumSifirla()
        ozetAcik = true
        val guncel = ozetVeri?.gorunen()?.firstOrNull { it.ad == lig.ad } ?: lig
        ozetEkrani.goster(guncel, koru = true, secimde = true)
        if (!ozetEkrani.gezgin.secimde) {
            ozetEkrani.gezgin.secimde = true
            ozetEkrani.ciz()
        }
        flagKaldir()
        mesajGizle()
        h.removeCallbacks(bekleyenKontrol)
        h.removeCallbacks(bekleyenSureGorevi)
        h.postDelayed(bekleyenKontrol, 2_000L)
        h.postDelayed(bekleyenSureGorevi, BeklemeMantik.BEKLEME_MS)
    }

    /** Ayni bolum tekrar secildi: beklemedeki sayfayi oldugu gibi devam ettir. */
    private fun bolumBekleyendenAl(v: OzetVideo) {
        val o = bekleyenOyn ?: return
        val lig = ozetEkrani.lig ?: return
        h.removeCallbacks(bekleyenKontrol)
        h.removeCallbacks(bekleyenSureGorevi)
        siteOyn = o
        siteUrl = bekleyenUrl
        val son = bekleyenDurum
        bekleyenOyn = null
        bekleyenVideo = null
        bekleyenUrl = ""
        bekleyenDurum = null
        bekleyenLigAd = null
        bekleyenZaman = 0L
        bolumAcik = true
        bolumLig = lig
        bolumVideo = v
        bolumDuraklat = false
        bolumSonDurum = son
        bolumBekleyenDevam = 0
        bolumDevamUygulandi = true
        bolumHedef = -1.0
        bolumDevamDeneme = 0
        bolumSarHedef = -1.0
        bolumSarBekliyor = false
        bolumSonAdim = 0L
        bolumSonKayit = an()
        reklamGeriSifirla()
        internetBekliyor = false
        ozetAcik = false
        ozetSecimIstegi = false
        youtubeDonus = false
        ozetEkrani.gizle(tut = true)
        mesajGizle()
        iptalZamanAsimi()
        h.removeCallbacks(bantGizle)
        h.removeCallbacks(bolumSarGorevi)
        h.removeCallbacks(bolumBarGizle)
        bant.visibility = View.GONE
        bolumBar.visibility = View.GONE
        siteKap.visibility = View.VISIBLE
        siteKapak.visibility = View.GONE
        siteEtiket = ""
        siteSonDurum = null
        siteOynadi = false
        siteSonCevap = an()
        siteSaglik.sifirla(an())
        siteTazeleme.basla(an())
        siteTazeleme.durumGeldi()
        flagAc()
        o.komut("oynat")
        val k = ++kusak
        siteYokla(k)
    }

    /** Listeye ayni satir secili olarak doner. */
    private fun bolumListeyeDon() {
        bekleyenKapat()
        val lig = bolumLig
        bolumTemizle()
        kusak++
        flagKaldir()
        if (lig == null) return
        ozetAcik = true
        val guncel = ozetVeri?.gorunen()?.firstOrNull { it.ad == lig.ad } ?: lig
        ozetEkrani.goster(guncel, koru = true, secimde = true)
        if (!ozetEkrani.gezgin.secimde) {
            ozetEkrani.gezgin.secimde = true
            ozetEkrani.ciz()
        }
        mesajGizle()
    }

    /** SiteSagligi vazgecti / isleme sureci oldu / WebView kurulamadi: bu bolumde yedek yok. */
    private fun bolumHata(k: Int) {
        if (k != kusak || !bolumAcik) return
        SiteOynatici.gunluk("bolum acilamadi")
        bolumKonumKaydet(zorla = true)
        bolumListeyeDon()
        durumMesaji = "Bu bölüm şu an açılmıyor."
        mesajCiz()
        h.postDelayed({ if (ozetAcik && durumMesaji == "Bu bölüm şu an açılmıyor.") mesajGizle() }, 4000)
    }

    private fun bolumBitis() {
        val v = bolumVideo ?: return
        bolumKonumSil(v.id)
        bolumListeyeDon()
        mesajGizle()
    }

    /** Icerik BACK: normalde beklemede tut; reklamda ilk BACK uyarir, ikincisi kapatir. */
    private fun bolumGeri() {
        if (siteKapak.visibility == View.VISIBLE) {   // kapak: eskisi gibi hemen cik
            reklamGeriSifirla()
            bolumKonumKaydet(zorla = true)
            bolumListeyeDon()
            return
        }
        if (bolumSonDurum?.reklam == true) {
            val simdi = an()
            if (reklamGeriMesaj && BeklemeMantik.ikinciGeriGecerli(reklamGeriIlk, simdi)) {
                reklamGeriSifirla()
                bolumKonumKaydet(zorla = true)
                bolumListeyeDon()
            } else {
                reklamGeriIlk = simdi
                reklamGeriMesaj = true
                mesajCiz()
                h.removeCallbacks(reklamGeriGorevi)
                h.postDelayed(reklamGeriGorevi, BeklemeMantik.REKLAM_GERI_MS)
            }
            return
        }
        reklamGeriSifirla()
        if (bolumHazir()) {
            bolumBeklet()
        } else {
            bolumKonumKaydet(zorla = true)
            bolumListeyeDon()
        }
    }

    private fun bolumTusu(kod: Int, e: KeyEvent) {
        when (kod) {
            KeyEvent.KEYCODE_BACK -> if (e.repeatCount == 0) bolumGeri()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (e.repeatCount == 0) {
                if (bolumDuraklat) {
                    bolumDevamEt()   // devam her zaman serbest
                } else if (bolumHazir() && bolumSonDurum?.reklam != true) {
                    bolumDuraklatYap()
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND ->
                if (bolumHazir() && bolumSonDurum?.reklam != true) bolumSarAdim(-1, e.repeatCount > 0)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                if (bolumHazir() && bolumSonDurum?.reklam != true) bolumSarAdim(1, e.repeatCount > 0)
            else -> {}   // yukari/asagi, kanal, rakam: yok say
        }
    }

    /** Kapak kalkmadan ve sure bilinmeden duraklatma/sarma yok (OK akista baslatsin). */
    private fun bolumHazir(): Boolean =
        siteKapak.visibility != View.VISIBLE && (bolumSonDurum?.sure ?: 0.0) > 0.0

    private fun gorunenKonum(d: SiteDurumu): Double = when {
        bolumSarHedef >= 0 -> bolumSarHedef
        bolumHedef >= 0 -> bolumHedef
        else -> d.konum
    }

    private fun bolumDuraklatYap() {
        val d = bolumSonDurum ?: return
        bolumDuraklat = true
        siteOyn?.komut("duraklat")
        flagKaldir()
        bolumBarGoster(gorunenKonum(d), d.sure, true, true)
    }

    private fun bolumDevamEt() {
        bolumDuraklat = false
        siteOyn?.komut("oynat")
        flagAc()
        bolumBar.visibility = View.GONE
        h.removeCallbacks(bolumBarGizle)
    }

    /** Bir sarma adimi: tekrar hizini sinirla, hedefi/konum yazisini hemen guncelle. */
    private fun bolumSarAdim(yon: Int, tekrar: Boolean) {
        val d = bolumSonDurum ?: return
        if (!bolumHazir() || d.reklam) return
        val simdi = an()
        if (!BolumMantik.adimKabul(simdi, bolumSonAdim, tekrar)) return
        bolumSonAdim = simdi
        bolumHedef = -1.0          // kullanici sarmasi devam hedefini iptal eder
        bolumBekleyenDevam = 0
        bolumDevamDeneme = 0
        val temel = if (bolumSarHedef >= 0) bolumSarHedef else d.konum
        val hedef = BolumMantik.sarKonum(temel, yon * BolumMantik.ADIM_SN, d.sure)
        bolumSarHedef = hedef
        bolumSarBekliyor = true
        h.removeCallbacks(bolumSarGorevi)
        h.postDelayed(bolumSarGorevi, BolumMantik.SAR_GECIKME_MS)
        bolumBarGoster(hedef, d.sure, bolumDuraklat, bolumDuraklat)
    }

    /** Son adimdan 400 ms sonra tek bir sar komutu. */
    private fun bolumSarGonder() {
        bolumSarBekliyor = false
        if (!bolumAcik) return
        val d = bolumSonDurum ?: return
        if (d.reklam) return
        val hedef = bolumSarHedef
        if (hedef < 0) return
        bolumSonSar = an()
        siteOyn?.komut("sar", hedef)
    }

    /** Bolum karti: baslik, konum / sure, ilerleme cubugu ve duraklama ipuclari. */
    private fun bolumBarGoster(konum: Double, sure: Double, duraklat: Boolean, kalici: Boolean) {
        bolumBaslik.text = if (duraklat) "Durduruldu" else bolumVideo?.baslik.orEmpty()
        bolumKonum.text = BolumMantik.sureYazi(konum.toInt())
        if (sure > 0.0) {
            bolumSure.text = " / " + BolumMantik.sureYazi(sure.toInt())
            bolumSure.visibility = View.VISIBLE
            val oran = (konum / sure).coerceIn(0.0, 1.0).toFloat()
            (bolumCubukDolu.layoutParams as LinearLayout.LayoutParams).let {
                it.weight = oran
                bolumCubukDolu.layoutParams = it
            }
            (bolumCubukKalan.layoutParams as LinearLayout.LayoutParams).let {
                it.weight = 1f - oran
                bolumCubukKalan.layoutParams = it
            }
        } else {
            bolumSure.text = ""
            bolumSure.visibility = View.GONE
            (bolumCubukDolu.layoutParams as LinearLayout.LayoutParams).let {
                it.weight = 0f
                bolumCubukDolu.layoutParams = it
            }
            (bolumCubukKalan.layoutParams as LinearLayout.LayoutParams).let {
                it.weight = 1f
                bolumCubukKalan.layoutParams = it
            }
        }
        if (duraklat) {
            val sp = SpannableString("OK devam    ◀︎ ▶︎ geri / ileri sar    GERİ bölüm listesi")
            vurgula(sp, "OK")
            vurgula(sp, "◀︎ ▶︎")
            vurgula(sp, "GERİ")
            bolumIpuclari.text = sp
            bolumIpuclari.visibility = View.VISIBLE
        } else {
            bolumIpuclari.visibility = View.GONE
        }
        bolumBar.visibility = View.VISIBLE
        h.removeCallbacks(bolumBarGizle)
        if (!kalici) h.postDelayed(bolumBarGizle, 3000)
    }

    private fun vurgula(sp: SpannableString, kelime: String) {
        var i = sp.indexOf(kelime)
        while (i >= 0) {
            sp.setSpan(ForegroundColorSpan(getColor(R.color.vurgu)), i, i + kelime.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(StyleSpan(Typeface.BOLD), i, i + kelime.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = sp.indexOf(kelime, i + kelime.length)
        }
    }

    /** Her ~15 sn (ve cikista) icerik konumu; devam sarmasi yansimadan kucuk konum yazilmaz. */
    private fun bolumKonumKaydet(zorla: Boolean = false) {
        if (!bolumAcik) return
        val v = bolumVideo ?: return
        val d = bolumSonDurum ?: return
        if (d.reklam) return
        val konum = BolumMantik.kayitKonumu(
            d.konum, bolumSarHedef, bolumHedef, bolumBekleyenDevam, bolumDevamUygulandi,
        ) ?: return
        val sn = konum.toInt()
        if (sn <= 0) return
        if (!zorla && an() - bolumSonKayit < 15_000L) return
        bolumSonKayit = an()
        val p = diziPrefs()
        val eski = p.getString(SIRA, "").orEmpty().split(',').filter { it.isNotEmpty() }
        val yeni = BolumMantik.sira(eski, v.id)
        val e = p.edit().putInt(KONUM + v.id, sn).putString(SIRA, yeni.joinToString(","))
        if (d.sure > 0.0) e.putInt(SURE + v.id, d.sure.toInt())
        for (x in BolumMantik.dusenler(eski, yeni)) e.remove(KONUM + x).remove(SURE + x)
        e.apply()
    }

    private fun bolumKonumSil(id: String) {
        val p = diziPrefs()
        val eski = p.getString(SIRA, "").orEmpty().split(',').filter { it.isNotEmpty() }
        val yeni = eski.filter { it != id }
        p.edit().remove(KONUM + id).remove(SURE + id).putString(SIRA, yeni.joinToString(",")).apply()
    }

    /** Site durumu geldi: kaldigi yer, konum yazisi, duzenli kayit, bitis. */
    private fun bolumDurumGuncelle(d: SiteDurumu) {
        if (!bolumAcik) return
        bolumSonDurum = d
        if (d.reklam) {
            if (bolumDuraklat) {   // sayfa reklam sirasinda duraklatmayi reddetti
                bolumDuraklat = false
                bolumBar.visibility = View.GONE
                h.removeCallbacks(bolumBarGizle)
                flagAc()
            }
            return
        }
        if (d.bitti) {
            bolumBitis()
            return
        }
        // Bekleyen sar komutu varken hedef 2 sn kuraliyla silinmez.
        if (bolumSarHedef >= 0 && !bolumSarBekliyor &&
            (Math.abs(d.konum - bolumSarHedef) < 2.5 || an() - bolumSonSar > 2000)
        ) {
            bolumSarHedef = -1.0
        }
        if (bolumBekleyenDevam > 0 && !bolumDevamUygulandi && d.sure > 0.0 && d.oynuyor) {
            val hedef = BolumMantik.devamKonumu(bolumBekleyenDevam, d.sure)
            bolumDevamUygulandi = true
            if (hedef != null) {
                bolumHedef = hedef.toDouble()
                bolumDevamDeneme = 0
                bolumSonDevam = an()
                siteOyn?.komut("sar", bolumHedef)
                bolumBarGoster(bolumHedef, d.sure, false, false)
            } else {
                bolumBekleyenDevam = 0
            }
        }
        // Devam sarmasi reklam/takilma yuzunden kaybolduysa en cok 3 kez daha gonder.
        if (bolumHedef >= 0 && !bolumDuraklat && d.oynuyor && d.konum < bolumHedef - 5.0 &&
            an() - bolumSonDevam >= BolumMantik.DEVAM_TEKRAR_MS
        ) {
            if (bolumDevamDeneme < BolumMantik.DEVAM_EN_COK) {
                bolumDevamDeneme++
                bolumSonDevam = an()
                siteOyn?.komut("sar", bolumHedef)
            } else {
                bolumHedef = -1.0
            }
        }
        if (bolumHedef >= 0 && d.konum >= bolumHedef - 5.0) bolumHedef = -1.0
        if (bolumDuraklat) {
            bolumBarGoster(gorunenKonum(d), d.sure, true, true)
        } else if (d.oynuyor) {
            bolumKonumKaydet(zorla = false)
        }
    }

    /** Video yalnizca resmi YouTube uygulamasinda acilir; gomulu oynatici/WebView yok. */
    private fun youtubeAc() {
        bekleyenKapat()
        val v = ozetEkrani.seciliVideo() ?: return
        val adres = Uri.parse("https://www.youtube.com/watch?v=" + v.id)
        youtubeDonus = true
        try {
            startActivity(Intent(Intent.ACTION_VIEW, adres).setPackage("com.google.android.youtube.tv"))
            return
        } catch (e: ActivityNotFoundException) {
            // paketsiz dene
        } catch (e: Exception) {
            youtubeDonus = false
            youtubeYok()
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, adres))
        } catch (e: Exception) {
            youtubeDonus = false
            youtubeYok()
        }
    }

    private fun youtubeYok() {
        durumMesaji = "YouTube uygulaması bulunamadı"
        mesajCiz()
        h.postDelayed({ if (ozetAcik) mesajGizle() }, 4000)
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
            if (!(bolumAcik && bolumDuraklat)) flagAc()   // duraklatilmis bolumde ekran uyuyabilir
        }
        if (bolumAcik && !sesMi) {
            // Bolumde yukari/asagi, kanal ve rakam tuslari is yapmaz; ses tuslari sisteme gider.
            if (e.action == KeyEvent.ACTION_DOWN) bolumTusu(kod, e)
            return true
        }
        val rakamMi = rakamDegeri(kod) != null
        val yonetilen = rakamMi || kod in YONETILEN
        if (!yonetilen) return super.dispatchKeyEvent(e)  // ses tuslari vb. sisteme
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (panelAcik) {
            panelTusu(kod, e)
        } else {
            when {
                e.repeatCount > 0 && !(ozetSecimde() && (kod == KeyEvent.KEYCODE_DPAD_UP || kod == KeyEvent.KEYCODE_DPAD_DOWN)) -> {}  // basili tutma: yok say
                kod == KeyEvent.KEYCODE_BACK -> if (ozetSecimde()) ozetOnizlemeyeDon() else geri()
                ozetSecimde() && kod == KeyEvent.KEYCODE_DPAD_UP -> ozetGez(-1)
                ozetSecimde() && kod == KeyEvent.KEYCODE_DPAD_DOWN -> ozetGez(1)
                kod == KeyEvent.KEYCODE_DPAD_UP || kod == KeyEvent.KEYCODE_CHANNEL_UP -> kanalGit(dairesel(idx, liste.kanallar.size, 1))
                kod == KeyEvent.KEYCODE_DPAD_DOWN || kod == KeyEvent.KEYCODE_CHANNEL_DOWN -> kanalGit(dairesel(idx, liste.kanallar.size, -1))
                rakamMi -> rakamGir(rakamDegeri(kod)!!)
                ozetSecimde() -> videoAc()
                ozetAcik -> ozetSecimeGec()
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
        bekleyenKapat()
        reklamGeriSifirla()
        idx = yeniIdx
        kusak++  // eski kanalin gecikmis olaylari/zamanlayicilari gecersiz
        iptalZamanAsimi()
        siteKapat()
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
                    if (liste.kanallar[panelIdx].ozetMi()) {
                        if (ozetAcik && panelIdx == idx) {
                            ozetSecimeGec()
                        } else {
                            ozetSecimIstegi = true  // panelden secilince dogrudan secim durumu
                            kanalGit(panelIdx)
                        }
                    } else if (panelIdx != idx || internetBekliyor || ozetAcik) {
                        kanalGit(panelIdx)
                    }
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

    private inner class Satir(val dis: LinearLayout, val baslik: TextView, val kok: LinearLayout) {
        var poz = -1
        val no = TextView(this@MainActivity)
        val logo = ImageView(this@MainActivity)
        val ad = TextView(this@MainActivity)

        init {
            dis.orientation = LinearLayout.VERTICAL
            baslik.textSize = 20f
            baslik.setTextColor(getColor(R.color.vurgu))
            baslik.setTypeface(null, Typeface.BOLD)
            baslik.setPadding(dp(32), dp(10), dp(16), dp(6))
            baslik.visibility = View.GONE
            dis.addView(baslik, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            kok.orientation = LinearLayout.HORIZONTAL
            kok.gravity = Gravity.CENTER_VERTICAL
            kok.setPadding(dp(16), 0, dp(16), 0)
            no.textSize = 30f
            no.setTypeface(null, Typeface.BOLD)
            no.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            logo.scaleType = ImageView.ScaleType.FIT_CENTER
            ad.textSize = 30f
            ad.setSingleLine(true)
            ad.ellipsize = TextUtils.TruncateAt.END
            kok.addView(no, LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT))
            kok.addView(logo, LinearLayout.LayoutParams(dp(84), dp(54)).apply { leftMargin = dp(12) })
            kok.addView(ad, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) })
            dis.addView(kok, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(SATIR_DP)).apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
            })
            dis.tag = this
        }

        fun renkle() {
            val secili = poz == panelIdx
            if (secili) kok.setBackgroundResource(R.drawable.bg_satir_secili) else kok.background = null
            no.setTextColor(getColor(if (secili) R.color.vurgu_yazi else R.color.yazi_ikincil))
            ad.setTextColor(getColor(if (secili) R.color.vurgu_yazi else R.color.yazi))
            ad.setTypeface(null, if (secili) Typeface.BOLD else Typeface.NORMAL)
            no.setTypeface(null, Typeface.BOLD)
        }
    }

    /** Ozet ligi dizi mi? (once gorunen() sirasina bakilir) */
    private fun ligDizi(k: Kanal): Boolean =
        k.ozetMi() && ozetVeri?.gorunen()?.getOrNull(k.ozet)?.dizi == true

    private fun ilkGiris(dizi: Boolean): Int =
        liste.kanallar.indexOfFirst { it.ozetMi() && ligDizi(it) == dizi }

    private fun panelBasligi(p: Int): String? {
        val k = liste.kanallar.getOrNull(p) ?: return null
        if (!k.ozetMi()) return null
        return when (p) {
            ilkGiris(false) -> "MAÇ ÖZETLERİ"
            ilkGiris(true) -> "DİZİLER"
            else -> null
        }
    }

    private inner class Adaptor : BaseAdapter() {
        override fun getCount() = kanalSayisi()
        override fun getItem(p: Int) = liste.kanallar[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, v: View?, parent: ViewGroup?): View {
            val s = (v?.tag as? Satir) ?: Satir(
                LinearLayout(this@MainActivity),
                TextView(this@MainActivity),
                LinearLayout(this@MainActivity),
            )
            val k = getItem(p)
            s.poz = p
            val bas = panelBasligi(p)
            s.baslik.text = bas.orEmpty()
            s.baslik.visibility = if (bas == null) View.GONE else View.VISIBLE
            s.no.text = k.no.toString()
            s.ad.text = k.ad
            val b = logolar.al(k.logo)
            s.logo.setImageBitmap(b)
            s.logo.visibility = if (b != null) View.VISIBLE else View.INVISIBLE  // hiza korunur
            s.renkle()
            return s.dis
        }
    }

    // ---------------------------------------------------------------- yazilar

    /** Gorunecek yazi: once unutulma sorusu/durdu yazisi, yoksa hata/internet yazisi. */
    private fun mesajCiz() {
        val metin = when {
            reklamGeriMesaj -> "Reklam bitince bölüm devam edecek.\nÇıkmak için tekrar GERİ tuşuna basın"
            unut.durum == Unutulma.Durum.SORUYOR -> "İzlemeye devam ediyor musunuz?\nHerhangi bir tuşa basın"
            unut.durum == Unutulma.Durum.DURDU -> "Yayın durduruldu.\nİzlemek için bir tuşa basın"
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
        private const val SATIR_DP = 76
        private const val KONUM = "v_"       // SharedPreferences "dizi": video kimligi -> sn
        private const val SURE = "s_"        // ayni video -> icerik suresi (sn)
        private const val SIRA = "sira"      // en yeni sonda; en cok BolumMantik.EN_FAZLA_KAYIT

        private val YONETILEN = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK,
        )
    }
}
