package com.haut.assistant.ui.timetable

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight

/**
 * 课表小块的配色与文字规格。**纯逻辑，零 Android 依赖**（只用 Compose 的 `Color`，
 * 它是个 value class，JVM 单测里能直接用）。
 *
 * ## 为什么按课程名哈希取色，而不是按「第几门课」
 * 用户对颜色的记忆是跟课名绑的：「离散数学是那个蓝的」。如果按取课顺序编号，
 * 重新拉一次课表、或者插了一门新课，所有课的颜色都会平移一格，用户认不出自己的课表了。
 * 按课名哈希则稳定 —— 同一门课永远同一个色，加了新课也不影响别人。
 *
 * ## 为什么不是随机色
 * 随机色每次重画都变。哈希是确定性的，重启应用、换台设备都一样。
 *
 * ## 色板本身
 * 挑的是同一明度、不同色相的一组色：这样课表看上去是一张整齐的表，
 * 而不是一堆各说各话的色块。**不用纯红** —— 红色在这一版里被留给「冲突 / 挂科」
 * 这类警告语义，日常课程用红会让警告失去意义。
 */
object CourseColors {

    /**
     * 课程块色板（浅色主题下的「底色」）。
     *
     * 顺序即哈希取模的顺序，**改动这个列表会让所有人的课表颜色都变**，
     * 所以只在真的要调整整体观感时才动，不要为了「多加一个漂亮颜色」插在中间 ——
     * 追加在末尾是安全的（已有的课颜色不变）。
     */
    val PALETTE: List<Color> = listOf(
        Color(0xFF2E6BA8), // 靛蓝
        Color(0xFF3E8E7E), // 青绿
        Color(0xFF8A6BBE), // 紫
        Color(0xFFB06A3B), // 陶土
        Color(0xFF4A7C3F), // 草绿
        Color(0xFF9A5B8C), // 梅
        Color(0xFF5C6BC0), // 蓝紫
        Color(0xFF7A7F28), // 橄榄
        Color(0xFF3F7E9E), // 湖蓝
        Color(0xFFA85B4B), // 砖红
        Color(0xFF6D5A9C), // 深紫
        Color(0xFF2F8C8C), // 鸭青
        // 2026-12-02 追加（只在末尾追加，已有课程颜色不变）：
        Color(0xFFB07A28), // 琥珀
        Color(0xFF3A7D5C), // 松绿
        Color(0xFF7B4F8E), // 葡萄
        Color(0xFF4F6E9C), // 钢蓝
        Color(0xFF99603A), // 赭石
        Color(0xFF2E7E70), // 碧玉
        Color(0xFF8C4A63), // 酒红
        Color(0xFF556B2F)  // 橄榄绿
    )

    /**
     * 稳定的哈希：**不能用 `String.hashCode()`**。
     *
     * Java 的 `hashCode` 在同一次运行里是确定的，但它没有跨版本保证，
     * 而且 32 位有符号值取模负数时容易写错。这里用 FNV-1a 自己算一个 64 位无符号值再取模，
     * 只依赖字符串本身，代码可读、结果可验证、单测好钉。
     */
    fun hashOf(name: String): Long {
        var h = 0xcbf29ce484222325UL
        for (b in name.trim().toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toUByte().toULong())
            h *= 0x100000001b3UL
        }
        return h.toLong()
    }

    /**
     * 取底色。
     *
     * @param override 用户手选的颜色（ARGB）。**非 0 且不透明时优先** ——
     *   用户既然手动指定了，就不能被哈希覆盖掉。
     * @param dark 深色主题。深色下不能直接用同一个色：`PALETTE` 那组色
     *   在深色背景上饱和度偏高、字压上去对比度不够。做法是把底色往深里压，
     *   而不是另开一张色板 —— 两张色板迟早会出现「同一门课在两个主题下是两种色相」。
     */
    fun base(name: String, override: Int, dark: Boolean, night: Boolean = false): Color {
        if (override != 0 && (override ushr 24) != 0) return Color(override)
        val idx = (hashOf(name).let { if (it < 0) -it else it } % PALETTE.size).toInt()
        return tint(PALETTE[idx], dark, night)
    }

    /**
     * **白天亮、晚上暗**（2026-12-02 用户要求）。
     *
     * 判据只看钟点，不看系统主题：白天（6:00–17:59）把底色往白里提一点、更醒目；
     * 夜里把底色压暗，熄灯后看不刺眼。深色主题本身仍然压得更狠。
     */
    fun isNight(hour: Int): Boolean = hour < 6 || hour >= 18

    fun tint(color: Color, dark: Boolean, night: Boolean = false): Color {
        // 白天：浅色主题提亮成柔和的浅色块，深色主题调成低饱和的彩色块。
        // 夜间：统一收向深蓝黑，保留色相但明显比白天沉，夜里看课表不刺眼。
        if (!dark) {
            return if (night) lerp(color, Color(0xFF121521), 0.36f)
            else lerp(color, Color.White, 0.18f)
        }
        return if (night) lerp(color, Color(0xFF0B1020), 0.46f)
        else lerp(color, Color(0xFF27324A), 0.24f)
    }

    /**
     * 压在底色上的文字色。
     *
     * 判据是**底色自身的相对亮度**，不是主题的明暗：用户手选的颜色可能是任意值
     * （浅黄、纯白），这时深色主题下也必须用深色字，否则白字白底什么都看不见。
     */
    fun on(color: Color): Color =
        if (color.luminance() > 0.55f) Color(0xFF10202E) else Color(0xFFFFFFFF)

    /**
     * 课表小块的文字粗细与字号比例。
     *
     * 课程名在课表格里最多两三行，长度差极大（「体育」与「毛泽东思想和中国特色社会主义理论体系概论」）。
     * 固定字号会让长名字截断成「毛泽东思想和中国…」—— 那种名字截了就认不出是哪门课。
     * 所以按名字长度**分档缩字号**，让长名也能看全前几个字，而不是一律 12sp 截断。
     *
     * @return 单位是 sp
     */
    fun titleSizeSp(name: String): Float {
        val n = name.trim().length
        return when {
            n <= 4 -> 13f
            n <= 6 -> 12f
            n <= 9 -> 11f
            n <= 14 -> 10f
            else -> 9f
        }
    }

    /** 课表块里的辅助行（教室、教师）统一比标题小一号，且不低于 9sp（再小手机上读不出） */
    fun subSizeSp(name: String): Float = (titleSizeSp(name) - 2f).coerceAtLeast(9f)

    /**
     * 并排显示时的字号：一格被 2~3 门课平分，可用的横向空间只剩一半到三分之一。
     *
     * 不降档的后果在模拟器上截到过：13sp 的「大学英语」在半宽格里被截成「大学英…」，
     * 而 9sp 至少能把前三个字写全 —— 课表上认出「是哪门课」比字大更重要。
     * 下限仍是 9sp，与 [subSizeSp] 同一条底线（再小手机上读不出）。
     */
    fun shareSizeSp(size: Float): Float = (size - 2f).coerceAtLeast(9f)

    fun titleWeight(): FontWeight = FontWeight.SemiBold
}
