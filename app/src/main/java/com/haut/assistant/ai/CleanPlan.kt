package com.haut.assistant.ai

/**
 * **清理 / 整理计划**（2026-11-30 用户要求）。
 *
 * ## 为什么要「先列计划、逐条确认」
 * 「帮我清理手机」这句话背后可能是删掉你三年前的论文初稿。所以这里不直接动手：
 * AI 只能输出一份**计划文本**，App 解析成条目，用户**逐条勾选**之后才执行。
 *
 * ## 认的写法（用户给的那两种，加上移动的目标目录）
 * ```
 * 删除: a.txt
 * a.txt -> 备份/
 * a.txt => 备份/      （箭头两种都认）
 * ```
 * 解析不出来的行**不算条目**，而是记进 [Plan.ignored] —— 让用户看到「有 3 行没看懂」，
 * 而不是默默丢掉（那会让人以为计划包含了它）。
 */
object CleanPlan {

    /** 一项计划。 */
    data class Item(
        val kind: Kind,
        /** 源（工作区里的相对名）。 */
        val from: String,
        /** 目标（移动时的目标目录/新名）。 */
        val to: String = ""
    ) {
        enum class Kind { DELETE, MOVE }

        /** 一行说明。 */
        fun line(): String =
            if (kind == Kind.DELETE) "删除 " + from else "把 " + from + " 移到 " + to
    }

    /** 解析结果。 */
    data class Plan(
        val items: List<Item> = emptyList(),
        val ignored: Int = 0,
        /**
         * 这段文字**更像说明而不是计划**（2026-12-02 修：比值门以前是空转的）。
         *
         * 判据见 [parse] 的第三道门。为真时 [ok] 为 false，界面就不会弹「开始执行」那张卡 ——
         * 但条目还留着，`file.multi` 之类想复用解析结果的调用方仍能读到。
         */
        val explanation: Boolean = false
    ) {
        val ok: Boolean get() = items.isNotEmpty() && !explanation
    }

    /** 解析计划文本。 */
    /**
     * 解析一份「整理计划」。
     *
     * ## 三道门（2026-12-01 真机截图踩到的坑）
     * 用户问「工作区有什么」，模型回了一串**说明**：
     * ```
     * - 查某文件内容 → file.list {...}
     * - 查总占用 → file.du {...}
     * ```
     * 以前这里把每一行都当「移动」，于是弹出「把 查总占用 移到 file.du {}」这种要人确认的计划 ——
     * 点下去是真会动文件的。所以现在：
     * 1. **意图门**：用户那句话得是整理/移动/删除/改名/归类这类意图，否则一律不解析；
     * 2. **名字门**：[looksLikeName] 收紧 —— 纯中文短语（没有扩展名、没有斜杠）不算文件名；
     * 3. **比值门**：看不懂的行远多于看懂的（且 ≥10 行），判定"这是一段说明不是计划"。
     */
    fun parse(text: String, userQuestion: String = ""): Plan {
        if (text.isBlank()) return Plan()
        // ① 意图门
        if (userQuestion.isNotBlank() && !looksLikeTidyIntent(userQuestion)) return Plan()
        val items = ArrayList<Item>()
        var ignored = 0
        for (raw in text.split("\n")) {
            val line = raw.trim().trimStart('-', '*', '·').trim()
            if (line.isEmpty()) continue
            // 删除：`删除: a.txt` / `删除 a.txt` / `删掉 a.txt`
            val del = Regex("^(?:删除|删掉|delete)\\s*[:：]?\\s*(.+)$", RegexOption.IGNORE_CASE)
                .find(line)
            if (del != null) {
                val f = del.groupValues[1].trim()
                if (f.isEmpty()) ignored++ else items.add(Item(Item.Kind.DELETE, f))
                continue
            }
            // 移动：`a -> b` / `a => b`
            val mv = Regex("^(.+?)\\s*(?:->|=>|→)\\s*(.+)$").find(line)
            if (mv != null) {
                val f = mv.groupValues[1].trim()
                val t = mv.groupValues[2].trim()
                if (f.isEmpty() || t.isEmpty() || !looksLikeName(f) || !looksLikeName(t)) ignored++
                else items.add(Item(Item.Kind.MOVE, f, t))
                continue
            }
            ignored++
        }
        // ③ 比值门：看不懂的行远多于看懂的 → 这段多半是说明
        // **2026-12-02 修**：以前这一支和兜底返回的是同一个东西（`Plan(items, ignored)`），
        // 等于门根本没装；现在真判成说明就把 `ok` 关掉，条目留着但不弹执行卡。
        if (items.isNotEmpty() && ignored >= 10 && ignored > items.size * 3) {
            return Plan(items, ignored, explanation = true)
        }
        return Plan(items, ignored)
    }

    /** 用户这句话是不是「整理/移动/删除/改名」这类意图（意图门用）。 */
    fun looksLikeTidyIntent(q: String): Boolean {
        val words = listOf("整理", "归类", "收拾", "移动", "移到", "移进", "挪到", "放到",
            "删除", "删掉", "清理", "清掉", "改名", "重命名", "归档")
        return words.any { q.contains(it) }
    }

    /** 像不像一个文件名/路径（用来挡住「把这句话当移动」）。 */
    private fun looksLikeName(s: String): Boolean {
        if (s.isBlank() || s.length > 60) return false
        if (s.any { it in "「」『』：:，,。、？?！!；;…" }) return false
        // 带明显口语的也不算（「请先到」「选一个目录」这种）
        if (s.contains("请") || s.contains("先") || s.contains("选") || s.contains("告诉我")) return false
        // 说明性短语的典型形态：`查总占用`、`看最大文件` —— 纯中文、没扩展名、没斜杠
        val hasExt = Regex("\\.[A-Za-z0-9]{1,6}$").containsMatchIn(s)
        val hasSlash = s.contains("/")
        val hasAscii = s.any { it.code < 128 }
        val cjkOnly = s.all { it.code > 127 || it == ' ' }
        if (cjkOnly && !hasExt && !hasSlash) return false
        // 一整句话（含空格且不像路径）也不算
        if (s.contains(" ") && !hasSlash && !hasExt && !hasAscii) return false
        return true
    }

    /** 一句总结：`计划 6 条：删 2 个、移 4 个；有 1 行没看懂`。 */
    fun summary(plan: Plan): String {
        if (plan.items.isEmpty()) {
            return if (plan.ignored > 0) "没解析出可执行的条目（有 " + plan.ignored + " 行没看懂）"
            else "没有条目"
        }
        val del = plan.items.count { it.kind == Item.Kind.DELETE }
        val mv = plan.items.count { it.kind == Item.Kind.MOVE }
        return "计划 " + plan.items.size + " 条：删 " + del + " 个、移 " + mv + " 个" +
            (if (plan.ignored > 0) "；有 " + plan.ignored + " 行没看懂" else "")
    }

    /** 让模型按这个格式出计划的提示词片段（拼进系统提示词）。 */
    const val FORMAT_HINT =
        "要清理或整理文件时，**先只输出计划**，一行一条，格式只认这两种：\n" +
            "删除: 文件名\n" +
            "文件名 -> 目标目录/\n" +
            "不要自己执行，也不要在计划里写别的格式。用户会逐条勾选后由 App 执行。"
}
