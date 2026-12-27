# Yol Asistanı — Gizlilik Politikası

Son güncelleme: 27 Aralık 2026

Yol Asistanı ("uygulama"), `com.yolasistani.nav` paket adıyla yayımlanan bir navigasyon ve rota
asistanıdır. Bu politika, uygulamanın hangi verileri nasıl kullandığını açıklar.

## Özet

- **Hesap yok, kayıt yok, reklam yok, analitik yok.**
- Geliştiricinin kendine ait bir sunucusu yoktur; hiçbir veri geliştiriciye gönderilmez veya
  geliştirici tarafından saklanmaz.
- Konum yalnızca rota hesaplama ve navigasyon için cihaz üzerinde kullanılır; rota/arama/trafik
  sorguları için aşağıda listelenen üçüncü taraf harita servislerine iletilir.

## İzinler ve kullanım amaçları

| İzin | Amaç |
|---|---|
| Konum (Yaklaşık / Hassas) | Başlangıç noktası olarak bulunduğunuz yeri haritada göstermek, rota hesaplamak, gerçek GPS ile turn-by-turn navigasyon yapmak ve arama sonuçlarını yakınınıza göre sıralamak. Konum verisi cihazda tutulur; geliştiriciye gönderilmez. |
| İnternet / ağ durumu | Harita karoları, rota hesaplama, adres arama ve trafik bilgisi almak. |
| Bildirimler | Navigasyon sırasında ön plan bildirimi göstermek (Android 13+). |
| Ön plan servisi (konum) | Navigasyon ekranı açıkken konum takibinin kesintisiz sürmesi. |

Konum izni verilmezse uygulama çalışmaya devam eder; rota başlangıcı için harita üzerinden hedef
seçilebilir. İzni istediğiniz zaman telefon ayarlarından kaldırabilirsiniz.

## Cihazda saklanan veriler

Aşağıdaki bilgiler **yalnızca cihazınızda** saklanır, sunucuya gönderilmez:

- Araç profilleri ve tercihler (ölçüler, kaçınma ayarları, tema, seçili araç)
- Son 5 arama hedefi ("Son aramalar" listesi)
- Harita karosu önbelleği

Uygulama verilerini silmek için: Android Ayarlar → Uygulamalar → Yol Asistanı → Depolama → Verileri temizle.

## Üçüncü taraf servisler

Rota, arama, kısıtlama ve trafik verisi almak için aşağıdaki açık/ticari servislere istek yapılır.
İstekler yalnızca gerekli teknik verileri içerir (koordinatlar, aranan metin, uygulama adı); kimliğinizi
tanımlayan bir bilgi (ad, e-posta, cihaz kimliği) gönderilmez.

| Servis | Veri | Amaç |
|---|---|---|
| OpenStreetMap tabanlı açık kaynak rota servisi (FOSSGIS) | Başlangıç/varış koordinatları, araç ölçüleri | Rota ve alternatif rota hesaplama |
| OpenStreetMap Nominatim | Aranan adres metni, yaklaşık konum | Adres/yer arama |
| OpenStreetMap Overpass | İstanbul sınır kutusu | Alçak geçit / ağırlık sınırı gibi kısıtlama noktaları |
| OpenStreetMap karo sunucuları | Harita görüntülenen bölge | Harita görüntüsü |
| TomTom Traffic Flow | Rota üzerindeki noktalar (yalnızca trafik özelliği açıksa) | Anlık trafik akışı (renkli rota) |

Bu servislerin veri işleme uygulamaları kendi gizlilik politikalarına tabidir:
OpenStreetMap Foundation (osmfoundation.org/privacy) ve TomTom (tomtom.com/privacy).

## Çocukların gizliliği

Uygulama çocuklara yönelik değildir ve bilerek hiçbir kişisel veri toplamaz.

## Değişiklikler

Bu politika güncellenirse yeni sürüm aynı adreste yayımlanır ve "Son güncelleme" tarihi değiştirilir.

## İletişim

Sorularınız için: https://github.com/cengi7/yolasistaninav/issues
