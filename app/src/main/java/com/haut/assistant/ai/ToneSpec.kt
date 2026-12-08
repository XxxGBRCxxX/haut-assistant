package com.haut.assistant.ai

import kotlin.math.PI
import kotlin.math.sin

/**
 * **生成音频**（2026-12-02 用户要求「增加生成音频功能」）。
 *
 * ## 能生成什么
 * 本机没有音频大模型，但**合成声音**这件事 Android 自己就能做（纯计算 + 写 WAV）：
 * - **提示音**（叮 / 完成音 / 错误音 / 心跳）
 * - **一段旋律**（音符名 → 频率 → 波形）
 * - **节拍器**（每分钟 N 拍，响 N 秒）
 * - **白噪声 / 雨声底噪**（用来掩蔽、助眠）
 *
 * 生成的是 **16 位单声道 WAV**，落在下载目录，系统自带的播放器/微信都能直接放。
 *
 * ## 不做
 * 说人话（TTS）走系统 `TextToSpeech`（另有一条路），不是这里；这里只合成「音」。
 * 也不做「AI 作曲」—— 没有人给它旋律，它就给个音乐性的琶音，绝不假装是一首歌。
 *
 * 纯逻辑：音符表、波形、WAV 头与采样都在这里算，零 android 依赖。
 */
object ToneSpec {

    /** 波形。 */
    enum class Wave { SINE, SQUARE, TRIANGLE, NOISE }

    /** 一个音符：频率（Hz）+ 时长（毫秒）+ 音量（0–1）。 */
    data class Note(val freq: Double, val ms: Int, val gain: Double = 0.6)

    const val SAMPLE_RATE = 22050

    /** 半音偏移（相对 A4=440）：`C4` → -9。认不出的音符名回 null。 */
    private val SEMI = mapOf(
        'C' to -9, 'D' to -7, 'E' to -5, 'F' to -4, 'G' to -2, 'A' to 0, 'B' to 2
    )

    /**
     * 音符名 → 频率。
     *
     * 支持 `A4` / `C#5` / `Db3` / `C5`；`R` = 休止符（回 0）。
     * 认不出回 null（**不猜**，让调用方报「这个音符不认识」）。
     */
    fun freqOf(name: String): Double? {
        val t = name.trim().uppercase()
        if (t.isEmpty()) return null
        if (t == "R" || t == "REST") return 0.0
        val letter = t[0]
        val base = SEMI[letter] ?: return null
        var i = 1
        var semi = base
        if (i < t.length && (t[i] == '#' || t[i] == 'B' && t.length > i + 1)) {
            if (t[i] == '#') semi += 1 else semi -= 1
            i++
        } else if (i < t.length && t[i] == 'B' && t.length == i + 1) {
            // 单独的 B 音（没有八度）：按 B4 处理
        }
        val oct = t.substring(i).trim().toIntOrNull() ?: return null
        return 440.0 * Math.pow(2.0, (semi + (oct - 4) * 12) / 12.0)
    }

    /**
     * 解析一串音符：`C4:300 E4:300 G4:600`。
     *
     * 冒号后是毫秒；不写就按 [defaultMs]。分隔符认空格 / 逗号 / 竖线。
     */
    fun parseMelody(raw: String, defaultMs: Int = 300): List<Note>? {
        val parts = raw.split(' ', ',', '|', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val out = ArrayList<Note>(parts.size)
        for (p in parts) {
            val name = p.substringBefore(':').trim()
            val ms = if (p.contains(':')) p.substringAfter(':').trim().toIntOrNull() ?: return null else defaultMs
            val f = freqOf(name) ?: return null
            if (ms <= 0 || ms > 10_000) return null
            out.add(Note(f, ms))
        }
        return out
    }

    /** 预设：完成 / 提示 / 错误 / 心跳 / 打字机。 */
    fun preset(name: String): List<Note>? = when (name.trim().lowercase()) {
        "done", "完成", "ok" -> parseMelody("C5:120 E5:120 G5:220", 120)
        "hint", "提示", "叮" -> parseMelody("A5:160", 160)
        "error", "错误" -> parseMelody("A3:180 F3:260", 180)
        "heart", "心跳" -> parseMelody("C3:90 R:70 C3:140", 90)
        "type", "打字" -> parseMelody("A4:40 R:30", 40)
        else -> null
    }

    /** 节拍器：每分钟 [bpm] 拍，响 [seconds] 秒（第一拍高一点）。 */
    fun metronome(bpm: Int, seconds: Int): List<Note> {
        val b = bpm.coerceIn(30, 240)
        val ms = (60_000.0 / b).toInt().coerceAtLeast(100)
        val total = seconds.coerceIn(1, 120) * 1000
        val out = ArrayList<Note>()
        var t = 0
        while (t < total) {
            val first = out.isEmpty() || out.size % 4 == 0
            out.add(Note(if (first) 1760.0 else 880.0, (ms * 0.28).toInt().coerceAtLeast(30)))
            out.add(Note(0.0, ms - (ms * 0.28).toInt().coerceAtLeast(30)))
            t += ms
        }
        return out
    }

    /** 生成的 PCM（16 位单声道）。 */
    fun render(notes: List<Note>, wave: Wave = Wave.SINE, sampleRate: Int = SAMPLE_RATE): ShortArray {
        if (notes.isEmpty()) return ShortArray(0)
        var total = 0
        for (n in notes) total += (n.ms.toLong() * sampleRate / 1000).toInt().coerceAtLeast(0)
        val out = ShortArray(total)
        var pos = 0
        var noiseSeed = 12345L
        for (n in notes) {
            val len = (n.ms.toLong() * sampleRate / 1000).toInt().coerceAtLeast(0)
            if (n.freq <= 0.0 || len == 0) {
                pos += len
                continue
            }
            val step = 2.0 * PI * n.freq / sampleRate
            // 头 4 ms 渐入、尾 8 ms 渐出：不加包络的方波会有「咔」的一声
            val fadeIn = (sampleRate * 0.004).toInt().coerceAtLeast(1)
            val fadeOut = (sampleRate * 0.008).toInt().coerceAtLeast(1)
            for (i in 0 until len) {
                val phase = step * i
                val v = when (wave) {
                    Wave.SINE -> sin(phase)
                    Wave.SQUARE -> if (sin(phase) >= 0) 1.0 else -1.0
                    Wave.TRIANGLE -> 2.0 / PI * kotlin.math.asin(sin(phase))
                    Wave.NOISE -> {
                        noiseSeed = noiseSeed * 6364136223846793005L + 1442695040888963407L
                        ((noiseSeed ushr 33) % 2001 - 1000) / 1000.0
                    }
                }
                var env = 1.0
                if (i < fadeIn) env = i.toDouble() / fadeIn
                if (len - i < fadeOut) env = minOf(env, (len - i).toDouble() / fadeOut)
                val s = (v * env * n.gain.coerceIn(0.0, 1.0) * 32767).toInt()
                    .coerceIn(-32768, 32767)
                out[pos + i] = s.toShort()
            }
            pos += len
        }
        return out
    }

    /**
     * 白噪声底噪（雨声那类）：`seconds` 秒、低通一点点让它不刺耳。
     */
    fun noise(seconds: Int, gain: Double = 0.18, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val len = seconds.coerceIn(1, 120) * sampleRate
        val out = ShortArray(len)
        var seed = 987654321L
        var prev = 0.0
        for (i in 0 until len) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = ((seed ushr 33) % 2001 - 1000) / 1000.0
            prev = prev * 0.72 + white * 0.28        // 一阶低通：听起来像远处下雨
            out[i] = (prev * gain.coerceIn(0.0, 1.0) * 32767).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    /**
     * 打包成 WAV（44 字节头 + PCM）。**字节序、大小全部按规范算**，能被任何播放器认。
     */
    fun wav(pcm: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val dataLen = pcm.size * 2
        val out = ByteArray(44 + dataLen)
        fun putAscii(off: Int, s: String) {
            for (i in s.indices) out[off + i] = s[i].code.toByte()
        }
        fun putIntLE(off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte()
            out[off + 1] = ((v shr 8) and 0xFF).toByte()
            out[off + 2] = ((v shr 16) and 0xFF).toByte()
            out[off + 3] = ((v shr 24) and 0xFF).toByte()
        }
        fun putShortLE(off: Int, v: Int) {
            out[off] = (v and 0xFF).toByte()
            out[off + 1] = ((v shr 8) and 0xFF).toByte()
        }
        putAscii(0, "RIFF")
        putIntLE(4, 36 + dataLen)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putIntLE(16, 16)                 // fmt 块大小
        putShortLE(20, 1)                // PCM
        putShortLE(22, 1)                // 单声道
        putIntLE(24, sampleRate)
        putIntLE(28, sampleRate * 2)     // 每秒字节数
        putShortLE(32, 2)                // 一块 2 字节
        putShortLE(34, 16)               // 位深
        putAscii(36, "data")
        putIntLE(40, dataLen)
        var p = 44
        for (s in pcm) {
            out[p] = (s.toInt() and 0xFF).toByte()
            out[p + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
            p += 2
        }
        return out
    }

    /** 时长（毫秒）。 */
    fun durationMs(notes: List<Note>): Int = notes.sumOf { it.ms }

    /** 音名列表 → 一行说明。 */
    fun describe(notes: List<Note>): String =
        notes.size.toString() + " 个音符，共 " + MediaDig.clock(durationMs(notes).toLong())
}
