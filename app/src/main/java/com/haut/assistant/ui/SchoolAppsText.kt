package com.haut.assistant.ui

import java.net.URLEncoder

/**
 * 「学校常用软件」页的纯逻辑（零 Android、零 Compose）。
 *
 * ## 这一层干什么
 * 学校要用的那几个软件：叫什么、在学校里干什么用、安卓上的包名可能是哪几个、
 * 真的一个都没装时去哪个网页。全是常量与纯函数，所以每一条判断都能用普通 JVM 单测钉住。
 *
 * 界面层（[SchoolAppsScreen]）只做这一层做不了的事：问 `PackageManager` 本机装没装、
 * 读 SIM 卡报出来的运营商名字（`TelephonyManager`，**这一步要 Android**）、
 * 按「本机 → 应用商店 → 网页」三步真的把意图发出去、给每个软件配一个图标。
 * 读完那两个名字以后「这是哪一家运营商」的判据本身仍然是纯的（[carrierOf]）。
 *
 * ## 为什么包名是**一串**候选而不是一个
 * 同一款软件在安卓上常常有不止一个包名：平板版是单独一个包（学习通 HD），
 * 各家商店的渠道包也可能是单独一个包（同一个软件在两台手机上包名不一样）。
 * 所以判定「本机装了没」时**逐个试**，只要有一个在，就当它装了。
 * 这里绝不把候选写成一定正确：查证过的写在前面并记在下面的注释里，
 * 只是「常见写法」的那些一律排在后面，靠商店与网页兜底扛住。
 *
 * ## 查证口径（2026-10 写的清单）
 *   · 完美校园 [PKG_PERFECT_CAMPUS]：应用宝详情页与小米应用商店的 id 都是它
 *   · 超星学习通 [PKG_CHAOXING]：应用宝详情页是它；[PKG_CHAOXING_HD] 是平板版，
 *     常见写法、**没在商店页上核到**
 *   · 今日校园 [PKG_CPDAILY]：应用宝详情页是它
 *   · 到梦空间 [PKG_DREAM_5IDREAM]：应用宝那条详情页的路径就是它（标题与简介都是到梦空间）；
 *     [PKG_DREAM_POCKETUNI] 是网上流传更广的那个写法，**没在商店页上核到**
 *   · 学信网 [PKG_CHSI]：应用宝详情页是它
 *   · 闪动校园 [PKG_RUNNING]：应用宝详情页是它；[PKG_RUNNING_PRO] 是「闪动校园 Pro」，
 *     小米应用商店的 id 是它
 *   · 狐友 [PKG_HUYOU]：应用宝详情页是它
 *   · 胖乖生活 [PKG_QIKEJ]：应用宝详情页是它（开发者写着杭州企鹅科技有限公司）
 *   · 支付宝 [PKG_ALIPAY]、微信 [PKG_WECHAT]：几份流传的包名清单里都是这两个，
 *     **没在商店页上核到**（这两个包名太有名，反而不容易核错）
 *   · 充话费那三家的手机营业厅：中国联通 [PKG_UNICOM]、中国移动 [PKG_MOBILE]、
 *     中国电信 [PKG_TELECOM] 三个包名都在应用宝详情页上核到过；
 *     [PKG_TELECOM_ALT] 是电信另一个常见写法，**没在商店页上核到**，排在后面只当候选
 *
 * ## 往清单里加软件时别忘了另一处
 * 这个清单不是唯一真相源。`AndroidManifest.xml` 里那段 `<queries>` 要同步补一行
 * `<package android:name=…/>`：Android 11（API 30）起不声明就看不见别人的包，
 * 少了那一行，刚加的这个软件会被判定成「本机没装上」（点下去还是能去商店，但那是句假话）。
 * 两处一起加，界面才不会把一个装了的软件画成没装。
 */
object SchoolAppsText {

    /** 应用商店深链的前缀。`market://` 在国产 ROM 上落到机器里那个商店（应用宝 / 华为 / 小米）。 */
    const val MARKET_BASE = "market://details?id="

    /** 在商店里**搜**一个词的前缀：不知道确切该装哪一个时用它（充话费认不出运营商就是）。 */
    const val MARKET_SEARCH_BASE = "market://search?q="

    /** 网页兜底地址的前缀：腾讯应用宝的详情页，任何一台能上网的手机都打得开。 */
    const val WEB_BASE = "https://sj.qq.com/appdetail/"

    /** 连商店也搜不了时的网页兜底前缀：应用宝的搜索页。 */
    const val WEB_SEARCH_BASE = "https://sj.qq.com/search?q="

    /** 认不出运营商时，去商店里搜的那个词。写死在代码里，不拿别的话凑。 */
    const val CARRIER_SEARCH = "手机营业厅"

    /** 本机没装上的卡片上写的那句话。 */
    const val NOT_INSTALLED = "本机没装上，点一下去下载"

    /** 充话费那张卡**认不出运营商**时写的那句话（认出来了就写它是哪一家、去那一家的商店页）。 */
    const val PHONE_BILL_UNKNOWN_HINT = "没认出是哪家运营商，点一下去商店里搜「手机营业厅」"

    /** 页面开头那句话：这一页是什么、点一下会发生什么。 */
    const val INTRO =
        "学校常用的几个软件都在这儿。点一下就打开；本机没装的，点一下会带你去应用商店下载。"

    // ------------------------------------------------------------------ 标识
    // 界面靠这些标识挑图标、网格靠它记位置。用常量而不用散落各处的字面量：
    // 写错了编译不过，不会变成「图标悄悄变成一颗星星」这种看不出来的毛病。

    const val KEY_PHONE_BILL = "phone-bill"
    const val KEY_CAMPUS_CARD = "campus-card"
    const val KEY_PANGKUAI = "pangguai"
    const val KEY_RUNNING = "running"
    const val KEY_HUYOU = "huyou"
    const val KEY_ALIPAY = "alipay"
    const val KEY_WECHAT = "wechat"
    const val KEY_CHAOXING = "chaoxing"
    const val KEY_CHSI = "chsi"
    const val KEY_CPDAILY = "cpdaily"
    const val KEY_DREAM = "dream"

    // ------------------------------------------------------------------ 包名
    // 查证过的排在每个软件候选列表的第一位。

    private const val PKG_PERFECT_CAMPUS = "com.newcapec.mobile.ncp"
    private const val PKG_CHAOXING = "com.chaoxing.mobile"
    private const val PKG_CHAOXING_HD = "com.chaoxing.mobilehd"
    private const val PKG_CPDAILY = "com.wisedu.cpdaily"
    private const val PKG_DREAM_5IDREAM = "com.jingcai.apps.qualitydev"
    private const val PKG_DREAM_POCKETUNI = "com.pocketuni.app"
    private const val PKG_CHSI = "cn.com.chsi.chsiapp"
    private const val PKG_RUNNING = "com.huachenjie.shandong_school"
    private const val PKG_RUNNING_PRO = "com.huachenjie.shandong_school_pro"
    private const val PKG_HUYOU = "com.sohu.sohuhy"
    private const val PKG_QIKEJ = "com.qiekj.user"
    private const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
    private const val PKG_WECHAT = "com.tencent.mm"

    // 三家运营商的「手机营业厅」。充话费那张卡打开哪一家，全看本机认出来的运营商。
    private const val PKG_UNICOM = "com.sinovatech.unicom.ui"
    private const val PKG_MOBILE = "com.greenpoint.android.mc10086.activity"
    private const val PKG_TELECOM = "com.ct.client"
    private const val PKG_TELECOM_ALT = "com.android.ct.client"

    /** 充话费那张卡说明书上写什么（三家一样，认出来了靠标题区分是哪一家）。 */
    private const val PHONE_BILL_NOTE = "交话费、充流量"

    /**
     * 三家运营商各自的候选包名（认不出时是空表）。
     *
     * 电信给了两个：应用宝详情页上那一个是 [PKG_TELECOM]，[PKG_TELECOM_ALT] 是另一个
     * 常见的写法（没在商店页上核到）—— 两个都试，装上哪一个都算装了。
     */
    fun carrierPackages(carrier: Carrier): List<String> = when (carrier) {
        Carrier.UNICOM -> listOf(PKG_UNICOM)
        Carrier.MOBILE -> listOf(PKG_MOBILE)
        Carrier.TELECOM -> listOf(PKG_TELECOM, PKG_TELECOM_ALT)
        Carrier.UNKNOWN -> emptyList()
    }

    /** 三家的名字，用来写在卡片标题的括号里；认不出回空串（那时标题就只是「充话费」）。 */
    fun carrierName(carrier: Carrier): String = when (carrier) {
        Carrier.UNICOM -> "联通"
        Carrier.MOBILE -> "移动"
        Carrier.TELECOM -> "电信"
        Carrier.UNKNOWN -> ""
    }

    /**
     * 认运营商：先看 SIM 卡自己报的名字，它认不出才去看当前注册上的网络名字。
     *
     * 两个参数都是**原始字符串**（界面从 `getSimOperatorName()` 与 `getNetworkOperatorName()`
     * 拿，拿不到就传空串），这里只做子串匹配 —— 各厂 ROM 报出来的名字五花八门：
     * SIM 卡上常常是 `CHN-UNICOM` / `CHN-MOBILE` / `CHN-CT` 这种英文缩写，
     * 网络侧又可能是「中国联通」「中国移动」「CMCC」「CTCC」。
     *
     * **认不出一律 [Carrier.UNKNOWN]，绝不猜一家**：认错一家的后果是用户点开别人家的营业厅，
     * 那比老实说一句认不出要糟得多。所以这里只有明确的子串命中才算认得，其余全落 UNKNOWN。
     */
    fun carrierOf(simOperatorName: String, networkOperatorName: String): Carrier {
        val onSim = carrierIn(simOperatorName)
        return if (onSim != Carrier.UNKNOWN) onSim else carrierIn(networkOperatorName)
    }

    /** 在一个名字里找运营商的关键字。找不到回 [Carrier.UNKNOWN]。 */
    private fun carrierIn(raw: String): Carrier {
        val text = raw.uppercase()
        if (text.contains("UNICOM") || text.contains("LIANTONG") || text.contains("联通")) {
            return Carrier.UNICOM
        }
        if (text.contains("CMCC") || text.contains("MOBILE") || text.contains("移动")) {
            return Carrier.MOBILE
        }
        if (
            text.contains("TELECOM") || text.contains("CTCC") ||
            text.contains("CHN-CT") || text.contains("电信")
        ) {
            return Carrier.TELECOM
        }
        return Carrier.UNKNOWN
    }

    /**
     * 清单里的一个软件。
     *
     * @param key 稳定标识，与 `KEY_` 那几个常量一一对应；界面靠它挑图标，不许重复。
     * @param name 显示名，卡片上写的就是它（充话费那张卡的名字由 [phoneBillName] 按运营商给）。
     * @param note 一句话说明：**在学校里**拿它干什么用（不是应用商店那种宣传语）。
     * @param packages 候选包名，判定本机装没装时逐个试。非空、全局不许重复。
     * @param storePackage 去应用商店、去网页时用哪一条包名。挑的是**在商店页上核过的**
     *   那一个（不一定是候选列表的第一个），必须出现在 [packages] 里。
     *   **空串**表示这张卡没有单一去处：充话费认不出运营商那一支就是 —— 它到商店里是**搜**
     *   （[phoneBillStoreUri]），不指向某一家，拿空串去拼地址是没有意义的，别那么用。
     * @param webUrl 连应用商店都没有时的网页兜底地址，非空。
     */
    data class App(
        val key: String,
        val name: String,
        val note: String,
        val packages: List<String>,
        val storePackage: String,
        val webUrl: String
    )

    /**
     * 学校常用软件清单。
     *
     * 顺序就是页面上卡片的顺序（每行两张，从上到下、从左到右）：先说钱（话费、校园卡），
     * 再说宿舍里的洗衣机与直饮水，然后是校园跑与校内的墙，最后是支付、聊天与学习考试。
     *
     * 第一张「充话费」是清单里**唯一**名字与包名都不固定的那张：它在清单里代表
     * 「还没认出运营商」那一支（[phoneBillApp]），界面拿到运营商以后会换成对应那一支。
     */
    val apps: List<App> = listOf(
        phoneBillApp(Carrier.UNKNOWN),
        App(
            key = KEY_CAMPUS_CARD,
            name = "完美校园",
            note = "校园卡充值、食堂饭卡与宿舍水电费",
            packages = listOf(PKG_PERFECT_CAMPUS),
            storePackage = PKG_PERFECT_CAMPUS,
            webUrl = webUri(PKG_PERFECT_CAMPUS)
        ),
        App(
            key = KEY_PANGKUAI,
            name = "胖乖生活",
            note = "宿舍洗衣机、饮水机扫码付费用它",
            packages = listOf(PKG_QIKEJ),
            storePackage = PKG_QIKEJ,
            webUrl = webUri(PKG_QIKEJ)
        ),
        App(
            key = KEY_RUNNING,
            name = "闪动校园",
            note = "体育课与早操打卡、记跑步里程",
            packages = listOf(PKG_RUNNING, PKG_RUNNING_PRO),
            storePackage = PKG_RUNNING,
            webUrl = webUri(PKG_RUNNING)
        ),
        App(
            key = KEY_HUYOU,
            name = "狐友",
            note = "校内同学之间的聊天与二手互助",
            packages = listOf(PKG_HUYOU),
            storePackage = PKG_HUYOU,
            webUrl = webUri(PKG_HUYOU)
        ),
        App(
            key = KEY_ALIPAY,
            name = "支付宝",
            note = "饭卡、校园卡、水电费有时只能在这儿交",
            packages = listOf(PKG_ALIPAY),
            storePackage = PKG_ALIPAY,
            webUrl = webUri(PKG_ALIPAY)
        ),
        App(
            key = KEY_WECHAT,
            name = "微信",
            note = "通知群、班级群、小程序里办校内的事",
            packages = listOf(PKG_WECHAT),
            storePackage = PKG_WECHAT,
            webUrl = webUri(PKG_WECHAT)
        ),
        App(
            key = KEY_CHAOXING,
            name = "超星学习通",
            note = "上课签到、交作业、看网课与课件",
            packages = listOf(PKG_CHAOXING, PKG_CHAOXING_HD),
            storePackage = PKG_CHAOXING,
            webUrl = webUri(PKG_CHAOXING)
        ),
        App(
            key = KEY_CHSI,
            name = "学信网",
            note = "查学籍学历、开在线验证报告",
            packages = listOf(PKG_CHSI),
            storePackage = PKG_CHSI,
            webUrl = webUri(PKG_CHSI)
        ),
        App(
            key = KEY_CPDAILY,
            name = "今日校园",
            note = "请假、打卡、查课表与校内通知",
            packages = listOf(PKG_CPDAILY),
            storePackage = PKG_CPDAILY,
            webUrl = webUri(PKG_CPDAILY)
        ),
        App(
            key = KEY_DREAM,
            name = "到梦空间",
            note = "第二课堂活动报名与签到、攒学分",
            packages = listOf(PKG_DREAM_POCKETUNI, PKG_DREAM_5IDREAM),
            storePackage = PKG_DREAM_5IDREAM,
            webUrl = webUri(PKG_DREAM_5IDREAM)
        )
    )

    // ------------------------------------------------------------------ 判据与地址

    /**
     * 卡片上那行说明写什么。
     *
     * @param installed **可空**，三种含义分得很清：
     *   · `true`：本机有这个包 → 写这个软件是干什么用的（[App.note]）；
     *   · `false`：本机查不到这个包 → 写 [NOT_INSTALLED]，让用户知道点下去是去下载；
     *   · `null`：**还没查完** → 也写 [App.note]。
     *
     * 为什么留一个 `null`：查包要过 `PackageManager`（十几个软件二十几个包名），
     * 放在主线程上是白卡一下，所以查的动作在 IO 上跑、查完之前是「不知道」。
     * 这时如果先把「本机没装上」画出来，用户会看到一句话又自己变了 —— 那半秒里
     * 说的还是句可能是假话。宁可先只说它是干什么用的。
     */
    fun subtitle(app: App, installed: Boolean?): String = when (installed) {
        true -> app.note
        false -> NOT_INSTALLED
        null -> app.note
    }

    // -------------------------------------------------- 充话费（唯一一张要认运营商的卡）

    /**
     * 充话费那张卡的标题：认出来了写成「充话费（联通）」这类，认不出就只是「充话费」——
     * **不许**随便挑一家的名字写上。
     */
    fun phoneBillName(carrier: Carrier): String {
        val name = carrierName(carrier)
        return if (name.isEmpty()) "充话费" else "充话费（" + name + "）"
    }

    /**
     * 充话费那张卡的底座：四支里每一支都给出**该支真正会用到**的包名与地址。
     *
     *   · 认出运营商 → 候选就是那一家的包名（电信两个都算），商店与网页都指向它；
     *   · 认不出（[Carrier.UNKNOWN]）→ 候选把三家的包名都列着（判定「装了没」时能认出
     *     「本机装过哪一家的营业厅」），但 [App.storePackage] 是空串、
     *     [App.webUrl] 是应用宝的搜索页 —— 认不出就只说「去搜」。
     *     点击走 [phoneBillStoreUri] / [phoneBillWebUri]，界面不会拿空包名去拼地址。
     */
    fun phoneBillApp(carrier: Carrier): App {
        val packages = carrierPackages(carrier)
        val store = packages.firstOrNull().orEmpty()
        return App(
            key = KEY_PHONE_BILL,
            name = phoneBillName(carrier),
            note = PHONE_BILL_NOTE,
            packages = if (packages.isEmpty()) allCarrierPackages() else packages,
            storePackage = store,
            webUrl = if (store.isEmpty()) searchWebUri(CARRIER_SEARCH) else webUri(store)
        )
    }

    /** 三家（含电信那两个写法）全部的候选包名：判「本机装过哪一家的营业厅」时逐个试。 */
    private fun allCarrierPackages(): List<String> =
        carrierPackages(Carrier.UNICOM) + carrierPackages(Carrier.MOBILE) + carrierPackages(Carrier.TELECOM)

    /**
     * 充话费那张卡上写什么。
     *
     * @param carrier [carrierOf] 认出来的那一家；认不出必须是 [Carrier.UNKNOWN]。
     * @param installed 只有**认出运营商**时这个参数才有意义（那一家装了没）。
     *   认不出时不管传什么都不写「装了 / 没装」—— 那种情况下我们不知道用户该装哪一家。
     */
    fun phoneBillSubtitle(carrier: Carrier, installed: Boolean): String = when {
        carrier == Carrier.UNKNOWN -> PHONE_BILL_UNKNOWN_HINT
        installed -> PHONE_BILL_NOTE
        else -> NOT_INSTALLED
    }

    /**
     * 充话费那张卡点下去先去哪个商店地址：认出来了就是那一家的详情页，
     * 认不出就是**搜「手机营业厅」**（[searchStoreUri]），不指向任何一家。
     */
    fun phoneBillStoreUri(carrier: Carrier): String {
        val store = carrierPackages(carrier).firstOrNull().orEmpty()
        return if (store.isEmpty()) searchStoreUri(CARRIER_SEARCH) else storeUri(store)
    }

    /** 充话费那张卡的网页兜底：认出来了就是那一家的应用宝详情页，认不出就是应用宝的搜索页。 */
    fun phoneBillWebUri(carrier: Carrier): String {
        val store = carrierPackages(carrier).firstOrNull().orEmpty()
        return if (store.isEmpty()) searchWebUri(CARRIER_SEARCH) else webUri(store)
    }

    /** 去应用商店的深链。 */
    fun storeUri(pkg: String): String = MARKET_BASE + pkg

    /**
     * 去应用商店的深链（用清单里挑好的那一条包名）。
     *
     * [App.storePackage] 是空串的那一支（充话费认不出运营商）**不要用这个函数** ——
     * 它会拼出一个没有包名的地址；那一支请用 [phoneBillStoreUri]。
     */
    fun storeUri(app: App): String = storeUri(app.storePackage)

    /** 在应用商店里搜一个词的深链。词里的中文要转义，所以过一遍 [URLEncoder]。 */
    fun searchStoreUri(keyword: String): String = MARKET_SEARCH_BASE + encode(keyword)

    /** 应用宝搜索页：连商店都没有时的最后一条路。 */
    fun searchWebUri(keyword: String): String = WEB_SEARCH_BASE + encode(keyword)

    /**
     * 把搜索词转成地址里能放的形式（`手机营业厅` → `%E6%89%8B…`）。
     *
     * 用 JDK 自带的 `URLEncoder` 而不是自己拼：它按 UTF-8 逐字节转义，与各浏览器、
     * 各应用商店解析 query 的规矩一致；自己写一个只会在某个字符上悄悄转错。
     * 这一层因此 import 了 `java.net`，但**仍然不认识 Android**，普通 JVM 单测验得了。
     */
    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

    /** 网页兜底地址：包名直接拼在应用宝的详情页路径上。 */
    fun webUri(pkg: String): String = WEB_BASE + pkg

    /** 网页兜底地址（用清单里写好的那一条，不一定等于 `webUri(第一个候选包名)`）。 */
    fun webUri(app: App): String = app.webUrl

    /**
     * 同一个包名出现在两个软件里时，把那些包名列出来（正常是一张空表）。
     *
     * 这条规矩为什么要有个函数：一个包名只能属于一个软件。学习通手机版与 HD 版是两个包，
     * 谁把 HD 的包名抄到别的软件下面，界面上就会出现「两个卡片都说自己装上了」，
     * 点哪张都开出同一个应用。单测拿它钉住整张清单。
     *
     * @param list 默认就是真清单，传别的进去只为了验这个函数自己。
     */
    fun duplicatePackages(list: List<App> = apps): List<String> {
        val seen = HashSet<String>()
        val repeated = LinkedHashSet<String>()
        for (a in list) {
            for (pkg in a.packages) {
                if (!seen.add(pkg)) repeated.add(pkg)
            }
        }
        return repeated.toList()
    }

    // ------------------------------------------------------------------ 文案

    /**
     * 汇总那句的分母：这台手机上到底查得清几个软件。
     *
     * 充话费那张卡在**认不出运营商**时谁也算不上（不知道你该装哪一家），所以那种情况下
     * 不计入分母；认出来了就算 —— 否则分母恒比分子大 1，[summary] 里那句
     * 「这几个软件本机都装上了」永远说不出口。
     */
    fun totalFor(carrier: Carrier): Int = apps.size - if (carrier == Carrier.UNKNOWN) 1 else 0

    /**
     * 网格上面那句汇总。三种情况分开说，不拿一句和稀泥的话糊过去。
     *
     * @param installedCount 本机查到的个数（超出总数时按总数算，负数按 0 算）。
     * @param total 清单一共查得清几个（通常传 [totalFor]）。
     */
    fun summary(installedCount: Int, total: Int): String {
        if (total <= 0) return ""
        val n = installedCount.coerceIn(0, total)
        return when {
            n == 0 -> "本机一个都没装上，点哪张卡都会带你去下载。"
            n >= total -> "这几个软件本机都装上了，点一下就打开。"
            else -> "本机装了 " + n + " 个，另外 " + (total - n) + " 个点一下就带你去下载。"
        }
    }

    /**
     * 「本机、应用商店、网页三条路都没走通」时要说给用户的那句话。
     *
     * 必须点得出是哪个软件、也必须说清是**没打开**（而不是「已打开」）：
     * 三条路都失败时这一页最该做的是别装没事。
     */
    fun openFailed(name: String): String =
        "没能打开「" + name + "」，这台设备上既没有应用商店，也打不开网页。"
}

/**
 * 手机号是哪一家运营商。
 *
 * 只有这四个值，而且 **[UNKNOWN] 是正经答案、不是错误码**：认不出就老实说认不出
 * （见 [SchoolAppsText.carrierOf]），绝不落到某一家头上 —— 认错一家，
 * 用户点下去打开的会是别人家的营业厅。
 */
enum class Carrier { UNICOM, MOBILE, TELECOM, UNKNOWN }
