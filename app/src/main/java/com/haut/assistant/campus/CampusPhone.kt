package com.haut.assistant.campus

/**
 * **校园常用电话**（2026-11-30 用户要求「常用电话一键拨」）。
 *
 * ## 为什么不内置校内号码
 * 我没法在这台机器上核实河南工业大学各部门现在的真实号码。**编一串「0371-6775600x」出来
 * 比没有更糟** —— 半夜要找校医院的人，按这个打不通，或者打到别的单位去。
 *
 * 所以这里分成两种：
 * - **全国通用号**（110 / 119 / 120）：全国哪都一样，可以放心内置；
 * - **校内号码**：**默认留空**，第一次用让你照学校官网公告填一次，之后就是这页的一键拨。
 *   填过之后存在偏好里，重装 App 前一直在。
 *
 * ## 一件真事
 * 断网、半夜生病、宿舍漏水，这几种情况恰恰是最需要「点一下就能拨」的，
 * 而那时你可能连官网都打不开 —— 这也是为什么要把它存在本机、而不是做成一个网页链接。
 */
object CampusPhone {

    /** 一个号码槽。 */
    data class Item(
        /** 稳定键（存偏好用）。 */
        val key: String,
        val name: String,
        /** 什么时候会打这个电话。 */
        val whenTo: String,
        /** 预置号码：只有全国通用号才有值。 */
        val preset: String = ""
    )

    /** 一个分块。 */
    data class Group(val title: String, val items: List<Item>)

    /**
     * 全国通用号。**这些是可以内置的**：110/119/120 全国一致，不存在「填错」。
     */
    val EMERGENCY: Group = Group(
        "紧急（全国通用）",
        listOf(
            Item("alarm", "报警", "被盗、被抢、遇到危险、可疑人员", "110"),
            Item("fire", "火警", "起火、闻到焦味、消防通道被堵", "119"),
            Item("ambulance", "急救", "有人受伤、晕倒、呼吸困难、大出血", "120")
        )
    )

    /**
     * 校内号码槽：**全部留空**，等你自己填一次。
     *
     * 每个槽都写了「什么时候打」，填的时候你就知道自己填的是哪个部门。
     */
    val SCHOOL: Group = Group(
        "校内（第一次用请填一次）",
        listOf(
            Item("guard", "保卫处值班室", "校内纠纷、夜间需要护送、可疑人员"),
            Item("hospital", "校医院", "看病、开假条、体检、突发不适"),
            Item("jwc", "教务处", "选课、成绩、学籍、考试安排出问题"),
            Item("dorm", "宿管中心", "宿舍报修、门禁、换宿舍"),
            Item("repair", "后勤维修", "水电、下水道、门窗、空调报修"),
            Item("library", "图书馆", "借还书、超期、馆内设施"),
            Item("net", "校园网报障", "连不上网、认证失败、网速异常"),
            Item("student", "学生处", "助学贷款、奖学金、勤工助学")
        )
    )

    /** 界面顺序：紧急在最前（半夜出事不该还要往下翻）。 */
    val GROUPS: List<Group> = listOf(EMERGENCY, SCHOOL)

    /** 全部槽（测试与查找用）。 */
    fun all(): List<Item> = GROUPS.flatMap { it.items }

    /** 这个槽现在该拨哪个号：填过用填的，没填用预置的，都没有回空。 */
    fun numberFor(key: String, saved: Map<String, String>): String {
        val item = all().firstOrNull { it.key == key } ?: return ""
        val v = saved[key]?.trim().orEmpty()
        if (v.isNotEmpty()) return dialable(v)
        return dialable(item.preset)
    }

    /** 是否已经填过（决定界面显示「一键拨」还是「去填」）。 */
    fun filled(key: String, saved: Map<String, String>): Boolean {
        if (numberFor(key, saved).isNotBlank()) return true
        return false
    }

    /** 号码干不干净：只留数字与 `-`、`+`，给拨号盘用。 */
    fun dialable(number: String): String =
        number.trim().filter { it.isDigit() || it == '-' || it == '+' }

    /** 号码看着像不像个能拨的号（3~20 位数字）。 */
    fun looksValid(number: String): Boolean {
        val d = dialable(number).replace("-", "").replace("+", "")
        return d.length in 3..20 && d.all { it.isDigit() }
    }

    /** 存偏好时用：`key=number;key=number`。 */
    fun encode(saved: Map<String, String>): String =
        saved.entries.filter { it.value.isNotBlank() }.joinToString(";") { it.key + "=" + it.value }

    fun decode(text: String): Map<String, String> {
        if (text.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in text.split(";")) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            val k = part.substring(0, i).trim()
            val v = part.substring(i + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
        }
        return out
    }

    /** 说明（界面上显示）。 */
    const val NOTE =
        "校内号码我不内置：编一个打不通的号比没有更糟。第一次用请照学校官网公告填一次，" +
            "之后就在这一页点一下拨。点号码只是把号填进拨号盘，最后按拨出还是你自己。"

    /** 找一找（名字或用途里含关键字）。 */
    fun search(keyword: String): List<Item> {
        val k = keyword.trim()
        if (k.isEmpty()) return emptyList()
        return all().filter { it.name.contains(k) || it.whenTo.contains(k) }
    }
}
