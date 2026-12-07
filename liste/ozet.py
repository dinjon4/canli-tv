#!/usr/bin/env python3
"""beIN SPORTS Turkiye resmi YouTube kanalinin RSS'inden Premier Lig / Super Lig mac ozetlerini biriktirir.
Yalniz video kimligi + baslik + tarih saklanir; video indirilmez, kucuk resim alinmaz. Yalniz standart kutuphane."""
import json
import os
import re
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

import dizi

KLASOR = os.path.dirname(os.path.abspath(__file__))
OZET = os.path.join(KLASOR, 'ozet.json')
KANAL = 'UCPe9vNjHF1kEExT5kHwc7aw'
KAYNAKLAR = (
    'https://www.youtube.com/feeds/videos.xml?playlist_id=UULF' + KANAL[2:],
    'https://www.youtube.com/feeds/videos.xml?channel_id=' + KANAL,
)
UA = 'Mozilla/5.0'
SINIR = 2 * 1024 * 1024
LIG_BASINA = 20
ID_DESENI = re.compile(r'^[A-Za-z0-9_-]{11}$')
LIGLER = (
    ('premier', 'Premier Lig Özetleri', 'PremierLig'),
    ('super', 'Süper Lig Özetleri', 'SuperLig'),
)
NS = {'a': 'http://www.w3.org/2005/Atom', 'yt': 'http://www.youtube.com/xml/schemas/2015'}
_TR = str.maketrans({'İ': 'I', 'ı': 'I', 'i': 'I', 'Ö': 'O', 'Ç': 'C', 'Ş': 'S', 'Ğ': 'G', 'Ü': 'U',
                     'ö': 'O', 'ç': 'C', 'ş': 'S', 'ğ': 'G', 'ü': 'U'})
RET = ('SHORTS', 'BASKETBOL', 'VOLEYBOL', 'ACIKLAMA', 'TEKNIK DIREKTOR', 'MAC SONU', 'LIGUE 1', 'BUNDESLIGA',
       'LA LIGA', 'SERIE A', 'CHAMPIONS', 'EUROPA', 'KUPA')
YASAKLI_ID = {'C0N1om-V5pI', 'nNI6V7pZblY'}   # Turkiye'de engelli Ingilizce Super Lig ozetleri


def norm(s):
    """Turkce harf duyarsiz, BUYUK, aksansiz (tek tek harf: uzunluk korunur)."""
    return s.translate(_TR).upper()


def siniflandir(baslik):
    """Kabul edilen mac ozeti ise (lig, mac, hafta), degilse None."""
    if not isinstance(baslik, str) or not baslik.strip():
        return None
    n = norm(baslik)
    if '#' in baslik and 'SHORTS' in n or any(r in n for r in RET):
        return None
    if 'OZET' not in n and 'HIGHLIGHTS' not in n:
        return None
    if 'PREMIER LEAGUE' in n:
        lig = 'premier'
    elif 'TRENDYOL SUPER LIG' in n:
        lig = 'super'
    else:
        return None
    if lig == 'super' and 'HIGHLIGHTS' in n:
        return None
    mac = ''
    for parca in baslik.split('|'):
        pn = norm(parca)
        if re.search(r'\b(TRENDYOL|SUPER LIG|PREMIER LEAGUE)\b|HAFTA', pn) or ' - ' not in parca:
            continue
        kes = re.search(r'\s*-?\s*((HIGHLIGHTS?\s*/\s*)?(MAC\s+)?OZET[I]?|HIGHLIGHTS?)\s*$', pn)
        mac = parca[:kes.start()] if kes and len(pn) == len(parca) else parca
        mac = mac.strip()
        if ' - ' in mac:
            break
        mac = ''
    if not mac:
        return None
    h = re.search(r'(\d{1,2})\.\s*HAFTA', n)
    return lig, mac, ('%s. Hafta' % h.group(1)) if h else ''


def ayristir_feed(veri, kanal=KANAL):
    """RSS (bytes) -> [{'id','baslik','tarih'}]. DOCTYPE/ENTITY'li ya da buyuk XML reddedilir."""
    if len(veri) > SINIR or re.search(rb'<!\s*(DOCTYPE|ENTITY)', veri, re.I):
        raise ValueError('xml reddedildi')
    kok = ET.fromstring(veri)
    cikti = []
    for e in kok.findall('a:entry', NS):
        vid = (e.findtext('yt:videoId', '', NS) or '').strip()
        kanal_id = (e.findtext('yt:channelId', '', NS) or '').strip()
        if kanal_id != kanal or not ID_DESENI.match(vid):
            continue
        try:
            t = datetime.fromisoformat((e.findtext('a:published', '', NS) or '').strip())
            if t.tzinfo is None:
                t = t.replace(tzinfo=timezone.utc)
            tarih = t.astimezone(timezone.utc).replace(microsecond=0).isoformat()
        except ValueError:
            continue
        cikti.append({'id': vid, 'baslik': e.findtext('a:title', '', NS) or '', 'tarih': tarih})
    return cikti


def uret(eski, girdiler, simdi=None, diziler=None):
    """eski: onceki ozet.json (dict); girdiler: ayristir_feed ciktilari birlesimi.
    diziler: hazir dizi ligleri (liste/dizi.py), sona eklenir."""
    onceki = {}
    for lig in (eski or {}).get('ligler', []):
        onceki[lig.get('logo')] = lig.get('videolar', [])
    ligler = []
    for anahtar, ad, logo in LIGLER:
        videolar = {v['id']: v for v in onceki.get(logo, [])
                    if isinstance(v, dict) and ID_DESENI.match(str(v.get('id', '')))
                    and v.get('id') not in YASAKLI_ID}
        for g in girdiler:
            if g['id'] in YASAKLI_ID:
                continue
            s = siniflandir(g['baslik'])
            if s and s[0] == anahtar:
                videolar[g['id']] = {'id': g['id'], 'baslik': s[1], 'alt': s[2], 'tarih': g['tarih']}
        sirali = sorted(videolar.values(), key=lambda v: v['tarih'], reverse=True)[:LIG_BASINA]
        ligler.append({'ad': ad, 'logo': logo, 'videolar': sirali})
    ligler += list(diziler or [])
    return {'surum': 1,
            'guncelleme': (simdi or datetime.now(timezone.utc)).replace(microsecond=0).isoformat(),
            'ligler': ligler}


def _getir(url):
    istek = urllib.request.Request(url, headers={'User-Agent': UA})
    with urllib.request.urlopen(istek, timeout=20) as r:
        return r.read(SINIR + 1)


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
    girdiler, basarili = [], 0
    for url in KAYNAKLAR:
        try:
            girdiler += ayristir_feed(_getir(url))
            basarili += 1
        except Exception as e:
            print('UYARI: kaynak okunamadi:', url, e, file=sys.stderr)
    if not basarili:
        print('UYARI: iki mac ozeti kaynagi da basarisiz; ligler eskisi gibi kalir', file=sys.stderr)
    try:
        with open(OZET, encoding='utf-8') as f:
            eski = json.load(f)
    except (OSError, ValueError):
        eski = {}
    yeni = uret(eski, girdiler, diziler=dizi.uret(eski))
    if yeni['ligler'] != eski.get('ligler'):
        _yaz(OZET, yeni)
        print('ozet.json yazildi')
    else:
        print('ozet.json degismedi')
    return 0


if __name__ == '__main__':
    sys.exit(main())
