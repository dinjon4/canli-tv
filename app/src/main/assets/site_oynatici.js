/* Canli TV: yayincinin kendi canli yayin / bolum sayfasini, kendi oynaticisiyla tam ekran gosterir.
 * Yalniz sayfadaki oynaticiyi kullanir: yayin adresi cikarilmaz; reklamlar yalniz Kanal D sayfalarinda engellenir.
 * Birden cok kez enjekte edilebilir (idempotent): ikinci kez yalniz bir tur calistirir.
 * Uygulama durumu evaluateJavascript("window.__ctv.durum()") ile okur, komutlari "window.__ctv.komut()" ile verir. */
(function () {
  'use strict';
  var W = window, D = document;
  if (W.__ctv) { W.__ctv.tur(); return; }

  var IZINLI = ['www.atv.com.tr', 'atv.com.tr', 'www.nowtv.com.tr', 'nowtv.com.tr',
                'www.kanald.com.tr', 'kanald.com.tr'];
  if (IZINLI.indexOf(location.hostname) < 0) return;

  // Site basina secici tablosu.
  var SITELER = [
    {
      host: /(^|\.)kanald\.com\.tr$/,
      tip: 'dailymotion',
      kutu: ['.dailymotion-player-root'],                // gomulu Dailymotion oynaticisi
      video: '',
      reklam: '',
      oynat: [],
      hata: '',
      gizle: ''
    },
    {
      host: /(^|\.)atv\.com\.tr$/,
      tip: 'video',
      kutu: ['.rmp-container'],                          // RadiantMediaPlayer
      video: 'video.rmp-video',
      reklam: '.rmp-ad-container',                       // IMA reklam alani (kutunun icinde)
      oynat: ['.rmp-overlay-button', '.rmp-play-pause.rmp-i-play'],
      hata: '.rmp-error',
      gizle: ''
    },
    {
      host: /(^|\.)nowtv\.com\.tr$/,
      tip: 'video',
      kutu: ['#adm-player-live', '.video-js'],           // video.js + IMA (canli ve bolum)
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
  var durduruldu = false;   // kullanici duraklatti: tur() kendiliginden oynatmasin
  // Bolum sayfasi: icerik bitince kilitlen; oynat/sar gelene dek yeniden baslatma.
  var bolumSayfasi = S.tip === 'dailymotion' || /\/bolum\//.test(location.pathname);
  var bittiKilit = false;

  // Dailymotion: getPlayer() Promise doner; durumu saniyede bir onbellege aliriz.
  var dm = null, dmDurum = null, dmSonDene = 0, dmHata = '';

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

  function sayi(x) {
    return (typeof x === 'number' && isFinite(x) && x > 0) ? x : 0;
  }

  function dmBitti(st) {
    if (!st || st.adIsPlaying) return false;
    var sure = sayi(st.videoDuration), konum = sayi(st.videoTime);
    return !!st.playerIsReplayScreen ||
      (sure > 1 && konum >= sure - 0.5 && !st.playerIsPlaying && !st.playerIsBuffering);
  }

  function dmAl() {
    if (dm) return dm;
    if (Date.now() - dmSonDene < 2000) return null;
    dmSonDene = Date.now();
    try {
      if (!W.dailymotion || typeof W.dailymotion.getPlayer !== 'function') return null;
      var pr = W.dailymotion.getPlayer();
      if (pr && pr.then) {
        pr.then(function (p) {
          if (!p) return;
          dm = p;
          try { if (p.setMute) p.setMute(false); } catch (e) {}
          dmTazele();
        }).catch(function () {});
      } else if (pr) {
        dm = pr;
      }
    } catch (e) {
      dmHata = 'dm: ' + e;
    }
    return dm;
  }

  function dmTazele() {
    var p = dm || dmAl();
    if (!p || typeof p.getState !== 'function') return;
    try {
      var pr = p.getState();
      if (pr && pr.then) {
        pr.then(function (s) { if (s && typeof s === 'object') dmDurum = s; }).catch(function () {});
      } else if (pr && typeof pr === 'object') {
        dmDurum = pr;
      }
    } catch (e) {
      dmHata = 'dm: ' + e;
    }
  }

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
        (S.tip === 'dailymotion'
          ? '[data-ctv-k] iframe,[data-ctv-k] .dailymotion-player-wrapper{width:100%!important;height:100%!important;' +
            'max-width:none!important;max-height:none!important;min-width:0!important;min-height:0!important;}'
          : '') +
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

  function video() { return kutu && S.video ? kutu.querySelector(S.video) : null; }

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
    if (!kutu || !S.reklam) return false;
    var a = kutu.querySelector(S.reklam);
    return !!a && gorunur(a) && a.getBoundingClientRect().width > 10;
  }

  function reklamVarMi() {
    if (S.tip === 'dailymotion') return !!(dmDurum && dmDurum.adIsPlaying);
    return reklamAktif() || !!reklamVideosu(video());
  }

  // (b) Sesli oynat: Dailymotion'da oynaticinin play()'i, digerlerinde site dugmesi / video.js.
  function basla() {
    if (bittiKilit || durduruldu) return;
    sonDene = Date.now();
    denemeSay++;
    if (S.tip === 'dailymotion') {
      var p = dmAl();
      if (!p || typeof p.play !== 'function') return;
      try {
        if (p.setMute) p.setMute(false);
        var pr = p.play();
        if (pr && pr.catch) pr.catch(function () {});
        tik = true;
      } catch (e) {}
      return;
    }
    var v = video();
    if (v) { v.muted = false; v.volume = 1; }
    var vp = vjs();
    if (vp) { try { vp.muted(false); vp.volume(1); } catch (e) {} }
    if (denemeSay <= 2 || denemeSay % 3 !== 0) {
      for (var j = 0; j < S.oynat.length; j++) {
        var b = kutu ? kutu.querySelector(S.oynat[j]) : null;
        if (b && (denemeSay === 1 || gorunur(b))) { b.click(); tik = true; return; }
      }
    }
    try {
      var p2 = vp ? vp.play() : (v ? v.play() : null);
      if (p2 && p2.catch) p2.catch(function () {});
      tik = true;
    } catch (e) {}
  }

  // video.js reklam yukluyor / tampon dolduruyor: tekrar tiklamak reklam istegini bastan baslatabilir.
  function yukleniyor() {
    if (S.tip === 'dailymotion') return !!(dmDurum && dmDurum.playerIsBuffering);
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
      if (S.tip === 'dailymotion') {
        dmTazele();
        var ds = dmDurum;
        var dOyn = !!(ds && ds.playerIsPlaying);
        var dRek = !!(ds && ds.adIsPlaying);
        if (bolumSayfasi && !bittiKilit && !dRek && dmBitti(ds)) bittiKilit = true;
        if (!bittiKilit && !durduruldu && !dOyn && !dRek && Date.now() - sonDene > (yukleniyor() ? 20000 : 2500)) basla();
        return;
      }
      if (!kutu) return;
      var v = video();
      if (v && v.muted && !v.paused) { v.muted = false; v.volume = 1; }
      var oynuyor = !!v && !v.paused && !v.ended && v.readyState >= 3;
      var rv = reklamVideosu(v);
      if (bolumSayfasi && !bittiKilit && !rv && !reklamAktif() && v && v.ended) bittiKilit = true;
      if (!bittiKilit && !durduruldu && !oynuyor && !rv && !reklamAktif() && Date.now() - sonDene > (yukleniyor() ? 20000 : 2500)) basla();
    } catch (e) {}
  }

  function durum() {
    var d = {
      v: 1, oyn: false, rek: false, t: 0, tam: false, hata: '', rza: rza, tik: tik,
      sure: 0, konum: 0, bitti: false
    };
    try {
      if (S.tip === 'dailymotion') {
        var st = dmDurum;
        if (st) {
          d.rek = !!st.adIsPlaying;
          d.oyn = !!(st.playerIsPlaying || st.adIsPlaying);
          d.konum = sayi(st.videoTime);
          d.sure = sayi(st.videoDuration);
          d.t = d.konum + (d.rek ? sayi(st.adTime) : 0);
          d.bitti = !d.rek && (!!st.playerIsReplayScreen ||
            (d.sure > 1 && d.konum >= d.sure - 0.5 && !st.playerIsPlaying && !st.playerIsBuffering));
          if (st.playerError) d.hata = String(st.playerError).slice(0, 80);
          else d.hata = dmHata;
        } else {
          d.hata = dmHata;
        }
      } else {
        var v = video(), rv = reklamVideosu(v);
        d.rek = !!rv || reklamAktif();
        d.oyn = (!!v && !v.paused && !v.ended && v.readyState >= 3) || !!rv;
        d.t = (v ? v.currentTime : 0) + (rv ? rv.currentTime : 0);
        d.konum = v ? sayi(v.currentTime) : 0;
        d.sure = v ? sayi(v.duration) : 0;
        d.bitti = !!v && !!v.ended && !d.rek;
      }
      if (kutu) {
        var r = kutu.getBoundingClientRect();
        d.tam = r.width >= W.innerWidth - 2 && r.height >= W.innerHeight - 2 && gorunur(kutu);
      }
      if (S.tip !== 'dailymotion') {
        var vv = video();
        var h = S.hata ? D.querySelector(S.hata) : null;
        d.hata = h && gorunur(h) ? norm(h.textContent).slice(0, 80) : (vv && vv.error ? 'MEDIA_ERR_' + vv.error.code : d.hata);
      }
      if (bolumSayfasi) {
        if (bittiKilit) d.bitti = true;
        else if (d.bitti) bittiKilit = true;   // durum() gorduyse tur() de kilitlenir
      }
    } catch (e) { d.hata = 'js: ' + e; }
    return d;
  }

  // Uygulamadan gelen komutlar: duraklat / oynat / sar (mutlak saniye).
  function oynatici() {
    if (S.tip === 'dailymotion') return dm || dmAl();
    return vjs();
  }

  function komut(ad, deger) {
    try {
      if (ad === 'duraklat') {
        if (reklamVarMi()) return;          // reklam asla duraklatilmaz
        durduruldu = true;
        var p = oynatici();
        if (p && typeof p.pause === 'function') {
          p.pause();
        } else {
          var v = video();
          if (v && typeof v.pause === 'function') v.pause();
        }
      } else if (ad === 'oynat') {
        bittiKilit = false;
        durduruldu = false;
        var p2 = oynatici();
        if (p2 && typeof p2.play === 'function') {
          try { if (p2.setMute) p2.setMute(false); } catch (e) {}
          var pr = p2.play();
          if (pr && pr.catch) pr.catch(function () {});
        } else {
          var v2 = video();
          if (v2) {
            v2.muted = false;
            v2.volume = 1;
            var pr2 = v2.play();
            if (pr2 && pr2.catch) pr2.catch(function () {});
          }
        }
        tik = true;
      } else if (ad === 'sar') {
        if (reklamVarMi()) return;          // reklamda sarma yok
        var sn = Number(deger);
        if (!isFinite(sn) || sn < 0) return;
        bittiKilit = false;
        var p3 = oynatici();
        if (p3 && typeof p3.seek === 'function') {
          p3.seek(sn);
        } else if (p3 && typeof p3.currentTime === 'function') {
          p3.currentTime(sn);
        } else {
          var v3 = video();
          if (v3) v3.currentTime = sn;
        }
      }
    } catch (e) {}
  }

  W.__ctv = { tur: tur, durum: durum, komut: komut };
  setInterval(tur, 1000);
  try {
    new MutationObserver(function () {
      clearTimeout(yerlesim);
      yerlesim = setTimeout(function () { try { cerezReddet(); yerlestir(); } catch (e) {} }, 300);
    }).observe(D.documentElement, { childList: true, subtree: true });
  } catch (e) {}
  tur();
})();
