# Yol Asistanı Nav 🚚🧭

Kamyon, minibüs, motosiklet ve otomobil için **araç tipine özel akıllı rota ve kısıtlama (gabari / alçak zemin / ağırlık sınırı / dar sokak) moturu** içeren; Google Maps / Yandex Navigasyon tarzı arayüze, Türkçe sesli yönlendirmeye ve dahili sürüş simülasyonuna sahip Android navigasyon uygulaması.

- **Dil:** Kotlin
- **Arayüz:** Jetpack Compose (Material 3), tek elle kullanım için tasarlanmış
- **Mimari:** MVVM + katmanlı yapı (`domain`, `data`, `ui`, `service`, `di`)
- **SDK:** minSdk 26, targetSdk 35, compileSdk 37 · Gradle 9.6 (Kotlin DSL) + Version Catalog (`gradle/libs.versions.toml`)
- **Harita:** OSMDroid (OpenStreetMap tabanlı, API anahtarı gerekmez) + gece sürüş filtresi
- **Rota motoru:** Varsayılan `Demo (Çevrimdışı)` İstanbul ağı; tek dokunuşla `Canlı (Valhalla + OSM)` moduna geçilebilir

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
1. **Ana Harita & Arama:** üstte arama çubuğu, tek dokunuşla araç tipi çipleri, kritik araç rozeti (`Kamyon • 4.1m / 18t`), Demo/Canlı mod ve tema düğmeleri, haritada kırmızı (tehlike) / sarı (uyarı) kısıtlama işaretleri. Haritada uzun basma hedef seçer.
2. **Rota Önizleme Paneli (alt panel):** güvenli rota vurgusu, süre/mesafe/tahmini varış, kaçınılan engeller kartı, alternatif rota karşılaştırma kartları, **Navigasyonu Başlat** ve **Rotayı Simüle Et** düğmeleri.
3. **Aktif Navigasyon (Turn-by-Turn):** yüksek kontrastlı dönüş kartı (ok + mesafe + sokak adı), kalan süre, ETA, anlık hız, yuvarlak hız limiti levhası, ilerleme çubuğu, tehlike uyarı bandı, Türkçe TTS anonsları, otomatik gündüz/gece sürüş teması.
4. **Dahili Simülasyon:** harita üzerinde hareket eden araç (gerçek zamanın 8 katı); kamyon seçildiğinde alçak geçitten sapıp alternatif güvenli rotadan gidişi canlı izlenir. “Duraklat / Rotayı Simüle Et” ile kontrol edilir.
5. **Profil Alt Sayfası:** tüm ölçüler için kaydırıcılar ve araca özel anahtarlar.

### Harici servis istemcileri
- `ValhallaRoutingRepository` — `POST /route` (costing `auto`, `motorcycle`, `truck`; truck için height/width/length/weight/axle_load/hazmat), polyline6 çözümü, alternatif rotalar, Türkçe talimatlar. Hata olursa otomatik demo motora düşer.
- `OverpassHazardRepository` — İstanbul sınırlarında `maxheight`, `maxweight`, `maxwidth`, `maxlength`, `smoothness`, `surface`, `height_restrictor` etiketlerini çeker.
- `NominatimGeocodingRepository` — İstanbul içi adres arama (`viewbox` + `bounded=1`).

---

## 2. Mimari ve klasör ağacı

```
YolAsistaniNav/
├── settings.gradle.kts, build.gradle.kts, gradle.properties, local.properties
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
        │   │   │   ├── remote/ApiConfig.kt, HttpClient.kt, ValhallaRoutingRepository.kt
        │   │   │   ├── hazards/OverpassHazardRepository.kt
        │   │   │   ├── geocoding/GeocodingRepositories.kt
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

**Demo senaryosu (varsayılan):** Taksim Meydanı → Büyük İstanbul Otogarı.
- **Kamyon:** kısıtlamasız en hızlı rota Unkapanı Alt Geçidi’nden (2,8 m) geçer; motor bu segmenti eler ve kamyonu Şişli → Okmeydanı → Halıcıoğlu → Küçükköy → Otogar güzergâhına yönlendirir. Panel *“2,8 m alçak geçit (Unkapanı Alt Geçidi)”* kaçınıldı bilgisini gösterir.
- **Minibüs:** aynı 2,8 m alt geçit gabari sınırına takılır; Mecidiyeköy (3,2 m) minibüs için uygundur, ağırlık sınırlı Haliç Köprüsü (12 t) minibüs için uygundur.
- **Otomobil (alçak şasi):** alt geçitteki yüksek kasis, Balat’ın arnavut kaldırımı, Barbaros Bulvarı ve Halıcıoğlu dik rampaları elenir.
- **Motosiklet:** tünel/alt geçitlerden kaçınır, köprüde yan rüzgâr uyarısı alır; E-5 Avcılar Bağlantısı’nın motosiklet yasağına takılmaz (sahil yolu kullanılır).

---

## 3. Kurulum ve Çalıştırma (5 madde)

1. **Android Studio’da aç:** Android Studio → *Open* → `C:\Users\Kullanıcı\Desktop\YolAsistaniNav` klasörünü seç. Gradle senkronizasyonunun bitmesini bekle (ilk açılışta bağımlılıklar indirilir).
2. **Emülatör seç:** Üst araç çubuğundan *Device Manager* → bir Pixel emülatörü (API 26+) başlat; emülatörü *Running Devices*’tan seç.
3. **Çalıştır:** Yeşil ▶ (*Run 'app'*) düğmesine bas. Uygulama Taksim → Otogar demo rotasını otomatik hesaplar. Üstteki çiplerden **Kamyon**’u seç → panelde kaçınılan engeller güncellenir → **Rotayı Simüle Et** ile aracın alçak geçitten sapıp alternatif güvenli rotadan gidişini izle. Konum/bildirim izinleri istendiğinde izin ver.
4. **Kendi API anahtarın / sunucun:** `app/src/main/java/com/yolasistani/nav/data/remote/ApiConfig.kt` dosyasını düzenle — `VALHALLA_BASE_URL` (örn. `https://routes.sunucun.com`), `VALHALLA_API_KEY` (boşsa gönderilmez; `X-API-Key` başlığı olarak eklenir), `OVERPASS_URL`, `NOMINATIM_BASE_URL`. Uygulamada üstteki **“Demo Modu”** rozetine dokunarak **Canlı Mod**’a geç (Valhalla + Overpass + Nominatim; hata olursa otomatik demo moduna düşer). OpenRouteService veya HERE kullanmak istersen `RoutingRepository` arayüzünü uygulayan yeni bir depo yazıp `ServiceLocator.routingCoordinator` içine bağla.
5. **Komut satırından derleme:**
   ```bash
   cd C:\Users\Kullanıcı\Desktop\YolAsistaniNav
   set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
   gradlew.bat assembleDebug
   ```
   APK: `app\build\outputs\apk\debug\app-debug.apk`

### Notlar
- Proje yolu Türkçe karakter (`Kullanıcı`) içerdiği için `gradle.properties` içinde `android.overridePathCheck=true` tanımlıdır.
- Birim testlerini (kısıtlama motoru + demo senaryoları) çalıştırmak için `gradlew.bat testDebugUnitTest` kullanılabilir. Bu makinede Gradle kullanıcı dizini (`C:\Users\Kullanıcı\.gradle`) Türkçe karakter içerdiğinden bazı Java 25 kurulumlarında Gradle test çalıştırıcısı `@argfile` yolunu okuyamaz; bu durumda `set GRADLE_USER_HOME=C:\gradle` (ASCII bir dizin) ile çalıştırın.
- Gece modu: Tema düğmesi `Otomatik → Gündüz → Gece` döngüsünde çalışır. `Otomatik`, sistem koyu teması veya 19:00–06:00 saat aralığında koyu temayı ve haritada koyu karo filtresini etkinleştirir.
- Ön plan servisi (`NavigationForegroundService`, `foregroundServiceType="location"`) navigasyon ekranı açıkken kalıcı bildirim gösterir; ekrandan çıkınca durur. Android 13+ için bildirim izni, Android 14+ için servis yalnızca uygulama ön plandayken başlatılır.
- OpenStreetMap karo kullanım kuralları gereği osmdroid `User-Agent` değeri uygulama paketiyle tanımlanmıştır.
