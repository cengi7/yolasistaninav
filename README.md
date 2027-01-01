# Yol Asistanı Nav 🚚🧭

Kamyon, minibüs, motosiklet ve otomobil için **araç tipine özel akıllı rota ve kısıtlama (gabari / alçak zemin / ağırlık sınırı / dar sokak) moturu** içeren; Google Maps / Yandex Navigasyon tarzı arayüze, Türkçe sesli yönlendirmeye ve dahili sürüş simülasyonuna sahip Android navigasyon uygulaması.

- **Dil:** Kotlin
- **Arayüz:** Jetpack Compose (Material 3), tek elle kullanım için tasarlanmış
- **Mimari:** MVVM + katmanlı yapı (`domain`, `data`, `ui`, `service`, `di`)
- **SDK:** minSdk 26, targetSdk 35, compileSdk 37 · Gradle 9.6 (Kotlin DSL) + Version Catalog (`gradle/libs.versions.toml`)
- **Harita:** OSMDroid (OpenStreetMap tabanlı, API anahtarı gerekmez) + **seçilebilir 6 harita görünümü**: Otomatik, Standart (OSM), Gece (Esri Dark Gray Canvas — siyah renk filtresi değil, yazıları okunaklı gerçek koyu karo; sokak adları şeffaf Reference katmanından gelir), Açık (Esri Light Gray Canvas + Reference), Uydu (Esri World Imagery), Arazi/Topo (OpenTopoMap). Tüm harita kaynakları API anahtarı gerektirmez. Harita yazıları ekran yoğunluğuna göre ölçeklenir (`setTilesScaledToDpi`), böylece yakınlaşınca sokak isimleri okunur.
- **Harita etkileşimi:** Kullanıcı haritayı elle sürüklediğinde/yakınlaştırdığında ana ekranda **“Konumuma dön”**, navigasyonda **“Beni takip et”** düğmesi çıkar (otomatik takip duraklar, tek dokunuşla araç ortalanır). GPS güncellemeleri artık rota sığdırmayı tetiklemez; parmakla yakınlaştırılan harita kendiliğinden küçülmez.
- **Konum:** Başlangıç noktası telefonun **gerçek GPS konumudur** (haritada mavi nokta). Konum kaynağı: Google Play Services **Fused Location Provider** (GPS + Wi-Fi + baz istasyonu; bina içinde/soğuk başlangıçta hızlı sabitler) ve yedeğinde Android `LocationManager`. Android 12+'da izin "Hassas konum" seçilmelidir; "Yaklaşık" seçilirse uygulama uyarı gösterir. Konum kapalıysa rozet "Konum kapalı" der, dokununca konum ayarları açılır.
- **Rota motoru:** Varsayılan `Canlı (İnternet + OSM)` — gerçek sokak ağında birincil rota + 2 alternatif rota, süre/mesafe/ETA. Tek dokunuşla `Demo (Çevrimdışı)` İstanbul ağına geçilebilir; canlı mod erişilemezse otomatik demo motora düşülür (konum İstanbul merkez dışındaysa uydurma rota üretilmez, uyarı gösterilir).
- **Trafik renkleri (isteğe bağlı, TomTom):** `ApiConfig.kt` içindeki `TOMTOM_API_KEY` doldurulursa rota çizgisi **gerçek anlık trafik akışına** göre boyanır: **yeşil** (akıcı, anlık hız ≥ serbest akış hızının %80'i), **sarı** (hafif, %60-80), **turuncu** (yoğun, %40-60), **kırmızı** (ağır/ kapalı, <%40). Anahtar boşsa hiçbir istek yapılmaz, rota mavi kalır — uygulama asla uydurma trafik rengi göstermez. Anahtar developer.tomtom.com'dan ücretsiz alınır (ücretsiz katman ~2.500 istek/gün); rota başına en fazla 24 örnek (~600 m'de bir) istenir, sonuç oturum boyunca önbelleklenir; panelde renk lejantı "Trafik: TomTom" notuyla görünür. Renkler hem rota önizlemede hem aktif navigasyonda uygulanır.
- **Arama:** Gerçek OpenStreetMap sonuçları — **Photon** (yazarken tamamlama + işletme/POI araması) ve **Nominatim** (adres) paralel çağrılıp tek listede puanlanır. Sokak/cadde, mahalle + sokak, apartman adı, plaza/şirket/AVM ve kafe/restoran/market/eczane gibi işletmeler aranabilir; sonuçlar tür rozetiyle listelenir (Kafe, Şirket / Ofis, AVM…). Türkçe karakter ve büyük/küçük harf farkı gözetilmez ("atasehir" = "Ataşehir"), kısaltmalar açılır ("kıble sk." → "kıble Sokak"), ekleri ("Ataşehir'de", "Kadıköydeki") ve küçük yazım hatalarını tolere eder. Çok kelimeli sorguda ilk tur zayıf kalırsa ilk/son kelime il/ilçe/mahalle çıpası olarak çözülür, kalan kelimeler o bölgenin çevresinde aranır (örn. "ataşehir fortis" → Ataşehir çevresinde Fortis). Kullanıcı konumu sonuç sıralamasında mesafe bonusu verir. Seçilen hedef haritada **damalı bitiş çizgisi bayrağıyla** işaretlenir, harita başlangıç ve hedefi çerçeveler; "Başla" ile navigasyon başlar. Koda gömülü demo yer listesi (Taksim, Eminönü…) aramada kullanılmaz. Arama kutusu boşken dokununca son 5 aranan hedefi "Son aramalar" olarak gösterir (DataStore'da saklanır).

---

## 1. Özellikler

### Araç profilleri ve akıllı kısıtlama motoru
| Araç | Varsayılan ölçüler | Öne çıkan kurallar |
|---|---|---|
| Otomobil | 1.5 m yükseklik, 1.6 t | Alçak şasi / bozuk zemin / dik rampa / yüksek kasis kaçınma |
| Motosiklet | 1.4 m, 0.3 t | Tünelden kaçınma, otoyol/köprü tercihi, köprüde yan rüzgâr uyarısı, motosiklet yasaklı yol |
| Minibüs | 2.8 m gabari, 3.5 t | Dar sokak ve keskin dönüş kaçınma, düşük alt geçit kontrolü |
| Kamyon / TIR | 4.1 m gabari, 18 t, 10 t dingil | maxheight / maxweight / maxwidth / maxlength, kamyon yasağı ve yasak saatleri (07-10 / 17-20), tehlikeli madde tünel yasağı |

- Tüm ölçüler ve tercihler **profil sayfasından** (dişli ikonu) değiştirilebilir ve **DataStore** ile kalıcı saklanır.
- `ConstraintAvoidanceEngine` her yol kesimini değerlendirir: ihlal edilen segmentler **elenir**, tercihe aykırı ama yasal segmentler maliyet çarpanıyla cezalandırılır, sürüş uyarıları adımlara eklenir.
- Rota sonucu: **“Aracınız İçin En Güvenli Rota”** (önerilen) + alternatif güvenli rotalar + kısıtlı **“En Hızlı Rota”** (neden kaçınıldığını göstermek için ihlalleriyle birlikte).
- Kısıtlama nedeniyle rota değiştiyse kullanıcıya *“Alçak geçit/kısıtlama nedeniyle alternatif güvenli rota oluşturuldu”* bilgisi ve kaçınılan engeller kartı gösterilir.

### Ekranlar
1. **Ana Harita & Arama:** üstte arama çubuğu (kutu boşken son 5 arama; yazarken konumunuza yakın adres sonuçları), tek dokunuşla araç tipi çipleri, kritik araç rozeti (`Kamyon • 4.1m / 18t`), **GPS durum rozeti** (`GPS ±12 m` / `GPS aranıyor…` / `Hassas konum izni` / `Konum kapalı`; sabitlenince dokununca harita konumunuza gider), Demo/Canlı mod ve tema düğmeleri, sağ altta "konumuma git" düğmesi, haritada kırmızı (tehlike) / sarı (uyarı) kısıtlama işaretleri ve kullanıcının gerçek konumu (mavi nokta). Haritada uzun basma hedef seçer.
2. **Rota Önizleme Paneli (alt panel):** Uygulama açılışında **hedef seçili değildir**, rota otomatik hesaplanmaz; "Nereye gidiyoruz?" paneli görünür (istenirse oradaki Demo Rotası düğmesi Taksim → Otogar demo ağını yükler). Hedef seçilince: başlangıç (`Mevcut Konumum` veya Taksim) → hedef, süre/mesafe/tahmini varış, kaçınılan engeller kartı, yatay kaydırılabilir **alternatif rota karşılaştırma kartları** (her biri kendi süresi, mesafesi ve önerilene göre farkıyla — "3 dk daha uzun, 1,2 km daha kısa" / "Benzer süre ve mesafe"; birine dokununca haritada seçilir ve harita o rotaya sığar) ve tek **Başla** düğmesi (gerçek GPS ile navigasyon). **Bilgi kartı küçültülebilir:** kartın üstündeki tutamak aşağı çekilince (veya karta dokunulunca) panel kapanır, harita genişler; yukarı çekilince / tekrar dokunulunca detaylar ve alternatif rotalar açılır. **Başla** düğmesi kart küçültüldüğünde de görünür kalır. Başlangıç ve hedef aynı noktadaysa 0 metrelik rota yerine "farklı bir hedef seçin" uyarısı çıkar.
3. **Aktif Navigasyon (Turn-by-Turn):** üstte kompakt dönüş çubuğu (ok + mesafe + talimat; sağdaki ✕ navigasyonu bitirir), tehlike/uyarı bantları, altta yalnızca **kalan süre, kalan mesafe, varış saati, anlık hız ve hız limiti levhası** (buton/ses metni yok; harita daha geniş görünür), Türkçe TTS anonsları, otomatik gündüz/gece sürüş teması. Haritayı elle kaydırırsanız otomatik takip duraklar ve **“Beni takip et”** düğmesi çıkar; dokununca araç ortalanır ve takip geri açılır. Hedefe varınca "Hedefe ulaştınız – Navigasyonu Bitir" düğmesi çıkar; Bitir veya ✕ ile ana ekrana dönünce önceki hedef/rota temizlenir ve yeni rota aramasına hazır "Nereye gidiyoruz?" paneli gelir.
4. **Dahili Simülasyon (arayüzden kaldırıldı):** Simülasyon motoru kodda durur (`NavigationViewModel.startSimulation`) ancak arayüzde düğmesi yoktur; navigasyon gerçek GPS ile yürütülür.
5. **Profil Alt Sayfası:** tüm ölçüler için kaydırıcılar ve araca özel anahtarlar.

### Harici servis istemcileri
- `LiveRoutingRepository` — açık kaynak, OpenStreetMap tabanlı canlı rota servisi istemcisi: `POST /route` (costing `auto`, `motorcycle`, `truck`; truck için height/width/length/weight/axle_load/hazmat), polyline6 çözümü, alternatif rotalar, Türkçe talimatlar.
  - **Çoklu sunucu yedeği:** Valhalla sunucuları (`ApiConfig.VALHALLA_BASE_URLS`) sırayla denenir; hepsi yanıt vermezse otomobil/motosiklet için OSRM yedek sunucuları (`ApiConfig.OSRM_BASE_URLS`) devreye girer — yolda giderken rota servisi çöktüğünde navigasyon açılmaz kalmaz. Kullanıcıya teknik hata metni değil anlaşılır Türkçe mesaj gösterilir ("Rota servisine şu anda ulaşılamıyor… Tekrar Dene").
  - **Alternatif rota kalitesi:** Aday rotanın noktalarının ≥%85'i mevcut rotanın 80 m yakınından geçiyorsa kopya sayılır ve dışarıda bırakılır; gerçekten farklı güzergâhlar listelenir.
  - **Rota tercihleri:** Otomobilde ana arter/otoyol ağırlığı yüksek, ara sokak ("living street") ağırlığı düşük tutulur (`use_highways`, `use_living_streets`, `shortest=false`) — alışılmış ana güzergâha yakın rotalar.
  - Yolda GPS değişimiyle yapılan yeniden hesap başarısız olursa **mevcut rota korunur** (rota bir anda kaybolmaz).
- `OverpassHazardRepository` — İstanbul sınırlarında `maxheight`, `maxweight`, `maxwidth`, `maxlength`, `smoothness`, `surface`, `height_restrictor` etiketlerini çeker.
- `NominatimGeocodingRepository` — Türkiye geneli adres/yer arama (`countrycodes=tr`, kullanıcı konumu `viewbox` önceliği, kategori çözümleme; kullanım kuralları için 1,1 sn'lik istek aralığı).
- `PhotonGeocodingRepository` — yazarken tamamlama ve işletme/POI araması (kafe, plaza, şirket, market, otel…); kullanıcı konumuna `lat/lon/zoom` önceliği, Türkiye dışı sonuçlar ayıklanır.
- `SmartGeocodingRepository` + `SearchQueryNormalizer` / `SearchRanker` — iki kaynağı birleştirir; Türkçe normalizasyon, kısaltma açma, ek/ yazım hatası toleransı, puanlama, kopya ayıklama ve "ilçe + işletme" gibi çok kelimeli sorgularda konum çıpalı ikinci arama turu.

---

## 2. Mimari ve klasör ağacı

```
YolAsistaniNav/
├── settings.gradle.kts, build.gradle.kts, gradle.properties
├── gradle/libs.versions.toml, gradle/wrapper/...
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml            # konum, internet, ağ durumu, ön plan servisi izinleri
        │   ├── java/com/yolasistani/nav/
        │   │   ├── YolAsistaniApp.kt          # Application: ServiceLocator + osmdroid yapılandırması
        │   │   ├── MainActivity.kt            # edge-to-edge, tema (gündüz/gece otomatik), NavHost
        │   │   ├── di/ServiceLocator.kt        # bağımlılıklar + NavigationSession
        │   │   ├── domain/
        │   │   │   ├── model/                  # Models.kt (VehicleProfile, MapHazard, RoadEdge, RouteOption...), Formatters.kt
        │   │   │   ├── engine/ConstraintAvoidanceEngine.kt
        │   │   │   └── repository/Repositories.kt   # RoutingRepository, HazardRepository, GeocodingRepository, SettingsRepository
        │   │   ├── data/
        │   │   │   ├── demo/DemoNetworkData.kt      # İstanbul demo ağı: 21 düğüm, 28 kenar, 14 kısıtlama noktası, 21 yer
        │   │   │   ├── routing/DemoRoutingRepository.kt   # Dijkstra + kısıtlama eleme + adım/kaçınılan engel üretimi
        │   │   │   ├── remote/ApiConfig.kt, HttpClient.kt, LiveRoutingRepository.kt
        │   │   │   ├── location/DeviceLocationTracker.kt   # gerçek GPS konumu (Fused Location + LocationManager)
        │   │   │   ├── traffic/TomTomTrafficRepository.kt   # rota trafik rengi (TomTom Traffic Flow)
        │   │   │   ├── hazards/OverpassHazardRepository.kt
        │   │   │   ├── geocoding/GeocodingRepositories.kt   # Nominatim + Photon + akıllı birleştirme
        │   │   │   ├── geocoding/SearchQuery.kt             # Türkçe normalizasyon, kısaltma, puanlama
        │   │   │   ├── profile/DataStoreSettingsRepository.kt
        │   │   │   ├── tts/TtsManager.kt
        │   │   │   └── Coordinators.kt              # mod seçimi + demo fallback
        │   │   ├── service/NavigationForegroundService.kt   # ön plan servisi + bildirim
        │   │   └── ui/
        │   │       ├── AppNavHost.kt
        │   │       ├── theme/ (Color.kt, Theme.kt, Type.kt)
        │   │       ├── components/OsmMapView.kt      # osmdroid MapView + MapController (rota, tehlike, araç, gece filtresi)
        │   │       ├── home/ (HomeViewModel.kt, HomeScreen.kt, ProfileSheet.kt)
        │   │       └── navigation/ (NavigationViewModel.kt, NavigationScreen.kt)
        │   └── res/ (drawable ikonlar, mipmap adaptive icon, values, xml yedekleme kuralları)
        └── test/java/com/yolasistani/nav/   # ConstraintEngineTest, DemoScenarioTest
```

**Demo senaryosu (üstteki rozetten `Demo Modu` seçildiğinde):** Taksim Meydanı → Büyük İstanbul Otogarı.
- **Kamyon:** kısıtlamasız en hızlı rota Unkapanı Alt Geçidi’nden (2,8 m) geçer; motor bu segmenti eler ve kamyonu Şişli → Okmeydanı → Halıcıoğlu → Küçükköy → Otogar güzergâhına yönlendirir. Panel *“2,8 m alçak geçit (Unkapanı Alt Geçidi)”* kaçınıldı bilgisini gösterir.
- **Minibüs:** aynı 2,8 m alt geçit gabari sınırına takılır; Mecidiyeköy (3,2 m) minibüs için uygundur, ağırlık sınırlı Haliç Köprüsü (12 t) minibüs için uygundur.
- **Otomobil (alçak şasi):** alt geçitteki yüksek kasis, Balat’ın arnavut kaldırımı, Barbaros Bulvarı ve Halıcıoğlu dik rampaları elenir.
- **Motosiklet:** tünel/alt geçitlerden kaçınır, köprüde yan rüzgâr uyarısı alır; E-5 Avcılar Bağlantısı’nın motosiklet yasağına takılmaz (sahil yolu kullanılır).

---

## 3. Kurulum ve Çalıştırma (5 madde)

1. **Telefona kur:** `app\build\outputs\apk\debug\app-debug.apk` dosyasını telefona kopyalayıp aç (bilinmeyen kaynaklara izin ver) ya da USB hata ayıklama açıkken:
   `adb install -r app\build\outputs\apk\debug\app-debug.apk`
   (APK repoda saklanmaz; her sürümde derlenir.)
2. **Açılış:** İlk açılışta **konum izni** istenir → "Uygulama kullanımdayken izin ver" ve **"Hassas konum"** seç (Yaklaşık seçilirse rozet "Hassas konum izni" olur, dokunup hassasa çevir). Üstte **GPS ±X m** rozeti çıkınca başlangıç telefonun bulunduğu yerdir (`Mevcut Konumum`) ve haritada mavi nokta görünür. Varsayılan hedef Büyük İstanbul Otogarı'dır; panelde bu rotanın süresi, mesafesi ve alternatif rota kartları otomatik gelir.
3. **Hedef seç:** Arama çubuğuna sokak, adres, mahalle + sokak ya da işletme/plaza adı yaz (örn. "1121. Sokak", "Kıble Sokak Ataşehir", "Ataşehir Fortis", "Kahve Dünyası Kadıköy") — kullanıcının konumuna yakın sonuçlar üstte, işletmeler tür rozetiyle (Kafe, AVM, Şirket / Ofis…) listelenir. Sonucu seçince hedef haritada **damalı bitiş çizgisi bayrağıyla** işaretlenir ve harita başlangıç–hedefi çerçeveler; rota birincil + alternatif kartlarla anında güncellenir. Haritada bir noktaya **uzun basarak** da hedef seçilebilir. Arama çubuğu boşken dokununca son 5 aranan hedef listelenir.
4. **Başla / Bitir:** **Başla** gerçek GPS ile turn-by-turn navigasyonu başlatır (ekranı kapatmasan iyi olur; ön plan bildirimi açılır). Navigasyon ekranında sağ üstteki ✕ kapatır; hedefe varınca çıkan **Navigasyonu Bitir** düğmesi de aynı işi yapar. Her iki durumda ana ekrana dönülür, önceki rota temizlenir ve yeni hedef arayabilirsin.
5. **Kendi API anahtarın / sunucun & derleme:** `app/src/main/java/com/yolasistani/nav/data/remote/ApiConfig.kt` dosyasını düzenle — `ROUTING_BASE_URL` (varsayılan herkese açık açık kaynak rota sunucusu), `ROUTING_API_KEY` (boşsa gönderilmez), `OVERPASS_URL`, `NOMINATIM_BASE_URL`, `PHOTON_BASE_URL`, `TOMTOM_API_KEY` (trafik renkleri için; boşsa kapalı). Komut satırından derleme (Android Studio'nun kendi JDK'sı yeterli):
   ```bash
   set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
   set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk
   gradlew.bat assembleDebug
   ```
   APK: `app\build\outputs\apk\debug\app-debug.apk`. Alternatifler: rota servisi yanıtında `alternates` gelmezse birincil rotanın orta noktaları `exclude_locations` ile hariç tutularak 2 farklı güzergâh daha istenir (`LiveRoutingRepository.generateAlternatives`).

## 4. Google Play yayını (AAB)

- **İmza anahtarı (upload key):** `C:\Users\MrX\Desktop\Navigasyon-ekstra\keystore\yolasistaninav-upload.jks`
  (alias `upload`; şifre ve tüm bilgiler aynı klasördeki `ONEMLI-upload-bilgileri.txt` dosyasında).
  Proje kökündeki `keystore.properties` bu dosyayı Gradle'a verir; her ikisi de `.gitignore`'dadır,
  repoya girmez. **Bu dosya ve şifre kaybolursa Play'e yeni sürüm yüklenemez — yedekleyin.**
- **TomTom trafik anahtarı:** yerel `local.properties` dosyasına `TOMTOM_API_KEY=...` satırı eklenir
  (veya `set TOMTOM_API_KEY=...`); Gradle `BuildConfig.TOMTOM_API_KEY` içine gömer, repoya yazılmaz.
- **AAB üretme:**
  ```bash
  set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
  set ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk
  gradlew.bat bundleRelease
  ```
  Çıktı: `app\build\outputs\bundle\release\app-release.aab` (imzalı; Play Console'a bunu yükle).
  Telefonda yandan kurulum için imzalı APK: `app\build\outputs\apk\release\app-release.apk`.
- **Play Console gereksinimleri (elle yapılacaklar):** geliştirici hesabı (tek seferlik 25 USD), uygulama
  adı/açıklaması, 512×512 ikon ve 1024×500 görsel, gizlilik politikası bağlantısı
  (`PRIVACY.md` → `https://github.com/cengi7/yolasistaninav/blob/main/PRIVACY.md`), Veri Güvenliği
  formu (konum: uygulama işlevi; toplama yok; cihazda saklama), içerik derecelendirmesi anketi,
  hedef kitle seçimi, ilk sürüm için test/inceleme.
- **Play kuralları notu:** açık kaynak rota motoru adını uygulamada yazmak zorunlu değildir; Play
  politikaları rota motoru markasıyla ilgilenmez. Uygulama tek bir açık/yetkili servisi kullanır.
  TomTom ücretsiz katmanı geliştirme/kişisel kullanım içindir; ticari olarak yayımlarken TomTom
  lisans şartlarını kontrol edin (gerekirse trafik anahtarını boş bırakın, uygulama renksiz devam eder).

### Notlar
- Proje yolu Türkçe karakter (`Kullanıcı`) içerdiği için `gradle.properties` içinde `android.overridePathCheck=true` tanımlıdır.
- Birim testlerini (kısıtlama motoru + demo senaryoları) çalıştırmak için `gradlew.bat testDebugUnitTest` kullanılabilir. Bu makinede Gradle kullanıcı dizini (`C:\Users\Kullanıcı\.gradle`) Türkçe karakter içerdiğinden bazı Java 25 kurulumlarında Gradle test çalıştırıcısı `@argfile` yolunu okuyamaz; bu durumda `set GRADLE_USER_HOME=C:\gradle` (ASCII bir dizin) ile çalıştırın.
- Gece modu: Tema düğmesi `Otomatik → Gündüz → Gece` döngüsünde çalışır. `Otomatik`, sistem koyu teması veya 19:00–06:00 saat aralığında koyu temayı etkinleştirir. Harita görünümü ayrıca `Harita: …` rozetinden seçilir (Otomatik / Standart / Gece (Koyu) / Açık (Sade) / Uydu / Arazi) ve DataStore'da saklanır. Koyu harita ters çeviren renk filtresi kullanmaz; Esri Dark Gray Canvas karoları ve şeffaf Reference (yazı) katmanıyla sokak yazılarını okunur tutar. (CARTO basemap servisi API anahtarı zorunlu hale geldiği için kaldırıldı.)
- Ön plan servisi (`NavigationForegroundService`, `foregroundServiceType="location"`) navigasyon ekranı açıkken kalıcı bildirim gösterir; ekrandan çıkınca durur. Android 13+ için bildirim izni, Android 14+ için servis yalnızca uygulama ön plandayken başlatılır.
- OpenStreetMap karo kullanım kuralları gereği osmdroid `User-Agent` değeri uygulama paketiyle tanımlanmıştır.
- Konum izleyici (`DeviceLocationTracker`) uygulama süreci boyunca aktiftir; hem ana ekran (başlangıç + mavi nokta) hem navigasyon ekranı aynı akışı paylaşır.
- Taze GPS sabitlemesi beklemede kalırsa telefonun son bilinen konumu (en fazla 2 saat eski; "Son bilinen konum (X dk önce)" notuyla) başlangıç olarak kullanılır; "konumuma git" düğmesine basmak anında taze sabitleme ister (Fused: yüksek doğruluk + düşük güç/Wi-Fi, ayrıca LocationManager son bilinen taraması). 15+10 sn içinde sabitleme gelmezse telefon ayarları için yönlendirici mesaj gösterilir.
- Adres araması Nominatim kullanım kurallarına uyar: 450 ms debounce + `User-Agent` başlığı + en az 1,1 sn istek aralığı; sonuçlar `countrycodes=tr` ile sınırlıdır. Photon ve Nominatim paralel çağrılır; Photon yanıt vermezse Nominatim sonuçları tek başına kullanılır.
