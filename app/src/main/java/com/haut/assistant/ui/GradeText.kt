package com.haut.assistant.ui

import java.util.Locale

/**
 * 成绩页的文案逻辑：**纯函数、零 Android 依赖**，可以在 JVM 上一条条单测钉住。
 *
 * ## 为什么要单独一个文件
 * 「成绩那一格到底显示什么」有两类输入是我们控制不了的：一是教务给了
 * 「优秀」「合格」「缓考」这种文字成绩（见 `data.model.Grade.score`，这种时候它是 null），
 * 二是它什么都没给（空串）。把这两类输入的显示规则收在一个纯逻辑文件里，
 * 就能对着它们写测试，不必起模拟器、也不必等教务真的回一次文字成绩。
 *
 * ## 空值一律是「—」，不是 0
 * 绩点算不出来（`data.repo.GpaStat.Result.gpa` 为 null）时显示「—」。
 * **绝不给 0**：0 在很多学校是一个真实存在的绩点，拿它冒充「不知道」
 * 会让用户以为这门课考砸了 —— 而这两种情况对保研评定是完全不同的结论。
 */
object GradeText {

    /** 空值统一用这个破折号。 */
    const val DASH = "—"

    /**
     * 分数 → 显示文本。
     *
     * 空串回「—」；数字去掉多余的尾零（`85.0` 显示成 `85`、`85.50` 显示成 `85.5`）；
     * **不是数字的原样返回**（`优秀` 就显示 `优秀`，`缓考` 就显示 `缓考`）。
     */
    fun scoreText(cj: String): String = shown(cj)

    /**
     * 绩点 → 显示文本。规则与 [scoreText] 完全一样。
     *
     * 特意**不**在这里把 `-`、`--` 这类占位符当成「没给」：判断「教务到底给没给绩点」
     * 的口径只有一处（`data.repo.GpaStat.jwOf`），这里再列一份占位符名单就会有两处真相，
     * 迟早出现「这一行说没有绩点、上面的汇总卡却把它算进加权了」这种自相矛盾的界面。
     */
    fun pointText(jd: String): String = shown(jd)

    /**
     * 平均绩点 → 显示文本。null 回「—」。
     *
     * 真的是 0 的时候显示 `0.00` —— 那是算出来的 0，与「算不出来」是两件事，
     * 不能一起被藏起来。
     */
    fun gpaText(gpa: Double?): String {
        if (gpa == null || gpa.isNaN() || gpa.isInfinite()) return DASH
        return String.format(Locale.US, "%.2f", gpa)
    }

    /**
     * 学分 → 显示文本。去掉多余的尾零（`3.0` 显示成 `3`、`2.50` 显示成 `2.5`）。
     *
     * 负数回「—」：`data.repo.GpaStat.creditOfText` 认不出学分时回的哨兵值就是 -1.0，
     * 那是显式的「不知道」，显示成「-1 学分」比显示「—」错得多。
     */
    fun creditText(credit: Double): String {
        if (credit.isNaN() || credit.isInfinite() || credit < 0.0) return DASH
        return trimZeros(String.format(Locale.US, "%.2f", credit))
    }

    /**
     * 一句话概括这个学期：`共 N 门 / 学分 X / 绩点 Y / 挂科 Z 门`。
     *
     * [gpa] 为 null 时那一段写成「绩点暂无」而不是「绩点 0」——
     * 「还没出成绩、算不出绩点」和「绩点是 0」对用户是两件事。
     * 至于**这一句话到底按什么口径算的**，由调用方把
     * `data.repo.GpaStat.Result.formula` 一起显示出来，本函数不负责解释（也解释不了）。
     */
    fun termSummary(count: Int, credit: Double, gpa: Double?, failed: Int): String {
        val part = if (gpa == null || gpa.isNaN() || gpa.isInfinite()) {
            "绩点暂无"
        } else {
            "绩点 ${gpaText(gpa)}"
        }
        return "共 $count 门 / 学分 ${creditText(credit)} / $part / 挂科 $failed 门"
    }

    /** 非空文本的公共规则，见 [scoreText]。 */
    private fun shown(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return DASH
        // 认不出数字就原样显示：「优秀」「合格」「缓考」「不及格」都是正经成绩，不是脏数据
        if (t.toDoubleOrNull() == null) return t
        return trimZeros(t)
    }

    /**
     * 去掉数字文本多余的尾零。
     *
     * 故意在**原文**上删字符，而不是先转 Double 再格式化：
     * 一是教务的成绩列可能出现很长的数字（转 Int 会溢出，转 Double 又会变成科学计数法），
     * 二是原文写了几位小数就是它给的几位，多出来的尾零才是我们该去掉的东西 ——
     * 我们没资格替教务四舍五入。
     */
    private fun trimZeros(num: String): String {
        if (!num.contains('.')) return num
        var s = num.trimEnd('0')
        if (s.endsWith('.')) s = s.substring(0, s.length - 1)
        // 只剩符号（`-.0` 这种）或小数点前什么都没有（`.0`）时补一个 0，别显示成空串
        if (s.isEmpty()) return "0"
        if (s == "-" || s == "+") return s + "0"
        // 省略了整数部分的写法（`.5`、`-.5`）补上 0：`.5` 是**零点五**，
        // 直接显示成 `.5` 已经不好读，要是被谁当成 5 就是把成绩报错了。
        if (s.startsWith(".")) return "0$s"
        if (s.startsWith("-.")) return "-0" + s.substring(1)
        if (s.startsWith("+.")) return "+0" + s.substring(1)
        return s
    }
}
