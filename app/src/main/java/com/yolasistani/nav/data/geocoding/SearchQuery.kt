package com.yolasistani.nav.data.geocoding

import com.yolasistani.nav.domain.model.LatLng
import com.yolasistani.nav.domain.model.Place
import com.yolasistani.nav.domain.model.PlaceCategory
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

/**
 * Kullanıcının yazdığı adres/yer sorgusunu arama servislerine hazırlar ve karşılaştırma için sadeleştirir.
 *
 * Türkçe'ye özgü durumlar:
 *  - Büyük/küçük harf ve Türkçe karakter farkı gözetilmez: "ATAŞEHİR" = "ataşehir" = "atasehir".
 *  - Yaygın kısaltmalar açılır: "kıble sk" → "kıble Sokak", "bağdat cd." → "bağdat Caddesi".
 *  - Yönelme/bulunma ekleri eşleştirmede soyulur: "ataşehir'de", "kadıköydeki" → "atasehir", "kadikoy".
 */
object SearchQueryNormalizer {

    /** Tek başına geçen kısaltmaların açılmış hali (anahtar: [fold] edilmiş, noktasız hali). */
    private val abbreviations = mapOf(
        "sk" to "Sokak",
        "sok" to "Sokak",
        "cd" to "Caddesi",
        "cad" to "Caddesi",
        "cadd" to "Caddesi",
        "blv" to "Bulvarı",
        "bul" to "Bulvarı",
        "mh" to "Mahallesi",
        "mah" to "Mahallesi"
    )

    /** Adres türünü belirten, tek başına ayırt edici olmayan kelimeler (eşleşme kalitesi hesabında sayılmaz). */
    private val genericWords = setOf(
        "sokak", "sokagi", "sokakta", "sokaklar", "sok", "sk",
        "caddesi", "cadde", "caddede", "cad", "cd",
        "bulvari", "bulvar", "blv",
        "mahallesi", "mahalle", "mah", "mh",
        "no", "numara", "daire", "kat"
    )

    /**
     * Sorguyu arama servisine gönderilecek hale getirir: baştaki/sondaki boşluklar ve fazla boşluklar
     * temizlenir, kısaltmalar tam kelimeye çevrilir. Boş sorgu için "" döner.
     */
    fun prepare(raw: String): String {
        val collapsed = raw.trim().replace(Regex("\\s+"), " ")
        if (collapsed.isEmpty()) return ""
        return collapsed.split(' ')
            .map { rawToken ->
                val cleaned = rawToken.trim(',', ';', ':', '"', '(', ')', '\'')
                val key = fold(cleaned).replace(" ", "")
                abbreviations[key] ?: cleaned
            }
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    /**
     * Metni karşılaştırma için sadeleştirir: küçük harf, Türkçe karakterler ASCII karşılığı,
     * noktalama işaretleri boşluğa dönüşür (kesme işareti kelimeyi bölmez: "ataşehir'de" → "atasehirde").
     */
    fun fold(text: String): String {
        val mapped = buildString { for (c in text) append(turkishFold(c)) }
        val decomposed = Normalizer.normalize(mapped, Normalizer.Form.NFD)
        val out = StringBuilder()
        var pendingSpace = false
        for (c in decomposed) {
            when {
                // Birleşik aksan işaretleri (é → e + ´) atılır
                c.code in 0x0300..0x036F -> Unit
                c.isLetterOrDigit() -> {
                    if (pendingSpace && out.isNotEmpty()) out.append(' ')
                    out.append(c.lowercaseChar())
                    pendingSpace = false
                }
                c == '\'' || c == '’' || c == '`' -> Unit
                else -> pendingSpace = true
            }
        }
        return out.toString()
    }

    /** [fold] edilmiş, ekleri soyulmuş kelime listesi. */
    fun tokens(text: String): List<String> =
        fold(text).split(' ').filter { it.isNotBlank() }.map { stripLocativeSuffix(it) }

    /** Adres türü kelimeleri (sokak, caddesi, no…) çıkarılmış ayırt edici kelimeler. */
    fun significantTokens(text: String): List<String> =
        tokens(text).filter { it !in genericWords }

    /**
     * "ataşehirde", "kadıköydeki" gibi ekli kelimelerden yönelme/bulunma ekini soyup kökü döndürür.
     * Yalnızca kelime yeterince uzunsa çalışır (ör. "plaza", "ankara" bozulmaz).
     */
    fun stripLocativeSuffix(token: String): String {
        for (suffix in locativeSuffixes) {
            if (token.length > suffix.length + 5 && token.endsWith(suffix)) {
                return token.dropLast(suffix.length)
            }
        }
        return token
    }

    private fun turkishFold(c: Char): Char = when (c) {
        'İ', 'I', 'ı', 'i' -> 'i'
        'Ş', 'ş' -> 's'
        'Ğ', 'ğ' -> 'g'
        'Ü', 'ü', 'Û', 'û' -> 'u'
        'Ö', 'ö' -> 'o'
        'Ç', 'ç' -> 'c'
        'Â', 'â' -> 'a'
        'Î', 'î' -> 'i'
        else -> c
    }

    private val locativeSuffixes = listOf(
        "ndeki", "ndaki", "deki", "daki", "teki", "taki",
        "den", "dan", "ten", "tan",
        "de", "da", "te", "ta",
        "ye", "ya", "e", "a"
    )
}

/**
 * Adres/yer arama sonuçlarını kullanıcının yazdığı metne ve konumuna göre puanlar, sıralar, kopyaları ayıklar.
 * Hem Nominatim hem Photon sonuçları aynı [Place] listesinde birleştirilip burada tek sıraya dizilir.
 */
object SearchRanker {

    private const val FUZZY_THRESHOLD = 0.72
    private const val STRONG_THRESHOLD = 0.85
    private val addressWords = setOf(
        "sokak", "sokagi", "sok", "sk", "caddesi", "cadde", "cad", "cd", "bulvari", "bulvar", "blv"
    )

    /**
     * Sonuçları en iyi eşleşme en üstte olacak şekilde döndürür.
     * [areaAnchor] verilirse mesafe bonusu kullanıcının GPS'i yerine bu çıpa noktasına göre hesaplanır
     * (örn. "ataşehir fortis" sorgusunda Ataşehir merkezine yakın Fortis'ler öne çıkar).
     */
    fun rank(
        query: String,
        near: LatLng?,
        candidates: List<Place>,
        areaAnchor: LatLng? = null,
        limit: Int = 8
    ): List<Place> {
        if (candidates.isEmpty()) return emptyList()
        val bias = areaAnchor ?: near
        val queryTokens = SearchQueryNormalizer.tokens(query)
        val keywords = SearchQueryNormalizer.significantTokens(query)
        val foldedQuery = SearchQueryNormalizer.fold(query)

        val sorted = candidates
            .map { place -> place to score(place, queryTokens, keywords, foldedQuery, bias) }
            .sortedByDescending { it.second }

        val unique = mutableListOf<Place>()
        for ((place, _) in sorted) {
            if (unique.none { isSamePlace(it, place) }) unique.add(place)
            if (unique.size >= limit) break
        }
        return unique
    }

    /**
     * İlk sonucun adı/açıklaması sorgudaki tüm ayırt edici kelimeleri karşılıyorsa true.
     * False ise çok kelimeli sorguda konum çıpasıyla ikinci bir arama turu denenmeye değer.
     */
    fun hasStrongMatch(query: String, results: List<Place>): Boolean {
        val top = results.firstOrNull() ?: return false
        val keywords = SearchQueryNormalizer.significantTokens(query)
        if (keywords.isEmpty()) return true
        val resultTokens = SearchQueryNormalizer.tokens(top.name) + SearchQueryNormalizer.tokens(top.subtitle)
        return keywords.all { keyword -> resultTokens.any { tokenSimilarity(keyword, it) >= STRONG_THRESHOLD } }
    }

    /** [token] (tek kelime) [name] içindeki bir kelimeyle güçlü biçimde eşleşiyor mu? */
    fun nameMatches(token: String, name: String): Boolean {
        val folded = SearchQueryNormalizer.fold(token)
        if (folded.isBlank()) return false
        return SearchQueryNormalizer.tokens(name).any { tokenSimilarity(folded, it) >= STRONG_THRESHOLD }
    }

    /** Sırayı bozmadan aynı yerin kopyalarını (aynı OSM kimliği ya da aynı ad + ~150 m yakınlık) ayıklar. */
    fun distinctPlaces(places: List<Place>): List<Place> {
        val out = mutableListOf<Place>()
        for (place in places) {
            if (out.none { isSamePlace(it, place) }) out.add(place)
        }
        return out
    }

    /** İki kelimenin benzerliği: 1.0 birebir, ~0.9 önek (yazarken tamamlama), düşük değerler yazım hatası. */
    internal fun tokenSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (min(a.length, b.length) < 3) return 0.0
        // Kullanıcı kelimeyi yazmaya devam ediyor: "kib" → "kible", "fort" → "fortis"
        if (a.length >= 3 && b.startsWith(a)) return 0.9
        // Kullanıcı kelimeye ek yazmış: "fortiseven" ~ "fortis"
        if (b.length >= 4 && a.startsWith(b)) return 0.86
        val similarity = 1.0 - levenshtein(a, b).toDouble() / max(a.length, b.length)
        return if (similarity >= 0.5) similarity else 0.0
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = min(
                    min(current[j - 1] + 1, previous[j] + 1),
                    previous[j - 1] + cost
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private fun score(
        place: Place,
        queryTokens: List<String>,
        keywords: List<String>,
        foldedQuery: String,
        bias: LatLng?
    ): Double {
        val nameTokens = SearchQueryNormalizer.tokens(place.name)
        val subtitleTokens = SearchQueryNormalizer.tokens(place.subtitle)
        val foldedName = SearchQueryNormalizer.fold(place.name)
        var score = 0.0
        var matchedKeywords = 0

        for (token in queryTokens) {
            val generic = token !in keywords
            val nameSimilarity = bestSimilarity(token, nameTokens)
            val subtitleSimilarity = bestSimilarity(token, subtitleTokens)
            score += when {
                nameSimilarity >= 0.999 -> if (generic) 2.0 else 4.0
                nameSimilarity >= 0.88 -> if (generic) 1.5 else 3.2
                nameSimilarity >= FUZZY_THRESHOLD -> if (generic) 1.0 else 2.4
                subtitleSimilarity >= 0.999 -> 1.3
                subtitleSimilarity >= 0.88 -> 1.0
                subtitleSimilarity >= FUZZY_THRESHOLD -> 0.6
                else -> 0.0
            }
            if (token in keywords && max(nameSimilarity, subtitleSimilarity) >= STRONG_THRESHOLD) {
                matchedKeywords++
            }
        }

        if (keywords.isNotEmpty()) {
            // Sorgudaki tüm ayırt edici kelimeler karşılandıysa belirgin ödül
            if (matchedKeywords == keywords.size) score += 3.0
            score += 2.0 * matchedKeywords / keywords.size
        }
        if (foldedQuery.length >= 3 && foldedName.contains(foldedQuery)) score += 4.0
        if (bias != null) score += distanceBonus(place.position.distanceMetersTo(bias))

        // Sokak/cadde ararken aynı adı taşıyan otobüs durağı gibi ulaşım noktaları geriye düşsün
        if (place.category == PlaceCategory.TRANSPORT && queryTokens.any { it in addressWords }) score -= 1.5
        // İşletme/tesis sonuçları (kafe, plaza, şirket, market…) düz adres sonuçlarına göre hafif öne çıksın
        if (place.category?.isPoi == true) score += 0.4
        return score
    }

    private fun bestSimilarity(token: String, candidateTokens: List<String>): Double {
        var best = 0.0
        for (candidate in candidateTokens) {
            val similarity = tokenSimilarity(token, candidate)
            if (similarity > best) best = similarity
            if (best >= 1.0) break
        }
        return best
    }

    private fun distanceBonus(meters: Double): Double = when {
        meters <= 3_000 -> 3.0
        meters <= 15_000 -> 2.5
        meters <= 50_000 -> 2.0
        meters <= 150_000 -> 1.2
        meters <= 400_000 -> 0.5
        else -> 0.0
    }

    private fun isSamePlace(a: Place, b: Place): Boolean {
        if (a.id == b.id) return true
        val sameName = SearchQueryNormalizer.fold(a.name) == SearchQueryNormalizer.fold(b.name)
        return sameName && a.position.distanceMetersTo(b.position) < 150.0
    }
}
