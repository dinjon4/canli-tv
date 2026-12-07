/* Canli TV: yayincinin kendi canli yayin sayfasini, kendi oynaticisiyla tam ekran gosterir.
 * Yalniz sayfadaki oynaticiyi kullanir: yayin adresi cikarilmaz, reklamlar oynaticinin icinde aynen oynar.
 * Birden cok kez enjekte edilebilir (idempotent): ikinci kez yalniz bir tur calistirir.
 * Uygulama durumu evaluateJavascript("window.__ctv.durum()") ile okur. */
(function () {
  'use strict';
  var W = window, D = document;
  if (W.__ctv) { W.__ctv.tur(); return; }

  var IZINLI = ['www.atv.com.tr', 'atv.com.tr', 'www.nowtv.com.tr', 'nowtv.com.tr'];
  if (IZINLI.indexOf(location.hostname) < 0) return;

  // Site basina secici tablosu.
  var SITELER = [
    {
      host: /(^|\.)atv\.com\.tr$/,
      kutu: ['.rmp-container'],                          // RadiantMediaPlayer
      video: 'video.rmp-video',
      reklam: '.rmp-ad-container',                       // IMA reklam alani (kutunun icinde)
      oynat: ['.rmp-overlay-button', '.rmp-play-pause.rmp-i-play'],
      hata: '.rmp-error',
      gizle: ''
    },
    {
      host: /(^|\.)nowtv\.com\.tr$/,
      kutu: ['#adm-player-live', '.video-js'],           // video.js + IMA
      video: 'video.vjs-tech',
      reklam: '.ima-ad-container',
      oynat: ['.vjs-big-play-button'],
      hata: '.vjs-error-display:not(.vjs-hidden)',
      gizle: '.vjs-control-bar'     // uzaktan kumandada anlamsiz denetimler
    }
  ];
  var S = null;
  for (var i = 0; i < SITELER.length; i++) if (SITELER[i].host.test(location.hostname)) S = SITELER[i];
  if (!S) return;

  var kutu = null, rza = false, tik = false, sonDene = 0, denemeSay = 0, yerlesim = 0;

  function ilk(sels) {
    for (var j = 0; j < sels.length; j++) { var e = D.querySelector(sels[j]); if (e) return e; }
    return null;
  }

  function gorunur(e) {
    if (!e) return false;
    var r = e.getBoundingClientRect(), cs = getComputedStyle(e);
    return r.width > 0 && r.height > 0 && cs.visibility !== 'hidden' && cs.display !== 'none';
  }

  function norm(s) { return (s || '').replace(/\s+/g, ' ').trim().toLocaleLowerCase('tr'); }

  // (a) Cerez: yalniz "Tumunu Reddet"; "Kabul" asla tiklanmaz.
  function cerezReddet() {
    if (rza) return;
    var b = D.getElementById('onetrust-reject-all-handler');
    if (!b) {
      var adaylar = D.querySelectorAll('#onetrust-consent-sdk button, [role=dialog] button, [class*=consent] button, [class*=cookie] button');
      for (var j = 0; j < adaylar.length; j++) {
        if (norm(adaylar[j].textContent) === 'tümünü reddet') { b = adaylar[j]; break; }
      }
    }
    // Diyalog gec gelir ve CSS'imiz onu gizler: gorunurluk aranmaz, DOM'da varsa tiklanir.
    if (b) { b.click(); rza = true; }
  }

  // (c) Oynatici kutusu tum goruntu alanini kaplar; oynaticinin disindaki sayfa gizlenir.
  function yerlestir() {
    var k = ilk(S.kutu);
    if (!k) return;
    if (k !== kutu) {
      var eski = D.querySelectorAll('[data-ctv-k],[data-ctv-y]');
      for (var j = 0; j < eski.length; j++) { eski[j].removeAttribute('data-ctv-k'); eski[j].removeAttribute('data-ctv-y'); }
      kutu = k;
      kutu.setAttribute('data-ctv-k', '1');
      for (var a = kutu.parentElement; a && a !== D.body && a !== D.documentElement; a = a.parentElement) {
        a.setAttribute('data-ctv-y', '1');
      }
    }
    if (!D.getElementById('ctv-css')) {
      var st = D.createElement('style');
      st.id = 'ctv-css';
      st.textContent =
        'html[data-ctv],html[data-ctv] body{overflow:hidden!important;background:#000!important;}' +
        'html[data-ctv] body *:not([data-ctv-y]):not([data-ctv-k]):not([data-ctv-k] *){display:none!important;}' +
        '[data-ctv-y]{position:static!important;z-index:auto!important;transform:none!important;filter:none!important;' +
        'perspective:none!important;contain:none!important;overflow:visible!important;opacity:1!important;clip-path:none!important;}' +
        '[data-ctv-k]{position:fixed!important;left:0!important;top:0!important;right:0!important;bottom:0!important;' +
        'width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;' +
        'padding:0!important;z-index:2147483647!important;background:#000!important;transform:none!important;' +
        'display:block!important;visibility:visible!important;opacity:1!important;}' +
        '[data-ctv-k] video{object-fit:contain!important;}' +
        (S.gizle ? 'html[data-ctv] [data-ctv-k] ' + S.gizle.split(',').join(',html[data-ctv] [data-ctv-k] ') + '{display:none!important;}' : '');
      (D.head || D.documentElement).appendChild(st);
    }
    if (!D.documentElement.hasAttribute('data-ctv')) {
      D.documentElement.setAttribute('data-ctv', '1');
      yeniden();
    }
  }

  function yeniden() {
    try { W.dispatchEvent(new Event('resize')); } catch (e) {}
    setTimeout(function () { try { W.dispatchEvent(new Event('resize')); } catch (e) {} }, 600);
  }

  function video() { return kutu ? kutu.querySelector(S.video) : null; }

  function vjs() {
    try {
      if (W.videojs && W.videojs.getPlayers) {
        var o = W.videojs.getPlayers(), k;
        for (k in o) if (o[k]) return o[k];
      }
    } catch (e) {}
    return null;
  }

  // Icerik videosu disinda, kutunun icinde oynayan video: reklam.
  function reklamVideosu(icerik) {
    if (!kutu) return null;
    var v = kutu.querySelectorAll('video');
    for (var j = 0; j < v.length; j++) {
      if (v[j] !== icerik && !v[j].paused && !v[j].ended && v[j].readyState >= 2 && v[j].currentTime > 0) return v[j];
    }
    return null;
  }

  function reklamAktif() {
    var a = kutu ? kutu.querySelector(S.reklam) : null;
    return !!a && gorunur(a) && a.getBoundingClientRect().width > 10;
  }

  // (b) Sesli oynat: once sitenin kendi oynat dugmesi, olmazsa oynaticinin kendi play()'i.
  function basla() {
    sonDene = Date.now();
    denemeSay++;
    var v = video();
    if (v) { v.muted = false; v.volume = 1; }
    var p = vjs();
    if (p) { try { p.muted(false); p.volume(1); } catch (e) {} }
    if (denemeSay <= 2 || denemeSay % 3 !== 0) {
      for (var j = 0; j < S.oynat.length; j++) {
        var b = kutu ? kutu.querySelector(S.oynat[j]) : null;
        if (b && (denemeSay === 1 || gorunur(b))) { b.click(); tik = true; return; }
      }
    }
    try {
      var pr = p ? p.play() : (v ? v.play() : null);
      if (pr && pr.catch) pr.catch(function () {});
      tik = true;
    } catch (e) {}
  }

  // video.js reklam yukluyor / tampon dolduruyor: tekrar tiklamak reklam istegini bastan baslatabilir.
  function yukleniyor() {
    if (!kutu) return false;
    var m = kutu.classList.contains('video-js') ? kutu : kutu.querySelector('.video-js');
    if (!m) return false;
    var c = m.classList;
    return c.contains('vjs-ad-loading') || c.contains('vjs-seeking') || c.contains('vjs-waiting');
  }

  function tur() {
    try {
      cerezReddet();
      yerlestir();
      if (!kutu) return;
      var v = video();
      if (v && v.muted && !v.paused) { v.muted = false; v.volume = 1; }
      var oynuyor = !!v && !v.paused && !v.ended && v.readyState >= 3;
      var rv = reklamVideosu(v);
      if (!oynuyor && !rv && !reklamAktif() && Date.now() - sonDene > (yukleniyor() ? 20000 : 2500)) basla();
    } catch (e) {}
  }

  function durum() {
    var d = { v: 1, oyn: false, rek: false, t: 0, tam: false, hata: '', rza: rza, tik: tik };
    try {
      var v = video(), rv = reklamVideosu(v);
      d.rek = !!rv || reklamAktif();
      d.oyn = (!!v && !v.paused && !v.ended && v.readyState >= 3) || !!rv;
      d.t = (v ? v.currentTime : 0) + (rv ? rv.currentTime : 0);
      if (kutu) {
        var r = kutu.getBoundingClientRect();
        d.tam = r.width >= W.innerWidth - 2 && r.height >= W.innerHeight - 2 && gorunur(kutu);
      }
      var h = S.hata ? D.querySelector(S.hata) : null;
      d.hata = h && gorunur(h) ? norm(h.textContent).slice(0, 80) : (v && v.error ? 'MEDIA_ERR_' + v.error.code : '');
    } catch (e) { d.hata = 'js: ' + e; }
    return d;
  }

  W.__ctv = { tur: tur, durum: durum };
  setInterval(tur, 1000);
  try {
    new MutationObserver(function () {
      clearTimeout(yerlesim);
      yerlesim = setTimeout(function () { try { cerezReddet(); yerlestir(); } catch (e) {} }, 300);
    }).observe(D.documentElement, { childList: true, subtree: true });
  } catch (e) {}
  tur();
})();
