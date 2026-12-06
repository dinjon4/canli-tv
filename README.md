# Canlı TV

Android TV için çok basit bir canlı yayın uygulaması. Açılınca son izlenen kanal oynar; ayar yoktur.

## Kullanım (kumanda)

- Yukarı / aşağı (veya kanal tuşları): sonraki / önceki kanal
- OK: kanal listesi (yukarı/aşağı gez, OK seç, Geri kapat)
- Rakamlar: kanal numarası (1-2 hane)
- Geri iki kez: çıkış

## Nasıl çalışır

- `liste/kanallar.json`: elle yazılan kanal listesi (numara, ad, aday linkler).
- `liste/guncelle.py`: her gece GitHub Actions ile çalışır, linkleri dener, çalışanları öne alır ve `liste/tv.json` dosyasını günceller. Uygulama bu dosyayı kendiliğinden indirir.
- Bir kanalın tüm linkleri art arda 3 gece ölü kalırsa iş hata verir ve GitHub e-posta atar.
- APK, `.github/workflows/apk.yml` ile derlenir (`KEYSTORE_B64` ve `KEYSTORE_PASSWORD` secret'ları gerekir, anahtar takma adı `canlitv`).

## Kanal ekleme

`liste/kanallar.json` dosyasının sonuna şu biçimde bir kayıt ekleyin:

```json
{"no": 21, "ad": "Yeni Kanal", "kaynak_id": "YeniKanal.tr", "adaylar": ["https://ornek.com/yayin.m3u8"]}
```

- `no`: benzersiz kanal numarası
- `kaynak_id`: iptv-org veritabanındaki kanal kimliği (yoksa boş bırakın)
- `adaylar`: elle seçilen linkler (yalnızca https çalışır; uygulama düz http'yi kullanmaz)
- `logo` (isteğe bağlı): `app/src/main/assets/logo/<logo>.png` dosyasının adı (yalnız harf, rakam, `_`, `-`; 224x140)

Değişikliği gönderdikten sonra Actions sekmesinden "Kanal listesini güncelle" iş akışını elle çalıştırın.

Testler: `cd liste && python3 -m unittest -v test_guncelle`

## Maç özetleri

Kanal listesinin sonunda "Premier Lig Özetleri" ve "Süper Lig Özetleri" girişleri bulunur. `liste/ozet.py` her saat beIN SPORTS Türkiye resmi YouTube kanalının RSS'inden maç özetlerinin yalnız kimlik, başlık ve tarihini biriktirir (`liste/ozet.json`). Videolar yalnız resmi YouTube uygulamasında açılır; uygulamada gömülü oynatıcı, video indirme veya küçük resim yoktur.
