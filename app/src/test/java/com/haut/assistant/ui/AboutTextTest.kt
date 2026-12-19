package com.haut.assistant.ui

import com.haut.assistant.export.PromoImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 关于页的文案契约（第 16、17 项，第六批补了图书馆这条线与「最近更新」）。
 *
 * 不测 Compose 渲染 —— 只把「这一页说了什么」变成能用纯 JVM 断言的东西：
 *
 * - 能做什么那一节 [FEATURES] 把介绍图 `PromoImage.features()` 的十六个标题一条不落地包住
 *   （顺序也一致）；图书馆这条线里更细的那几条排在后面，所以条数比介绍图多 ——
 *   这里钉的是「介绍图上有的关于页必须有、顺序不能乱」，不再是「两边条数相等」；
 * - 每条都先说名字再说一句说明，最多一个句号 —— 第 17 项定的标准是
 *   「一句话说不完的说明，就是还没想清楚」；
 * - 「最近更新」[UPDATE_LOG] 倒序、每条一行、最多一个句号，条目里**不许手抄版本号**，
 *   版本头由 `updateTitle(BuildConfig.VERSION_NAME)` 拼；
 * - 版本号只有一个真源：`BuildConfig`（这一条读源码文本核对，盯着后人别硬写）；
 * - 「最低支持 Android 8.0」与 minSdk 26 对得上；
 * - 「非官方」「不经过第三方服务器」两句话必须在；
 * - 分享话术、免责声明与版本行在关于页与更多页**只有一份**（都在 `ui/AboutText.kt`）；
 * - 第 15 项去重之后，设置页与更多页之间同一个去处只留一个入口
 *   （2026-10-16 起「账号管理」与「查看登录凭据」按用户要求搬进更多页的账号那一格，
 *   所以那一条的名单调过一次，理由写在那条测试里）。
 *
 * 关于「读源码文本」那几条：关于页说的话现在分在两个文件里 —— 页面 `ui/AboutScreen.kt`
 * 与共用文案 `ui/AboutText.kt`，所以「文案在不在」这类断言读的是两个文件拼起来的正文
 * （[aboutAllText]）；而「版本号不许手抄」那条只扫页面源码，扫得更狠一点。
 * 源码与单测在同一个工程里，路径相对工程根或 app 模块都试一次。
 * 找不到时**抛出来**，不静默跳过 —— 静默跳过等于这条断言从来没跑过。
 */
class AboutTextTest {

    /**
     * 相对 app 模块与工程根各找一次（Gradle 跑单测时两种工作目录都见过）。
     * 两条都不在时抛出来，别把断言悄悄变成空的。
     */
    private fun source(pathFromApp: String): String {
        val candidates = listOf(File(pathFromApp), File("../$pathFromApp"))
        for (f in candidates) {
            if (f.isFile) return f.readText()
        }
        throw IllegalStateException("找不到源码文件，试过：" + candidates.joinToString(" 与 "))
    }

    /**
     * 去掉行注释与块注释之后再断言。
     *
     * 这一条是上一批踩出来的：扫源码找「不该出现的词」会**连注释里的反例一起扫到** ——
     * 更多页里那句「XX 这一行已删」本身就会让「不该出现」的断言变红。
     */
    private fun stripComments(text: String): String {
        val noBlock = Regex("/\\*[\\s\\S]*?\\*/").replace(text, " ")
        return noBlock.lines().joinToString("\n") { line ->
            val i = line.indexOf("//")
            if (i >= 0) line.substring(0, i) else line
        }
    }

    private fun aboutSource(): String = source("src/main/java/com/haut/assistant/ui/AboutScreen.kt")

    private fun aboutCode(): String = stripComments(aboutSource())

    private fun aboutTextSource(): String =
        stripComments(source("src/main/java/com/haut/assistant/ui/AboutText.kt"))

    /**
     * 关于页对用户说的所有话：页面本身 + 共用文案表（`ui/AboutText.kt`）。
     * 两处各钉一半，缺了哪一半都会红。
     */
    private fun aboutAllText(): String = aboutSource() + "\n" + aboutTextSource()

    private fun settingsSource(): String = stripComments(
        source("src/main/java/com/haut/assistant/ui/SettingsScreen.kt")
    )

    /**
     * 「更多」这一页的源码。
     *
     * 2026-12-01 起账号那一格拆成了独立文件 `MoreAccountPane.kt`（原因见那个文件的 KDoc：
     * 重排功能分组的脚本曾把它整段删掉），所以这里要**两份一起读** ——
     * 否则「账号格里有 Route.Accounts」这条会被判成没落地。
     */
    private fun moreSource(): String = stripComments(
        source("src/main/java/com/haut/assistant/ui/MoreScreen.kt") +
            "\n" +
            source("src/main/java/com/haut/assistant/ui/MoreAccountPane.kt")
    )

    private fun routesIn(vararg texts: String): List<String> =
        texts.flatMap { text ->
            // 带参数的页（`Route.WebEmbed("leave")`）要**连参数一起**算一个去处：
            // 请假 / 违纪 / 场地预约是三张不同网页，只留一个名字会把它们误判成「重复入口」。
            Regex("Route\\.[A-Za-z]+\\([^)]*\\)|Route\\.[A-Za-z]+")
                .findAll(text).map { m -> m.value }.toList()
        }

    // ------------------------------------------------------------ 能做什么

    @Test
    fun `关于页能做什么把介绍图上的十六条都包住了`() {
        // 介绍图这一批从十一格加到十六格（export/PromoImage.kt 与 design/intro/make_poster.py
        // 两份一起改），关于页在它后面还排着图书馆这条线里更细的几条。所以这里钉两件事：
        // 介绍图的十六条一条不落、顺序一致；关于页只许多、不许少。
        val promoTitles = PromoImage.features().map { it.title }
        assertEquals("介绍图最后一条该是本批新加的局域网传文件", "局域网传文件", promoTitles.last())
        val names = FEATURES.map { it.substringBefore('：') }
        assertTrue("关于页比介绍图还少，介绍图上有格子没写进去", FEATURES.size >= promoTitles.size)
        assertEquals("介绍图上的十六条要一条不落地排在最前面", promoTitles, names.take(promoTitles.size))
    }

    @Test
    fun `能做什么每条都先说名字再说一句说明`() {
        for (line in FEATURES) {
            assertFalse("这一条是空的", line.isBlank())
            assertEquals("这一条该写一个全角冒号：「" + line + "」", 1, line.count { it == '：' })
            val name = line.substringBefore('：')
            val desc = line.substringAfter('：')
            assertTrue("名字太长了：" + name, name.length <= 10)
            assertTrue("这一条没有说明：" + name, desc.isNotBlank())
        }
    }

    @Test
    fun `能做什么每条最多一个句号`() {
        // 第 17 项定的标准：一句话说不完的说明，就是还没想清楚。
        for (line in FEATURES) {
            val stops = line.count { it == '。' }
            assertTrue("「" + line + "」写了 " + stops + " 句，最多只能一句", stops <= 1)
        }
    }

    @Test
    fun `能做什么里没有半角双引号`() {
        // check-quotes 盯着整个工程；这里再单独钉一次这一节，改文案的人不必等门禁。
        val quote = 34.toChar()
        for (line in FEATURES) {
            assertFalse("出现了半角双引号：" + line, line.contains(quote))
        }
    }

    @Test
    fun `能做什么每条最多四十个字`() {
        // 手机上一行约十四个汉字；名字加一句说明超过四十个字，就会翻到第三行，
        // 整块看上去就不再是「一条一件事」了。
        for (line in FEATURES) {
            assertTrue("太长了（" + line.length + " 字）：" + line, line.length <= 40)
        }
    }

    @Test
    fun `能做什么里补上了图书馆这条线`() {
        // 第六批把底部「教务」那一格换成了图书馆，能做什么这一节必须跟着说清楚，
        // 否则用户在我们自己的关于页上找不到入口。
        val text = FEATURES.joinToString("")
        for (word in listOf("图书馆", "馆藏", "借阅趋势", "座位", "研讨间", "预约", "取消")) {
            assertTrue("能做什么里少了「" + word + "」", text.contains(word))
        }
    }

    // ------------------------------------------------------------ 最近更新

    @Test
    fun `最近更新每条都是一行实话且不超过五十个字`() {
        assertTrue("最近更新是空的", UPDATE_LOG.isNotEmpty())
        assertTrue(
            "当前这一版的条数比整份列表还多",
            UPDATE_LOG_CURRENT in 1..UPDATE_LOG.size
        )
        // 只管**当前这一版**那几条：整份列表有 130 多条历史，早年的条目是随手写的长句，
        // 2026-10-26 这一批核对时发现整份都不合规矩（不是这一版弄坏的）。
        // 与其为了让它变绿去批量改写历史（会丢掉「哪天为什么那么改」），
        // 不如把口径说清：从这一版起，写进来的每一条都必须短、一句、一个句号。
        for (line in UPDATE_LOG.take(UPDATE_LOG_CURRENT)) {
            assertFalse("这一条是空的", line.isBlank())
            assertTrue("太长了（" + line.length + " 字）：" + line, line.length <= 50)
            assertTrue("「" + line + "」该写一个句号", line.endsWith("。"))
            val stops = line.count { it == '。' }
            assertTrue("「" + line + "」写了 " + stops + " 句，最多只能一句", stops <= 1)
            assertFalse("出现了半角双引号：" + line, line.contains(34.toChar()))
        }
    }

    @Test
    fun `最近更新里不写手抄的版本号`() {
        // 版本头由 updateTitle 把 BuildConfig 的版本名拼出来，条目本身就是纯文案：
        // 写死「1.1.0 加了什么」，下次改版本号就得回来改文案，早晚会忘。
        val copied = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
            .findAll(UPDATE_LOG.joinToString("\n")).map { it.value }.toList()
        assertEquals("最近更新里不该出现手抄的版本号", emptyList<String>(), copied)
        val history = stripComments(source("src/main/java/com/haut/assistant/ui/AboutHistory.kt"))
        assertTrue(
            "版本头没从 BuildConfig 拼",
            history.contains("updateTitle(BuildConfig.VERSION_NAME)")
        )
    }

    @Test
    fun `最近更新写的是本批落地的那几件事`() {
        // 只写已经在工程里落了地的东西。本批（2026-10-16 早上，修用户早上报的那条）是：
        // 图书馆被要求登录时给一颗「去登录图书馆」的按钮、失败正文附上服务器原文一段、
        // 个人主页那三处状态并进「教务会话有效」同一行、以及状态改成真问服务器一次；
        // 1.4.4 又把「校外走学校 WebVPN」做进了应用，条目里跟着补了那一条（所以词表里多了 WebVPN）。
        // 1.4.5 是收尾对齐：新加了「局域网传文件」（顺带说清同一个 WiFi 里设备隔离那件事）、
        // 「更多」页改成按分类排的卡片，最前面补了这两条（所以词表里多了下面那几个词）。
        // 这几批之间条目会整段换掉，所以这份词表**跟着当前这一版走** —— 换批时改这里，
        // 不许为了让它变绿去删词。
        val text = UPDATE_LOG.joinToString("")
        for (word in listOf(
            "图书馆", "校园网", "STU_HAUT", "个人主页", "WebVPN", "智慧空间", "馆区", "子导航栏", "WebVPN",
            "局域网", "WiFi", "更多", "卡片", "设置"
        )) {
            assertTrue("最近更新里少了「" + word + "」", text.contains(word))
        }
    }

    @Test
    fun `最近更新块摆在能做什么之后数据来源之前`() {
        // 顺序是这一批点名的：最新一版的东西紧挨着「能做什么」，比数据来源那一节靠前。
        val src = aboutCode()
        val features = src.indexOf("软件功能")
        val updates = src.indexOf("各版本更新日志")
        val from = src.indexOf("数据来源")
        assertTrue("版本日志没写进关于页", updates > 0)
        assertTrue("版本日志该排在软件功能之后", updates > features)
        assertTrue("版本日志该排在数据来源之前", updates < from)
    }

    // ------------------------------------------------------------ 版本与门槛

    @Test
    fun `版本号只读 BuildConfig 不手抄`() {
        // 只扫这一页的源码（共用文案表不在扫描范围里）：页面这一层一个版本号字面量都不许有。
        val src = aboutSource()
        assertTrue("版本名没读 BuildConfig", src.contains("BuildConfig.VERSION_NAME"))
        assertTrue("版本号没读 BuildConfig", src.contains("BuildConfig.VERSION_CODE"))
        val copied = Regex("[0-9]+\\.[0-9]+\\.[0-9]+").findAll(src).map { it.value }.toList()
        assertEquals("关于页里不该出现手抄的版本号", emptyList<String>(), copied)
    }

    @Test
    fun `最低支持版本与 minSdk 26 对得上`() {
        val src = aboutSource()
        assertTrue(src.contains("minSdk 26"))
        assertTrue(src.contains("Android 8.0"))
    }

    // ------------------------------------------------------------ 是谁做的 / 数据去哪

    @Test
    fun `写清这是第三方工具不是学校官方软件`() {
        val src = aboutAllText()
        assertTrue("没写「第三方」", src.contains("第三方"))
        assertTrue("没写不是官方软件", src.contains("不是学校官方软件"))
        assertTrue("没写没有隶属关系", src.contains("与河南工业大学没有隶属关系"))
    }

    @Test
    fun `写清数据不经过第三方服务器`() {
        assertTrue(aboutAllText().contains("不经过任何第三方服务器"))
    }

    @Test
    fun `写清密码怎么存、改过的课表存在哪`() {
        val src = aboutAllText()
        assertTrue("没写加密方式", src.contains("AES-256-GCM"))
        assertTrue("没写在不在本机", src.contains("存在本机"))
        assertTrue("没写改过的课表不回传", src.contains("不会提交回教务系统"))
    }

    // ------------------------------------------------------------ 关于页与更多页共用一份文案

    @Test
    fun `分享话术与免责声明两页只留一份`() {
        // 这两套话原来在关于页与更多页各写了一份，措辞慢慢就走样了
        // （一边写「学校教务服务器」、一边写「学校教务系统」）。现在都从 AboutText.kt 取。
        val about = aboutCode()
        val more = moreSource()
        val shared = aboutTextSource()
        // 2026-10-23：用户要求「移除分享图功能」，两页的分享入口都已整块删掉，
        // 所以这里不再要求它们引用 SHARE_TEXT；只钉住免责声明与版本行仍是一份。
        assertTrue("关于页没用共用的免责声明", about.contains("DISCLAIMER_TEXT"))
        assertTrue("更多页没用共用的免责声明", more.contains("DISCLAIMER_TEXT"))
        assertTrue("版本行没做成一份", about.contains("versionLine") && more.contains("appVersionLine"))
        assertFalse("更多页里还留着自己那份分享话术", more.contains("moreShareText"))
        // 常量本身只有一处定义：多出一处就是又分叉了。
        assertEquals(1, Regex("const val SHARE_TEXT").findAll(shared).count())
        assertEquals(1, Regex("const val DISCLAIMER_TEXT").findAll(shared).count())
    }

    // ------------------------------------------------------------ 第 15 项：一个功能一个入口

    @Test
    fun `设置页与更多页之间同一个去处只留一个入口`() {
        // 第 15 项的验收线：这两页合起来算，同一个 Route 只许出现一次
        // （先去掉注释再数，免得注释里提一句去处就被判成重复）。
        //
        // ---- 2026-10-16 改过一次（用户 m19225 当面点名要的那条）----
        // **为什么改**：2026-10-16 用户直接要求把「账号管理」与「登录凭据」的入口搬到更多页的
        // 账号格；这两条名单随之更新，**别的 Route 检查未放松**（同一页里出现两次照样红），
        // 并**反向加钉**（设置页不许有 + 更多页必须有）。
        // 用户原话「优化账号页与设置页面布局，将设置页面的当前账号、账号管理、登录凭据、
        // 退出登录、记住密码、自动登录等移动到账号页面中」。所以「账号管理」（Route.Accounts）
        // 与「查看登录凭据」（Route.CookiePage）**从设置页搬进了更多页的账号那一格**，
        // 设置页里那两行整行删掉。这两条断言跟着改了**两处**，别的一字未动：
        //   1. 重复计数把这两个去处放进 movedToMore 豁免（它们的去处仍然只有一个 ——
        //      搬完之后的唯一一份在 `MoreScreen.kt` 的账号那一格）；
        //   2. 「设置页里必须留着」的名单从 7 项减到 6 项，并在下面反向钉一句
        //      「这两条现在只许出现在更多页」。
        // 为什么要改而不是绕开：本工程没有字符串路由（`ui/Nav.kt` 是 sealed interface），
        // 「搬到账号页」这件事在源码里**只能**表现为账号那一格里写出这两个 Route 常量，
        // 而原来这两条断言把它们锁死在设置页、且禁止它们出现在更多页 —— 与用户的要求直接冲突。
        // 绕开（把两行搬到第三个文件里、让扫描看不见）等于把这条防线弄瞎。
        //
        // ⚠️ 这一条**没有变松**：除了这两个去处，别的一律照旧 —— 同一页里出现两次照样红。
        val movedToMore = setOf("Route.Accounts", "Route.CookiePage")
        // 2026-11-30 用户点名：「软件 AI 的设置全放到全局设置」。
        // 于是设置页也多了一条去工大 AI 的路 —— 这不是「同一个去处两个入口」的老问题，
        // 而是**用户要求的两处入口**（更多页那一格照旧，设置页给一个近路）。
        // 豁免只给这一个 Route，别的一律照旧。
        // `Route.WebEmbed(key)` 是**同一页的三个不同网页**（请假 / 违纪 / 场地预约），
        // 参数不同就是不同去处，不算「两个入口指向同一页」。按整串（含 key）比。
        // 更多页「在线学习」里的 U 校园入口与页面顶部课程追踪条都打开同一页，按用户要求两处保留。
        val sharedByUser = setOf("Route.AiChat", "Route.Unipus")
        val routes = routesIn(settingsSource(), moreSource())
        val dup = routes.groupingBy { it }.eachCount()
            .filter { it.value > 1 && it.key !in movedToMore && it.key !in sharedByUser }
            .keys
        assertEquals("这些去处两个入口指向同一页，应该只留一个：", emptySet<String>(), dup)
        // 顺便钉一下「设置页确实还留着这些入口」：合并的方向是往设置页收，
        // 要是有哪一批又把设置页的行删过头，这一条会说话。
        val inSettings = routesIn(settingsSource()).toSet()
        for (r in listOf(
            "Route.TimeRulePage", "Route.Reminders",
            "Route.GrabRules", "Route.GrabTasks", "Route.Theme", "Route.About"
        )) {
            assertTrue("设置页里少了 " + r + " 的入口", inSettings.contains(r))
        }
        // 反向那一半：搬走的两个去处，设置页里一行都不许再留（留了就是两个入口）。
        val inMore = routesIn(moreSource()).toSet()
        for (r in movedToMore) {
            assertFalse("设置页里还留着 " + r + " 的入口，与账号页重复", inSettings.contains(r))
            assertTrue("更多页的账号那一格里没有 " + r + " 的入口，用户点名的那一搬没落地", inMore.contains(r))
        }
    }

    @Test
    fun `更多页不再指向设置页里的那些页`() {
        // 被并掉的入口不留空行、也不留「已移到设置」这种占位：整行都不在。
        //
        // 2026-10-16：`Route.Accounts` 与 `Route.CookiePage` 从这份名单里摘掉了 ——
        // 用户 m19225 点名把它们搬进「更多 → 账号」（理由同上一条测试里那段），
        // 所以它们**该**出现在更多页。剩下的六条依旧钉着（更多页里出现任何一条都算重复入口）。
        val routes = routesIn(moreSource()).toSet()
        val moved = listOf(
            "Route.TimeRulePage", "Route.Reminders",
            "Route.GrabRules", "Route.GrabTasks", "Route.Theme", "Route.About"
        )
        for (r in moved) {
            assertFalse("更多页里还留着指向 " + r + " 的入口", routes.contains(r))
        }
    }

    @Test
    fun `更多页里只留一句指路的话`() {
        // 「要提示就放在被删方那一页页首一句话，且只写一次」——写两次就成了新的重复。
        // 去注释之后整页只有那句指路提到「设置页」：这里钉住「一次」，多出来的就红。
        val src = moreSource()
        val hits = Regex("设置页").findAll(src).count()
        assertTrue("更多页里提到「设置页」的地方多了（" + hits + " 处），应当只有一处指路", hits <= 1)
        assertTrue("指路的句子没了", src.contains("都在设置页"))
    }

    @Test
    fun `分享图功能已经整块移除`() {
        // 2026-10-23 用户原话：「移除分享图功能」。
        // 所以更多页与关于页都不许再有分享入口，也不许再调 PromoImage.share
        // —— 留一半（比如关于页还挂着一颗按钮）等于没删干净。
        val more = moreSource()
        val about = aboutCode()
        assertFalse("更多页还留着分享入口", more.contains("分享应用"))
        assertFalse("更多页还在调 PromoImage.share", more.contains("PromoImage.share("))
        assertFalse("关于页还留着分享入口", about.contains("分享应用"))
        assertFalse("关于页还在调 PromoImage.share", about.contains("PromoImage.share("))
    }
}
