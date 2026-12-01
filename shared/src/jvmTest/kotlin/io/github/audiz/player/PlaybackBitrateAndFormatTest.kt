package io.github.audiz.player

import io.github.audiz.api.MusicRepository
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.ui.formatAudioQualityLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackBitrateAndFormatTest {

    @Test
    fun formatHelpersExtractExpectedAudioFormats() {
        assertEquals("FLAC", PlaybackManager.formatFromFilePath("/storage/emulated/0/Music/HQ/Artist — Track.flac"))
        assertEquals("M4A", PlaybackManager.formatFromFilePath("local:/tmp/Track.m4a"))
        assertEquals("MP3", PlaybackManager.formatFromFilePath("file:///music/song.mp3"))
        assertNull(PlaybackManager.formatFromFilePath("/tmp/no_extension"))

        assertEquals("FLAC", PlaybackManager.formatFromCodec("flac-mp4"))
        assertEquals("FLAC", PlaybackManager.formatFromCodec("flac"))
        assertEquals("M4A", PlaybackManager.formatFromCodec("aac"))
        assertEquals("M4A", PlaybackManager.formatFromCodec("aac-mp4"))
        assertEquals("MP3", PlaybackManager.formatFromCodec("mp3-320"))
        assertEquals("OPUS", PlaybackManager.formatFromCodec("opus"))
    }

    @Test
    fun bitrateAndQualityLabelFormattingMatchesFlacAndCompressedTracks() {
        val flacBitrate = PlaybackManager.calculateBitrateKbps(38_785_922L, 184_000L)
        assertEquals(1686, flacBitrate)
        assertEquals("FLAC • 1686k", formatAudioQualityLabel(flacBitrate, "FLAC"))
        assertEquals("M4A • 320k", formatAudioQualityLabel(320, "M4A"))
        assertEquals("FLAC", formatAudioQualityLabel(null, "FLAC"))
        assertEquals("320k", formatAudioQualityLabel(320, null))
        assertNull(formatAudioQualityLabel(0, "  "))
    }

    @Test
    fun playingDownloadedFlacUpdatesBitrateAndFormatInsteadOfKeepingStale320k() = runBlocking {
        val tempDir = createTempDirectory("yamsync_bitrate_test").toFile()
        try {
            val hqArtistDir = File(tempDir, "HQ/Artist")
            hqArtistDir.mkdirs()
            val flacFile = File(hqArtistDir, "Artist — Track.flac")
            RandomAccessFile(flacFile, "rw").use { raf ->
                raf.setLength(38_785_922L)
            }

            val track = FullTrackInfo(
                id = "12345",
                title = "Track",
                durationMs = 184_000L
            )

            val manager = PlaybackManager(
                scope = CoroutineScope(Dispatchers.Unconfined),
                repository = MusicRepository(),
                getMusicStoragePath = { tempDir.absolutePath },
                getSelectedQuality = { "2" },
                isRecordToDisk = { false },
                getLoadedTracks = { listOf(track) }
            )

            try {
                manager.playTrack(
                    targetTrackId = "12345",
                    targetTrackTitle = "Track",
                    targetArtistName = "Artist"
                )
                repeat(20) {
                    if (manager.bitrate != null && manager.audioFormat != null) return@repeat
                    delay(25)
                }

                assertEquals("FLAC", manager.audioFormat)
                assertEquals(1686, manager.bitrate)
            } finally {
                manager.release()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
