package com.haut.assistant.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * **一路「一直在听」的语音识别**（2026-12-03 重构语音模式 / 悬浮窗语音）。
 *
 * ## 为什么不再用「系统识别界面」
 * `ACTION_RECOGNIZE_SPEECH` 每次都要弹一页、说完还得点确认 —— 通话页与悬浮球都不该这样。
 * 这里直接用 `SpeechRecognizer` 常驻，边说边出字（partial），说完自动续听。
 *
 * ## 优先用**端上识别**（Android 12+）
 * `SpeechRecognizer.createOnDeviceSpeechRecognizer()` 不联网、延迟低，适合"实时"；
 * 系统没装语言包 / 低版本时退回普通识别器。两条都不可用才由调用方退回系统界面。
 *
 * ## 自动续听的纪律（[VoicePolicy]）
 * - 没听到（NO_MATCH / SPEECH_TIMEOUT）：300 → 600 → 1200ms 退避后重启，不空转；
 * - 识别器忙 / 客户端错：1200ms 再试；
 * - 真错误（没权限、录音被占）：**停下并说明**，不无限重启把麦克风占死；
 * - partial 去重（同一句不重复回调）。
 *
 * 纯逻辑部分在 [VoicePolicy]，单测钉着退避与去重。
 */
class VoiceSession(private val ctx: Context) {

    interface Listener {
        fun onListening(on: Boolean)
        /** 实时转写（边说边出）。 */
        fun onPartial(text: String)
        /** 一句说完。实现方要负责"接着听"（[start] 会被自动调用，除非 [continuous] = false）。 */
        fun onFinal(text: String)
        /** 0..1 的音量，画波形用。 */
        fun onLevel(level: Float)
        /** 真错误（已停止，不会自动重启）。 */
        fun onError(message: String)
    }

    var listener: Listener? = null

    /** 说完一句是否自动接着听（通话页 true；悬浮球按一次说一句 false）。 */
    var continuous: Boolean = true

    /** 当前是否在等识别结果。 */
    var listening: Boolean = false
        private set

    private var recognizer: SpeechRecognizer? = null
    private var wantListening = false
    private var destroyed = false
    private var retries = 0
    private var lastPartial = ""
    private var onDevice = false

    /** 端上识别可用吗（给调用方决定要不要提示"装语言包"）。 */
    fun usingOnDevice(): Boolean = onDevice

    fun start() {
        if (destroyed) return
        wantListening = true
        val r = recognizer ?: create().also { recognizer = it }
        if (r == null) {
            listener?.onError("这台手机没有可用的语音识别服务（系统里缺识别器）")
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // 说完别等太久：默认静音判定 1.5–2 秒，通话里显得迟钝
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 450L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 900L)
            if (onDevice) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { r.startListening(intent) }.onFailure {
            wantListening = false
            setListening(false)
            listener?.onError("启动识别失败：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    /** 只停这一轮，不销毁（下次 [start] 还能用）。 */
    fun stop() {
        wantListening = false
        runCatching { recognizer?.cancel() }
        setListening(false)
    }

    fun destroy() {
        destroyed = true
        wantListening = false
        runCatching { recognizer?.destroy() }
        recognizer = null
        setListening(false)
    }

    private fun create(): SpeechRecognizer? {
        // Android 12+ 优先端上识别；不可用再退回普通识别器
        if (Build.VERSION.SDK_INT >= 31) {
            onDevice = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }
                .getOrDefault(false)
            if (onDevice) {
                val r = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) }
                    .getOrNull()
                if (r != null) {
                    r.setRecognitionListener(inner())
                    return r
                }
            }
        }
        onDevice = false
        return runCatching {
            if (!SpeechRecognizer.isRecognitionAvailable(ctx)) return null
            SpeechRecognizer.createSpeechRecognizer(ctx).also { it.setRecognitionListener(inner()) }
        }.getOrNull()
    }

    private fun setListening(on: Boolean) {
        if (listening != on) {
            listening = on
            listener?.onListening(on)
        }
    }

    /** 自动续听：按 [VoicePolicy] 的退避重启（销毁后不重启）。 */
    private fun restart(delayMs: Long) {
        if (destroyed || !wantListening || !continuous) return
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!destroyed && wantListening) start()
        }, delayMs)
    }

    private fun inner(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            retries = 0
            setListening(true)
        }

        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            setListening(false)
        }

        override fun onRmsChanged(rmsdB: Float) {
            listener?.onLevel(VoicePolicy.levelOf(rmsdB))
        }

        override fun onError(error: Int) {
            setListening(false)
            when (VoicePolicy.kindOf(error)) {
                VoicePolicy.Kind.SILENT -> {
                    retries++
                    restart(VoicePolicy.retryDelay(retries))
                }
                VoicePolicy.Kind.BUSY -> {
                    retries++
                    restart(1200L)
                }
                VoicePolicy.Kind.FATAL -> {
                    wantListening = false
                    listener?.onError(VoicePolicy.messageOf(error))
                }
            }
        }

        override fun onResults(results: Bundle?) {
            setListening(false)
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            lastPartial = ""
            if (t.isNotBlank()) listener?.onFinal(t)
            if (continuous && wantListening) restart(250L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (t.isBlank()) return
            if (VoicePolicy.samePartial(t, lastPartial)) return
            lastPartial = t
            listener?.onPartial(t)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}

/**
 * 语音识别的纯策略：错误分类、退避时间、partial 去重、音量归一。
 * 不碰 Android，单测直接调。
 */
object VoicePolicy {

    enum class Kind { SILENT, BUSY, FATAL }

    fun kindOf(error: Int): Kind = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Kind.SILENT
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> Kind.BUSY
        else -> Kind.FATAL
    }

    /** 没听到的重试间隔：300 → 600 → 1200（上限）。 */
    fun retryDelay(retry: Int): Long = when {
        retry <= 1 -> 300L
        retry == 2 -> 600L
        else -> 1200L
    }

    /** 同一句 partial 不重复回调（识别器常把同一句吐好几次）。 */
    fun samePartial(a: String, b: String): Boolean =
        a.trim().isNotEmpty() && a.trim() == b.trim()

    /** `onRmsChanged` 的 dB（大约 -2..10）→ 0..1。 */
    fun levelOf(rmsdB: Float): Float {
        val v = (rmsdB + 2f) / 12f
        return v.coerceIn(0f, 1f)
    }

    fun messageOf(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "录音出错了（麦克风被别的应用占着？）"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没有麦克风权限"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "识别服务连不上网（端上识别没装语言包时需要网络）"
        SpeechRecognizer.ERROR_SERVER -> "识别服务报错，等一下再试"
        else -> "识别出错（代码 " + error + "），点「接着说」再试"
    }
}
