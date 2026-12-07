#!/usr/bin/env python3
"""Kanal listesini (tv.json) her gece tazeler. Yalniz standart kutuphane."""
import http.client
import json
import os
import socket
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from ipaddress import ip_address

KLASOR = os.path.dirname(os.path.abspath(__file__))
KANALLAR = os.path.join(KLASOR, 'kanallar.json')
TV = os.path.join(KLASOR, 'tv.json')
DURUM = os.path.join(KLASOR, 'durum.json')
YAYINLAR_URL = 'https://iptv-org.github.io/api/streams.json'
UA = 'Mozilla/5.0'
OKUMA_SINIRI = 2 * 1024 * 1024
EN_COK_LINK = 3
YAYIN_BASINA_ADAY = 8

# Baskasinin ucretsiz barindirma/tunel hizmetleri: kalici degil, guvenilmez.
YASAKLI_SONEKLER = (
    'workers.dev', 'onrender.com', 'alwaysdata.net', 'raw.githubusercontent.com',
    'github.io', 'githubusercontent.com', 'herokuapp.com', 'vercel.app', 'netlify.app',
    'pages.dev', 'glitch.me', 'repl.co', 'replit.dev', 'ngrok.io', 'ngrok-free.app',
    'trycloudflare.com', 'fly.dev', 'railway.app', 'web.app', 'firebaseapp.com',
)


def guvenli(url):
    """Otomatik eklenecek yayin linki icin: yalniz https, alan adli, kimliksiz, guvenilir sunucu."""
    if not isinstance(url, str) or not url:
        return False
    try:
        p = urllib.parse.urlsplit(url)
        host = (p.hostname or '').lower().rstrip('.')
    except ValueError:
        return False
    if p.scheme != 'https' or not host or p.username or p.password:
        return False
    try:
        ip_address(host)
        return False
    except ValueError:
        pass
    if host == 'localhost' or '.' not in host or host.endswith(('.local', '.internal', '.localhost')):
        return False
    return not any(host == s or host.endswith('.' + s) for s in YASAKLI_SONEKLER)


def siniflandir(kod, govde):
    """OK: calisiyor, OLU: kesin yok, BELIRSIZ: buradan anlasilamadi (yurt disi engeli, gecici hata)."""
    if kod in (404, 410):
        return 'OLU'
    if kod == 200:
        return 'OK' if (govde or '').lstrip('﻿ \t\r\n').startswith('#EXTM3U') else 'OLU'
    return 'BELIRSIZ'


def karar(mevcut, adaylar, sonuc):
    havuz = []
    for u in list(mevcut) + list(adaylar):
        if u not in havuz:
            havuz.append(u)
    if not havuz:
        return []

    def s(u):
        return sonuc.get(u, 'BELIRSIZ')

    if mevcut and s(mevcut[0]) != 'OLU':
        ilk = mevcut[0]
    else:
        ilk = next((u for u in havuz if s(u) == 'OK'), None) \
            or next((u for u in havuz if s(u) == 'BELIRSIZ'), None) \
            or havuz[0]
    kalan = [u for u in havuz if u != ilk]
    sirali = [ilk] + [u for u in kalan if s(u) == 'OK'] + [u for u in kalan if s(u) == 'BELIRSIZ']
    return sirali[:EN_COK_LINK]


class _AyniProtokol(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if urllib.parse.urlsplit(newurl).scheme != urllib.parse.urlsplit(req.full_url).scheme:
            return None
        return super().redirect_request(req, fp, code, msg, headers, newurl)


_ACICI = urllib.request.build_opener(_AyniProtokol)


def _getir(url):
    """(kod, govde). Ag hatasi/DNS: kod 0."""
    try:
        istek = urllib.request.Request(url, headers={'User-Agent': UA})
        with _ACICI.open(istek, timeout=12) as r:
            return r.status, r.read(OKUMA_SINIRI).decode('utf-8', 'replace')
    except urllib.error.HTTPError as e:
        return e.code, ''
    except (urllib.error.URLError, socket.timeout, http.client.HTTPException, OSError, ValueError):
        return 0, ''


def dene(url):
    kod, govde = _getir(url)
    durum = siniflandir(kod, govde)
    if durum != 'OK' or '#EXT-X-STREAM-INF' not in govde:
        return durum
    satirlar = [x.strip() for x in govde.splitlines()]
    for i, x in enumerate(satirlar):
        if x.startswith('#EXT-X-STREAM-INF'):
            for y in satirlar[i + 1:]:
                if y and not y.startswith('#'):
                    kod2, govde2 = _getir(urllib.parse.urljoin(url, y))
                    return 'OLU' if siniflandir(kod2, govde2) == 'OLU' else 'OK'
            break
    return 'OK'


def uret(kanallar, eski, yayinlar, dene):
    eski_uris = {k.get('ad'): k.get('uris', []) for k in (eski or {}).get('kanallar', [])}
    yayin_url = {}
    for y in yayinlar or []:
        if not isinstance(y, dict) or y.get('user_agent') or y.get('referrer'):
            continue  # uygulama ozel baslik gonderemez
        u, c = y.get('url'), y.get('channel')
        if c and guvenli(u):
            yayin_url.setdefault(c, []).append(u)

    havuzlar = []
    for k in kanallar:
        mevcut = list(eski_uris.get(k['ad'], []))
        adaylar = list(k.get('adaylar', [])) + yayin_url.get(k.get('kaynak_id'), [])[:YAYIN_BASINA_ADAY]
        havuzlar.append((mevcut, adaylar))

    denenecek = []
    for mevcut, adaylar in havuzlar:
        for u in mevcut + adaylar:
            if u not in denenecek:
                denenecek.append(u)
    with ThreadPoolExecutor(max_workers=8) as ex:
        sonuc = dict(zip(denenecek, ex.map(dene, denenecek)))

    cikti = []
    for k, (mevcut, adaylar) in zip(kanallar, havuzlar):
        kayit = {'no': k['no'], 'ad': k['ad'], 'uris': karar(mevcut, adaylar, sonuc)}
        if k.get('logo'):
            kayit['logo'] = k['logo']
        if k.get('site'):
            kayit['site'] = k['site']  # yayincinin kendi canli yayin sayfasi (uygulama izinli alan adlarini yine suzer)
        cikti.append(kayit)
    return {'surum': 1,
            'guncelleme': datetime.now(timezone.utc).replace(microsecond=0).isoformat(),
            'kanallar': cikti}


def _oku(yol, varsayilan):
    try:
        with open(yol, encoding='utf-8') as f:
            return json.load(f)
    except (OSError, ValueError):
        return varsayilan


def _yaz(yol, veri):
    fd, gecici = tempfile.mkstemp(dir=os.path.dirname(yol), suffix='.tmp')
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as f:
            json.dump(veri, f, ensure_ascii=False, indent=1)
            f.write('\n')
        os.replace(gecici, yol)
    except BaseException:
        if os.path.exists(gecici):
            os.unlink(gecici)
        raise


def main():
    kanallar = _oku(KANALLAR, None)
    if not kanallar:
        print('kanallar.json okunamadi', file=sys.stderr)
        return 1
    try:
        istek = urllib.request.Request(YAYINLAR_URL, headers={'User-Agent': UA})
        with urllib.request.urlopen(istek, timeout=60) as r:
            yayinlar = json.loads(r.read(64 * 1024 * 1024).decode('utf-8'))
        if not isinstance(yayinlar, list):
            yayinlar = []
    except Exception as e:  # yayin kaynagi olmadan da calisir
        print('streams.json indirilemedi:', e, file=sys.stderr)
        yayinlar = []

    eski = _oku(TV, {})
    sonuclar = {}

    def kayitli_dene(u):
        sonuclar[u] = dene(u)
        return sonuclar[u]

    yeni = uret(kanallar, eski, yayinlar, kayitli_dene)
    if len(yeni['kanallar']) != len(kanallar):
        print('kanal sayisi tutmuyor, yazilmadi', file=sys.stderr)
        return 1

    if yeni['kanallar'] != (eski or {}).get('kanallar'):
        _yaz(TV, yeni)
        print('tv.json yazildi')
    else:
        print('tv.json degismedi')

    # durum.json: art arda olu gece sayisi + haftada bir son_kontrol
    durum = _oku(DURUM, {})
    eski_sayac = durum.get('olu_gece', {}) if isinstance(durum, dict) else {}
    sayac, yeni_olu = {}, []
    for k in yeni['kanallar']:
        # tum linkler OLU ise kanal olu sayilir (karar, hepsi OLU ise yalniz ilkini tutar)
        if k['uris'] and all(sonuclar.get(u) == 'OLU' for u in k['uris']):
            n = int(eski_sayac.get(k['ad'], 0)) + 1
            sayac[k['ad']] = n
            if n == 3:
                yeni_olu.append(k['ad'])
    son = durum.get('son_kontrol') if isinstance(durum, dict) else None
    simdi = datetime.now(timezone.utc)
    try:
        eskidir = simdi - datetime.fromisoformat(son) >= timedelta(days=7)
    except (TypeError, ValueError):
        eskidir = True
    yeni_durum = {'son_kontrol': simdi.replace(microsecond=0).isoformat() if eskidir else son,
                  'olu_gece': sayac}
    if yeni_durum != durum:
        _yaz(DURUM, yeni_durum)
    if yeni_olu:
        print('UYARI: 3 gecedir yayini olmayan kanal:', ', '.join(yeni_olu), file=sys.stderr)
        return 2
    return 0


if __name__ == '__main__':
    sys.exit(main())
