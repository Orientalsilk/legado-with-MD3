package io.legado.app.help.readaloud.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioGainTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `gain clamps to safe range and describes decibels`() {
        assertEquals(0.4f, AudioGainProfile.clamp(0.01f))
        assertEquals(1.8f, AudioGainProfile.clamp(9f))
        assertEquals(1f, AudioGainProfile.clamp(Float.NaN))
        assertEquals(1.10f, AudioGainProfile.defaultGain("edgetts"))
        assertEquals(0.92f, AudioGainProfile.defaultGain("volctranslate"))
    }

    @Test
    fun `wav pcm is amplified with soft clipping`() {
        val file = temp.newFile("gain.wav")
        writeWav(file, shortArrayOf(1000, -1000, 30000, -30000))
        assertTrue(PcmGainProcessor.applyWavGain(file, 1.5f))
        val out = readSamples(file)
        assertEquals(1500, out[0].toInt())
        assertEquals(-1500, out[1].toInt())
        assertTrue(out[2] > 30000)
        assertTrue(out[2] <= 32767)
        assertTrue(out[3] < -30000)
        assertTrue(out[3] >= -32768)
    }

    @Test
    fun `unity gain and non wav files are left untouched`() {
        val file = temp.newFile("plain.bin")
        file.writeBytes(ByteArray(100) { 7 })
        assertFalse(PcmGainProcessor.applyWavGain(file, 1f))
        assertFalse(PcmGainProcessor.applyWavGain(file, 1.5f))
        assertEquals(7, file.readBytes()[0].toInt())
    }

    private fun writeWav(file: File, samples: ShortArray) {
        val dataSize = samples.size * 2
        val bb = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(16000).putInt(32000).putShort(2).putShort(16)
        bb.put("data".toByteArray()).putInt(dataSize)
        samples.forEach { bb.putShort(it) }
        file.writeBytes(bb.array())
    }

    private fun readSamples(file: File): ShortArray {
        val bytes = file.readBytes()
        val bb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return ShortArray((bytes.size - 44) / 2) { bb.short }
    }
}