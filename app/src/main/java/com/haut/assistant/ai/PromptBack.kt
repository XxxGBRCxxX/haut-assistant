package com.haut.assistant.ai

/**
 * **反推提示词**（2026-12-02 用户要求「增加反推提示词功能（视频/音频/图片/小说等）」）。
 *
 * ## 能反推到什么程度（先说实话）
 * 没有视觉/听觉大模型，就**不能**从一张图里读出「一只柴犬趴在木地板上」。
 * 能做的是**可测量的那部分**：尺寸、明暗、对比、主色、边缘密度；
 * 文本则是：体裁、人称、句长、对话占比、高频词。
 * 反推出来的提示词因此长这样：
 *
 * > 一张 1080×1920 的竖幅照片，整体偏暗、对比强，主色是深蓝与暖橙（夜景霓虹感），
 * > 画面细节密集。风格：电影感夜景。
 *
 * ——这是**可以照着再生成一张同调性图**的提示词，不是「这只狗在干什么」的瞎猜。
 *
 * 文本反推走另一条路：体裁 + 人称 + 句长 + 对话比例 → 给一段「照着这个写法再写一段」的提示词，
 * 并把原文里最像「设定/人物/场景」的句子挑出来当要素（**原句**，不改写）。
 *
 * 纯逻辑，零 android 依赖（取像素在 `DrawTool` 里）。
 */
object PromptBack {

    /** 图片的可测量事实。 */
    data class ImageFacts(
        val width: Int,
        val height: Int,
        /** 0–255 的平均亮度。 */
        val brightness: Int,
        /** 0–255 的亮度标准差（对比）。 */
        val contrast: Int,
        /** 主色（RGB，最多 5 个）。 */
        val palette: List<Int>,
        /** 边缘像素占比（0–100），越大越「细节密集」。 */
        val edgePercent: Int
    )

    /** 颜色的中文近似名（取最接近的那个，不做「莫兰迪」这种编造）。 */
    fun colorName(rgb: Int): String {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val light = (max + min) / 2
        if (max - min < 24) {
            return when {
                light < 40 -> "近黑"
                light < 90 -> "深灰"
                light < 170 -> "灰"
                light < 220 -> "浅灰"
                else -> "近白"
            }
        }
        val hue = when (max) {
            r -> (60.0 * ((g - b).toDouble() / (max - min)) + 360) % 360
            g -> 60.0 * ((b - r).toDouble() / (max - min)) + 120
            else -> 60.0 * ((r - g).toDouble() / (max - min)) + 240
        }
        return when {
            hue < 15 || hue >= 345 -> "红"
            hue < 40 -> "橙"
            hue < 70 -> "黄"
            hue < 160 -> "绿"
            hue < 200 -> "青"
            hue < 255 -> "蓝"
            hue < 290 -> "紫"
            else -> "粉"
        }
    }

    /** 亮调 / 暗调 / 中间调。 */
    fun toneOf(brightness: Int): String = when {
        brightness < 70 -> "暗调"
        brightness < 150 -> "中间调"
        else -> "明亮"
    }

    fun contrastOf(contrast: Int): String = when {
        contrast < 28 -> "很平（低对比）"
        contrast < 55 -> "中等对比"
        else -> "对比强"
    }

    /** 尺寸 → 构图说法。 */
    fun aspectOf(w: Int, h: Int): String {
        if (w <= 0 || h <= 0) return "未知画幅"
        val r = w.toDouble() / h
        return when {
            r > 1.6 -> "超宽横构图"
            r > 1.15 -> "横幅"
            r > 0.87 -> "方构图"
            r > 0.62 -> "竖幅"
            else -> "长竖构图（手机全屏）"
        }
    }

    /** 图片提示词（可照着再生成一张）。 */
    fun imagePrompt(f: ImageFacts): String {
        if (f.width <= 0 || f.height <= 0) return "这张图读不出尺寸，反推不了提示词。"
        val colors = f.palette.take(5).map { colorName(it) }.distinct()
        val sb = StringBuilder()
        sb.append("一张 ").append(f.width).append("×").append(f.height).append(" 的")
        sb.append(aspectOf(f.width, f.height)).append("图，")
        sb.append(toneOf(f.brightness)).append("、").append(contrastOf(f.contrast))
        if (colors.isNotEmpty()) sb.append("，主色是 ").append(colors.joinToString("、"))
        sb.append("；画面细节").append(
            when {
                f.edgePercent >= 22 -> "很密集（纹理多）"
                f.edgePercent >= 10 -> "中等"
                else -> "很干净（大面积纯色）"
            }
        ).append("。")
        sb.append("\n风格参考：").append(styleHint(f))
        sb.append("\n（这是按明暗/主色/细节反推的**调性描述**，不含画面内容 —— 内容要你自己看一眼再说。）")
        return sb.toString()
    }

    private fun styleHint(f: ImageFacts): String = when {
        f.brightness < 70 && f.contrast >= 55 -> "电影感夜景 / 霓虹 / 高反差光影"
        f.brightness < 70 -> "低调摄影 / 暗背景静物"
        f.brightness > 170 && f.contrast < 35 -> "明亮通透的日系 / 极简留白"
        f.brightness > 170 -> "高调商业摄影 / 白底产品图"
        f.edgePercent >= 22 -> "信息密集的纪实风 / 复杂场景插画"
        else -> "日常记录感 / 平实构图"
    }

    /** 文本的可测量事实。 */
    data class TextFacts(
        val chars: Int,
        val sentences: Int,
        val avgSentence: Double,
        val dialogueRatio: Double,
        val firstPerson: Boolean,
        val thirdPerson: Boolean,
        val topWords: List<String>
    )

    /** 常见虚词，统计高频词时剔掉（不是完整停用词表，够反推用）。 */
    private val STOP = setOf(
        "的", "了", "是", "在", "和", "也", "就", "都", "而", "及", "与", "着", "或", "一个", "我们",
        "你", "我", "他", "她", "它", "这", "那", "不", "有", "很", "又", "把", "被", "对", "从"
    )

    fun textFacts(raw: String): TextFacts {
        val text = raw.replace("\r", "")
        val chars = text.count { !it.isWhitespace() }
        val sentences = text.split('。', '！', '？', '!', '?', '\n').count { it.trim().isNotEmpty() }
        val avg = if (sentences == 0) 0.0 else chars.toDouble() / sentences
        val quoted = text.count { it == '“' || it == '「' }
        val dialogue = if (chars == 0) 0.0 else (quoted * 2.0 / chars).coerceIn(0.0, 1.0)
        val first = Regex("我(?!们)").findAll(text).count() >= 3
        val third = Regex("(他|她)(?!们)").findAll(text).count() >= 3
        val freq = HashMap<String, Int>()
        for (w in Regex("[\\u4e00-\\u9fa5]{2,4}").findAll(text).map { it.value }) {
            if (w in STOP) continue
            freq[w] = (freq[w] ?: 0) + 1
        }
        val top = freq.entries.filter { it.value >= 2 }.sortedByDescending { it.value }.take(8).map { it.key }
        return TextFacts(chars, sentences, avg, dialogue, first, third, top)
    }

    /** 体裁粗判（**只看结构特征**：对话多 = 小说/剧本，短句多 = 诗歌/文案）。 */
    fun genreOf(f: TextFacts): String = when {
        f.chars < 40 -> "短句 / 一句话"
        f.dialogueRatio >= 0.12 -> "对话体（小说/剧本片段）"
        f.avgSentence <= 12 && f.chars < 400 -> "诗歌 / 短文案"
        f.avgSentence >= 45 -> "说明性长文（报告/论文）"
        else -> "叙述性文章"
    }

    /** 文本提示词。 */
    fun textPrompt(raw: String): String {
        if (raw.isBlank()) return "没有文本可以反推。"
        val f = textFacts(raw)
        val sb = StringBuilder()
        sb.append("照着下面的写法再写一段（约 ").append(f.chars).append(" 字）：\n")
        sb.append("· 体裁：").append(genreOf(f)).append("\n")
        sb.append("· 人称：").append(
            when {
                f.firstPerson && f.thirdPerson -> "第一人称与第三人称混用"
                f.firstPerson -> "第一人称"
                f.thirdPerson -> "第三人称"
                else -> "看不出人称（多为说明/描写）"
            }
        ).append("\n")
        sb.append("· 句子长度：平均 ").append(String.format(java.util.Locale.US, "%.0f", f.avgSentence)).append(" 字一句")
        if (f.dialogueRatio > 0) sb.append("，对话约占 ").append((f.dialogueRatio * 100).toInt()).append("%")
        sb.append("\n")
        if (f.topWords.isNotEmpty()) sb.append("· 反复出现的词（题材线索）：").append(f.topWords.joinToString("、")).append("\n")
        sb.append("· 要求：保持同样的句长节奏与人称，不换题材，不加入原文没有的设定。\n")
        sb.append("（要点来自统计，不是语义理解；题材/人物关系这类要你自己补一句。）")
        return sb.toString()
    }

    /** 音视频提示词（按元数据 + 包络）。 */
    fun mediaPrompt(name: String, kind: MediaDig.Kind, durationMs: Long, env: List<Int>, frames: Int): String {
        val sb = StringBuilder()
        sb.append("按下面的素材特征，写一段能复现同调性的")
        sb.append(if (kind == MediaDig.Kind.AUDIO) "音频描述/配乐提示词" else "分镜提示词").append("：\n")
        sb.append("· 时长：").append(MediaDig.clock(durationMs)).append("\n")
        if (kind == MediaDig.Kind.VIDEO && frames > 0) sb.append("· 参考帧：").append(frames).append(" 张（均匀抽的）\n")
        if (env.isNotEmpty()) {
            sb.append("· 响度走势：").append(MediaDig.sparkline(env)).append("\n")
            sb.append("· 听感：").append(MediaDig.audioVerdict(env)).append("\n")
        }
        sb.append("· 不要编画面内容与台词 —— 这两样本机读不出来，只描述节奏与调性。")
        return sb.toString()
    }

    /** 统一入口：认得出类型才反推，认不出直说。 */
    fun reverse(name: String, text: String = "", facts: ImageFacts? = null): String = when {
        facts != null -> imagePrompt(facts)
        text.isNotBlank() -> textPrompt(text)
        else -> "要反推提示词，得给我文本内容，或者一张能读出像素的图（" + name + "）。"
    }
}
