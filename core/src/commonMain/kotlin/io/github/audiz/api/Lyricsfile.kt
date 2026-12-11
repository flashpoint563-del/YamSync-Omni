package io.github.audiz.api

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import io.github.audiz.models.LyricLine
import io.github.audiz.models.TimedWord
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
private data class Document(val version: String, val lines: List<Segment>)

@Serializable
private data class Segment(
    val text: String,
    @SerialName("start_ms") val start: Long,
    @SerialName("end_ms") val end: Long? = null,
    val words: List<Segment> = emptyList()
)

private val yaml = Yaml(configuration = YamlConfiguration(strictMode = false))

internal fun parseLyricsfile(raw: String): List<LyricLine>? {
    if (raw.length > 500_000) return null
    return try {
        val document = yaml.decodeFromString(Document.serializer(), raw)
        if (document.version != "1.0") return null
        document.lines.filter { it.start >= 0 }.map { line ->
            val words = line.words.filter { it.start >= 0 && (it.end == null || it.end >= it.start) }
            LyricLine(line.start, line.text, words.map { TimedWord(it.text, it.start, it.end) })
        }.sortedBy { it.timeMs }.takeIf { lines -> lines.any { it.words.isNotEmpty() } }
    } catch (_: Exception) {
        null
    }
}
