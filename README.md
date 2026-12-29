# Pusula Bench 0.6.0-beta

Android 6.0 ve üzeri için çevrimdışı CPU ölçümü. Kotlin ve Compose arayüzü JNI üzerinden Rust iş yüklerini çalıştırır. Uygulama arka plana geçerse test iptal edilir. Android 10 ve sonrasında sistem ciddi veya daha yüksek termal durum bildirirse ölçüm sonlandırılır. Her modun son 50 tamamlanmış sonucu yerelde saklanır.

> **Not:** Bu sürüm erken beta (`v0.6.0-beta`) aşamasındadır. V0.6 ile **Pusula CPU v3** motoru gelmiştir: 1 baytlık `memset` darboğazı kaldırılmış, iş yükleri L2/L3/RAM kullanan 4 MiB çalışma tamponuna taşınmış, 6. iş yükü (**Kripto & Bellek**) eklenmiş, `/sys` kapalı cihazlarda aktif çekirdek kalibrasyonu ve OPPO/Realme `mA` + 2S pil gücü desteği eklenmiştir.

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
