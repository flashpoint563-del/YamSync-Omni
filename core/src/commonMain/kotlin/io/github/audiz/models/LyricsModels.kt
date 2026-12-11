package io.github.audiz.models

/**
 * 🎤 Одна строка текста песни с необязательным таймкодом (в миллисекундах).
 * Для несинхронизированного текста [timeMs] равен -1L.
 */
data class TimedWord(val text: String, val startMs: Long, val endMs: Long?)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<TimedWord> = emptyList()
)

enum class LyricsSource(val label: String) {
    LOCAL_LRC("Локальный LRC"),
    FCK_CENSOR_SYNC("FkCensorData · Синхронизация"),
    YANDEX_SYNC("Яндекс Музыка · Синхронизация"),
    AMLL_SYNC("AMLL"),
    LRCLIB_SYNC("LRCLIB · Синхронизация"),
    LRCMUX_SYNC("LrcMux · Синхронизация"),
    KUGOU_SYNC("KuGou · Синхронизация"),
    FCK_CENSOR_PLAIN("FkCensorData"),
    YANDEX_PLAIN("Яндекс Музыка"),
    LRCMUX_PLAIN("LrcMux"),
    LRCLIB_PLAIN("LRCLIB"),
    LYRICS_OVH_PLAIN("Lyrics.ovh")
}

data class TrackLyrics(
    val trackKey: String,
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val source: LyricsSource,
    val isInstrumental: Boolean = false
)

/**
 * ⏱ Парсер LRC-формата и синхронизации текущей строки по времени воспроизведения.
 */
object LrcParser {
    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val INLINE_WORD_TIME_REGEX = Regex("""<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>""")
    private val METADATA_TAG_REGEX = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun looksLikeLrc(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return TIMESTAMP_REGEX.containsMatchIn(raw)
    }

    fun parseLrc(raw: String): List<LyricLine> {
        if (raw.isBlank()) return emptyList()

        var offsetMs = 0L
        val parsed = mutableListOf<LyricLine>()

        for (rawLine in raw.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = OFFSET_REGEX.find(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) {
                if (METADATA_TAG_REGEX.matches(trimmed)) continue
                continue
            }

            val textStart = matches.last().range.last + 1
            val cleanText = trimmed
                .substring(textStart)
                .replace(INLINE_WORD_TIME_REGEX, "")
                .trim()

            if (cleanText.isEmpty()) continue

            for (m in matches) {
                val minutes = m.groupValues[1].toLongOrNull() ?: continue
                val seconds = m.groupValues[2].toLongOrNull() ?: continue
                val fractionRaw = m.groupValues[3]
                val millis = when (fractionRaw.length) {
                    0 -> 0L
                    1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fractionRaw.take(3).toLongOrNull() ?: 0L
                }
                val baseMs = (minutes * 60_000L) + (seconds * 1_000L) + millis
                val adjustedMs = (baseMs - offsetMs).coerceAtLeast(0L)
                parsed.add(LyricLine(timeMs = adjustedMs, text = cleanText))
            }
        }

        return parsed.sortedBy { it.timeMs }
    }

    fun parsePlainLyrics(raw: String): List<LyricLine> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val result = mutableListOf<LyricLine>()
        var lastWasBlank = true
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                if (!lastWasBlank) {
                    result.add(LyricLine(timeMs = -1L, text = ""))
                    lastWasBlank = true
                }
            } else {
                result.add(LyricLine(timeMs = -1L, text = trimmed))
                lastWasBlank = false
            }
        }
        while (result.lastOrNull()?.text?.isEmpty() == true) {
            result.removeAt(result.lastIndex)
        }
        return result
    }

    /**
     * Возвращает индекс активной строки для [positionMs] (или -1, если пение ещё не началось).
     */
    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val firstTime = lines.first().timeMs
        if (firstTime < 0L || positionMs < firstTime) return -1

        var low = 0
        var high = lines.lastIndex
        var ans = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val midTime = lines[mid].timeMs
            if (midTime in 0L..positionMs) {
                ans = mid
                low = mid + 1
            } else if (midTime < 0L) {
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return ans
    }
}
