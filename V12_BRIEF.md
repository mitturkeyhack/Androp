# Androp 1.2 — Gerçek cihaz geri bildirimi düzeltmeleri (yönetici: Claude, yazan: Codex)

KURAL: Mevcut kodu BAŞTAN YAZMA, yalnızca aşağıdakileri düzelt/ekle. Tasarım dili aynı (koyu/açık tema, CompositionLocal renkler, cam kartlar, Manrope/Inter). minSdk 24, derlenebilirlik şart. Kullanıcı A35 telefon + Samsung tablet ile test etti.

## 1. Bluetooth / Wi‑Fi / Konum kapalıysa (kullanıcı: "bir cihazda Bluetooth kapalıydı, bağlanmadı")
- `RadioState` (bt açık mı, wifi açık mı, konum servisi gerekli+açık mı — Android 11 ve altı için `LocationManager.isLocationEnabled`) StateFlow; BroadcastReceiver ile (BluetoothAdapter.ACTION_STATE_CHANGED, WifiManager.WIFI_STATE_CHANGED_ACTION, LocationManager.PROVIDERS_CHANGED_ACTION) CANLI güncellenir; ayrıca onResume'da yenilenir.
- Paylaş, Taşı ve QR ekranlarında, eksik varsa radarın üstünde premium bir **"Bağlantıları aç" kartı** (cam kart, solunda Bluetooth/Wi‑Fi/konum ikonları — kapalı olanlar turuncu #FFB27A nokta, açık olanlar mavi onay; başlık "Bluetooth kapalı" / "Wi‑Fi kapalı" / "Bluetooth ve Wi‑Fi kapalı"; alt metin "Yakındaki cihazları bulmak için ikisi de açık olmalı"; sağda mavi "Aç" butonu).
- "Aç" butonu SIRAYLA: Bluetooth kapalıysa `BluetoothAdapter.ACTION_REQUEST_ENABLE` (activity result; Android 12+ BLUETOOTH_CONNECT izni gerekli); sonra Wi‑Fi kapalıysa API 29+ `Settings.Panel.ACTION_WIFI` paneli, API <29 `WifiManager.setWifiEnabled(true)`; sonra konum gerekiyorsa `Settings.ACTION_LOCATION_SOURCE_SETTINGS`.
- Hepsi açılınca kart kaybolur (AnimatedVisibility), hafif başarı titreşimi, keşif otomatik yeniden başlar.
- Eski "radio" uyarı butonu/toast'u kaldır; kartla değiştir. Uygulama açılışında da (Hoş geldin sonrası) eksik varsa bu kart görünür.

## 2. Cihazlar birbirini daha güvenilir bulsun (kullanıcı: "telefonda bu cihaz görülmedi")
- Advertise + discover, uygulama ÖN PLANDA olduğu sürece (hangi sekmede olursa olsun: Paylaş, Gelen, Cihazlar, Ayarlar, Taşı, QR) ve görünürlük açıkken çalışsın; yalnızca aktarım sırasında ve uygulama arka plandayken dursun. (Şu an yalnız bazı sekmelerde.)
- Discovery "takılması"na karşı: 25 sn boyunca hiç cihaz bulunamazsa ve aktarım yoksa stopDiscovery + 600 ms sonra startDiscovery (sessiz yeniden başlatma). Radyo durumu değişince (BT/Wi‑Fi açıldı) advertise+discover'ı yeniden başlat.
- `onEndpointLost` sonrası cihaz 8 sn içinde geri gelirse radarda titremesin (8 sn tolerans ile kaldır).
- Teslim al: görünürlüğü 10 dk açar ve advertise'ı yeniden başlatır.
- Cihazlar ekranındaki güvenilen cihaz "son görülme" bilgisi: radarda bulunduğu an "Şimdi yakında" olarak güncellensin; hiç görülmediyse "Henüz yakında görülmedi" yazsın (sade, ikincil renk).

## 3. Radar taşması (telefon + tablet)
- Radar boyutu = min(kullanılabilir genişlik, 360.dp); kare; yatay ortalı. Dış kesikli halka, dalgalar ve tarama tamamen radar kutusunun İÇİNDE kalsın (yarıçap = kutu/2 - stroke). `clipToBounds` değil, matematiksel olarak içeride çiz.
- Cihaz avatarları yarıçapın %62'si üzerinde, avatar+etiket kutusu (104dp) radar sınırından taşmayacak şekilde: x konumunu [-(R-52dp), +(R-52dp)] aralığına sıkıştır; etiketler alt alta binmesin (aynı açıya düşenleri döndürerek dağıt, en fazla 6 cihaz, fazlası altta liste).
- Tüm ekran içerikleri tablette (genişlik > 600dp) ortada en fazla 560dp genişlikte dursun (`widthIn(max=560.dp)` + yatay ortalama); menü çubuğu da en fazla 480dp genişlikte ortada.
- Telefonda yatay modda (landscape) radar ekran yüksekliğinin %55'ini geçmesin.

## 4. QR okutma ekranı (kullanıcı: "QR okutma ekrana taşıyor, profesyonel tasarla")
- `PreviewView` mutlaka `implementationMode = PreviewView.ImplementationMode.COMPATIBLE` (TextureView) + `scaleType = FILL_CENTER`, Compose'da `clip(RoundedCornerShape(28.dp))` ile; böylece hiçbir yerden taşmaz.
- "Kod tara" sekmesi TAM ekran premium tarayıcı tasarımı:
  - Kamera, ekranın üst kısmında 1:1 kare alan (genişlik = içerik genişliği, en fazla 360dp), köşeleri 28dp yuvarlak.
  - Üstünde karartma maskesi (Canvas: tüm alan #000 alfa .45, ortadaki 70%'lik kare delik `BlendMode.Clear` ile şeffaf — `graphicsLayer(compositingStrategy = Offscreen)`).
  - Deliğin 4 köşesinde 28dp uzunluğunda, 4dp kalınlıkta, yuvarlak uçlu MAVİ köşe işaretleri (viewfinder).
  - Delik içinde yukarı-aşağı süzülen ince mavi tarama çizgisi (altında 24dp yumuşak mavi parıltı), 2,2 sn döngü.
  - Kamera kutusunun altında: başlık "Diğer telefondaki kodu çerçeveye getir" (16sp SemiBold), ikincil açıklama "Androp > Cihazlar > QR ile bağlan > Kodumu göster".
  - Altta iki dairesel cam buton: Fener (torch aç/kapa; `camera.cameraControl.enableTorch`, aktifken mavi) ve "Kodumu göster"e geç.
  - Kod okununca: köşe işaretleri yeşile değil, maviden beyaza 200 ms parlasın, başarı titreşimi (QUICK_RISE+CLICK), alttan "Galaxy A35 güvenilenlere eklendi · bağlanılıyor…" kartı kayarak gelsin, sonra Paylaş ekranına dön ve o cihazla bağlantı başlasın.
  - Kamera izni yoksa: aynı kare alanda cam kart + kamera ikonu + "Kamera izni gerekli" + "İzin ver" butonu (kalıcı ret ise "Ayarları aç").
- "Kodumu göster" sekmesi: mevcut QR kartı korunur ama boyutu min(genişlik-48dp, 280dp); kart ve altındaki metinler ekrana sığsın (dikey kaydırılabilir Page).

## 5. Diğer
- Bağlantı kurulurken (cihaza dokunulduğunda) radarda o cihazın avatarı etrafında dönen ince mavi halka + "Bağlanılıyor…" etiketi; 20 sn'de olmazsa üst toast "Bağlanılamadı. İki cihazda da Bluetooth ve Wi‑Fi açık mı?".
- `docs/SURUM_NOTLARI.md` 1.2.0 bölümü ekle.
