# Androp v1 — Kodlama görevi (yönetici: Claude, yazan: Codex)

Bu klasörde sıfırdan, derlenebilir bir Android uygulaması yaz. Onaylı tasarımlar `docs/tasarim/*.dc.html` (HTML; renkler, ölçüler, metinler, animasyonlar buradan birebir alınacak). Aktarım motoru kararları `docs/MOTOR.md`. Fontlar hazır: `app/src/main/res/font/manrope_extrabold.ttf`, `inter_regular.ttf`, `inter_semibold.ttf` (Türkçe karakterli).

## Proje ayarları (ZORUNLU)
- Kotlin + Jetpack Compose (Material3), Gradle Kotlin DSL, version catalog (`gradle/libs.versions.toml`).
- Sürümler: AGP 8.7.3, Kotlin 2.0.21 (+ `org.jetbrains.kotlin.plugin.compose`), Compose BOM 2024.12.01, compileSdk 35, targetSdk 35, **minSdk 24**, JVM target 17. Gradle wrapper 8.11.1 (`gradle/wrapper/gradle-wrapper.properties` yaz; jar'ı ben üreteceğim).
- applicationId / namespace: `com.erkamyazilim.androp`. Uygulama adı: "Androp".
- **versionCode** ve **versionName** gradle property'den: `-PversionCode=N -PversionName=X` (varsayılan 1 / "1.0.0").
- **İmza**: release signingConfig ortam değişkenlerinden: `ANDROP_KEYSTORE` (dosya yolu), `ANDROP_KEYSTORE_PASSWORD`, `ANDROP_KEY_ALIAS`, `ANDROP_KEY_PASSWORD`. Değişkenler varsa release bu imzayla imzalanır; yoksa debug imzası. minify kapalı (v1).
- Bağımlılıklar: compose (ui, material3, animation, foundation, ui-tooling-preview), activity-compose, navigation-compose, lifecycle-runtime-compose + viewmodel-compose, datastore-preferences, coil-compose (+ coil-video), `com.google.android.gms:play-services-nearby:19.3.0`, kotlinx-coroutines-play-services, kotlinx-serialization-json (+ plugin).
- `.gitignore` (build, .gradle, local.properties, *.jks, *.keystore).

## Görsel sistem (tasarımdan birebir)
- Renkler: zemin #060B16, yüzey #0E1626, cam rgba(160,200,255,.05) + kenar rgba(160,200,255,.10), vurgu #4DA3FF, vurgu yumuşak rgba(77,163,255,.14), metin #EAF3FF, ikincil #93A4BD, etiket #8395AF, vurgu üstü metin #04101F. Uygulama harf ikonu pastelleri tasarımdaki gibi.
- Tipografi: başlıklar Manrope ExtraBold (letterSpacing -0.04em), gövde Inter Regular/SemiBold, rakamlar tabular (`fontFeatureSettings = "tnum"`).
- Köşe: kart 24dp, buton 18dp, pill tam yuvarlak. Ana buton 56dp, mavi + yumuşak mavi gölge.
- Logo: tasarımdaki damla path'i (viewBox 40) → `ImageVector`/vector drawable. Launcher ikonu: adaptive icon, arka plan #4DA3FF, ön plan lacivert #04101F damla (+ monochrome).
- Edge-to-edge, sistem çubukları koyu. Uygulama her zaman koyu tema (v1).

## Navigasyon
- Alt yüzen cam menü (AndropRadar/AndropGelenKutusu tasarımı): Paylaş, Gelen, Cihazlar, Ayarlar. Seçili sekme mavi hap, animasyonlu kayma (animateDpAsState / spring). Gelen'de okunmamış mavi nokta.
- **Cihazlar sekmesi ikonu**: tasarımdaki dalgalı telefon ikonunun **damlasız** hâli: `M5.5 2.5h5a3 3 0 0 1 3 3v13a3 3 0 0 1-3 3h-5a3 3 0 0 1-3-3v-13a3 3 0 0 1 3-3Z`, `M7 18h2`, `M16.8 9a5 5 0 0 1 0 6M19.6 6.5a9 9 0 0 1 0 11` (viewBox 24, stroke 1.8). Tasarım dosyalarındaki içi dolu damla path'ini KULLANMA.
- Tam ekran akışlar (menü gizli): Hoş geldin, Seç, Aktarım, Tamamlandı, Gelen istek (bottom sheet), Bağlantı koptu, QR, Taşı.

## Ekranlar ve davranış (v1)
1. **Hoş geldin**: ilk açılışta; izin açıklaması; "İzin ver ve başla" → gereken tüm izinleri iste (aşağıda). Reddedilirse açıklayıcı durum + "Ayarları aç".
2. **Paylaş (Radar)**: görünürken advertise + discover aynı anda. Bulunan cihazlar radar halkalarında animasyonla (pop) belirir; dönen tarama ışını, yayılan dalga (tasarımdaki gibi, Compose Canvas + infiniteTransition). Güvenilen cihazda kalkan rozeti, sinyal çubukları. Görünürlük pill'i (Herkese · 10 dk; dokununca Kapalı / 10 dk / Her zaman). "Gönder" → önce cihaz seç ipucu; cihaza dokununca **Seç** ekranı o hedefle açılır. "Teslim al" → görünür olmayı aç + bekleme durumu. Son aktarımlar kartı (gerçek geçmişten).
3. **Seç**: segmented sekmeler Uygulamalar / Fotoğraflar / Videolar / Dosyalar.
   - Uygulamalar: kullanıcı uygulamaları (sistem değil) PackageManager'dan, **gerçek ikonlarıyla**, ad + boyut (base + split APK toplam). Hedef cihaza bağlanınca etiketler: "Yeni" / "Güncelleme · vX" / "Onda var" (karşı tarafa paket listesi sorulur, aşağıda protokol). Arama alanı.
   - Fotoğraflar / Videolar: MediaStore ızgarası (coil küçük resim), çoklu seçim.
   - Dosyalar: SAF `OpenMultipleDocuments` ile seç, listede göster.
   - Alt yüzen bar: "N seçildi · X MB" + "<Cihaz>'e" + Gönder.
4. **Aktarım**: üstte "Bu cihaz → Hedef" şeridi (akan nokta animasyonu), büyük ilerleme halkası (%), hız MB/s, kalan süre, aktarılan/toplam, dosya başı ilerleme listesi. "İptal" (Nearby cancelPayload). v1'de Duraklat YOK. Aktarım ForegroundService (type connectedDevice) içinde; bildirimde canlı ilerleme + İptal aksiyonu.
5. **Tamamlandı**: halka → damla → onay çizim animasyonu; süre, ort. hız, toplam. "Yeni aktarım" / "Bitti".
6. **Gelen istek** (alıcı): ModalBottomSheet, gönderen adı + "Güvenilen cihaz" pill'i (güveniliyorsa), öğe listesi (uygulamada "Kurulacak/Güncellenecek"), toplam, boş alan ("Bu cihazda yer var: N GB boş" — StatFs), "Bu cihazdan gelenleri her zaman kabul et" checkbox, Reddet / Kabul et. Uygulama arka plandaysa yüksek öncelikli bildirim (Reddet / Kabul et aksiyonlu).
7. **Gelen kutusu**: alınanlar (kalıcı JSON, filesDir), akıllı klasörler (Uygulamalar, Fotoğraflar, Videolar, Belgeler) sayılarla, arama, Bugün/Önceki grupları. Dokununca aç (FileProvider + ACTION_VIEW); APK'ya dokununca kur.
8. **Cihazlar**: bu cihaz kartı; güvenilen cihazlar (DataStore) + "her zaman kabul et" switch; QR ile bağlan ve Yeni telefona taşı kartları → v1'de "Yakında" etiketi + snackbar.
9. **Ayarlar**: cihaz adı (düzenlenebilir, varsayılan Build.MODEL), avatar rengi (6 renk), görünürlük, güvenilenlerden otomatik kabul, kayıt klasörü bilgisi (Download/Androp), "Titreşim ve ses" switch, sürüm "Androp 1.0 · Reklamsız".
10. **Bağlantı koptu**: aktarım sırasında bağlantı koparsa; kopuk çizgi + dönen yeniden bağlanma; "N / M MB güvende"; otomatik 3 yeniden bağlanma denemesi (requestConnection), "Şimdi tekrar dene" / "Daha sonra". (Gerçek devam v2; v1'de yeniden bağlanınca tamamlanmamış dosyalar baştan gönderilir, tamamlananlar atlanır.)
11. **Hızlı ayar kutucuğu**: TileService "Androp · Görünür ol" (açık/kapalı → görünürlük).

## Aktarım motoru v1 (Nearby Connections)
- `Strategy.P2P_POINT_TO_POINT`, serviceId `com.erkamyazilim.androp`. Endpoint adı: JSON değil kısa metin `ad|renkIndex|cihazId` (cihazId = ilk açılışta üretilen kalıcı UUID'nin ilk 8 karakteri).
- Bağlantı: hedefe dokununca requestConnection; iki taraf `onConnectionInitiated`'da otomatik acceptConnection (kullanıcı onayı manifest aşamasında).
- Protokol (BYTES payload, JSON, `type` alanlı):
  - `hello` {name, color, deviceId}
  - `pkgQuery` {packages:[...]} → `pkgInfo` {pkg: versionCode | -1}
  - `offer` {transferId, items:[{id, name, size, kind: app|image|video|file, pkg?, versionCode?, versionName?, apkParts?}], total}
  - `accept` / `reject` {transferId}
  - `fileMeta` {payloadId, itemId, partName} her FILE payload'dan önce
  - `done` {transferId}
- Gönderim: `Payload.fromFile(ParcelFileDescriptor)` (content URI'ler için contentResolver.openFileDescriptor; APK'lar için ApplicationInfo.sourceDir + splitSourceDirs). Sıralı gönder, hız ölçümü onPayloadTransferUpdate'ten (kayan ortalama).
- Alıcı: dosyayı Nearby'nin verdiği konumdan (`payload.asFile().asUri()` / API<29 `asJavaFile`) **Download/Androp/** altına taşı (API29+ MediaStore.Downloads, altı için harici Download/Androp). Medyayı MediaStore'a görünür kaydet.
- APK kurulumu: aynı paketin parçaları tamamlanınca `PackageInstaller` session (split'ler tek oturumda), REQUEST_INSTALL_PACKAGES izni yoksa ayar ekranına yönlendir.
- Güvenilen cihaz: offer gelince gönderen deviceId güvenilen + autoAccept ise otomatik kabul.

## Haptik (kullanıcı için ÇOK önemli — docs/MOTOR.md "Dokunuş hissi")
- `Haptics` yardımcı sınıfı: gönderim başlarken PRIMITIVE_CLICK (0.5); bitince QUICK_RISE → CLICK; gelen istekte TICK; cihaz seçince CONFIRM; hata/kopma REJECT. `areAllPrimitivesSupported` false ise 12–20 ms düşük genlik oneShot; API<26 için kısa vibrate(15). Ayarlar'daki switch kapalıysa hiçbiri.

## İzinler (Manifest + runtime)
BLUETOOTH, BLUETOOTH_ADMIN (maxSdk 30), BLUETOOTH_SCAN (neverForLocation), BLUETOOTH_ADVERTISE, BLUETOOTH_CONNECT, ACCESS_WIFI_STATE, CHANGE_WIFI_STATE, ACCESS_COARSE_LOCATION + ACCESS_FINE_LOCATION (maxSdk 32), NEARBY_WIFI_DEVICES (neverForLocation), READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_EXTERNAL_STORAGE (maxSdk 32), WRITE_EXTERNAL_STORAGE (maxSdk 28), POST_NOTIFICATIONS, FOREGROUND_SERVICE, FOREGROUND_SERVICE_CONNECTED_DEVICE, REQUEST_INSTALL_PACKAGES, QUERY_ALL_PACKAGES, VIBRATE. FileProvider tanımı.

## Kod düzeni
`app/src/main/java/com/erkamyazilim/androp/`: `ui/theme`, `ui/components` (CamKart, AnaButon, MenuCubugu, Radar, IlerlemeHalkasi, DamlaLogo…), `ui/screens/...`, `nearby/` (NearbyEngine, Protocol), `transfer/` (TransferService, TransferRepository), `data/` (Settings DataStore, Inbox, TrustedDevices), `apps/` (AppScanner, ApkInstaller), `util/Haptics.kt`. ViewModel + StateFlow. Tüm metinler `res/values/strings.xml` içinde Türkçe.

## Kalite
- Her animasyon tasarımdaki gibi sakin (giriş 400–700 ms, `FastOutSlowIn` benzeri), sistem "animasyonları kaldır" açıksa (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`) animasyonlar atlanır.
- Hata durumları: izin yok, Bluetooth/Wi‑Fi kapalı (açmaya yönlendir), yakında cihaz yok (boş durum), yer yetersiz.
- Derlenebilirlik en önemli şey: tüm import'lar doğru, deprecated API'lerde @Suppress yeterli. `./gradlew assembleRelease` hatasız geçmeli.
- Bitince `docs/SURUM_NOTLARI.md` yaz: v1'de olanlar ve v2'ye kalanlar (kendi Wi‑Fi Direct motoru, gerçek duraklat/devam, olanı tekrar göndermez, QR, Taşı, Androp Web).
