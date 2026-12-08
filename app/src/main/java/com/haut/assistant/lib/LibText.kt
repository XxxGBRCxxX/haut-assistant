package com.haut.assistant.lib

/**
 * 图书馆界面上的话术与换算（纯逻辑，好单测）。
 *
 * ## 两条规矩
 * 1. **不知道就说不知道** —— 状态码没见过、位置没写、趋势是空的，都照实说；
 *    不许拿「可借」「暂无」这种看着像结论的词顶上（与教务那半边的规矩一致）。
 * 2. **一句话里不带半角冒号** —— 详情页会按「：」切栏目（`ui/common/GdUi.kt`
 *    那条老规矩），说明句里带冒号会被渲染成一个假栏目。
 */
object LibText {

    // ------------------------------------------------------------- 检索结果

    /** 「共 15215 条，这一页 20 条」 */
    fun totalLine(page: OpacJson.Page): String {
        if (page.total <= 0) return "没有查到。换个词，或者把筛选去掉再试一次"
        val extra = if (page.actualTotal > page.total) "（不合并重复记录是 ${page.actualTotal} 条）" else ""
        return "共 ${page.total} 条$extra，这一页 ${page.books.size} 条"
    }

    // ------------------------------------------------------------- 借阅趋势

    /** 趋势图的纵轴上限（全 0 时回 1，免得除零） */
    fun trendMax(trend: List<Pair<String, Int>>): Int =
        maxOf(1, trend.maxOfOrNull { it.second } ?: 1)

    /** `2025-11` → `2025年11月`；认不出、或月份不在 1–12，就原样回 */
    fun monthLabel(key: String): String {
        val parts = key.trim().split("-")
        if (parts.size != 2) return key
        val y = parts[0].toIntOrNull() ?: return key
        val m = parts[1].toIntOrNull() ?: return key
        if (m !in 1..12) return key
        return "${y}年${m}月"
    }

    /**
     * `2025-11` → `11月`（柱图下面一条柱只放得下两三个字）；认不出或月份不在 1–12 就原样回。
     *
     * 别拿 [monthLabel] 截前两个字来凑：`2025年11月`.take(2) 是「20」，
     * 十二根柱子会一起写着「20月」（设备上真这么错过一次）。
     */
    fun shortMonth(key: String): String {
        val parts = key.trim().split("-")
        if (parts.size != 2) return key
        val m = parts[1].toIntOrNull() ?: return key
        if (m !in 1..12) return key
        return "${m}月"
    }

    /**
     * 书目信息里的字段名 → 中文栏目名。
     *
     * 教务那套回包给的是**原始键名**（`title`/`author`/`pubYear`/`isbn`/`docType`…），
     * 直接铺在界面上会出现一列英文键名；认不出的键**原样回**（不许瞎编一个中文名）。
     */
    fun fieldLabel(key: String): String = when (key.trim()) {
        "title" -> "题名"
        "author" -> "责任者"
        "publisher" -> "出版社"
        "pubYear", "pub_year" -> "出版年"
        "isbn" -> "ISBN"
        "docType", "doc_type" -> "文献类型"
        "callno", "callNo" -> "索书号"
        "classno" -> "中图法分类号"
        "subject" -> "主题"
        "language" -> "语种"
        "pages" -> "页数"
        else -> key
    }

    /**
     * 文献类型代码 → 人话。
     *
     * 图书馆回的是 `doc.01` 这种代码（`search_confs.docTypeRelation`：`doc.01`–`doc.04`
     * 是图书、`doc.11` 是期刊）。认不出的代码**原样回**，不冒充。
     */
    fun docTypeText(code: String): String = when (code.trim()) {
        "doc.01", "doc.02", "doc.03", "doc.04" -> "图书"
        "doc.11" -> "期刊"
        else -> code
    }

    fun trendLine(trend: List<Pair<String, Int>>): String {
        if (trend.isEmpty()) return "图书馆没给这本书的借阅趋势"
        val sum = trend.sumOf { it.second }
        if (sum <= 0) return "有近 ${trend.size} 个月的记录，这几个月一次都没借出去"
        val top = trend.maxByOrNull { it.second }
        val name = top?.let { monthLabel(it.first) }.orEmpty()
        return "近 ${trend.size} 个月借出 $sum 次，最多的是 $name（${top?.second ?: 0} 次）"
    }

    // ------------------------------------------------------------- 馆藏

    /** 一条馆藏一句话：索书号 · 馆藏地 · 状态 · 在架册数 */
    fun holdingLine(h: OpacJson.Holding): String {
        val call = h.callNo.ifBlank { "没有索书号" }
        val where = h.where.ifBlank { "馆藏地没写" }
        val state = if (h.canBorrow) "可借" else h.status.ifBlank { "状态未知" }
        val n = if (h.itemsCount > 0) "，${h.itemsAvailable}/${h.itemsCount} 册在架" else ""
        return "$call · $where · $state$n"
    }

    /** 一本纸本书在书架上找不找得到 —— 导航按钮要不要给 */
    fun canNavigate(h: OpacJson.Holding): Boolean = h.barCode.isNotBlank()

    /**
     * 「带我去找」在**软件内**弹出的那段话（用户要求别再把人扔到浏览器里）。
     *
     * 一律照抄图书馆给的原话（馆藏地/索书号/条码/状态），**不自己编楼层方位** ——
     * 编出来的「东侧第三排」比不给更坏。说明句里不写冒号（工程硬约定）。
     */
    fun shelfGuide(title: String, h: OpacJson.Holding): String {
        val name = title.trim().ifBlank { "这本书" }
        val lines = mutableListOf<String>()
        lines += "《$name》这一册在 ${h.where.ifBlank { "图书馆没写馆藏地" }}。"
        lines += if (h.callNo.isBlank()) {
            "图书馆没给这本的索书号，到书架只能按题名找。"
        } else {
            "书架上的索书号是 ${h.callNo}。"
        }
        if (h.barCode.isNotBlank()) lines += "这一册的条码是 ${h.barCode}。"
        lines += if (h.canBorrow) {
            "现在${if (h.itemsCount > 0) "有 ${h.itemsAvailable} 册在架，可借。" else "可借。"}"
        } else {
            "现在的状态是「${h.status.ifBlank { "图书馆没写" }}」。"
        }
        lines += "图书馆自己的取书导航网页在浏览器里打开更清楚，要用再点下面那颗。"
        return lines.joinToString("\n")
    }

    // ------------------------------------------------------------- 座位

    /** 座位能不能约：**只看接口给的 `can`**，不拿别的字段猜 */
    fun seatState(seat: SeatJson.Seat): String = if (seat.can) "可约" else "不可约"

    /**
     * 座位图上那一格的两三个字（一行四格，全名「五层中区 01桌 A座」会折成两行）。
     *
     * 先用服务器给的短名（`seatShortName`）；没有就取座位名的最后一段
     * （「五层中区 01桌 A座」→「A座」）。两样都取不到才回座位号 —— 绝不留空格子。
     */
    fun seatShort(seat: SeatJson.Seat): String {
        val s = seat.short.trim()
        if (s.isNotBlank()) return s
        val tail = seat.name.trim().substringAfterLast(' ').trim()
        return tail.ifBlank { "座位 ${seat.id}" }
    }

    /**
     * 座位一行：「五层中区 01桌 A座 · 可约」。
     *
     * 桌号只在**座位名里没带**的时候才补括号：服务器的 `seatName` 常常已经是
     * 「五层中区 01桌 A座」，再补一段会变成「… A座（01桌）」（模拟器上真这么显示过）。
     */
    fun seatLine(seat: SeatJson.Seat): String {
        val t = seat.table
        val suffix = if (t.isBlank() || seat.name.contains(t)) "" else "（$t）"
        return "${seat.name}$suffix · ${seatState(seat)}"
    }

    /**
     * 连座一行：「03桌 A–C 座（3 个连座）」。
     *
     * 注意别拿 [SeatPick.Block.label] 拼进来：那个 label 自己已经带了桌号与「（3 个）」，
     * 两段一拼会变成「03桌 03桌 A–C 座（3 个）（3 个连座）」（真在模拟器上这么错过一次，
     * 见 `_work/lib/notes_ui.md` 那批之后的设备走查）。
     *
     * 单座的块（用户 m19225 的「1 个」档就是这种）不能写成「A–A 座」：那看着像连座。
     */
    fun blockLine(b: SeatPick.Block): String {
        val t = b.table.ifBlank { "桌号认不出" }
        if (b.seats.size <= 1) return "$t ${b.range} 座"
        return "$t ${b.range} 座（${b.seats.size} 个连座）"
    }

    // ------------------------------------------------------------- 空间

    /** 空间状态：平台只给原始码，如实翻译，认不出的原样显示（原值先 trim，免得出现两个空格） */
    fun roomState(status: String): String {
        val s = status.trim()
        return when (s) {
            "0" -> "空闲"
            "1" -> "已被人约了"
            "" -> "状态没写"
            else -> "状态码 $s（认不出）"
        }
    }

    fun roomLine(room: SeatJson.Room): String {
        val spec = room.specText.ifBlank { "面积与人数没写" }
        val where = listOf(room.layer, room.name).filter { it.isNotBlank() }.joinToString(" ")
        val head = where.ifBlank { "空间 ${room.id}" }
        return "$head · $spec · ${roomState(room.status)}"
    }

    /**
     * 研讨间那第二行：有人用就说单位，没人用就列可约时段，两样都没有就回**空串**
     * （不硬凑一行，也不把上一行已经说过的面积人数再说一遍）。
     */
    fun roomSubLine(room: SeatJson.Room): String {
        if (room.usedBy.isNotBlank()) return "在用 · ${room.usedBy}"
        val times = room.courseTimes.filter { it.label.isNotBlank() || it.start.isNotBlank() }
        if (times.isEmpty()) return ""
        val text = times.joinToString("、") { t ->
            val span = listOf(t.start, t.end).filter { it.isNotBlank() }.joinToString("–")
            listOf(t.label, span).filter { it.isNotBlank() }.joinToString(" ")
        }
        return "可约时段 · $text"
    }

    // ------------------------------------------------------------- 时间

    /** 「2026-10-15 16:30 → 18:00」（同一天只写一次日期） */
    fun windowText(start: String, end: String): String {
        val s = start.trim()
        val e = end.trim()
        if (s.isBlank() || e.isBlank()) return "时间还没定"
        val sd = s.substringBefore(" ")
        val ed = e.substringBefore(" ")
        val st = s.substringAfter(" ", "")
        val et = e.substringAfter(" ", "")
        return if (sd == ed && st.isNotBlank() && et.isNotBlank()) "$sd $st → $et" else "$s → $e"
    }

    /** 时长说法（给用户确认「约多久」用） */
    fun lengthText(start: String, end: String): String {
        val a = start.trim()
        val b = end.trim()
        if (a.isBlank() || b.isBlank()) return ""
        val hm = Regex("(\\d{1,2}):(\\d{2})")
        val ma = hm.find(a.substringAfter(" ", "")) ?: return ""
        val mb = hm.find(b.substringAfter(" ", "")) ?: return ""
        val from = ma.groupValues[1].toIntOrNull() ?: return ""
        val fm = ma.groupValues[2].toIntOrNull() ?: return ""
        val to = mb.groupValues[1].toIntOrNull() ?: return ""
        val tm = mb.groupValues[2].toIntOrNull() ?: return ""
        val mins = (to * 60 + tm) - (from * 60 + fm)
        if (mins <= 0) return ""
        return "${mins / 60} 小时 ${mins % 60} 分钟"
    }

    // ------------------------------------------------------------- 统一话术

    /** 要登录才做得成的事，统一这一句 */
    fun needLogin(what: String): String = "要${what}得先登录智慧空间（学号 + 统一认证密码 + 验证码）"

    /**
     * 要登录**书目系统**（libspace）才做得成的事。
     *
     * 与 [needLogin] 分开：座位、研讨间在「智慧空间」，查书、馆藏与借阅趋势在「书目系统」，
     * 两边是两套登录（同一套统一认证口令，但会话各是各的）。混用会把用户指到错的地方去找按钮。
     *
     * **这条现在已无调用者** —— 2026-10-16 起书名旁边那颗「预约」改成去智慧空间约座位，
     * 书目系统这边没有要登录的动作了（原来那句说的是委托预约），文案留着只为记录口径。
     */
    fun needLibLogin(what: String): String =
        "要${what}得先登录图书馆的书目系统（学号 + 统一认证密码，就在这一页的「书目系统」那一块）"

    /**
     * 原来那条「委托」路一键预约前的确认文案（把位置写进去，用户才能判断值不值得跑一趟）。
     *
     * **这一条与 [afterBook]、[requestBlocked] 现在都已无调用者** —— 2026-10-16 起书名旁边
     * 那颗「预约」改成去智慧空间约座位（诚实口径见 [BOOK_SEAT_HONEST]），这三句里说的
     * 「提交委托」已经不是现在做的事了，留着只为记录当时的口径，**不要拿它去接新的界面**。
     */
    fun confirmBook(title: String, place: String): String {
        val p = place.ifBlank { "馆藏位置还没拉到" }
        return "要预约《$title》吗？\n\n$p\n\n点「确定预约」就按上面这个位置提交委托。"
    }

    /** 原「委托」路成功之后告诉用户去哪儿拿、去哪儿确认签到（**已无调用者**，见 [confirmBook] 上面那条） */
    fun afterBook(place: String): String {
        val p = place.ifBlank { "馆藏地" }
        return "委托提交了。到 $p 的服务台取书，记得带校园卡。"
    }

    /**
     * 图书馆说这一册现在**不能**委托（回包里 `canRequest=0`）。
     *
     * **已无调用者**（见 [confirmBook] 上面那条）：现在那颗「预约」去智慧空间约座位，
     * 不再提交委托。下面这套说法本身没改，照旧是当时的口径。
     *
     * 这句是给**提交之前**用的，不是给失败之后用的：后端在 `item_copies` 回包里就已经写了原因
     * （实测拿到的是 `META-403254: 系统未开通预约服务`），照着前端脚本的口径
     * （`0 === canRequest ? 不可请求 : 可请求`）我们也先说不 ——
     * 不能等提交完再把服务器那句错误码念给用户（那时用户已经白等一趟了）。
     *
     * 原因那句照抄服务器原话（它是图书馆自己的说法，我们不替它总结），
     * 但**不编**：它没写原因时就直说「它没写原因」。
     */
    fun requestBlocked(place: String, remark: String): String {
        val what = if (place.isBlank()) "这一册" else "「$place」这一册"
        val why = remark.trim()
        return if (why.isEmpty()) {
            "图书馆说$what 现在不能委托预约（它没写原因）。"
        } else {
            "图书馆说$what 现在不能委托预约。它说的是「$why」"
        }
    }

    /** 座位/空间预约成功之后提醒签到（用户要求写清「云上工大」这一步） */
    fun afterSeat(kind: String, where: String): String =
        "约上了 $where。开始前 10 分钟到开始后 65 分钟内要在「云上工大」的智慧空间里签到，" +
            "不然平台会把${kind}释放掉。"

    /**
     * 约座位前的确认：把座位名与时间都摊开（时间错了取消很麻烦）。
     *
     * `remind` 是这台手机上的提醒计划那一句（用户 m19225：「到座位前提示和结束前提示
     * 均放在点击预约后的详细弹窗中」），由调用方按用户当前的设置拼好传进来 ——
     * 具体提前几分钟存在 `seat/SeatReminder.kt` 里，不在这一层编。
     */
    fun confirmSeat(seatName: String, start: String, end: String, remind: String = ""): String {
        val w = windowText(start, end).ifBlank { "时间没拿到" }
        val tail = if (remind.isBlank()) "" else "\n\n$remind"
        return "要预约「$seatName」吗？\n\n时间：$w\n\n" +
            "点「约这个座位」就提交。约上之后要在开始前 10 分钟到开始后 65 分钟内去「云上工大」" +
            "签到，不然平台会把座位收回去。$tail"
    }

    /**
     * 确认弹窗里那句「这台手机会怎么提醒你」。
     *
     * 两条都要说（开始前 + 结束前），**关着的那条也要说**：用户看不到一条关掉的提醒，
     * 就会以为「约上了竟然一点提醒都没有」。结束提醒的提前量是 0 表示关掉。
     */
    fun remindBoth(startAhead: Int, endAhead: Int): String = if (endAhead <= 0) {
        "提醒：这台手机会在开始前 $startAhead 分钟叫你一声（结束提醒关着，想开去「预约 → 我的」）。"
    } else {
        "提醒：这台手机会在开始前 $startAhead 分钟叫你一声、结束前 $endAhead 分钟再叫一声" +
            "（想改去「预约 → 我的」）。"
    }

    /**
     * 约研讨间前的确认。
     *
     * **时间不在这里编**：研讨间那条接口要一个真实窗口，界面上按服务器给的默认时段
     * （今天、从当前时刻起 2 小时）提交，说不清就不提交 —— 所以这段话也照实说「按默认时段」。
     */
    fun confirmRoom(name: String): String =
        "要预约「$name」吗？\n\n时间按智慧空间今天的默认时段（从当前时刻起 2 小时）提交。" +
            "约上之后同样要去「云上工大」签到。"

    /**
     * 服务器那句话，翻成人话 —— 但**不编原因**。
     *
     * 实测智慧空间失败时回的常常是 i18n 的兜底串
     * （`No message found under code 'seat.10042' for locale ''`），原样给用户看等于没说；
     * 这里把它的错误码抠出来照实转述。抠不出错误码、又不是空串，就原样回它自己的话；
     * 一个字都没写时才说「没写原因」。
     */
    fun serverSaid(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return "服务器没写原因（只给了一个错误码）"
        val m = SERVER_CODE.find(t) ?: return t
        return "智慧空间拒绝了这次操作，它只给了错误码 ${m.groupValues[1]}（没配中文说明）"
    }

    // ------------------------------------------------------------- 从一本书去约座位
    //
    // 用户 2026-10-16 的要求：点书名旁边那颗「预约」之后**不再走图书馆的委托**
    // （那条路被图书馆自己拒了 —— 界面上的原话是「图书馆没接受这次委托（回包码 -1）」），
    // 改成在智慧空间里给用户约一个座位，并把书的位置说清楚（他是去馆里取书的那个人）。
    //
    // 这一组文案的三条硬要求：
    //  ① **诚实口径**（[BOOK_SEAT_HONEST]）：绝不许让用户以为约的是这本书；
    //  ② 书在哪儿照 [OpacJson.Holding] 的原样写（[bookSeatWhere]），一个字都不编；
    //  ③ 结果照实呈服务器原话（成功/失败都不自己编话），成功还要指出「我的」那一格。

    /**
     * 一本检索结果里「真正会用到的那一处馆藏」。
     *
     * 能借的优先（用户要的是「我现在能不能拿到」），一条能借的都没有就用第一处；
     * 一处都没有回 `null` —— **不编一处馆藏出来**，界面据此如实说「馆藏没拉到」。
     */
    fun bookHolding(book: OpacJson.Book): OpacJson.Holding? =
        book.borrowable.firstOrNull() ?: book.holdings.firstOrNull()

    /** 同上，从详情页那一列馆藏里挑：能借的优先，一处都没有回 `null`。 */
    fun bookHolding(holds: List<OpacJson.Holding>): OpacJson.Holding? =
        holds.firstOrNull { it.canBorrow } ?: holds.firstOrNull()

    /**
     * 预约座位那个弹窗的**第一段** —— 这本书在哪儿。
     *
     * 馆藏地（[OpacJson.Holding.where]）、索书号、状态**都照图书馆给的原样写**，
     * 一个字都不编：楼层方位那种平台没给的字段一概不写（编出来的「东侧第三排」比不给更坏）。
     * 一处馆藏都没读到（[h] 为 `null`）时如实说没读到。
     *
     * 与 [requestBlocked] 同类的一处例外：**索书号是照抄的值**，它自己带半角冒号时
     * 这句话里就会有那个冒号（那是图书馆的数据，不是我们写的说明句）。
     */
    fun bookSeatWhere(title: String, h: OpacJson.Holding?): String {
        val name = title.trim().ifBlank { "这本书" }
        if (h == null) return "《$name》这一次没读到纸本馆藏（图书馆没给馆藏地）。"
        val where = h.where.ifBlank { "图书馆没写馆藏地" }
        val call = if (h.callNo.isBlank()) "图书馆没给这本的索书号" else "书架上的索书号是 ${h.callNo}"
        val state = if (h.canBorrow) {
            "现在可借"
        } else {
            // 状态那句里的书名号不空着：图书馆没写状态就照实说它没写（不编一个「在架」）
            "现在的状态是「" + h.status.ifBlank { "图书馆没写" } + "」"
        }
        return "《$name》这一册在 $where，$call，$state。"
    }

    /**
     * **诚实口径那一句**（硬要求，不许省、不许改口气）。
     *
     * 用户点的是书名旁边那颗「预约」，很容易以为约上了这本书本身；这句话必须原样出现在
     * 弹窗正文最显眼的位置。书目系统那条「委托」（让馆员从架上取书）**已经被图书馆自己拒了**，
     * 所以每一次都要说清这次约的是智慧空间的**座位**。
     */
    const val BOOK_SEAT_HONEST =
        "这一步是在智慧空间里给你约一个座位，不是约这本书，也不是让馆员替你取书。" +
            "书就一直在馆里的书架上，约上座位之后你自己去架上取。"

    /** 弹窗里两条路的那句总说明（[BOOK_SEAT_RANDOM] 与 [BOOK_SEAT_MANUAL] 两颗） */
    const val BOOK_SEAT_PATHS = "下面两条路随便挑一条。挑完就提交一次座位预约，不会提交第二次。"

    /** 「随机」那条路那颗按钮上的字 */
    const val BOOK_SEAT_RANDOM = "随机选一个空位"

    /** 「展开」那条路那颗按钮上的字 */
    const val BOOK_SEAT_MANUAL = "展开显示可用座位"

    /**
     * 随机那条路的说明：**说清随机的范围**，不含糊。
     *
     * 「可约的区域」是现成的判据（区域的 `can` 为真、它挂的那一层开着，见
     * `assistant/BookPlan.bookableRegions`），一次只问前几个（`BookPlan.MAX_REGION_TRIES` 个），
     * 所以这句话里把「先问可约座位多的那几处」也说出来 —— 不能说得像「全馆所有座位里抽」。
     *
     * **优先那一片**这一句不写在这里：认得出与认不出是两种说法，由调用方按
     * [bookSeatPreferNote] / [bookSeatNoPlaceNote] / [bookSeatNoMatchNote] 挑一句摆在上面。
     */
    const val BOOK_SEAT_RANDOM_NOTE =
        "随机会在能约的区域里挑一个现在空着的座位（一次只问前几处，可约座位多的先问），挑到哪个就约哪个。"

    /** 展开那条路的说明：点了就提交，所以先把这一点写在座位图上面 */
    const val BOOK_SEAT_MANUAL_NOTE = "下面就是座位图，一格一个座位。点哪一格就约哪一格，点完就提交（不能约的格子点不动）。"

    /** 约多久（时长取预约页的默认档，见 `ui/lib/LibBookPane.kt` 的 `hours` 默认值） */
    fun bookSeatHours(hours: Int): String {
        val h = if (hours < 1) 1 else hours
        return "约多久按智慧空间那一刻回的时段算，从它给的开始时刻起 $h 小时，不超过它给的闭馆时间。"
    }

    /** 座位图那些区域一次最多画几个（与 `SeatFilter.MAX_MERGE_REGIONS` 同一个数） */
    fun bookSeatGridNote(max: Int): String =
        "一次最多画 $max 个区域（可约座位多的排在前面）。要看别处，用上面的方位与区域筛。"

    /**
     * 选中一个座位、正要提交时那一句（座位、区域、时段都摊开）。
     *
     * 只在**时段已经拿到**之后调（拿不到时段就不提交，见 [BOOK_SEAT_NO_WINDOW]），
     * 所以这里直接引用 [windowText] 的结果 —— 它的「时间还没定」那一支走不到。
     */
    fun bookSeatPicked(seatName: String, regionName: String, start: String, end: String): String {
        val where = regionName.trim()
        val tail = if (where.isEmpty()) "" else "（$where）"
        return "正在提交「$seatName」这个座位$tail，时间 ${windowText(start, end)}。"
    }

    /**
     * 座位上约上了之后那一句：**去「我的」那一格看这条预约**（用户点名要写清去处）。
     *
     * 「开始前 10 分钟到开始后 65 分钟内要签到」那半句复用 [afterSeat]，一个字都不另写
     * （两处说法不一致会让用户以为是两件不同的事）；[reminder] 是这台手机真排上的
     * 座位提醒条数，**为 0 时不许说「会提前叫你一声」**（那是一条假承诺）。
     */
    fun bookSeatDone(seatName: String, reminder: Int): String {
        val name = seatName.trim().ifBlank { "这个座位" }
        val mine = "这条预约在图书馆那一页底部的「我的」里看，签到与取消也在那儿。"
        val tail = if (reminder > 0) "这台手机会提前叫你一声。" else ""
        return afterSeat("座位", name) + mine + tail
    }

    /** 能约的区域里一个空位都没挑到 —— **这不是失败，是没有空位**，所以不编一个原因出来 */
    const val BOOK_SEAT_NO_SEAT = "能约的区域里现在一个空位都没挑到，这一次什么都没提交。"

    /** 智慧空间那一刻没给出可约时段（闭馆前后它连座位图都不给查），所以一次都不提交 */
    const val BOOK_SEAT_NO_WINDOW =
        "智慧空间这一刻没给出可以预约的时段，这一次什么都没提交（过一会儿再试）。"

    /** 一个能约的区域都没有（区域表是空的，或者这些区域今天都不能约） */
    const val BOOK_SEAT_NO_REGION =
        "现在没有能约的区域（服务器没给区域，或者这些区域今天都不能约），这一次什么都没提交。"

    /** 写操作失败时的兜底说法（服务器连原因都没写时才会用到，见 [serverSaid]） */
    const val BOOK_SEAT_REJECTED = "智慧空间没接受这次座位预约"

    /** 智慧空间 i18n 兜底串里的那个码：`code 'seat.10042'` */
    private val SERVER_CODE = Regex("code '([^']+)'")

    // ------------------------------------------------------------- 按书所在的书库约（这一批）
    //
    // 用户 2026-10-17 的要求：显示「高等数学在六楼东书库」之后，随机预约与手动展开都要
    // **先在六楼东书库那一片找**；另外多一颗「更多」按钮跳到「预约」那一整格；
    // 馆藏地写着「嵩山路」的书**不给两条路**（那一片平台没开放，真约不上）。
    //
    // 判据全在 `lib/SeatDraw.kt`（纯逻辑、单测钉着），这一组只是把结果说成人话。

    /**
     * 从馆藏地里认出书库之后，[BOOK_SEAT_RANDOM_NOTE] 那一句前面加的限定。
     *
     * 把「先在哪儿找、找不到再去哪儿」明说出来（用户要的就是这个口径）——
     * 不写这一句的话，用户只会看到「随机在能约的区域里挑一个」，与我们真正做的事不符。
     *
     * [where] 传 [bookSeatShortPlace] 的结果（它**自己已经带「那一片」三个字**），
     * 所以这句话里**不许再补一遍**：补一个括号就成了「先在 6楼东书库那一片（6楼东书库那一片）找」
     * —— 括号里与括号外一模一样，读起来像卡带（自查时真拼出来过；单测钉着「那一片」只出现一次）。
     *
     * 后半句说的是**接着问哪一处**（不是「随便挑一个不相关的座位顶上」）：书那一片今天满员时，
     * 智慧空间会如实说这一片没空位、接着问别处；整馆都对不上时才退回老行为（见 `SeatDraw.pick`）。
     */
    fun bookSeatPreferNote(where: String): String {
        val to = where.trim()
        return if (to.isEmpty()) {
            "这次会先在书所在的那一片找，那一带里没有空位时再往别的区域找。"
        } else {
            "这次会先在 $to 找，那一带里没有空位时再往别的区域找。"
        }
    }

    /**
     * 馆藏地认不出楼层方位时那一句（**无偏好**，退回现在的行为）。
     *
     * 不说成「按你书所在的书库找」：这句话的用处正是让用户知道**这一次没认出来**，
     * 免得他以为「明明写着六楼，怎么约到别处去了」。
     */
    fun bookSeatNoPlaceNote(): String =
        "图书馆那条馆藏地里看不出楼层或者方位，所以这一次不挑区域，能约的里面哪几处空着就先问哪几处。"

    /**
     * 认出了楼层方位、但**一处区域都对不上**时那一句。
     *
     * [willTry] 是接下来真会去问的那几处区域名（调用方按现成的顺序取前几个传进来）——
     * 说清去处比只说一句「没找到」有用；**[willTry] 是空的时候只回前半句**，不许出现
     * 「会先问这几处。」这种后面空着的半截话。
     */
    fun bookSeatNoMatchNote(where: String, willTry: List<String>): String {
        val head = "先在 $where 那一片找了，智慧空间没有和它对得上的区域。"
        val names = willTry.map { it.trim() }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return head
        return head + "这一次会先问这几处 —— " + names.joinToString("、") + "。"
    }

    /**
     * 书所在的那一片，说得尽量短，**整句读起来是一句话**：
     *  · 层号与书库都有（`总馆 - X62 六楼东书库`）→ `6楼东书库那一片`；
     *  · 只有书库（`东书库`）→ `东书库那一片`（**不补「那一层」**：补上就成了
     *    「那一层东书库那一片」，既啰嗦又像在说另一层的事）；
     *  · 只有层号（`六楼`）→ `6楼那一片`；
     *  · `五层中区` → `5楼中区那一片`；认不出（[SeatDraw.NO_PLACE]）→ `书所在的那一片`。
     *
     * 书库那一段取 [SeatDraw.ShelfPlace.text] 里**最后一段**（`text` 是「6楼、东、东书库」这种
     * 用顿号分开的一串）：`substringAfter` 只会拿到第一段（`东`），拼出来是「6楼东那一片」——
     * 把「那一片」跟在一个方位字后面，读起来像在说那一层的东边。
     */
    fun bookSeatShortPlace(place: SeatDraw.ShelfPlace): String {
        if (place.unknown) return "书所在的那一片"
        val floor = place.floor
        val part = place.text.substringAfterLast("、", "")
        if (floor == null && part.isEmpty()) return "书所在的那一片"
        val head = if (floor != null) "${floor}楼" else ""
        return "$head$part$PLACE_TAIL"
    }

    /** 弹窗里那颗「更多」按钮上的字（用户 2026-10-17 点名要的那一颗） */
    const val BOOK_SEAT_MORE = "更多"

    /**
     * 「更多」那颗按钮下面的一句（**点它去哪儿**必须写清，不然用户不知道跳走之后怎么回来）。
     *
     * 去处就是现在那个「全部座位预约」的界面 —— 图书馆页底部五格里的**「预约」**那一格
     * （`LibNav.BOOK`，见 `ui/lib/LibBookPane.kt` 的 `LibSeatSection`）。那里能自己挑楼层、
     * 挑区域、挑连座，也能去「我的」看已经约上的那些。
     */
    const val BOOK_SEAT_MORE_NOTE =
        "「更多」去的是图书馆页底部那格「预约」—— 那里能自己挑楼层、挑区域、挑连座，也能看已经约上的座位。"

    /**
     * 馆藏地写着**嵩山路校区**时那一整段说明（大致逐字就是用户要的那几句）。
     *
     * 这一段是**如实说**，不是免责 —— 嵩山路就是平台里的「东区图书馆」（`buildingId` 2，
     * 见 `assistant/BookPlan.Campus.SONGSHAN`），它那一层的 `isOpen` 实测是 0，
     * 座位图接口回 `code 1111`、正文是空的，所以那一片**现在真约不上**。
     *
     * 这一支里**两条路都不给**（随机与手动展开都不画），一次请求都不发；
     * 但 [BOOK_SEAT_MORE] 那颗按钮**留着** —— 用户还能自己去「预约」那一格看一眼。
     */
    const val BOOK_SEAT_SONGSHAN =
        "这本书在嵩山路校区，那一片的座位现在平台没开放，所以这里先不支持约座位。" +
            "下面那颗「更多」还能去「预约」那一格看看别的馆区，这一页不会提交任何请求。"

    /** 上面那个短称呼的尾巴（[bookSeatShortPlace] 用） */
    private const val PLACE_TAIL = "那一片"

    // ------------------------------------------------------------- 预约页那颗「随机」（这一批）
    //
    // 用户 2026-10-16 的要求：预约页那一格（`ui/lib/LibBookPane.kt` 的 `LibSeatSection`）
    // 右下角加一颗写着「随机」的圆形按钮，点开先设约多久，确定之后**从下到上**挑一个能约的
    // 座位并提交一次，约上弹窗提示。这一组文案的三条要求：
    //  ① 把「从下到上」说清楚（[RANDOM_ORDER_NOTE]）—— 不写的话用户会以为是从全馆所有座位里
    //     抽签，约到高层的座位就觉得是「随机得不对」；
    //  ② 「一个可约的都没有」与「座位图没取到」**不许混**（[RANDOM_NO_SEAT] /
    //     [RANDOM_SEAT_UNREAD]）：后者我们根本不知道有没有空位；
    //  ③ 成功那句要把**哪个座位、哪一段、去哪儿签到看这条预约**都说了（[randomDone]，
    //     签到那半句复用 [bookSeatDone]，不另写一套说法）。

    /**
     * 时长弹窗里那一句说明。
     *
     * 档位**不在这里编数**：用的是这一页「约多久」那一块现成的 `SeatWindow.lengths`
     * （从平台给的开始时刻算到闭馆），所以这句话只说明范围的**上界**。
     */
    const val RANDOM_HOURS_NOTE =
        "约多久按平台给的开始时刻起算，不超过它给的闭馆时间。下面这几档与「约多久」那一块是同一份。"

    /**
     * 「随机」到底怎么随机 —— **从下到上**这一句必须写出来。
     *
     * 做法是低楼层优先（区域名里的层号升序、认不出的排最后）、区域内取靠前的座位
     * （`SeatDraw.candidates` 排好之后的第一个）。顺带把「只约一个座位」说出来：
     * 连座档位拨到 2/3/4 时随机也只约一个，不闷着不说。
     */
    const val RANDOM_ORDER_NOTE =
        "从下到上地找，先看低楼层、再看靠前的区域，区域内从靠前的座位往后，碰到的第一个能约的就提交，" +
            "只提交这一次、也只约一个座位。约上之后这一格就不再写着可约。"

    /**
     * 从下到上一路问下来，**一个可约的座位都没有**。
     *
     * 这句是「没有」，不是「失败」：所以它不带「出错」「连不上」这类字。
     */
    const val RANDOM_NO_SEAT = "现在没有可约的座位"

    /**
     * 一处座位图都没取到（登录过期 / 被拒 / 连不上）时那句兜底。
     *
     * 与 [RANDOM_NO_SEAT] **必须分开**：取不到的时候我们根本不知道有没有空位，
     * 说成「没有可约的座位」就是拿一件我们不知道的事当事实告诉用户。
     * 平台自己写了原因时用它的原话（`NetResult.message` 那一条路），这一句只在它什么都没写时用。
     */
    const val RANDOM_SEAT_UNREAD = "座位图没取到，所以现在到底有没有空位还不知道，过一会儿再试一次。"

    /**
     * 「随机」约上之后那一句：约上了哪个座位、哪一段、以及去哪儿签到看这条预约。
     *
     * 后半段**复用 [bookSeatDone]**（「云上工大 签到」那半句来自 [afterSeat]）——
     * 手动约座位与随机约座位说的是同一件事，两处说法不一致会让用户以为是两件事。
     * `said` 是平台对这次提交的原话（成功时就是它回的那句），**照抄**；[reminder] 是这台手机
     * 真排上的提醒条数，为 0 时不许说「会提前叫你一声」（那是 [bookSeatDone] 管的）。
     */
    fun randomDone(
        seatName: String,
        regionName: String,
        start: String,
        end: String,
        said: String,
        reminder: Int
    ): String {
        val name = seatName.trim().ifBlank { "这个座位" }
        val where = regionName.trim()
        val tail = if (where.isEmpty()) "" else "（$where）"
        val head = "随机给你约上了「$name」$tail，时间是 ${windowText(start, end)}。"
        val server = said.trim()
        val saidLine = if (server.isEmpty()) "" else "平台回的是「$server」。"
        return head + saidLine + "\n\n" + bookSeatDone(name, reminder)
    }
}
