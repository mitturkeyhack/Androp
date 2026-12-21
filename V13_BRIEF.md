# Androp 1.3 — Aktarılan dosyaları görme ve premium silme (yönetici: Claude, yazan: Codex)

KURAL: Mevcut kodu BAŞTAN YAZMA; yalnızca ekle/düzelt. Tasarım dili aynı (LocalAndropColors, cam kartlar, Manrope/Inter, premiumClick haptik, AndropToast). minSdk 24. Derlenebilirlik şart.

Kullanıcı isteği: "Aktarım bitince Tamamlandı ekranında dosyalar görünsün; Paylaş'ta (son aktarımlar) ve Gelen kutusunda da olsun. Aktardığım dosyaları bu telefondan silmek istersem premium bir silme tuşu olsun."

## 1. Silme renkleri ve haptik
- Yıkıcı renk: koyu temada #FF6B6B (metin/ikon), zemin rgba(255,107,107,.12), kenar rgba(255,107,107,.22); açık temada #D93F3F, zemin rgba(217,63,63,.08). Ana sil butonu: zemin #E5484D, beyaz metin, 56dp, 18dp köşe, kırmızımsı yumuşak gölge. LocalAndropColors'a `danger`, `dangerSoft`, `dangerEdge` ekle.
- `trash` vektör ikonu (stroke 1.8): kapak çizgisi + gövde + iki dikey çizgi.
- Haptik `"delete"`: `PRIMITIVE_THUD` (0.6) destekleniyorsa, yoksa `PRIMITIVE_CLICK` (0.7); eski cihazda 15 ms. Silme onaylanınca çalışır. Geri al'da hafif TICK.

## 2. Kayıt modeli
- `Record`'a ekle: `direction` ("sent"/"received"; mevcut kayıtlarda paths boşsa sent kabul et), `sources:List<String>` (gönderilen öğenin kaynak URI'leri = Item.sources), `deleted:Boolean=false`. Serileştirme geriye uyumlu (varsayılan değerler).
- Gönderici tarafında aktarım tamamlanınca her öğe için `Record(direction="sent", sources=item.sources…)` yazılsın (şu an yazılmıyorsa ekle) — böylece gönderilenler de geçmişte görünür.

## 3. Tamamlandı ekranı (Done.kt) — "AKTARILANLAR"
- İstatistik kartının altında `Label("AKTARILANLAR")` + cam kart liste (en fazla 4 satır görünür, fazlası "+N öğe daha" satırı → dokununca tamamı açılır): satır = 44dp küçük resim (fotoğraf/video için coil thumbnail, uygulama için gerçek ikon, belge için ikon kutusu) + ad (tek satır, ellipsis) + "12,4 MB" + sağda küçük mavi onay; atlanan (kopya) öğelerde gri "Zaten vardı" pill'i.
- Listenin altında, butonlardan önce, yıkıcı ikincil buton (tam genişlik, 52dp, dangerSoft zemin + dangerEdge kenar, danger renkli trash ikonu + metin):
  - Gönderen tarafta: "Bu telefondan sil" (alt satır küçük: "X MB yer açılır · <Cihaz>'de kopyası duruyor").
  - Alan tarafta: "Alınanları sil".
  - Uygulamalar (APK) gönderen tarafta silinemez → listede uygulama satırlarına seçim kutusu konmaz, sheet'te "Uygulamalar silinmez" küçük notu.
- Butona basınca **Premium silme sayfası** (ModalBottomSheet, üst köşe 32dp, tutamak):
  - Üstte 64dp daire (dangerSoft zemin) içinde 28dp trash ikonu, hafif "nefes" animasyonu.
  - Başlık (Manrope 22sp): "N dosya bu telefondan silinsin mi?"
  - Açıklama (ikincil): gönderende "Galaxy A35'e aktarılan kopyalar silinmez. X MB yer açılacak." / alanda "Download/Androp içindeki kopyalar silinir."
  - Öğe listesi: her satırda yuvarlak seçim dairesi (seçili: danger dolu + beyaz onay), küçük resim, ad, boyut; üstte "Tümünü seç / Hiçbiri" metin butonu ve canlı "N seçili · X MB".
  - Altta yan yana: "Vazgeç" (ikincil cam) ve "Sil" (danger dolu, seçili sayı: "3 dosyayı sil"); seçim yoksa pasif.
- Silme:
  - Uygulamanın kendi yazdığı dosyalar (Download/Androp, kendi MediaStore kayıtları): **yumuşak silme** — öğeler listeden hemen kalkar, AndropToast yerine altta 5 sn duran özel "N dosya silindi · Geri al" cam çubuğu (sağda mavi "Geri al"; ilerleyen ince geri sayım çizgisi). 5 sn dolunca gerçek silme. Geri al → geri gelir.
  - Uygulamanın sahibi olmadığı medya (gönderenin galerisi, API 30+): `MediaStore.createDeleteRequest` (tek sistem onayı, IntentSender ile); API 29: RecoverableSecurityException yakala ve onayla; API ≤28: doğrudan sil (WRITE_EXTERNAL_STORAGE maxSdk 28 izni zaten var). SAF ile seçilmiş belge URI'leri: `DocumentsContract.deleteDocument`, olmazsa "Bu dosya Dosyalar uygulamasından silinmeli" toast.
  - Silinen kayıtlar `deleted=true` işaretlenir; listelerde soluk ve üstü çizili değil — tamamen gizlenir (ayrıca "Silindi" sayacı gerekmez).
  - Silme sonucu: toast "X MB yer açıldı" + delete haptik.

## 4. Paylaş → SON AKTARIMLAR ve Gelen kutusu
- Satırlara **sola kaydırarak sil** (SwipeToDismissBox): kaydırınca arkada danger zemin + trash ikonu, eşiği geçince haptik TICK; bırakınca aynı yumuşak silme + "Geri al" çubuğu. (Galeri medyası gibi sahibi olunmayan öğelerde kaydırma sistem onayını tetikler.)
- **Uzun basınca seçim modu**: satırlarda seçim daireleri belirir (animasyonlu), üstte başlık yerine "N seçildi" + "Tümü" + kapat ikonu; altta yüzen cam eylem çubuğu (menü çubuğunun yerinde): "Paylaş" (ikon+metin) ve "Sil" (danger). Sil → yukarıdaki premium silme sayfası (seçili öğelerle).
- Mevcut uzun basma açılır menüsünü (Paylaş/Sil DropdownMenu) KALDIR; seçim modu onun yerine geçer.
- Gönderilen kayıtlar Gelen kutusunda "Gönderilenler" filtresiyle görünsün: klasör kartlarının üstünde segmented "Alınanlar / Gönderilenler".
- Gelen kutusu boşken ve silindikten sonra boş durum korunur.

## 5. Test kancası (yalnızca debug)
- `BuildConfig.DEBUG` iken MainActivity intent extra `androp_demo=done` gelirse: Download/Androp'a 3 küçük örnek dosya (1 metin, 1 PNG, 1 PDF benzeri) yaz, bunları alınan kayıt olarak ekle ve Tamamlandı ekranını bu öğelerle "Demo cihaz" adıyla aç. `androp_demo=inbox` ise aynı kayıtları ekleyip Gelen sekmesini aç. Release derlemesinde bu kod çalışmaz.

## 6. Sürüm
- `docs/SURUM_NOTLARI.md`'ye 1.3.0 bölümü.
