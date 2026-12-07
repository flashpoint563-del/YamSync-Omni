package io.github.audiz.player

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Происхождение локального совпадения для воспроизведения.
 */
enum class LocalMatchSource {
    DIRECT_PATH,
    CUSTOM_SOURCE,
    DOWNLOADED_LIBRARY
}

/**
 * Точность сопоставления локального файла с искомым треком.
 */
enum class LocalMatchQuality {
    EXACT,
    NORMALIZED,
    FUZZY
}

/**
 * Кандидат локального аудиотрека в индексе библиотеки.
 */
data class LocalTrackCandidate(
    val filePath: String,
    val artist: String,
    val title: String,
    val durationMs: Long = 0L,
    val yandexTrackId: String? = null,
    val source: LocalMatchSource,
    val sourceName: String? = null,
    val sourceOrder: Int = 0,
    val qualityRank: Int = 0
)

/**
 * Результат разрешения локального файла для воспроизведения.
 */
data class LocalTrackResolution(
    val filePath: String,
    val source: LocalMatchSource,
    val matchQuality: LocalMatchQuality,
    val sourceName: String? = null,
    val score: Double = 1.0,
    val matchedArtist: String = "",
    val matchedTitle: String = ""
)

/**
 * Запрос на поиск локального совпадения (поддерживает передачу нескольких вариантов метаданных).
 */
data class TrackMatchQuery(
    val trackId: String? = null,
    val artist: String,
    val title: String,
    val durationMs: Long = 0L
)

private data class ParsedTrackMeta(
    val rawTitle: String,
    val rawArtist: String,
    val normTitle: String,
    val normTitleTranslit: String,
    val titleWords: List<String>,
    val primaryArtist: String,
    val artistTokens: List<String>,
    val artistTokensTranslit: List<String>,
    val versionModifiers: Set<String>,
    val hasCensorMask: Boolean
)

private data class IndexedCandidate(
    val candidate: LocalTrackCandidate,
    val parsed: ParsedTrackMeta
)

/**
 * Движок нормализации и нечёткого сопоставления локальных треков (KMP commonMain).
 * Поддерживает:
 * - Приоритет пользовательских папок/плейлистов ("Мои папки и плейлисты") над стандартной библиотекой.
 * - Очистку номеров треков, лишних символов, ё/е, скобок (Explicit/Clean/Remaster/prod./feat.).
 * - Разбор соавторов (&, feat., x, запятые) и защиту от подмены оригинала ремиксом/slowed/live.
 * - Матчинг цензурных масок со звёздочками (например, "у*балась" <-> "уебалась").
 * - Валидацию по длительности трека (durationMs).
 */
object LocalTrackMatcher {

    const val FUZZY_MATCH_THRESHOLD = 0.80

    private val LEADING_TRACK_NUMBER_REGEX = Regex("""^\s*\d{1,3}(?:\s*[.\-_)]\s*|\s+-\s+)""")
    private val FEAT_BRACKET_REGEX = Regex("""(?i)[\[(]\s*(?:feat\.?|ft\.?|with|при уч\.?)\s+([^)\]]+)[\])]""")
    private val FEAT_INLINE_REGEX = Regex("""(?i)\s+(?:feat\.?|ft\.?|при уч\.?)\s+(.+)$""")
    private val NOISE_BRACKET_REGEX = Regex(
        """(?i)[\[(]\s*(?:explicit|clean|original(?:\s+mix)?|album\s+version|radio\s+edit|remaster(?:ed)?(?:\s+\d{4})?|bonus\s+track|official\s+(?:audio|video|lyric\s+video)|lyric\s+video|lyrics|audio|prod\.?\s*(?:by\s+)?[^)\]]*|deluxe(?:\s+edition)?|\d{4}\s+remaster(?:ed)?)\s*[\])]"""
    )
    private val GENERIC_BRACKET_REGEX = Regex("""[\[(]([^)\]]+)[\])]""")
    private val ARTIST_SPLIT_REGEX = Regex("""(?i)\s*(?:,|;|&|\+|\bfeat\.?\b|\bft\.?\b|\bwith\b|\bпри\s+уч\.?\b|\band\b|\bи\b|\s+x\s+|\s*×\s*)\s*""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private val VERSION_MODIFIER_RULES: List<Pair<String, Regex>> = listOf(
        "remix" to Regex("""(?i)\b(?:remix|rmx|ремикс)\b"""),
        "slowed" to Regex("""(?i)\b(?:slowed|reverb|slow\s+down|замедл\p{L}*)\b"""),
        "speedup" to Regex("""(?i)\b(?:speed\s*up|sped\s*up|nightcore|ускор\p{L}*)\b"""),
        "live" to Regex("""(?i)\b(?:live|концерт\p{L}*|лайв)\b"""),
        "acoustic" to Regex("""(?i)\b(?:acoustic|акустик\p{L}*)\b"""),
        "instrumental" to Regex("""(?i)\b(?:instrumental|инструментал\p{L}*|minus|минус|karaoke|караоке)\b"""),
        "acapella" to Regex("""(?i)\b(?:acapella|акапелл\p{L}*)\b"""),
        "cover" to Regex("""(?i)\b(?:cover|кавер)\b"""),
        "vip" to Regex("""(?i)\bvip\b"""),
        "demo" to Regex("""(?i)\b(?:demo|демо)\b"""),
        "mashup" to Regex("""(?i)\b(?:mashup|мэшап)\b"""),
        "bootleg" to Regex("""(?i)\b(?:bootleg|бутлег)\b"""),
        "8d" to Regex("""(?i)\b8d\b""")
    )

    private val CYRILLIC_TO_LATIN: Map<Char, String> = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
        'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    fun qualityRankForPath(filePath: String): Int {
        val norm = filePath.replace('\\', '/')
        val ext = norm.substringAfterLast('.', "").lowercase()
        val extScore = when (ext) {
            "flac" -> 50
            "wav" -> 45
            "m4a", "aac" -> 35
            "opus" -> 30
            "ogg" -> 25
            "mp3" -> 20
            else -> 10
        }
        val tierBonus = when {
            norm.contains("/HQ/", ignoreCase = true) -> 100
            norm.contains("/YamSync/", ignoreCase = true) -> 50
            norm.contains("/LQ/", ignoreCase = true) -> 10
            else -> 40
        }
        return tierBonus + extScore
    }

    internal fun unifyChars(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                'ё', 'Ё' -> sb.append('е')
                '’', '‘', '`', '´' -> sb.append('\'')
                '—', '–', '−', '‐' -> sb.append('-')
                '«', '»', '„', '“', '”' -> sb.append('"')
                '\u00A0', '\u200B', '\uFEFF' -> sb.append(' ')
                else -> sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    internal fun cleanNormalizedText(input: String, preserveStars: Boolean = false): String {
        if (input.isBlank()) return ""
        val unified = unifyChars(input)
        val sb = StringBuilder(unified.length)
        for (ch in unified) {
            when {
                ch.isLetterOrDigit() -> sb.append(ch)
                preserveStars && ch == '*' -> sb.append('*')
                else -> sb.append(' ')
            }
        }
        return sb.toString().trim().replace(WHITESPACE_REGEX, " ")
    }

    internal fun extractVersionModifiers(rawTitle: String): Set<String> {
        if (rawTitle.isBlank()) return emptySet()
        val unified = unifyChars(rawTitle)
        val modifiers = LinkedHashSet<String>()
        for ((tag, regex) in VERSION_MODIFIER_RULES) {
            if (regex.containsMatchIn(unified)) {
                modifiers.add(tag)
            }
        }
        return modifiers
    }

    internal fun extractArtistTokens(rawArtist: String): List<String> {
        val unified = unifyChars(rawArtist).trim()
        if (unified.isBlank()) return emptyList()

        val splitParts = unified.split(ARTIST_SPLIT_REGEX)
        val result = LinkedHashSet<String>()
        for (part in splitParts) {
            val cleaned = cleanNormalizedText(part)
            if (cleaned.isNotBlank() && cleaned != "unknown artist" && cleaned != "unknown" && cleaned != "various artists") {
                result.add(cleaned)
            }
        }
        // Добавляем также склеенную строку целиком, если разделитель был частью имени группы
        val fullCleaned = cleanNormalizedText(unified)
        if (fullCleaned.isNotBlank() && fullCleaned != "unknown artist" && fullCleaned != "unknown") {
            result.add(fullCleaned)
        }
        return result.toList()
    }

    internal fun transliterateCyrillicToLatin(input: String): String {
        if (input.isBlank()) return ""
        val sb = StringBuilder(input.length + 8)
        for (ch in input.lowercase()) {
            val mapped = CYRILLIC_TO_LATIN[ch]
            if (mapped != null) sb.append(mapped) else sb.append(ch)
        }
        return sb.toString().trim().replace(WHITESPACE_REGEX, " ")
    }

    private fun parseMeta(rawArtist: String, rawTitle: String): ParsedTrackMeta {
        val unifiedTitle = unifyChars(rawTitle)
        val withoutTrackNum = unifiedTitle.replace(LEADING_TRACK_NUMBER_REGEX, "").trim()

        val featArtists = mutableListOf<String>()
        var workingTitle = FEAT_BRACKET_REGEX.replace(withoutTrackNum) { m ->
            featArtists.add(m.groupValues[1])
            " "
        }
        val inlineFeatMatch = FEAT_INLINE_REGEX.find(workingTitle)
        if (inlineFeatMatch != null) {
            featArtists.add(inlineFeatMatch.groupValues[1])
            workingTitle = workingTitle.substring(0, inlineFeatMatch.range.first)
        }

        val versionModifiers = extractVersionModifiers(withoutTrackNum)

        // Убираем шумные скобки вроде (Explicit), (Remastered 2021), (prod. by ...)
        workingTitle = NOISE_BRACKET_REGEX.replace(workingTitle, " ")
        // Убираем скобки, внутри которых нет модификаторов версии (например, "(Бонус)", "[2024]")
        workingTitle = GENERIC_BRACKET_REGEX.replace(workingTitle) { m ->
            val inner = m.groupValues[1]
            if (extractVersionModifiers(inner).isNotEmpty()) " $inner " else " "
        }

        val hasMask = workingTitle.contains('*') || rawArtist.contains('*')
        val normTitle = cleanNormalizedText(workingTitle, preserveStars = false)
            .ifBlank { cleanNormalizedText(withoutTrackNum, preserveStars = false) }
        val normTitleTranslit = transliterateCyrillicToLatin(normTitle)

        val rawCombinedArtists = buildString {
            append(rawArtist)
            if (featArtists.isNotEmpty()) {
                if (isNotBlank()) append(", ")
                append(featArtists.joinToString(", "))
            }
        }
        val artistTokens = extractArtistTokens(rawCombinedArtists)
        val artistTokensTranslit = artistTokens.map { transliterateCyrillicToLatin(it) }.distinct()
        val primaryArtist = artistTokens.firstOrNull() ?: ""
        val titleWords = normTitle.split(' ').filter { it.isNotBlank() }

        return ParsedTrackMeta(
            rawTitle = unifyChars(withoutTrackNum),
            rawArtist = unifyChars(rawArtist),
            normTitle = normTitle,
            normTitleTranslit = normTitleTranslit,
            titleWords = titleWords,
            primaryArtist = primaryArtist,
            artistTokens = artistTokens,
            artistTokensTranslit = artistTokensTranslit,
            versionModifiers = versionModifiers,
            hasCensorMask = hasMask
        )
    }

    /**
     * Проверяет, соответствует ли слово с цензурной маской ('*') открытому слову (например, "у*балась" -> "уебалась").
     */
    internal fun matchesMaskedWord(maskedWord: String, candidateWord: String): Boolean {
        if (!maskedWord.contains('*')) return maskedWord == candidateWord
        if (maskedWord.all { it == '*' }) return candidateWord.isNotEmpty()
        val cleanMasked = maskedWord.lowercase()
        val cleanCand = candidateWord.lowercase()
        val minLetters = cleanMasked.count { it != '*' }
        if (cleanCand.length < minLetters) return false

        // Строим простой regex: '*' -> '.*' (ленивый wildcard в рамках слова)
        val regexPattern = buildString {
            append('^')
            for (ch in cleanMasked) {
                if (ch == '*') append(".*") else append(Regex.escape(ch.toString()))
            }
            append('$')
        }
        return Regex(regexPattern).matches(cleanCand)
    }

    /**
     * Проверяет, совпадает ли название с цензурными звёздочками с чистым локальным названием.
     */
    internal fun matchesCensoredTitle(maskedRawTitle: String, candidateNormTitle: String): Boolean {
        if (!maskedRawTitle.contains('*')) return false
        val maskedClean = cleanNormalizedText(
            NOISE_BRACKET_REGEX.replace(maskedRawTitle.replace(LEADING_TRACK_NUMBER_REGEX, ""), " "),
            preserveStars = true
        )
        val maskedWords = maskedClean.split(' ').filter { it.isNotBlank() }
        val candWords = candidateNormTitle.split(' ').filter { it.isNotBlank() }
        if (maskedWords.isEmpty() || maskedWords.size != candWords.size) return false
        for (i in maskedWords.indices) {
            if (!matchesMaskedWord(maskedWords[i], candWords[i])) return false
        }
        return true
    }

    internal fun levenshteinSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val maxLen = max(a.length, b.length)
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            curr.copyInto(prev)
        }
        return 1.0 - (prev[b.length].toDouble() / maxLen.toDouble())
    }

    internal fun bigramDiceSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val bigramsA = HashMap<String, Int>(a.length)
        for (i in 0 until a.length - 1) {
            val bg = a.substring(i, i + 2)
            bigramsA[bg] = (bigramsA[bg] ?: 0) + 1
        }
        var intersection = 0
        var totalB = 0
        for (i in 0 until b.length - 1) {
            val bg = b.substring(i, i + 2)
            totalB++
            val count = bigramsA[bg] ?: 0
            if (count > 0) {
                intersection++
                bigramsA[bg] = count - 1
            }
        }
        val totalA = a.length - 1
        return (2.0 * intersection) / (totalA + totalB).toDouble()
    }

    internal fun wordTokenOverlap(aWords: List<String>, bWords: List<String>): Double {
        if (aWords.isEmpty() || bWords.isEmpty()) return 0.0
        val setA = aWords.toSet()
        val setB = bWords.toSet()
        val intersection = setA.count { it in setB }
        return (2.0 * intersection) / (setA.size + setB.size).toDouble()
    }

    internal fun computeStringSimilarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        val lev = levenshteinSimilarity(a, b)
        val dice = bigramDiceSimilarity(a, b)
        val wordsA = a.split(' ').filter { it.isNotBlank() }
        val wordsB = b.split(' ').filter { it.isNotBlank() }
        val tokenOverlap = wordTokenOverlap(wordsA, wordsB)
        var base = max(0.55 * lev + 0.45 * dice, 0.50 * tokenOverlap + 0.50 * dice)
        // Небольшой бонус, если одна строка является полным словесным префиксом другой (например, доп. подзаголовок)
        if ((a.startsWith("$b ") || b.startsWith("$a ")) && min(a.length, b.length) >= 4) {
            base = max(base, 0.86)
        }
        return base.coerceIn(0.0, 1.0)
    }

    private fun computeArtistSimilarity(query: ParsedTrackMeta, cand: ParsedTrackMeta): Double {
        if (query.artistTokens.isEmpty() && cand.artistTokens.isEmpty()) return 0.85
        if (query.artistTokens.isEmpty() || cand.artistTokens.isEmpty()) return 0.50

        var best = 0.0
        for (qa in query.artistTokens) {
            for (ca in cand.artistTokens) {
                if (qa == ca) return 1.0
                val sim = computeStringSimilarity(qa, ca)
                if (sim > best) best = sim
            }
        }
        // Кросс-скрипт (кириллица <-> латиница)
        if (best < 0.78) {
            for (qa in query.artistTokensTranslit) {
                for (ca in cand.artistTokensTranslit) {
                    if (qa == ca && qa.isNotBlank()) {
                        best = max(best, 0.94)
                    } else {
                        best = max(best, computeStringSimilarity(qa, ca) * 0.95)
                    }
                }
            }
        }
        return best
    }

    private fun computeTitleSimilarity(query: ParsedTrackMeta, cand: ParsedTrackMeta): Double {
        if (query.normTitle.isBlank() || cand.normTitle.isBlank()) return 0.0
        if (query.normTitle == cand.normTitle) return 1.0

        if (query.hasCensorMask && matchesCensoredTitle(query.rawTitle, cand.normTitle)) {
            return 0.97
        }
        if (cand.hasCensorMask && matchesCensoredTitle(cand.rawTitle, query.normTitle)) {
            return 0.97
        }

        var best = computeStringSimilarity(query.normTitle, cand.normTitle)
        if (best < 0.78 && query.normTitleTranslit.isNotBlank() && cand.normTitleTranslit.isNotBlank()) {
            val translitSim = if (query.normTitleTranslit == cand.normTitleTranslit) {
                0.94
            } else {
                computeStringSimilarity(query.normTitleTranslit, cand.normTitleTranslit) * 0.95
            }
            best = max(best, translitSim)
        }
        return best
    }

    private fun isDurationCompatible(queryDurationMs: Long, candDurationMs: Long, textScore: Double): Pair<Boolean, Double> {
        if (queryDurationMs <= 0L || candDurationMs <= 0L) return true to 0.0
        val diff = abs(queryDurationMs - candDurationMs)
        val maxDur = max(queryDurationMs, candDurationMs).toDouble()
        val ratio = diff.toDouble() / maxDur
        return when {
            diff <= 4_000L -> true to 0.03
            diff <= 12_000L -> true to -0.02
            diff <= 25_000L && ratio <= 0.16 -> true to -0.06
            diff <= 45_000L && textScore >= 0.93 -> true to -0.10
            else -> false to -1.0
        }
    }

    /**
     * Индекс локальных треков для быстрого точного и нечёткого поиска.
     */
    class LocalLibraryMatchIndex(candidates: List<LocalTrackCandidate>) {
        private val items: List<IndexedCandidate>
        private val yandexIdMap = HashMap<String, List<IndexedCandidate>>()
        private val exactArtistTitleMap = HashMap<String, MutableList<IndexedCandidate>>()
        private val normTitleMap = HashMap<String, MutableList<IndexedCandidate>>()
        private val wordInvertedIndex = HashMap<String, MutableList<Int>>()

        init {
            val indexed = ArrayList<IndexedCandidate>(candidates.size)
            for (cand in candidates) {
                val parsed = parseMeta(cand.artist, cand.title)
                if (parsed.normTitle.isBlank()) continue
                val entry = IndexedCandidate(cand, parsed)
                val idx = indexed.size
                indexed.add(entry)

                val cleanYandexId = cand.yandexTrackId?.trim()?.removePrefix("local:")?.substringBefore(":")
                if (!cleanYandexId.isNullOrBlank()) {
                    val prev = yandexIdMap[cleanYandexId].orEmpty()
                    yandexIdMap[cleanYandexId] = prev + entry
                }

                normTitleMap.getOrPut(parsed.normTitle) { mutableListOf() }.add(entry)

                for (artistTok in parsed.artistTokens) {
                    val key = "$artistTok::${parsed.normTitle}"
                    exactArtistTitleMap.getOrPut(key) { mutableListOf() }.add(entry)
                }

                // Индексируем слова названия и исполнителя длиной >= 2 (плюс длинные слова транслита)
                val tokens = LinkedHashSet<String>()
                for (w in parsed.titleWords) {
                    if (w.length >= 2) tokens.add(w)
                }
                for (a in parsed.artistTokens) {
                    for (w in a.split(' ')) {
                        if (w.length >= 2) tokens.add(w)
                    }
                }
                for (w in parsed.normTitleTranslit.split(' ')) {
                    if (w.length >= 3) tokens.add(w)
                }
                for (a in parsed.artistTokensTranslit) {
                    for (w in a.split(' ')) {
                        if (w.length >= 3) tokens.add(w)
                    }
                }
                for (tok in tokens) {
                    wordInvertedIndex.getOrPut(tok) { mutableListOf() }.add(idx)
                }
            }
            items = indexed
        }

        fun isEmpty(): Boolean = items.isEmpty()

        fun findBestMatch(
            queries: List<TrackMatchQuery>,
            allowFuzzy: Boolean = true,
            prioritizeCustomSources: Boolean = true,
            includeCustomSources: Boolean = true,
            includeDownloadedLibrary: Boolean = true
        ): LocalTrackResolution? {
            if (items.isEmpty() || queries.isEmpty()) return null

            var bestResolution: LocalTrackResolution? = null
            var bestRankTuple: MatchRank? = null

            for (query in queries) {
                val cleanId = query.trackId?.trim()?.removePrefix("local:")?.substringBefore(":")
                val parsedQuery = parseMeta(query.artist, query.title)

                // 1. Сначала пробуем найти точное или нечёткое совпадение в CUSTOM_SOURCE (если приоритет включён)
                // и сопоставляем с DOWNLOADED_LIBRARY (включая привязку по yandexTrackId).
                val candidateIndices = LinkedHashSet<Int>()

                // 1a. Кандидаты по yandexTrackId
                if (!cleanId.isNullOrBlank()) {
                    yandexIdMap[cleanId]?.forEach { entry ->
                        if (isSourceAllowed(entry.candidate.source, includeCustomSources, includeDownloadedLibrary)) {
                            val res = LocalTrackResolution(
                                filePath = entry.candidate.filePath,
                                source = entry.candidate.source,
                                matchQuality = LocalMatchQuality.EXACT,
                                sourceName = entry.candidate.sourceName,
                                score = 1.0,
                                matchedArtist = entry.candidate.artist,
                                matchedTitle = entry.candidate.title
                            )
                            val rank = buildRank(
                                resolution = res,
                                candidate = entry.candidate,
                                prioritizeCustomSources = prioritizeCustomSources
                            )
                            if (bestRankTuple == null || rank > bestRankTuple) {
                                bestRankTuple = rank
                                bestResolution = res
                            }
                        }
                    }
                }

                // 1b. Быстрый точный/нормализованный поиск
                val fastExactMatches = LinkedHashSet<IndexedCandidate>()
                if (parsedQuery.artistTokens.isNotEmpty()) {
                    for (artistTok in parsedQuery.artistTokens) {
                        exactArtistTitleMap["$artistTok::${parsedQuery.normTitle}"]?.let { fastExactMatches.addAll(it) }
                    }
                } else {
                    normTitleMap[parsedQuery.normTitle]?.let { fastExactMatches.addAll(it) }
                }

                for (entry in fastExactMatches) {
                    if (!isSourceAllowed(entry.candidate.source, includeCustomSources, includeDownloadedLibrary)) continue
                    if (parsedQuery.versionModifiers != entry.parsed.versionModifiers) continue
                    val (durOk, _) = isDurationCompatible(query.durationMs, entry.candidate.durationMs, 1.0)
                    if (!durOk) continue

                    val isLiterallyExact = entry.candidate.artist.trim().equals(query.artist.trim(), ignoreCase = true) &&
                        entry.candidate.title.trim().equals(query.title.trim(), ignoreCase = true)
                    val quality = if (isLiterallyExact) LocalMatchQuality.EXACT else LocalMatchQuality.NORMALIZED
                    val res = LocalTrackResolution(
                        filePath = entry.candidate.filePath,
                        source = entry.candidate.source,
                        matchQuality = quality,
                        sourceName = entry.candidate.sourceName,
                        score = if (isLiterallyExact) 1.0 else 0.98,
                        matchedArtist = entry.candidate.artist,
                        matchedTitle = entry.candidate.title
                    )
                    val rank = buildRank(
                        resolution = res,
                        candidate = entry.candidate,
                        prioritizeCustomSources = prioritizeCustomSources
                    )
                    if (bestRankTuple == null || rank > bestRankTuple) {
                        bestRankTuple = rank
                        bestResolution = res
                    }
                }

                if (!allowFuzzy || parsedQuery.normTitle.isBlank()) continue

                // 2. Собираем кандидатов через инвертированный индекс слов для нечёткого скоринга
                val queryTokens = LinkedHashSet<String>()
                for (w in parsedQuery.titleWords) {
                    if (w.length >= 2) queryTokens.add(w)
                }
                for (a in parsedQuery.artistTokens) {
                    for (w in a.split(' ')) {
                        if (w.length >= 2) queryTokens.add(w)
                    }
                }
                for (w in parsedQuery.normTitleTranslit.split(' ')) {
                    if (w.length >= 3) queryTokens.add(w)
                }
                for (a in parsedQuery.artistTokensTranslit) {
                    for (w in a.split(' ')) {
                        if (w.length >= 3) queryTokens.add(w)
                    }
                }
                for (tok in queryTokens) {
                    wordInvertedIndex[tok]?.let { candidateIndices.addAll(it) }
                }

                // Если запрос сильно замаскирован звёздочками и слов мало, добавляем кандидатов по артисту
                if (parsedQuery.hasCensorMask && candidateIndices.isEmpty()) {
                    for (a in parsedQuery.artistTokens) {
                        for (w in a.split(' ')) {
                            wordInvertedIndex[w]?.let { candidateIndices.addAll(it) }
                        }
                    }
                }

                for (idx in candidateIndices) {
                    val entry = items[idx]
                    if (!isSourceAllowed(entry.candidate.source, includeCustomSources, includeDownloadedLibrary)) continue

                    val titleSim = computeTitleSimilarity(parsedQuery, entry.parsed)
                    if (titleSim < 0.58) continue

                    val artistSim = computeArtistSimilarity(parsedQuery, entry.parsed)
                    if (parsedQuery.artistTokens.isNotEmpty() && entry.parsed.artistTokens.isNotEmpty() && artistSim < 0.55) {
                        continue
                    }

                    // Штраф за несовпадение модификатора версии (оригинал vs Remix/Slowed/Live/Instrumental)
                    val versionPenalty = if (parsedQuery.versionModifiers != entry.parsed.versionModifiers) 0.28 else 0.0

                    val rawCombined = (0.62 * titleSim + 0.38 * artistSim) - versionPenalty
                    val (durOk, durBonus) = isDurationCompatible(query.durationMs, entry.candidate.durationMs, rawCombined)
                    if (!durOk) continue

                    val finalScore = (rawCombined + durBonus).coerceIn(0.0, 1.0)
                    if (finalScore < FUZZY_MATCH_THRESHOLD) continue

                    val matchQuality = when {
                        finalScore >= 0.99 && titleSim >= 0.99 && artistSim >= 0.99 -> LocalMatchQuality.NORMALIZED
                        else -> LocalMatchQuality.FUZZY
                    }

                    val res = LocalTrackResolution(
                        filePath = entry.candidate.filePath,
                        source = entry.candidate.source,
                        matchQuality = matchQuality,
                        sourceName = entry.candidate.sourceName,
                        score = finalScore,
                        matchedArtist = entry.candidate.artist,
                        matchedTitle = entry.candidate.title
                    )
                    val rank = buildRank(
                        resolution = res,
                        candidate = entry.candidate,
                        prioritizeCustomSources = prioritizeCustomSources
                    )
                    if (bestRankTuple == null || rank > bestRankTuple) {
                        bestRankTuple = rank
                        bestResolution = res
                    }
                }
            }

            return bestResolution
        }

        private fun isSourceAllowed(
            source: LocalMatchSource,
            includeCustomSources: Boolean,
            includeDownloadedLibrary: Boolean
        ): Boolean = when (source) {
            LocalMatchSource.DIRECT_PATH -> true
            LocalMatchSource.CUSTOM_SOURCE -> includeCustomSources
            LocalMatchSource.DOWNLOADED_LIBRARY -> includeDownloadedLibrary
        }

        private data class MatchRank(
            val sourcePriority: Int,
            val isExactOrNormalized: Int,
            val scoreBucket: Int,
            val inverseSourceOrder: Int,
            val qualityRank: Int,
            val exactScore: Double
        ) : Comparable<MatchRank> {
            override fun compareTo(other: MatchRank): Int {
                compareValues(sourcePriority, other.sourcePriority).let { if (it != 0) return it }
                compareValues(isExactOrNormalized, other.isExactOrNormalized).let { if (it != 0) return it }
                compareValues(scoreBucket, other.scoreBucket).let { if (it != 0) return it }
                compareValues(inverseSourceOrder, other.inverseSourceOrder).let { if (it != 0) return it }
                compareValues(qualityRank, other.qualityRank).let { if (it != 0) return it }
                return exactScore.compareTo(other.exactScore)
            }
        }

        private fun buildRank(
            resolution: LocalTrackResolution,
            candidate: LocalTrackCandidate,
            prioritizeCustomSources: Boolean
        ): MatchRank {
            val sourcePriority = when (candidate.source) {
                LocalMatchSource.DIRECT_PATH -> 3
                LocalMatchSource.CUSTOM_SOURCE -> if (prioritizeCustomSources) 2 else 1
                LocalMatchSource.DOWNLOADED_LIBRARY -> if (prioritizeCustomSources) 1 else 2
            }
            val exactOrNorm = if (resolution.matchQuality != LocalMatchQuality.FUZZY) 1 else 0
            // Округляем score до шага 0.02, чтобы при практически равном совпадении побеждало качество (FLAC > MP3) и порядок источников
            val scoreBucket = (resolution.score * 50.0).toInt()
            return MatchRank(
                sourcePriority = sourcePriority,
                isExactOrNormalized = exactOrNorm,
                scoreBucket = scoreBucket,
                inverseSourceOrder = -candidate.sourceOrder,
                qualityRank = candidate.qualityRank,
                exactScore = resolution.score
            )
        }
    }
}
