### 1) Farktaki gerçek hatalar ve yarışlar

1. **`retry()` içinde `searchAgain()` hemen ardından `reach()` çağrısı (eski endpoint + `reached` kilidiyle gerçek `found()`'u 6 sn boğma)**
   - **Adımlar:** `n % 3 == 0` olunca `engine.searchAgain()` çağrılır (`stopDiscovery()` Nearby keşif tablosunu temizler -> `delay(600)` -> `repo.scan()` ile `startDiscovery()` henüz yeni başlar). `searchAgain()` döner dönmez bir sonraki satırda `reach(current.peer!!.endpoint)` çalışır: `reached = oldId to now` yazılır ve `requestConnection(oldId)` henüz keşif yapılmadığı için `STATUS_ENDPOINT_UNKNOWN` ile başarısız olur (`lost(id)` `Stage.Lost && !connected` yüzünden erken döner, `reached` silinmez). 0.5–5 sn içinde `onEndpointFound(oldId)` -> `found()` -> `reach(oldId)` geldiğinde `now - reached.second < 6000` nedeniyle **düşürülür**; sonraki deneme 12 sn sarkar.
   - **En küçük düzeltme:** `n % 3 == 0` dalında `searchAgain()` sonrası `reach()` çağırmayıp `found()`'a bırak: `if(n%3==0) { engine.searchAgain(); continue }`.

2. **`reached` kilidinin sıfırlanmaması ve `found()` kablo dalının `reach()`'i atlaması**
   - **Adımlar:**
     - `t=0s`: `reach(E1)` ile bağlanılır (`reached = E1 to 0s`). `t=1.5s`: `connected(E1)` -> `Stage.Active`. `t=3s`: hat tekrar kopar (`lost(E1)`). `t=3.5s` (`found(E1)`) ve `t=4.5s` (`retry()` ilk deneme, `1500ms`) çağrılarının ikisi de `now - reached.second < 6000` yüzünden engellenir; ilk gerçek deneme `t=11.5s`'ye kalır. Aynı sorun `requestConnection` anında hata verdiğinde de oluşur.
     - `found()` içindeki `if(wired && ...) { engine.connect(p.endpoint); return }` satırı `reached`'i güncellemez; hemen ardından `retry()` aynı endpoint'e ikinci eşzamanlı `requestConnection` gönderir.
   - **En küçük düzeltme:** `lost()`, `connected()` ve `connect()` `addOnFailureListener` içinde `reached = "" to 0L` sıfırla; `found()`'taki `wired` dalında `engine.connect(p.endpoint)` yerine `reach(p.endpoint)` kullan.

3. **Devam eden el sıkışmanın (`onConnectionInitiated`..`onConnectionResult`) `retry()` tarafından bölünmesi**
   - **Adımlar:** `found()` -> `reach(E1)` -> `onConnectionInitiated(E1)` -> `acceptConnection(E1)` başlar. `onConnectionResult` gelene kadar `current.stage == Stage.Lost` ve `current.connected == false` kalır (P2P yükseltmeli el sıkışma 6–7 sn'yi aşabilir). Bu sırada `retry()` uyanıp (`7000ms` / `n%3==0`) aktif el sıkışmanın ortasında `searchAgain()` (`stopDiscovery()`) ve/veya ikinci `requestConnection(E1)` çağırır.
   - **En küçük düzeltme:** `onConnectionInitiated`'da `acceptConnection` öncesi `handshaking = true` işaretle, `connected()` / `onConnectionResult` hatası / `lost()` içinde `false` yap; `retry()` ve `found()` bu bayrak açıkken `searchAgain()`/`reach()` çağırmasın.

4. **`TransferRepository.scan()` içindeki `back` koşulunun çalışma zamanı iznini atlaması**
   - **Adımlar:** Kullanıcı Nearby/BT çalışma zamanı izinlerini vermemiş (`permitted == false`) ama cihazda Bluetooth açıktır (`radios.state.value.bt == true`). İzin gerektirmeyen kablo aktarımı (`chooseCable()` / `allow(CABLE)`) sırasında kablo çıkar (`lost(CABLE)`) -> `Stage.Lost`. `scan()` içinde `val back = retrying && (permitted || radios.state.value.bt)` `true` olur ve izinsiz `startAdvertising`/`startDiscovery` çağrılır (`MISSING_PERMISSION` / `SecurityException` döngüsü).
   - **En küçük düzeltme:** Ekran görünürlüğüne bağlı `permitted` yerine doğrudan izin kontrolü kullan: `val back = retrying && hasPermissions() && radios.state.value.bt`.

5. **`Meter.kt` içinde `stall` veri yarışı ve sahipsiz `app.scope.launch` yaşam döngüsü hatası**
   - **Adımlar:**
     - `stall` düz `var Long`: Main iş parçacığı `stall = maxOf(stall, ...)` yazarken IO iş parçacığı `"${stall}ms".also { stall = 0 }` okur/sıfırlar. Bellek görünürlüğü yoktur; Main `250` okuyup IO `0` yazdıktan sonra Main `maxOf(250, 2)` ile `250`'yi geri yazarak sonraki aralıkta hayalet takılma üretir (ters sırada gerçek takılma `stall = 0` ile silinir).
     - Ölçüm coroutine'i `job`'ın çocuğu değildir (`job` atanmadan `app.scope`'a bırakılır). `cable == true` iken `if(!cable)` çalışmadığı halde her 100 ms'de Main'de boşa döner; `done` tamamlanmadan `job` iptal edilip `null` yapılırsa `job?.isCancelled != true` (`null != true`) `true` kalır ve döngü süresiz sızar.
   - **En küçük düzeltme:** `stall` için `AtomicLong(0)` (`accumulateAndGet` + `getAndSet(0)`) kullan; ölçüm döngüsünü `job` içindeki `if(!cable)` bloğunda `val probe = launch(Dispatchers.Main) { while(isActive) { ... } }` olarak başlatıp `try { ... } finally { probe.cancel() }` ile kapat.

---

### 2) Ön planda koparıp arka planda düzelten başka olası sebepler

1. **Ön planda UI/Compose yeniden çiziminin Main thread'i tıkaması -> Nearby `PayloadCallback`/keepalive zaman aşımı**
   - **Kanıt:** Nearby Connections (`PayloadCallback.onPayloadTransferUpdate`, `ConnectionLifecycleCallback`) Main Looper üzerinden teslim edilir. A35 (120Hz) ve Tab S10 FE (90Hz) ekrandayken her paket güncellemesi Compose state (`current = current.copy(...)`) + çizim tetikliyorsa Main thread/IPC birikir; birkaç saniye sonra Nearby keepalive/akış zaman aşımına düşüp `onDisconnected("Nearby bağlantıyı kapattı")` üretir ("dönünce biraz çalışıp yine kopuyor"). Uygulamadan çıkınca (`onStop`) Compose çizimi durduğu için Main thread boşalır ve aktarım sürer.
   - **Doğrulama:** Yeni `takılma` (`stall`) ölçümü ön planda yükseliyorsa veya UI `bytes` güncellemesi ~200 ms'ye seyrekleştirilince kopma kesiliyorsa sebep budur.

2. **`MainActivity` görünürlük kancaları: `onStop()` -> `cable.hidden(true)` ve `onResume()` -> `app.syncStandby()`**
   - **Kanıt:** Verilen `MainActivity.kt` kodunda ekrana girip çıkınca tetiklenen doğrudan yan etkiler bunlardır (`onStop()`'ta `cable.hidden(true)` çağrısı, `cable` bileşeninin yalnızca Activity görünürken açık bir dinleme/keşif yürüttüğünü gösterir). `cable` görünürken mDNS/`NsdManager`, UDP yayın, `MulticastLock` veya ağ arayüzü yoklaması yapıyorsa (ya da `syncStandby()` servis/radyo durumuna dokunuyorsa), bu trafik yalnızca ön planda STA Wi-Fi arayüzünü aktif tutup tek-radyo/MCC üzerinde `P2P_POINT_TO_POINT` (Wi-Fi Direct) kanalını birkaç saniyede düşürür; `onStop()`'ta `cable.hidden(true)` ile durunca arka planda aktarım toparlanır.
   - **Doğrulama:** `Stage.Active` sırasında `cable.hidden(false)` ve `syncStandby()` geçici olarak kapatıldığında kopma duruyorsa doğrudan kanıtlanır.

3. **Android ön plan tarama kısıtı muafiyeti (Background Scan Throttling) + STA↔P2P kanal çakışması (MCC)**
   - **Kanıt:** Android 10+ arka plandaki uygulamalarda Wi-Fi/BLE taramalarını sert biçimde kısarken, uygulama `RESUMED` olduğunda bu kısıtlar kalkar. Uygulamanın herhangi bir ön plan bileşeni (`radios` gözlemcisi, UI bileşeni veya NSD/Wi-Fi sorgusu) yalnızca ön planda gerçek off-channel Wi-Fi/BLE taraması veya STA ağ yoklaması tetikliyorsa, Samsung Exynos Wi-Fi yongasında P2P Direct kanalıyla çakışıp bağlantıyı koparır; arka plana geçince işletim sistemi bu taramaları kıstığı için hat kararlı kalır.
   - **Doğrulama:** Ön plana dönüş ile kopma arasındaki pencerede `adb logcat`'te `WifiScanningService` / `wpa_supplicant` (`CTRL-EVENT-SCAN-STARTED`, `P2P-GROUP-REMOVED`) ve `NearbyConnections` zaman damgalarının çakışmasıyla doğrulanır.

<!-- 238 sn -->
