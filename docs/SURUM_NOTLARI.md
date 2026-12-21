# Androp 1.0.0

Android 7 ve üzeri cihazlarda Google Play hizmetlerinin Nearby Connections özelliğiyle iki telefon arasında aktarım için hazırlandı.

## v1 kapsamı

- Koyu arayüz, izin akışı, radar, görünürlük süresi ve hızlı ayar kutucuğu.
- Uygulama, fotoğraf, video ve belge seçimi. Karşı cihazdaki paket sürümlerinin karşılaştırılması.
- Gelen istek onayı, cihaz bazında otomatik kabul, ilerleme bildirimi ve iptal.
- Bağlantı kopunca üç otomatik deneme. Aynı oturumda tamamlanan öğeler atlanır. Yarım kalan öğe baştan gönderilir.
- Download/Androp klasörü, aranabilir gelen kutusu, geçmiş ve Android onayıyla çok parçalı APK kurulumu.
- Cihaz adı, avatar rengi ve dokunsal geri bildirim ayarları.

## Sınırlar

- Cihaz adı, renk ve sekiz karakterlik kimlik Nearby ilanında paylaşılır. Bu kimlik taklit edilebilir. Otomatik kabulü yalnızca güvendiğiniz ortamlarda kullanın.
- Android uygulama sürecini sonlandırırsa görünürlük ve devam eden oturum kesilebilir. APK kurulumu cihaz uyumluluğuna ve sistem izinlerine bağlıdır.
- QR ve taşıma kartları “Yakında” bilgisini gösterir.

## v2 planı

Kendi Wi-Fi Direct motoru, doğrulanmış cihaz kimliği, gerçek duraklatma ve devam, içerik doğrulamasıyla “Olanı tekrar göndermez”, QR eşleştirmesi, yeni telefona taşıma ve Androp Web.

## Doğrulama

JDK 17 ve Android SDK 35 ile `./gradlew testDebugUnitTest assembleRelease` çalıştırılır. İmza ortam değişkenleri yoksa release çıktısı debug anahtarını kullanır. Dağıtımdan önce iki fiziksel cihazda izinler, arka planda kabul, bağlantı kopması, büyük dosya ve split APK kurulumu sınanmalıdır.
