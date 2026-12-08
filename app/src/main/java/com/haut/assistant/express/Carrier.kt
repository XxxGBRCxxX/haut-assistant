package com.haut.assistant.express

/**
 * 快递公司：**单号识别**用的那张表（2026-12-08，用户要求「快递五平台合一」）。
 *
 * ## 为什么要自己识别
 *
 * 五个平台都要「快递公司编码」这个参数，而用户手上只有一串数字。快递100 有在线识别接口
 * （`/autonumber/auto`），但那要 key；其它几家干脆没有。所以这里用**单号规则**先判一次：
 * 判得出来就直接查，判不出来让用户在界面上选 —— 不猜、不硬塞一个默认公司。
 *
 * ## 规则的来源与效力
 *
 * 规则取自各家的公开编码规范（顺丰 12 位数字、京东 `JD` 开头、中通 12~14 位、圆通 `YT`、
 * 韵达 13 位、申通 `77/88/66/55` 起头的老格式与 `YT` 之后的 `773` 段、极兔 `JT`、
 * 德邦 `DPK`、EMS 以 `E` 开头 13 位等）。同一串数字可能同时命中两家（比如 12 位纯数字
 * 既像顺丰也像中通），所以 [detect] 回的是**候选列表**，顺序即优先级 ——
 * 界面把它摆成可点的候选，用户点一下就行。
 *
 * 这份表只影响「先试谁」，判错也只是查不到，不会把别人的件混进来（单号本身是查询键）。
 */
enum class Carrier(
    /** 快递100 的编码 */
    val kd100: String,
    /** 快递鸟的编码 */
    val kdniao: String,
    /** 界面上显示的名字 */
    val label: String,
    /** 顺丰丰桥等的编码（没有就留空） */
    val sfCode: String = ""
) {
    SF("shunfeng", "SF", "顺丰", "SF"),
    JD("jd", "JD", "京东", "JD"),
    ZTO("zhongtong", "ZTO", "中通", "ZTO"),
    YTO("yuantong", "YTO", "圆通", "YTO"),
    YUNDA("yunda", "YD", "韵达", "YD"),
    STO("shentong", "STO", "申通", "STO"),
    JTSD("jtexpress", "JTSD", "极兔", "JTSD"),
    DBWL("debangwuliu", "DBL", "德邦", "DBL"),
    EMS("ems", "EMS", "EMS", "EMS"),
    YZPY("youzhengguonei", "YZPY", "邮政包裹", "YZPY"),
    ZJS("zhaijisong", "ZJS", "宅急送", "ZJS"),
    OTHER("", "", "其它 / 不确定", "");

    companion object {

        /** 去掉空格与连字符后的纯单号（大写的字母 + 数字）。 */
        fun clean(raw: String): String = raw.trim().replace(" ", "").replace("-", "").uppercase()

        /**
         * 认出可能的快递公司，**按可能性从高到低**。
         *
         * 认不出来回空表 —— 界面据此要求用户自己选，绝不默认成顺丰。
         */
        fun detect(raw: String): List<Carrier> {
            val n = clean(raw)
            if (n.length < 8) return emptyList()
            val out = LinkedHashSet<Carrier>()
            when {
                n.startsWith("JD") && n.length in 12..20 -> out += JD
                n.startsWith("SF") && n.length in 12..17 -> out += SF
                n.startsWith("YT") && n.length in 12..16 -> out += YTO
                n.startsWith("JT") && n.length in 12..16 -> out += JTSD
                n.startsWith("DPK") -> out += DBWL
                n.startsWith("E") && n.length == 13 && n[1].isLetter() -> out += EMS
                n.startsWith("77") || n.startsWith("88") || n.startsWith("66") || n.startsWith("55") ->
                    out += STO
            }
            if (n.all { it.isDigit() }) {
                when (n.length) {
                    12 -> {
                        // 12 位纯数字：顺丰与中通都可能，顺丰排前面（校园里顺丰件最多）
                        out += SF
                        out += ZTO
                        out += YTO
                    }
                    13 -> {
                        out += YUNDA
                        out += ZTO
                    }
                    14, 15 -> out += ZTO
                    18, 19 -> out += JD
                }
            }
            // 认不出来时不要瞎猜：只把「未知」交给界面
            return out.toList()
        }

        /** 按编码找一家（平台的回包里常带编码）。 */
        fun ofKd100(code: String): Carrier =
            entries.firstOrNull { it.kd100.isNotEmpty() && it.kd100.equals(code, true) } ?: OTHER

        /** 按快递鸟编码找一家。 */
        fun ofKdniao(code: String): Carrier =
            entries.firstOrNull { it.kdniao.isNotEmpty() && it.kdniao.equals(code, true) } ?: OTHER
    }
}
