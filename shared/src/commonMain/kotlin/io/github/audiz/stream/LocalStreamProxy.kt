package io.github.audiz.stream

import io.github.audiz.api.MusicRepository

/** Метаданные для потокового тегирования трека (без удержания аудиобайтов в памяти). */
class AudioTagMetadata(
    val album: String? = null,
    val year: String? = null,
    val coverBytes: ByteArray? = null
)

/**
 * 🌐 Кроссплатформенный локальный HTTP стриминг-прокси (Zero Latency Streaming).
 * Запускает внутренний легковесный сервер на 127.0.0.1, позволяя плееру запрашивать
 * аудиопоток по кусочкам (HTTP Range Requests).
 */
expect object LocalStreamProxy {
    internal var onAudioHeader: ((String, io.github.audiz.player.TrackBitrate) -> Unit)?

    fun start(
        repository: MusicRepository,
        getMusicStoragePath: () -> String,
        isRecordToDisk: () -> Boolean,
        onTrackSaved: ((trackId: String, filePath: String) -> Unit)? = null,
        onStreamMeta: ((trackId: String, codec: String, bitrate: Int?, totalSizeBytes: Long) -> Unit)? = null,
        prepareTaggedAudio: (suspend (trackId: String, title: String, artist: String, extension: String, rawAudioBytes: ByteArray) -> ByteArray)? = null,
        prepareTagMetadata: (suspend (trackId: String) -> AudioTagMetadata?)? = null
    )
    fun stop()
    fun getStreamUrl(trackId: String, quality: String, title: String, artist: String): String
    fun isRunning(): Boolean
    suspend fun preloadTrack(trackId: String, quality: String): String
    fun onTrackCompleted(trackId: String, quality: String)
    fun invalidateTrackSession(trackId: String)
}

internal fun reportHeader(trackId: String, bytes: ByteArray, totalSize: Long) {
    io.github.audiz.player.parseTrackHeader(bytes, totalSize)?.let {
        LocalStreamProxy.onAudioHeader?.invoke(trackId, it)
    }
}
