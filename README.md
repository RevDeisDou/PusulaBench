# Pusula Bench 0.5.1-beta

Android 6.0 ve üzeri için çevrimdışı CPU ölçümü. Kotlin ve Compose arayüzü JNI üzerinden Rust iş yüklerini çalıştırır. Uygulama arka plana geçerse test iptal edilir. Android 10 ve sonrasında sistem ciddi veya daha yüksek termal durum bildirirse ölçüm sonlandırılır. Her modun son 50 tamamlanmış sonucu yerelde saklanır.

> **Not:** Bu sürüm erken beta (`v0.5.1-beta`) aşamasındadır ve şu ana kadar fiziksel olarak Xiaomi 17 (Android 16) üzerinde doğrulanmıştır. Android 6.0 (API 23) desteği eklenmiştir (Android 6’da Shizuku devre dışıdır, çekirdek sayaçları doğrudan okunur). MediaTek, Exynos ve eski Android sürümlerinde davranış farklılık gösterebilir.

## V0.5 pil gücü

Normal ve stres testlerinde saniyede bir Android BatteryManager akımı (µA) ile son bildirilen pil gerilimi (mV) okunur. Akımın mutlak değeriyle gerilimin çarpımı 1.000.000.000’a bölünür. Ortalama, geçerli örneklerin aritmetik ortalamasıdır. Tepe, gözlenen en yüksek örnektir. Bu değerler ekran, işlemci ve diğer bileşenler dahil tüm cihazın pilden çektiği tahmini gücü gösterir. Sensörün yenilenme sıklığı nedeniyle kısa sıçramalar yakalanmayabilir.

Harici güç bağlantısı saptanırsa oturum için güç sonucu üretilmez. Desteklenmeyen ölçümler ve olağandışı birimler atlanır. Örnek doğrulama aralığı 10.000–10.000.000 µA ve 2.500–5.000 mV olarak seçilmiştir. Bu aralığın dışındaki cihazlarda sonuç eksik kalabilir. Puanlar güç tüketiminden bağımsızdır. Yeni kayıtlar iki güç değerini içerir, önceki kayıtlara geriye dönük veri eklenmez.

## Geçmiş ve puanlar

Ana ekranın sağ üstündeki Geçmiş düğmesi tüm kayıtları en yeniden en eskiye sıralar. Normal, Eski profil veya Stres filtresini seçin ve ayrıntılarını görmek için kayda dokunun. Eski kayıtlar da yeni ölçekte gösterilir. Örneğin 50.000 puan artık 1.000 olarak görünür. Oranlar yuvarlanmamış ölçümlerden hesaplanır. İş/s, frekans ve stres yüzdeleri değişmez.

## Pusula CPU v2 • yaklaşık 60 saniye

Önce tek iş parçacığında, ardından Android'in uygulamaya bildirdiği işlemci sayısı kadar iş parçacığında aynı beş iş yükü çalışır. ARM64 cihazlarda tek iş parçacığı için en yüksek cpu_capacity değerine sahip çekirdeklerden biri hedeflenir. Kapasite okunamazsa en yüksek cpuinfo_max_freq kullanılır. Sistem izin vermezse çekirdeği Android seçer. Çok çekirdekli test için ayrı bir iş parçacığı havuzu kullanılır. Frekans veya güç ayarı değiştirilmez.

1. 4096 adet 32 bit işaretsiz tamsayıyı Shell sort ile sıralama
2. 64 × 64 FP32 matrislerde üç tur çarpma
3. 128 × 128 görüntüde iki tur bulanıklaştırma ve Sobel kenar algılama
4. 8 KiB veriyi iki kez LZ77/LZSS ile sıkıştırma, açma ve doğrulama
5. 96 cismin üç boyutlu etkileşim ve çarpışmalarını 10 adım boyunca hesaplama

Her aşamada 500 ms ısınma ve 1100 ms süren beş ölçüm vardır. Ortak sürede tamamlanan iş sayısı saniyeye çevrilir. Her iş yükünün ortanca hızı alınır. Beş hızın geometrik ortalaması 50’ye bölünür ve en yakın tamsayıya yuvarlanır. En küçük gösterilen puan 1’dir. V1 geçmişi üç iş yüküyle saklanır. Puanları yalnız aynı profil sürümü içinde karşılaştırın. Geekbench ölçeğine çevrilmez.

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
