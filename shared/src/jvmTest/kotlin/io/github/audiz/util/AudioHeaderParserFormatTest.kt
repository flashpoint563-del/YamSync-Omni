package io.github.audiz.util

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class AudioHeaderParserFormatTest {

    private fun writeLe32(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }

    private fun writeLe16(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeBe32(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun putBe32(buf: ByteArray, offset: Int, v: Int) {
        buf[offset] = ((v ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((v ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((v ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (v and 0xFF).toByte()
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        writeBe32(out, 8 + payload.size)
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(payload)
        return out.toByteArray()
    }

    private fun wavHeaderBytes(sampleRate: Int, channels: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeLe32(out, 36)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeLe32(out, 16)
        writeLe16(out, 1) // PCM
        writeLe16(out, channels)
        writeLe32(out, sampleRate)
        writeLe32(out, sampleRate * channels * 2)
        writeLe16(out, channels * 2)
        writeLe16(out, 16)
        return out.toByteArray()
    }

    private fun flacHeaderBytes(sampleRate: Int, channels: Int): ByteArray {
        val buf = ByteArray(42)
        "fLaC".toByteArray(Charsets.US_ASCII).copyInto(buf, 0)
        buf[4] = 0x80.toByte() // last metadata block, type 0 (STREAMINFO)
        buf[5] = 0; buf[6] = 0; buf[7] = 34
        // sampleRate (20 bits) + channels-1 (3 bits) + bps-1 (5 bits) at bytes 18..21
        val packed = (sampleRate shl 12) or (((channels - 1) and 0x07) shl 9) or (15 shl 4)
        buf[18] = ((packed ushr 24) and 0xFF).toByte()
        buf[19] = ((packed ushr 16) and 0xFF).toByte()
        buf[20] = ((packed ushr 8) and 0xFF).toByte()
        buf[21] = (packed and 0xFF).toByte()
        return buf
    }

    @Test
    fun extractsWavFormatForMonoAndStereo() {
        val mono = AudioHeaderParser.extractAudioStreamFormat(wavHeaderBytes(22050, 1), "wav")
        assertEquals(AudioHeaderParser.AudioStreamFormat(22050, 1), mono)

        val stereo = AudioHeaderParser.extractAudioStreamFormat(wavHeaderBytes(48000, 2), "wav")
        assertEquals(AudioHeaderParser.AudioStreamFormat(48000, 2), stereo)
    }

    @Test
    fun extractsFlacFormatForHighResAndMono() {
        val hires = AudioHeaderParser.extractAudioStreamFormat(flacHeaderBytes(96000, 2), "flac")
        assertEquals(AudioHeaderParser.AudioStreamFormat(96000, 2), hires)

        val mono = AudioHeaderParser.extractAudioStreamFormat(flacHeaderBytes(44100, 1), "flac")
        assertEquals(AudioHeaderParser.AudioStreamFormat(44100, 1), mono)
    }

    @Test
    fun extractsMp3FormatAcrossId3v2AndChannels() {
        // ID3v2.3 (10-byte header + 16 bytes padding) + MPEG1 Layer3 48kHz Mono
        val mp3Bytes = ByteArray(64)
        "ID3".toByteArray(Charsets.US_ASCII).copyInto(mp3Bytes, 0)
        mp3Bytes[3] = 3
        mp3Bytes[9] = 16 // synchsafe size = 16 -> frame starts at 26
        // 0xFF 0xFB (MPEG1 L3), byte2: brIdx=9 (0x90) | srIdx=1 (0x04 -> 48kHz), byte3: mode=3 (0xC0 -> Mono)
        mp3Bytes[26] = 0xFF.toByte()
        mp3Bytes[27] = 0xFB.toByte()
        mp3Bytes[28] = 0x94.toByte()
        mp3Bytes[29] = 0xC0.toByte()

        val fmt = AudioHeaderParser.extractAudioStreamFormat(mp3Bytes, "mp3")
        assertEquals(AudioHeaderParser.AudioStreamFormat(48000, 1), fmt)
    }

    @Test
    fun extractsOggOpusAndVorbisFormats() {
        // OggS + OpusHead (2ch)
        val opus = ByteArray(64)
        "OggS".toByteArray(Charsets.US_ASCII).copyInto(opus, 0)
        opus[26] = 1
        opus[27] = 19
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(opus, 28)
        opus[28 + 9] = 2
        assertEquals(
            AudioHeaderParser.AudioStreamFormat(48000, 2),
            AudioHeaderParser.extractAudioStreamFormat(opus, "opus")
        )

        // OggS + Vorbis 44100 Hz Mono
        val vorbis = ByteArray(64)
        "OggS".toByteArray(Charsets.US_ASCII).copyInto(vorbis, 0)
        vorbis[26] = 1
        vorbis[27] = 30
        vorbis[28] = 1
        "vorbis".toByteArray(Charsets.US_ASCII).copyInto(vorbis, 29)
        vorbis[28 + 11] = 1 // channels
        vorbis[28 + 12] = (44100 and 0xFF).toByte()
        vorbis[28 + 13] = ((44100 ushr 8) and 0xFF).toByte()
        vorbis[28 + 14] = ((44100 ushr 16) and 0xFF).toByte()
        vorbis[28 + 15] = ((44100 ushr 24) and 0xFF).toByte()
        assertEquals(
            AudioHeaderParser.AudioStreamFormat(44100, 1),
            AudioHeaderParser.extractAudioStreamFormat(vorbis, "ogg")
        )
    }

    @Test
    fun extractsMp4FormatsIncludingFlacInMp4AndAlacFromFile() {
        val tempDir = createTempDirectory("yamsync_mp4_fmt").toFile()
        try {
            // 1. M4A / FLAC-in-MP4 (96 kHz stereo) via dfLa box
            val ftyp = mp4Box("ftyp", "M4A ".toByteArray(Charsets.US_ASCII) + ByteArray(4))
            val mdhdPayload = ByteArray(24).apply {
                putBe32(this, 12, 96000)
            }
            val mdhd = mp4Box("mdhd", mdhdPayload)

            val dfLaPayload = ByteArray(42).apply {
                // fullbox(4) + blockHeader(4) + STREAMINFO(34) -> STREAMINFO starts at payload+8 (box+16)
                val packed = (96000 shl 12) or (1 shl 9) or (23 shl 4)
                putBe32(this, 8 + 10, packed)
            }
            val dfLa = mp4Box("dfLa", dfLaPayload)
            val fLaCEntryPayload = ByteArray(28).apply {
                // +16 from box = +24 -> channels = 2
                this[16] = 0; this[17] = 2
            } + dfLa
            val fLaCBox = mp4Box("fLaC", fLaCEntryPayload)
            val stsdPayload = ByteArray(8).apply { this[7] = 1 } + fLaCBox
            val stsd = mp4Box("stsd", stsdPayload)
            val moov = mp4Box("moov", mp4Box("trak", mp4Box("mdia", mdhd + mp4Box("minf", mp4Box("stbl", stsd)))))

            val flacM4a = File(tempDir, "hires.m4a")
            flacM4a.writeBytes(ftyp + moov)
            assertEquals(
                AudioHeaderParser.AudioStreamFormat(96000, 2),
                AudioHeaderParser.extractAudioStreamFormat(flacM4a)
            )

            // 2. ALAC 48 kHz mono (inner 'alac' magic cookie box must not overwrite outer AudioSampleEntry)
            val innerAlacCookie = mp4Box("alac", ByteArray(28))
            val alacEntryPayload = ByteArray(28).apply {
                // channelcount = 1 at box+24 (payload+16)
                this[16] = 0; this[17] = 1
                // samplerate = 48000 at box+32 (payload+24)
                this[24] = ((48000 ushr 8) and 0xFF).toByte()
                this[25] = (48000 and 0xFF).toByte()
            } + innerAlacCookie
            val alacStsd = mp4Box("stsd", ByteArray(8).apply { this[7] = 1 } + mp4Box("alac", alacEntryPayload))
            val alacMdhd = mp4Box("mdhd", ByteArray(24).apply {
                putBe32(this, 12, 48000)
            })
            val alacMoov = mp4Box("moov", mp4Box("trak", mp4Box("mdia", alacMdhd + mp4Box("minf", mp4Box("stbl", alacStsd)))))
            val alacFile = File(tempDir, "alac.m4a")
            alacFile.writeBytes(ftyp + alacMoov)
            assertEquals(
                AudioHeaderParser.AudioStreamFormat(48000, 1),
                AudioHeaderParser.extractAudioStreamFormat(alacFile)
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
