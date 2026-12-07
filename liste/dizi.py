#!/usr/bin/env python3
"""Dizi bolumlerini yayincinin kendi sayfasindan / resmi YouTube listesinden toplar.

Her bolum bir "video": site alani varsa uygulamanin site oynaticisinda, yoksa YouTube'da acilir.
Yalniz baslik + kimlik + adres saklanir; video adresi cikarilmaz, reklam engellenmez.
Yalniz standart kutuphane."""
import html
import re
import sys
import unicodedata
import urllib.request
from urllib.parse import urlparse

UA = 'Mozilla/5.0'
SINIR = 4 * 1024 * 1024
LIG_BASINA = 20
YT_KANAL = 'UCIBdf7Z62h_jYDNptT0DhUQ'

KANALD_ADRES = 'https://www.kanald.com.tr/guller-ve-gunahlar/bolumler'
NOW_ADRES = 'https://www.nowtv.com.tr/Yeralti/bolumler'
YT_LISTELER = (
    'https://www.youtube.com/feeds/videos.xml?playlist_id=PLbiNXsPdc_GM',
    'https://www.youtube.com/feeds/videos.xml?playlist_id=UULPIBdf7Z62h_jYDNptT0DhUQ',
    'https://www.youtube.com/feeds/videos.xml?playlist_id=UULFIBdf7Z62h_jYDNptT0DhUQ',
)

IZINLI_SITE = {'www.kanald.com.tr', 'kanald.com.tr', 'www.nowtv.com.tr', 'nowtv.com.tr'}

SERILER = (
    {'ad': 'Güller ve Günahlar', 'logo': 'KanalD', 'kaynak': 'kanald'},
    {'ad': 'Yeraltı', 'logo': 'NOW', 'kaynak': 'now'},
    {'ad': 'Evlilik Güzeldir', 'logo': 'TRT1', 'kaynak': 'youtube'},
)

_EPISOD = re.compile(r'^(\d{1,4})\. Bölüm$')
_YT_ID = re.compile(r'^[A-Za-z0-9_-]{11}$')
_SITE_ID = re.compile(r'^[A-Za-z0-9_-]{1,40}$')
_ZW = re.compile('[\\u200b-\\u200f\\u2060\\ufeff]')
_KANALD_A = re.compile(r'<a\b[^>]*data-saved-id="([0-9a-fA-F]{24})"[^>]*>(.*?)</a>', re.S | re.I)
_KANALD_HREF = re.compile(r'\bhref\s*=\s*"([^"]*)"', re.I)
_KANALD_H3 = re.compile(r'<h3\b[^>]*>(.*?)</h3>', re.S | re.I)
_KANALD_ALT = re.compile(r'<img\b[^>]*\balt\s*=\s*"([^"]*)"', re.I)
_NOW = re.compile(r'https://www\.nowtv\.com\.tr/Yeralti/bolum/(\d{1,4})(?![0-9])')
_YT_BASLIK = re.compile(r'^Evlilik Güzeldir (\d{1,4})\. Bölüm(?: @trt1)?$')


def _metin(s):
    """HTML parcasini duz metne cevirir: etiketler bosluk, varliklar cozulur."""
    s = re.sub(r'<[^>]+>', ' ', s or '')
    return html.unescape(s)


def _temizle(s):
    """NFC, sifir genisligi karakterler atilir, bosluklar teklenir."""
    s = unicodedata.normalize('NFC', s or '')
    s = _ZW.sub('', s).replace(' ', ' ')
    return re.sub(r'\s+', ' ', s).strip()


def _site_gecerli(url):
    try:
        u = urlparse(url)
        if u.scheme != 'https' or u.username is not None or u.password is not None:
            return False
        if u.port not in (None, 443):
            return False
        return u.hostname in IZINLI_SITE
    except ValueError:
        return False


def _episod_no(video):
    """Video basligindan bolum numarasi ('N. Bölüm'); yoksa None."""
    m = _EPISOD.match(_temizle(str(video.get('baslik', ''))))
    return int(m.group(1)) if m else None


def ayristir_kanald(sayfa, seri='Güller ve Günahlar'):
    """Kanal D bolum kartlari: '<seri> N. Bölüm' + istege bagli Son Bölüm/Final/Sezon Finali eki."""
    baslik_deseni = re.compile(
        r'^%s\s+(\d{1,4})\.\s*Bölüm(?:\s*(?:'
        r'\(\s*(?:Son Bölüm|Sezon Finali|Final)\s*\)|'
        r'[-–]\s*(?:Sezon Finali|Final)|'
        r'(?:Sezon Finali|Final)))?$' % re.escape(seri))
    videolar = {}
    for m in _KANALD_A.finditer(sayfa):
        kart = m.group(2)
        href = _KANALD_HREF.search(m.group(0)[:m.group(0).find('>') + 1])
        if not href or '/guller-ve-gunahlar/bolumler/' not in href.group(1):
            continue
        h3 = _KANALD_H3.search(kart)
        alt = _KANALD_ALT.search(kart)
        b = None
        for ham in ((h3.group(1) if h3 else ''), (alt.group(1) if alt else '')):
            if ham:
                b = baslik_deseni.match(_temizle(_metin(ham)))
                if b:
                    break
        if not b:
            continue
        n = int(b.group(1))
        videolar[n] = {
            'id': 'kd-%d' % n,
            'baslik': '%d. Bölüm' % n,
            'alt': '',
            'tarih': '',
            'site': 'https://www.kanald.com.tr/embed/%s' % m.group(1).lower(),
        }
    return [videolar[n] for n in sorted(videolar, reverse=True)]


def ayristir_now(sayfa):
    """NOW bolum sayfasindaki .../Yeralti/bolum/N baglantilari."""
    videolar = {}
    for m in _NOW.finditer(sayfa):
        n = int(m.group(1))
        videolar[n] = {
            'id': 'now-%d' % n,
            'baslik': '%d. Bölüm' % n,
            'alt': '',
            'tarih': '',
            'site': 'https://www.nowtv.com.tr/Yeralti/bolum/%d' % n,
        }
    return [videolar[n] for n in sorted(videolar, reverse=True)]


def ayristir_youtube(veri):
    """RSS (bytes): yalniz 'Evlilik Güzeldir N. Bölüm [@trt1]' basliklari."""
    import ozet as _ozet
    videolar = {}
    for g in _ozet.ayristir_feed(veri, YT_KANAL):
        m = _YT_BASLIK.match(_temizle(g.get('baslik', '')))
        if not m:
            continue
        n = int(m.group(1))
        videolar[n] = {'id': g['id'], 'baslik': '%d. Bölüm' % n, 'alt': '', 'tarih': g['tarih']}
    return [videolar[n] for n in sorted(videolar, reverse=True)]


def _getir(url):
    istek = urllib.request.Request(url, headers={'User-Agent': UA})
    with urllib.request.urlopen(istek, timeout=20) as r:
        veri = r.read(SINIR + 1)
    if len(veri) > SINIR:
        raise ValueError('yanit cok buyuk')
    return veri


def _onceki_videolar(lig):
    """Onceki dizi listesindeki gecerli videolar, bolum numarasina gore."""
    sonuc = {}
    for v in (lig or {}).get('videolar', []):
        if not isinstance(v, dict):
            continue
        n = _episod_no(v)
        if n is None:
            continue
        vid = str(v.get('id', ''))
        site = v.get('site')
        if site:
            if not (_site_gecerli(str(site)) and _SITE_ID.match(vid)):
                continue
            yeni = {'id': vid, 'baslik': '%d. Bölüm' % n, 'alt': '',
                    'tarih': str(v.get('tarih', '') or ''), 'site': str(site)}
        else:
            if not _YT_ID.match(vid):
                continue
            yeni = {'id': vid, 'baslik': '%d. Bölüm' % n, 'alt': '',
                    'tarih': str(v.get('tarih', '') or '')}
        sonuc[n] = yeni
    return sonuc


def birlestir(onceki_lig, yeni):
    """Ayni bolum numarasi yenisiyle; numaraya gore azalan, en cok 20."""
    birlesik = _onceki_videolar(onceki_lig)
    for v in yeni:
        n = _episod_no(v)
        if n is not None:
            birlesik[n] = v
    return [birlesik[n] for n in sorted(birlesik, reverse=True)[:LIG_BASINA]]


def _kaynak(seri):
    if seri['kaynak'] == 'kanald':
        return ayristir_kanald(_getir(KANALD_ADRES).decode('utf-8', 'replace'), seri['ad'])
    if seri['kaynak'] == 'now':
        return ayristir_now(_getir(NOW_ADRES).decode('utf-8', 'replace'))
    videolar = {}
    for url in YT_LISTELER:
        try:
            for v in ayristir_youtube(_getir(url)):
                n = _episod_no(v)
                if n is not None:
                    videolar[n] = v
        except Exception as e:
            print('UYARI: YouTube listesi okunamadi:', url, e, file=sys.stderr)
    return [videolar[n] for n in sorted(videolar, reverse=True)]


def uret(eski):
    """eski: onceki ozet.json; dizi liglerinin listesini doner. Kaynak bos/bozuksa eskisi kalir."""
    onceki = {}
    for lig in (eski or {}).get('ligler', []):
        if isinstance(lig, dict):
            for anahtar in (lig.get('ad'), lig.get('logo')):
                if anahtar:
                    onceki.setdefault(anahtar, lig)
    ligler = []
    for seri in SERILER:
        try:
            yeni = _kaynak(seri)
        except Exception as e:
            print('UYARI: dizi kaynagi okunamadi:', seri['ad'], e, file=sys.stderr)
            yeni = []
        onceki_lig = onceki.get(seri['ad']) or onceki.get(seri['logo'])
        ligler.append({
            'ad': seri['ad'],
            'logo': seri['logo'],
            'tur': 'dizi',
            'videolar': birlestir(onceki_lig, yeni),
        })
    return ligler
