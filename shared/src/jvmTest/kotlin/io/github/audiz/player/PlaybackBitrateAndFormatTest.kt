package io.github.audiz.player

import io.github.audiz.api.MusicRepository
import io.github.audiz.models.FullTrackInfo
import io.github.audiz.ui.formatAudioQualityLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.io.File
import java.io.RandomAccessFile
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackBitrateAndFormatTest {

    @Test
    fun priorityAndRounding() {
        val info = TrackBitrate(319_500, 24_000, 1000.0, 128)
        assertEquals(320, info.resolve(40_000, 2000))
        assertEquals(192, info.copy(averageBps = null).resolve(40_000, 2000))
        assertEquals(128, TrackBitrate(apiKbps = 128).resolve(40_000, 2000))
        assertEquals(320, TrackBitrate().resolve(39_999, 1000))
        assertNull(TrackBitrate().resolve(40_000, 0))
        assertNull(TrackBitrate().resolve(null, 1000))
    }

    @Test
    fun flacSkipsArtworkAndUsesSampleCount() {
        val header = ByteBuffer.allocate(46)
        header.put("fLaC".toByteArray()).putInt(34)
        header.position(18)
        header.putLong((44100L shl 44) or 44100L)
        header.position(42)
        header.putInt(0x86010000.toInt())
        val size = 46L + 65536 + 100000
        assertEquals(800, parseTrackHeader(header.array(), size)?.resolve(size, 900))
        assertNull(parseTrackHeader(header.array()))
        val file = kotlin.io.path.createTempFile(suffix = ".flac").toFile()
        try {
            RandomAccessFile(file, "rw").use {
                it.write(header.array())
                it.setLength(size)
            }
            assertEquals(800, readTrackHeader(file.path)?.resolve(size, 900))
        } finally {
            file.delete()
        }
    }

    @Test
    fun mp4UsesOnlyAudioPayloadAndRejectsSharedMediaData() {
        fun box(type: String, data: ByteArray) = ByteBuffer.allocate(8 + data.size)
            .putInt(8 + data.size).put(type.toByteArray()).put(data).array()
        val mdhd = box("mdhd", ByteBuffer.allocate(20).put(ByteArray(12)).putInt(48000).putInt(48000).array())
        val hdlr = box("hdlr", ByteArray(8) + "soun".toByteArray())
        val track = box("trak", box("mdia", mdhd + hdlr))
        val data = box("ftyp", ByteArray(8)) + box("mdat", ByteArray(24000))
        assertEquals(192, parseTrackHeader(data + box("moov", track))?.resolve(null, 0))
        assertNull(parseTrackHeader(data + box("moov", track + track)))
    }

    @Test
    fun mp3UsesXingFrameAndByteCounts() {
        val header = ByteBuffer.allocate(52).putInt(0xfffb9000.toInt())
        header.position(36)
        header.put("Xing".toByteArray()).putInt(3).putInt(100).putInt(64000)
        assertEquals(196, parseTrackHeader(header.array(), 66000)?.resolve(null, 0))
    }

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
