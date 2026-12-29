# Pusula Bench 0.8.0-beta

Android 6.0 ve üzeri için çevrimdışı CPU ve GPU ölçümü. Kotlin ve Compose arayüzü JNI üzerinden Rust CPU iş yüklerini ve EGL14 / OpenGL ES 3.0 üzerinden offscreen GPU iş yüklerini çalıştırır. Uygulama arka plana geçerse test iptal edilir. Android 10 ve sonrasında sistem ciddi veya daha yüksek termal durum bildirirse ölçüm sonlandırılır. Her modun son 50 tamamlanmış sonucu yerelde saklanır.

> **Not:** `v0.8.0-beta` ile 4 sekmeli (**Normal · Modern · GPU · Stres**) yapıya geçilmiştir. Yeni **GPU Modu** VSync sınırı olmadan offscreen OpenGL ES 3.0 FBO’larda 4 gerçekçi grafik iş yükünü ölçer ve gerçek grafik işlemci adını (`Adreno`, `Xclipse`, `Mali`) gösterir.

## GPU Modu • yaklaşık 18 saniye (Offscreen OpenGL ES 3.0)

Ekran yenileme hızı (VSync) sınırına takılmamak için özel offscreen EGL Pbuffer + FBO üzerinde çalışır ve sürücü optimizasyonlarıyla hile yapılmaması için her karede `glFinish()` + `glReadPixels` doğrulaması uygular:

1. **Işın İzleme:** 512×512 3B SDF ışın izleme, yumuşak gölge ve yansıma
2. **Gölgelendirici:** 1024×1024 64 adımlı yoğun FP32 ALU/trigonometrik gölgelendirici
3. **Doku & Bellek:** 1024×1024 RGBA8 4 geçişli 25-örnekli doku bant genişliği filtresi
4. **Geometri:** 65.536 örnekli 3B üçgen sahnesi ve derinlik tamponu (`glDrawArraysInstanced`)

## Modern Mod • yaklaşık 35 saniye (Burst + Donanım ISA)

`/proc/self/auxv` ve `/proc/cpuinfo` üzerinden işlemcinin desteklediği ARM64 donanım komut setleri çalışma zamanında güvenli biçimde algılanır (eski veya ARMv7 cihazlarda bit-birebir yazılım yoluna düşer). Her iş yükü 250 ms ısınma + 3×450 ms patlama ölçümü + 600 ms soğuma molasıyla çalışır; tek ve çok çekirdek arasında 1,5 sn soğuma verilir. Her çalışan 8 MiB doğrudan çalışma tamponunu yeniden kullanır:

1. **Yapay Zekâ:** 256×256 Int8 GEMM (4 tur — donanım `I8MM smmla` → `DotProd sdot` → taşınabilir yol)
2. **Kriptografi:** 2 MiB AES-128-CTR + SHA-256 (donanım `AES`/`SHA2` → yazılım yolu)
3. **Veri & Metin:** 1 MiB yapısal JSON ayrıştırma + CRC32C (donanım `CRC32` → yazılım yolu)
4. **Işın İzleme:** 192×192 3B yansımalı/gölgeli ışın izleme + 512×512 FP32 HDR bulanıklaştırma
5. **Sıkıştırma:** 1 MiB LZ77/LZSS sıkıştırma, açma ve doğrulama
6. **Bellek & Graf:** 8 MiB rastgele önbellek/graf gezisi (1–4 MB L3 önbellek sınırını aşar)

## V0.6 pil gücü ve cihaz bilgisi

Normal ve stres testlerinde saniyede bir Android `BatteryManager` akımı ile son bildirilen pil gerilimi (mV) okunur. Standart **µA** (`10.000–15.000.000 µA`) ve OPPO/Realme/OnePlus gibi üreticilerin bildirdiği **mA** (`50–9.999 mA`) akımları oturum başına otomatik algılanıp kilitlenir; tek hücreli (1S) ve çift hücreli (2S, `2.500–9.500 mV`) pil gerilimleri desteklenir. Harici güç bağlantısı saptanırsa oturum için güç sonucu üretilmez. Android 6–11 cihazlarda işlemci adı için sistem özellikleri (`ro.board.platform`, `ro.mediatek.platform`, `ro.hardware.chipname`) ve `/proc/cpuinfo` yedeği kullanılır.

## Geçmiş ve puanlar

Ana ekranın sağ üstündeki Geçmiş düğmesi tüm kayıtları en yeniden en eskiye sıralar. Normal, Eski profil veya Stres filtresini seçin ve ayrıntılarını görmek için kayda dokunun. Eski kayıtlar da yeni ölçekte gösterilir. Örneğin 50.000 puan artık 1.000 olarak görünür. Oranlar yuvarlanmamış ölçümlerden hesaplanır. İş/s, frekans ve stres yüzdeleri değişmez.

## Pusula CPU v3 • yaklaşık 60 saniye

Önce tek çekirdekte, ardından Android’in uygulamaya bildirdiği çekirdek sayısı kadar iş parçacığında aynı altı iş yükü çalışır. Her çalışan iş parçacığı kendi 4 MiB doğrudan bellek tamponunu yeniden kullanır. Tek çekirdek için önce `cpu_capacity` / `cpuinfo_max_freq` okunur; erişim kapalı veya çekirdekler ayırt edilemiyorsa her çekirdekte kısa aktif kalibrasyon koşularak en hızlı çekirdek belirlenir ve sabitlenir.

1. 1 MiB (`262.144 × u32`) Introsort sıralama + 4.096 ikili arama
2. 256 × 256 FP32 bloklu (4×4 NEON dostu) matris çarpımı
3. 1024 × 1024 (1 MP) gri görüntüde Gaussian bulanıklaştırma ve Sobel kenar algılama
4. 256 KiB yapısal veride LZ77/LZSS sıkıştırma, açma ve doğrulama
5. 256 cismin 3B etkileşim ve çarpışmalarını 16 adımda hesaplama
6. 512 KiB ChaCha20 + SHA-256 ve 2 MiB rastgele L3/RAM işaretçi gezisi

Her aşamada 500 ms ısınma ve 900 ms’lik beş ölçüm alınır; her çalışanın tamamladığı iş sayısı gerçek geçen nanosaniyeye bölünür ve beş turun ortancası alınır. Altı hızın geometrik ortalamasından CPU v3 puanı üretilir. Önceki V1 (3 test) ve V2 (5 test) kayıtları Eski profil altında kendi ölçekleriyle korunur.

## Stres testi

30, 60 veya 180 saniye boyunca bütün çalışanlar aynı FP32 matris testini tekrarlar. Saniyelik hızlar saklanır. Korunan performans, son beş saniye ortalamasının ilk beş saniye ortalamasına oranıdır. Isınma veya zamanlama nedeniyle %100 üzerine çıkabilir. Düşüşün tek nedeni sıcaklık olmayabilir. Gösterilen sıcaklık bataryaya aittir. Android termal durumu ayrı bir sistem göstergesidir.

## İzleme

Uygulama CPU yüzdesi, süreç CPU süresinin geçen süre ve işlemci sayısına bölünmesiyle hesaplanır. Frekanslar erişilebilen sysfs dosyalarından saniyede bir okunur. Çekirdek dolulukları tüm sistemi kapsar. Android /proc/stat erişimini engelliyorsa Shizuku ile isteğe bağlı, salt okunur bir yardımcı servis kullanılır. Kullanıcı izin vermeden bu servis bağlanmaz. Eksik veriler boş gösterilir. Testler Shizuku olmadan da çalışır.

## V0.3 hazırlık kontrolü ve frekans geçmişi

Uygulama ön planda beklerken pilin sıcaklığı, pil yüzdesi, güç bağlantısı, güç tasarrufu ve Android termal durumu yenilenir. Sistem yükü için iki sayaç okuması gerekir. Erişim yoksa bu değer boş kalır. Ölçüm başlarken en son sistem yüküyle birlikte güncel koşullar kayda alınır. %15 sistem yükü, %20 altı pil veya 38 °C ve üzeri batarya sıcaklığı gibi uyarılar ölçümleri benzer koşullarda tekrarlamaya yardımcı olan uygulama tercihleridir. Bunlar cihazın termal sınırları değildir. Yalnızca Android'in bildirdiği ciddi veya daha yüksek termal durum testi engeller.

Her saniyenin ortasına yakın alınan frekans örnekleri zaman damgası ve Android termal durumuyla saklanır. Frekanslar sistemin bildirdiği anlık MHz değerleridir. Aynı frekans grubundaki çekirdeklerin değerleri eşleşebilir. Normal testte iki aşamanın sınırı gerçek ölçüm saatinden gelir. Stres testinde ilk ve son beş saniyede ortak verisi bulunan çekirdekler karşılaştırılır. %5 ve üzeri frekans değişimi ayrıca yorumlanır. Bu oran iş/s üzerinden hesaplanan performans koruma oranından bağımsızdır. Termal neden yalnızca frekansa bakılarak belirlenemez.

Tanı verisi olmayan eski ölçümlerin puanları aynen korunur. V0.3 CPU v2 iş yüklerini ve hesaplama yöntemini değiştirmez.

## Derleme ve doğrulama

JDK 17+, Android SDK 37 ve Rust stable kullanın. SDK konumunu ANDROID_HOME veya local.properties ile belirtin.

```powershell
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
cargo test --manifest-path native/Cargo.toml --release --locked
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

Gradle, Rust kitaplıklarını release ayarlarıyla derler. BenchDeviceTest tam ölçümü çalıştırır ve sadece saveRun=yes verilirse sonucu geçmişe ekler. Debug uygulamasında tamamlanan son ön plan ölçümünü incelemek için python tools/front.py ADB_YOLU SERI komutunu kullanın. Ayrı motor ölçümü için test APK'sını da kurup python tools/load.py ADB_YOLU SERI ve python tools/report.py çalıştırın. İkinci rapor Xiaomi 17'nin sekiz çekirdekli, iki frekans gruplu düzenini varsayar.
