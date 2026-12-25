package io.legado.app.help.readaloud.playback

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 从 MultiTTS 迁移的按引擎响度纠偏。
 *
 * 不同引擎整体响度差异很大，切换角色/兜底音色时会出现忽大忽小。这里保留 MultiTTS
 * 的用户微调键（audio_gain_profile_v1）和保守默认值，仅对 WAV PCM 做增益，其余压缩格式
 * 仍交给播放器/原引擎处理，避免为了归一化再解码一遍拖慢首句。
 */
object AudioGainProfile {
    private const val PREFS = "audio_gain_profile_v1"
    private const val KEY_PREFIX = "gain_"

    private val defaults = linkedMapOf(
        "edgetts" to 1.10f,
        "edge" to 1.10f,
        "huoshan" to 0.92f,
        "volc" to 0.92f,
        "volctranslate" to 0.92f,
        "bdotts" to 0.96f,
        "baidu" to 0.96f,
        "fish" to 1.00f,
        "xfpeiyin" to 1.02f,
        "azure" to 1.00f,
        "polly" to 1.04f,
        "openai" to 1.00f,
        "openaicompat" to 1.00f,
        "gemini" to 1.00f,
        "dashscope" to 1.00f,
        "alibaba" to 1.00f,
        "glm" to 1.00f,
        "zhipu" to 1.00f,
        "mimo" to 1.00f,
    )

    fun clamp(gain: Float): Float =
        if (gain.isNaN()) 1f else gain.coerceIn(0.4f, 1.8f)

    private fun normalizeKey(engineKey: String): String {
        val key = engineKey.trim().lowercase(Locale.ROOT)
        val compact = key.replace("_", "")
        for (known in defaults.keys) {
            val k = known.replace("_", "")
            if (key == known || key.startsWith("${known}_") || key.contains(known) ||
                compact == k || compact.contains(k)
            ) return known
        }
        return key
    }

    fun defaultGain(engineKey: String): Float =
        defaults[normalizeKey(engineKey)] ?: 1f

    fun gainFor(context: Context?, engineKey: String): Float {
        val key = normalizeKey(engineKey)
        if (key.isEmpty()) return 1f
        if (context == null) return defaultGain(key)
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getFloat(KEY_PREFIX + key, defaultGain(key))
                .let(::clamp)
        }.getOrDefault(defaultGain(key))
    }

    fun setGain(context: Context, engineKey: String, gain: Float) {
        val key = normalizeKey(engineKey)
        if (key.isEmpty()) return
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putFloat(KEY_PREFIX + key, clamp(gain)).apply()
        }
    }

    fun describe(gain: Float): String {
        val db = 20.0 * kotlin.math.log10(maxOf(0.01f, gain).toDouble())
        val sign = if (db >= 0) "+" else ""
        return String.format(Locale.US, "%s%.1f dB", sign, db)
    }
}

/** 只处理标准 16-bit PCM WAV 的响度增益，带软限幅，坏文件保持原样。 */
object PcmGainProcessor {

    fun applyWavGain(file: File, gain: Float): Boolean {
        val appliedGain = AudioGainProfile.clamp(gain)
        if (abs(appliedGain - 1f) < 0.001f) return false
        if (!file.isFile || file.length() <= 44L) return false
        return runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val riff = ByteArray(12)
                raf.readFully(riff)
                if (String(riff, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                    String(riff, 8, 4, Charsets.US_ASCII) != "WAVE"
                ) return false
                var fmtOk = false
                var channels = 0
                var bits = 0
                var dataOffset = -1L
                var dataSize = 0L
                val fileLen = raf.length()
                val chunkHeader = ByteArray(8)
                while (raf.filePointer + 8 <= fileLen) {
                    raf.readFully(chunkHeader)
                    val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                    val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4)
                        .order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val payload = raf.filePointer
                    if (chunkId == "data") {
                        dataOffset = payload
                        dataSize = minOf(chunkSize, fileLen - payload)
                        break
                    }
                    if (chunkId == "fmt " && chunkSize >= 16) {
                        val fmt = ByteArray(16)
                        raf.readFully(fmt)
                        val bb = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        val format = bb.getShort(0).toInt() and 0xFFFF
                        channels = bb.getShort(2).toInt() and 0xFFFF
                        bits = bb.getShort(14).toInt() and 0xFFFF
                        fmtOk = format == 1 && channels in 1..2 && bits == 16
                    }
                    val next = payload + chunkSize + (chunkSize and 1L)
                    if (next <= payload || next > fileLen) break
                    raf.seek(next)
                }
                if (!fmtOk || dataOffset < 0 || dataSize < channels * 2) return false
                val sampleCount = (dataSize / 2).toInt()
                val buf = ByteArray(sampleCount * 2)
                raf.seek(dataOffset)
                raf.readFully(buf)
                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until sampleCount) {
                    val raw = bb.getShort(i * 2).toFloat() * appliedGain
                    // 软限幅：接近满幅时压缩，避免直接削波产生刺耳失真
                    val limited = when {
                        raw > 26000f -> 26000f + (raw - 26000f) * 0.35f
                        raw < -26000f -> -26000f + (raw + 26000f) * 0.35f
                        else -> raw
                    }.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    bb.putShort(i * 2, limited.toShort())
                }
                raf.seek(dataOffset)
                raf.write(buf)
                true
            }
        }.getOrDefault(false)
    }

    /** 仅用于测试：把短 PCM16 单声道样本按相同软限幅策略缩放。 */
    internal fun scalePcm16(pcm: ByteArray, gain: Float): ByteArray {
        val appliedGain = AudioGainProfile.clamp(gain)
        val bb = ByteBuffer.wrap(pcm.copyOf()).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until pcm.size / 2) {
            val raw = bb.getShort(i * 2).toFloat() * appliedGain
            val limited = when {
                raw > 26000f -> 26000f + (raw - 26000f) * 0.35f
                raw < -26000f -> -26000f + (raw + 26000f) * 0.35f
                else -> raw
            }.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            bb.putShort(i * 2, limited.toShort())
        }
        return bb.array()
    }
}