package tv.canli.basit

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Yayincinin kendi sayfasini ve kendi oynaticisini tek bir WebView'da tam ekran gosterir.
 * Kanal/site bilgisi tutmaz: bir adres + geri cagrilar. Yayin adresi cikarilmaz; reklamlar yalniz
 * Kanal D sayfalarinda (kanald.com.tr) engellenir, diger sitelerde hicbir istek degistirilmez.
 * Ayni anda en fazla bir ornek yasar; kapat() her seyi (WebView dahil) yok eder. WebView hicbir zaman
 * odak almaz, tuslar Activity'de kalir. Her metot ana is parcacigindan cagrilir.
 */
class SiteOynatici(
    ctx: Context,
    private val kap: FrameLayout,
    private val dinleyici: Dinleyici,
) {
    interface Dinleyici {
        /** WebView'in isleme sureci cokti/oldurulduyse: WebView kullanilamaz, kapat() cagrilmali. */
        fun surecGitti()
    }

    private var wv: WebView? = null

    /** shouldInterceptRequest arka is parcacigindan okur: @Volatile. */
    @Volatile
    private var adres = ""
    private val betik: String =
        ctx.assets.open(BETIK).bufferedReader(Charsets.UTF_8).use { it.readText() }
    private var ozelGorunum: View? = null
    private var ozelGeriCagri: WebChromeClient.CustomViewCallback? = null

    fun ac(url: String) {
        adres = url
        gunluk("yukleniyor " + SiteIzni.kisa(url))
        wv?.loadUrl(url)
    }

    /** Sayfayi bastan yukler (yonlendirme kaymissa asil adrese doner). */
    fun yenidenYukle() {
        val w = wv ?: return
        w.stopLoading()
        w.loadUrl(adres)
    }

    /** Sayfa betiginden durumu okur; betik yoksa (yeni sayfa) enjekte eder ve null verir. */
    fun durumSor(sonuc: (SiteDurumu?) -> Unit) {
        val w = wv
        if (w == null || !SiteIzni.ayniSite(adres, w.url)) {
            sonuc(null)
            return
        }
        w.evaluateJavascript("window.__ctv?window.__ctv.durum():null") { r ->
            val d = SiteDurumu.ayristir(r)
            if (d == null) enjekte()
            sonuc(d)
        }
    }

    private fun enjekte() {
        val w = wv ?: return
        if (!SiteIzni.ayniSite(adres, w.url)) return  // yalniz izinli alan adinda
        w.evaluateJavascript(betik, null)
    }

    /**
     * Sayfadaki oynaticiya komut. [ad] yalniz sabitlerden gelir; [deger] sayi.
     * Liste verisinden JavaScript kurulmaz.
     */
    fun komut(ad: String, deger: Double? = null) {
        if (ad !in KOMUTLAR) return
        val w = wv ?: return
        if (!SiteIzni.ayniSite(adres, w.url)) return
        if (deger != null && !deger.isFinite()) return
        val js = if (deger == null) {
            "window.__ctv&&window.__ctv.komut('" + ad + "')"
        } else {
            "window.__ctv&&window.__ctv.komut('" + ad + "'," + deger + ")"
        }
        w.evaluateJavascript(js, null)
    }

    /** stopLoading, about:blank, ebeveynden cikar, destroy. Birden fazla cagrilabilir. */
    fun kapat() {
        val w = wv ?: return
        wv = null
        try {
            ozelGeriCagri?.onCustomViewHidden()
        } catch (e: Throwable) {
            // yok say
        }
        ozelGeriCagri = null
        ozelGorunum?.let { kap.removeView(it) }
        ozelGorunum = null
        try {
            w.stopLoading()
            w.loadUrl("about:blank")
            w.webViewClient = WebViewClient()
            w.webChromeClient = WebChromeClient()
            (w.parent as? ViewGroup)?.removeView(w)
            w.removeAllViews()
            w.destroy()
        } catch (e: Throwable) {
            // yine de birakildi
        }
    }

    private val istemci = object : WebViewClient() {
        /**
         * Yalniz Kanal D sayfalarinda reklam alan adlarini bos 404 ile engeller; diger her site ve
         * istek icin null doner (davranis degismez). Arka is parcaciginda calisir: wv/gorunum yok.
         */
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            try {
                val sayfa = Uri.parse(adres).host
                if (sayfa != "kanald.com.tr" && sayfa != "www.kanald.com.tr") return null
                val host = request?.url?.host ?: return null
                val reklam = REKLAM_ALANLARI.any { host == it || host.endsWith(".$it") }
                if (!reklam) return null
                val toplam = reklamSayaci.incrementAndGet()
                if (toplam == 1 || toplam % 50 == 0) gunluk("reklam engellendi " + toplam + " " + host)
                return WebResourceResponse(
                    "text/plain", "utf-8", 404, "Not Found", emptyMap(),
                    ByteArrayInputStream(ByteArray(0)),
                )
            } catch (e: Throwable) {
                return null
            }
        }

        /** Ana cerceve yalnizca sitenin kendi alan adlarinda gezer; baska her sey engellenir. */
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            if (request == null) return true
            if (!request.isForMainFrame) return false
            val hedef = request.url?.toString()
            if (SiteIzni.ayniSite(adres, hedef)) return false
            gunluk("gezinti engellendi " + SiteIzni.kisa(hedef))
            return true
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            if (view == null || view !== wv) return
            gunluk("sayfa yuklendi " + SiteIzni.kisa(url))
            enjekte()
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            if (request?.isForMainFrame == true) {
                gunluk("sayfa hatasi " + error?.errorCode + " " + error?.description)
            }
        }

        override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, hata: WebResourceResponse?) {
            if (request?.isForMainFrame == true) gunluk("sayfa http " + hata?.statusCode)
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
            handler?.cancel()
            gunluk("ssl hatasi iptal")
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            gunluk("isleme sureci gitti, cokme=" + detail?.didCrash())
            dinleyici.surecGitti()
            return true  // uygulama cokmez
        }
    }

    private val krom = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest?) {
            request?.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            callback?.invoke(origin, false, false)
        }

        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            result?.cancel()
            return true
        }

        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            result?.cancel()
            return true
        }

        override fun onJsPrompt(
            view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult?,
        ): Boolean {
            result?.cancel()
            return true
        }

        override fun onJsBeforeUnload(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            result?.confirm()
            return true
        }

        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean =
            false

        /** Oynatici tam ekrani kendisi acarsa: gorunum kapin icinde, WebView'in ustunde tam ekran gosterilir. */
        override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
            if (view == null || wv == null || ozelGorunum != null) {
                callback?.onCustomViewHidden()
                return
            }
            view.isFocusable = false
            view.isFocusableInTouchMode = false
            kap.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ozelGorunum = view
            ozelGeriCagri = callback
        }

        override fun onHideCustomView() {
            ozelGorunum?.let { kap.removeView(it) }
            ozelGorunum = null
            ozelGeriCagri = null
        }
    }

    init {
        // WebView olusturma (paket yok/guncelleniyor) firlatabilir: cagiran yakalar.
        val w = WebView(ctx)
        w.setBackgroundColor(Color.BLACK)
        w.isFocusable = false
        w.isFocusableInTouchMode = false
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        val a = w.settings
        a.javaScriptEnabled = true
        a.domStorageEnabled = true
        a.mediaPlaybackRequiresUserGesture = false
        a.allowFileAccess = false
        a.allowContentAccess = false
        a.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        a.setSupportMultipleWindows(false)
        a.javaScriptCanOpenWindowsAutomatically = false
        a.setGeolocationEnabled(false)
        a.setSupportZoom(false)
        a.builtInZoomControls = false
        a.useWideViewPort = false
        a.loadWithOverviewMode = false
        // Masaustu Chrome UA: siteler "Mobile"/wv'siz, genis ekran oynatici duzenini verir.
        a.userAgentString = UA
        w.setDownloadListener { _, _, _, _, _ -> }  // indirmeler yok sayilir
        w.webViewClient = istemci
        w.webChromeClient = krom
        kap.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        wv = w
    }

    companion object {
        const val TAG = "CanliSite"
        private const val BETIK = "site_oynatici.js"
        private val KOMUTLAR = setOf("duraklat", "oynat", "sar")

        /** Yalniz Kanal D sayfalarinda engellenen reklam alan adlari; oynatici (dailymotion) serbest. */
        private val REKLAM_ALANLARI = setOf(
            "imasdk.googleapis.com",
            "doubleclick.net",
            "googlesyndication.com",
            "2mdn.net",
            "tremorhub.com",
            "smartadserver.com",
        )
        private val reklamSayaci = AtomicInteger(0)
        private const val UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36"

        fun gunluk(m: String) {
            Log.i(TAG, m)
        }
    }
}
