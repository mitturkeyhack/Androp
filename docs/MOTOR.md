# Androp aktarım motoru — Claude + Codex ortak karar (v1)

Kaynak: Claude taslağı (MOTOR_TASLAK.md) + Codex eleştirisi. Kodlamada bu dosya esas alınır.

## Taşıma
- Keşif: BLE (dönen/geçici kimlik; gerçek cihaz adı ve kalıcı kimlik reklamda YOK, bağlanınca şifreli kanalda gelir). Yedek: QR.
- Birincil: kendi Wi‑Fi Direct motorumuz. Sıra (ölçüme göre dinamik): Wi‑Fi Direct 5 GHz → ortak Wi‑Fi ağı (hız testi iyiyse) → Wi‑Fi Direct 2,4 GHz → LocalOnlyHotspot → Nearby Connections (alternatif motor). Wi‑Fi Aware v2'ye.
- 5 GHz isteği başarısızsa AUTO ile tekrar dene. Daha güçlü cihaz (ör. A35) grup sahibi olmaya çalışsın; IP sabit kodlanmaz.
- Takılı P2P grubu: zaman aşımı + removeGroup() + sınırlı yeniden deneme. Aktarım foreground service içinde (EMUI/MIUI pil yöneticisi).
- İzinler: Android 13+ NEARBY_WIFI_DEVICES, 12+ Bluetooth izinleri, eski sürümlerde hassas konum + konum açık.

## Veri kanalı
- TLS 1.3, olmayan eski cihazda güvenli TLS 1.2. İlk eşleşmede QR veya karşılıklı 4 haneli doğrulama kodu; güvenilen cihaz = kayıtlı açık anahtar.
- 1 TCP akışı + 4 MiB parça ile başla; ölçülen hız artıyorsa 2, en fazla 4 akış. ACK'ler toplu. Küçük dosyalar uzunluk alanlı tek uzun akışta. Medya sıkıştırılmaz. Isı/pil durumuna göre akış azaltılır.

## Bütünlük ve devam
- Her parçaya BLAKE3; bitmap kalıcı yazma bittikten sonra güncellenir; sonda tam dosya doğrulaması. .part dosyası + bitmap ile kaldığı yerden devam.
- "Olanı tekrar göndermez": hızlı imza (boyut + ilk/son 1 MB) yalnız ADAY bulur; atlamadan önce tam hash ile doğrulanır.

## Uygulama zekâsı
- Kaynak APK + split'ler; alıcıda paket adı, versionCode, imza geçmişi, ABI, minSdk, ekran yoğunluğu ve zorunlu split kontrolü → Yeni / Güncelleme / Onda var / "Bu telefonla uyumsuz".
- PackageInstaller session (split'ler tek oturumda), kullanıcı kurulum onayı, Android 11+ paket görünürlüğü.

## iPhone ve bilgisayar
- iPhone'a uygulama gönderilemez (iOS kurulum izni vermez). Dosya için Androp Web: yerel sunucu + tek kullanımlık belirteç + süre sınırı + QR; mümkünse HTTPS.

## Test planı
- Her cihaz çifti, iki yön: 1 GB tek dosya, 10.000 küçük dosya, bağlantı kopması, ekran kapanması, düşük depolama. Kayıt: başarı oranı, bağlantı süresi, sürdürülebilir MB/s, CPU, sıcaklık.

## Dokunuş hissi (premium haptik) — kullanıcı için önemli
- Gönderim başlarken: kısa, net "tık" (VibrationEffect.Composition PRIMITIVE_CLICK, düşük şiddet ~0.5).
- Aktarım bitince: yükselen çift vuruş (PRIMITIVE_QUICK_RISE → PRIMITIVE_CLICK), başarı hissi.
- Ek mikro anlar: gelen istek geldiğinde tek yumuşak vuruş (PRIMITIVE_TICK); cihaz seçilince HapticFeedbackConstants.CONFIRM; hata/kopma olunca HapticFeedbackConstants.REJECT.
- Cihaz composition primitive desteklemiyorsa (Vibrator.areAllPrimitivesSupported false — eski Huawei/Redmi) zarif yedek: createOneShot 12–20 ms düşük genlik; kaba, uzun titreşim ASLA.
- Ayarlar > "Titreşim ve ses" anahtarına bağlı; sistem dokunma geri bildirimi kapalıysa saygı göster.
