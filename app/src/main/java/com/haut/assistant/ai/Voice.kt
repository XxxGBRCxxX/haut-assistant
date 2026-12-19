package com.haut.assistant.ai

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * **语音：听写与朗读**。
 *
 * ## 听写为什么不用自己录音
 * 系统识别器（`ACTION_RECOGNIZE_SPEECH`）由系统应用录音与识别，本应用不申请录音权限。
 *
 * ## 朗读：2026-12-01 针对小米（MIUI / HyperOS）"念不出来"重写
 *
 * 小米上念不出声，通常是这五种之一 —— 每一条都做了对应处理，并且**失败就说失败**：
 * 1. **默认引擎是空的/被改过**（设置 → 无障碍 → 文字转语音里没有引擎）：`TextToSpeech` 初始化
 *    直接回 `ERROR`。现在按 **默认 → 小米TTS → 讯飞 → Google** 顺序逐个试，全失败才认输；
 * 2. **初始化是异步的**，第一次调 `speak` 时引擎还没好 → 早先的实现"等 3 秒，好了再念"，
 *    超时就**静默无声**。现在把待念的文本**排队**，`onInit` 成功那一刻自动念出来；
 * 3. **设语言失败但没人看返回值** → 看似在读、实际不出声。现在检查 `isLanguageAvailable`，
 *    依次试 `CHINESE / SIMPLIFIED_CHINESE / CHINA`，都不行就明说"没装中文语音包"；
 * 4. **音频路由**：显式设 `AudioAttributes(USAGE_ASSISTANT, CONTENT_TYPE_SPEECH)`，
 *    免得被 MIUI 当成铃声音量静音掉；
 * 5. **读完/出错没有回调** → 界面只能干等。现在挂了 `UtteranceProgressListener`，
 *    `isSpeaking()` 用真实回调维护，`onError` 记下原因（`lastError`）供界面显示。
 *
 * 另外提供 [diagnose]（设置页的「朗读自检」用它）：引擎包名、初始化状态、中文是否可用、语速。
 */
object Voice {

    /** 听写用的 Intent（系统识别界面）。 */
    fun recognizeIntent(prompt: String = "请说出你的问题"): Intent =
        Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, prompt)
        }

    /** 从识别结果里取第一句（没有就空串）。 */
    fun firstResult(data: Intent?): String {
        val list = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
        return list?.firstOrNull()?.trim().orEmpty()
    }

    /**
     * **这台手机能不能直接听**（`SpeechRecognizer` 那条路）。
     *
     * 2026-12-01 用户报「无法识别麦克风」：Android 11 起有包可见性限制，
     * 清单里不声明 `android.speech.RecognitionService` 的话，这里**恒为 false**，
     * 而且 `createSpeechRecognizer` 会抛/静默失败 —— 表现就是"点了麦克风没反应"。
     * 清单已补；这里再兜一层：不可用时通话页会退回"系统识别界面"那条路。
     */
    fun recognizerAvailable(ctx: Context): Boolean = runCatching {
        android.speech.SpeechRecognizer.isRecognitionAvailable(ctx)
    }.getOrDefault(false)

    /** 系统里声明的识别服务（自检用）。 */
    fun recognizers(ctx: Context): List<String> = runCatching {
        val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        ctx.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.distinct()
    }.getOrDefault(emptyList())

    /** 初始化状态。 */
    private enum class State { NEW, INITING, READY, FAILED }

    private var tts: TextToSpeech? = null
    private var state = State.NEW
    private var engineName = ""
    private var langOk = false
    /** 初始化还没好时先存着，好了立刻念。 */
    private var pending: String? = null
    private var speakingNow = false

    /** 最近一次失败的原因（给界面显示；成功会清空）。 */
    @Volatile
    var lastError: String = ""
        private set

    /** 候选引擎：null = 系统默认。小米机型上默认引擎常常没设，所以要有后备。 */
    private val candidates = listOf<String?>(
        null,
        "com.xiaomi.tts",
        "com.iflytek.speechcloud",
        "com.google.android.tts"
    )
    private var candidateIndex = 0

    /** 打开系统的「文字转语音」设置页（用户得在那里选一个引擎）。 */
    fun ttsSettingsIntent(): Intent =
        Intent("com.android.settings.TTS_SETTINGS")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * 朗读一段文字。
     *
     * @return true 表示"已经交给引擎（或排队等引擎就绪）"；false 表示**明确念不了**（原因见 [lastError]）
     */
    @Synchronized
    fun speak(ctx: Context, text: String): Boolean {
        // 先洗一遍再念：系统 TTS 会把 **、#、反引号、URL 逐个念出来
        val t = com.haut.assistant.ai.AiText.speakable(text).trim()
        if (t.isEmpty()) return false
        val app = ctx.applicationContext
        when (state) {
            State.FAILED -> {
                // 允许用户装了引擎后再试：重置一次计数器
                reset()
            }
            else -> Unit
        }
        if (tts == null) {
            pending = t
            startEngine(app)
            return state != State.FAILED
        }
        if (state == State.READY) return doSpeak(t)
        pending = t
        return true
    }

    private fun startEngine(ctx: Context) {
        if (candidateIndex >= candidates.size) {
            state = State.FAILED
            if (lastError.isBlank()) lastError = "这台手机没有可用的中文朗读引擎（去系统设置 → 无障碍 → 文字转语音里装一个）"
            pending = null
            return
        }
        state = State.INITING
        val pkg = candidates[candidateIndex]
        runCatching {
            val e = if (pkg == null) TextToSpeech(ctx, { st -> onInit(ctx, st) })
            else TextToSpeech(ctx, { st -> onInit(ctx, st) }, pkg)
            tts = e
        }.onFailure {
            lastError = "建不起朗读引擎：" + (it.message ?: it.javaClass.simpleName)
            nextCandidate(ctx)
        }
    }

    private fun nextCandidate(ctx: Context) {
        runCatching { tts?.shutdown() }
        tts = null
        state = State.NEW
        candidateIndex++
        val keep = pending
        startEngine(ctx)
        pending = keep
    }

    private fun onInit(ctx: Context, status: Int) {
        val e = tts
        if (status != TextToSpeech.SUCCESS || e == null) {
            lastError = "朗读引擎初始化失败（错误码 $status）"
            nextCandidate(ctx)
            return
        }
        engineName = runCatching { e.defaultEngine }.getOrDefault("")
        // 语言：逐个试，读返回值（小米上这一步最容易被忽略）
        langOk = false
        for (loc in listOf(Locale.SIMPLIFIED_CHINESE, Locale.CHINESE, Locale.CHINA, Locale.getDefault())) {
            val r = runCatching { e.setLanguage(loc) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                langOk = true
                break
            }
        }
        if (!langOk) {
            lastError = "朗读引擎没有中文语音包（去系统设置 → 文字转语音里下载中文）"
            nextCandidate(ctx)
            return
        }
        // 音频路由 + 语速/音调（设置里的滑杆）
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                e.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }
        }
        runCatching { e.setSpeechRate(com.haut.assistant.data.prefs.Prefs.speechRate(ctx)) }
        runCatching { e.setPitch(com.haut.assistant.data.prefs.Prefs.speechPitch(ctx)) }
        e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { speakingNow = true }
            override fun onDone(utteranceId: String?) { speakingNow = false }
            @Deprecated("老接口，但小米的引擎仍会走这个")
            override fun onError(utteranceId: String?) {
                speakingNow = false
                lastError = "朗读中途出错（引擎：" + engineName.ifBlank { "未知" } + "）"
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                speakingNow = false
                lastError = "朗读出错（代码 $errorCode，引擎：" + engineName.ifBlank { "未知" } + "）"
            }
        })
        state = State.READY
        lastError = ""
        pending?.let { p ->
            pending = null
            doSpeak(p)
        }
    }

    private fun doSpeak(text: String): Boolean {
        val e = tts ?: return false
        val ok = runCatching {
            e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "haut-" + System.currentTimeMillis()) ==
                TextToSpeech.SUCCESS
        }.getOrDefault(false)
        if (!ok) lastError = "引擎拒绝了这次朗读（引擎：" + engineName.ifBlank { "未知" } + "）"
        return ok
    }

    /** 现在是不是正在念（通话模式用它判断"念完了没有"）。 */
    fun isSpeaking(): Boolean = runCatching { speakingNow || pending != null || state == State.INITING || tts?.isSpeaking == true }.getOrDefault(false)

    /** 停止朗读（切页/再问一次时调）。 */
    fun stop() {
        pending = null
        speakingNow = false
        runCatching { tts?.stop() }
    }

    /** 释放（页面销毁时调）。 */
    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        state = State.NEW
        speakingNow = false
        pending = null
    }

    private fun reset() {
        runCatching { tts?.shutdown() }
        tts = null
        state = State.NEW
        candidateIndex = 0
        lastError = ""
    }

    /**
     * **朗读自检**：给设置页一颗按钮用，把能查到的都列出来。
     *
     * 只回字符串，不弹窗、不朗读（调用方自己决定要不要念一句测试）。
     */
    @Synchronized
    fun diagnose(ctx: Context): String {
        val sb = StringBuilder()
        val list = runCatching {
            val i = Intent(TextToSpeech.Engine.ACTION_CHECK_TTS_DATA)
            ctx.packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.distinct()
        }.getOrDefault(emptyList())
        sb.append("能不能直接听（SpeechRecognizer）：").append(if (recognizerAvailable(ctx)) "能" else "不能")
            .append("\n")
        val rec = recognizers(ctx)
        sb.append("系统里的语音识别入口：").append(if (rec.isEmpty()) "一个都没有" else rec.joinToString("、")).append("\n")
        sb.append("麦克风权限：").append(
            if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) "已给" else "没给"
        ).append("\n")
        sb.append("系统里声明的朗读引擎：").append(if (list.isEmpty()) "一个都没有" else list.joinToString("、"))
        sb.append("\n")
        // 触发一次初始化（不解就绪前调用会排队，正好）
        val started = speak(ctx, "朗读自检")
        sb.append("当前引擎：").append(engineName.ifBlank { "还没起来" }).append("\n")
        sb.append("中文可用：").append(if (langOk) "是" else "否").append("\n")
        sb.append("语速：").append(com.haut.assistant.data.prefs.Prefs.speechRate(ctx))
            .append("，音调：").append(com.haut.assistant.data.prefs.Prefs.speechPitch(ctx)).append("\n")
        // 媒体音量与勿扰：这两样最容易造成"明明在读、就是没声"（2026-12-01）
        runCatching {
            val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            sb.append("媒体音量：").append(cur).append(" / ").append(max)
            if (cur == 0) sb.append("  ← **是 0，朗读当然没声**，先调大媒体音量")
            sb.append("\n")
            val nm = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            if (nm != null) {
                sb.append("勿扰状态：").append(
                    when (nm.currentInterruptionFilter) {
                        android.app.NotificationManager.INTERRUPTION_FILTER_ALL -> "关着"
                        android.app.NotificationManager.INTERRUPTION_FILTER_NONE -> "全部静音"
                        android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "仅优先"
                        else -> "其它"
                    }
                ).append("\n")
            }
        }
        sb.append("这次提交：").append(if (started) "已交给引擎" else "没能提交").append("\n")
        if (lastError.isNotBlank()) sb.append("失败原因：").append(lastError).append("\n")
        sb.append(
            "\n小米机型常见修法：设置 → 无障碍 → 文字转语音 → 首选引擎选一个带中文的" +
                "（小米语音引擎 / 讯飞语记 / Google 文字转语音），并把「语言」设为中文。"
        )
        return sb.toString()
    }
}
