package com.haut.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SchoolAppsText] 的纯逻辑单测。
 *
 * 这一层不认识 Android，也不认识 Compose（只 import 了 JDK 的 `java.net.URLEncoder`），
 * 所以这些用例都是普通 JVM 单测：不需要模拟器，也不会因为哪台手机上装了什么而变红。
 *
 * 四组：
 *   1. **清单本身**：十一个软件一个不少、名字与标识不重、候选包名非空且全局不重、
 *      商店用的包名必须在候选里、网页兜底地址非空且带着包名 —— 这一组是防止手滑改清单。
 *   2. **判据**：`subtitle(app, installed)` 在「装了 / 没装 / 还没查完」三种情况下说的话。
 *   3. **充话费那张卡的运营商**：`carrierOf` 认得三家、**认不出就老老实实 UNKNOWN**、
 *      认不出时不许挑一家冒充（名字、说明、商店地址里都不许出现任何一家的痕迹）。
 *   4. **地址与文案**：`storeUri` / `webUri` / 搜索地址 / `summary` / `openFailed`。
 *
 * 注意：测试名用反引号包起来写中文，**不许带半角斜杠与冒号**（JVM 会拒绝这种名字）。
 */
class SchoolAppsTextTest {

    /** 造一个软件，只用来验判据本身；真清单在下面那组用例里单独钉。 */
    private fun app(
        key: String = "test",
        name: String = "测试软件",
        note: String = "测试用的一句话",
        packages: List<String> = listOf("com.example.test"),
        storePackage: String = "com.example.test",
        webUrl: String = "https://sj.qq.com/appdetail/com.example.test"
    ): SchoolAppsText.App = SchoolAppsText.App(
        key = key,
        name = name,
        note = note,
        packages = packages,
        storePackage = storePackage,
        webUrl = webUrl
    )

    /** 按显示名从真清单里取一个；取不到就让用例红（说明清单被改名了）。 */
    private fun named(name: String): SchoolAppsText.App = SchoolAppsText.apps.first { it.name == name }

    /** 清单里应该有的十一个显示名（顺序不重要，「一个都不少」才重要）。 */
    private val expectedNames = listOf(
        "充话费", "完美校园", "胖乖生活", "闪动校园", "狐友", "支付宝", "微信",
        "超星学习通", "学信网", "今日校园", "到梦空间"
    )

    /** 三家运营商的手机营业厅包名（查证过的那个写法）。 */
    private val carrierPins = mapOf(
        Carrier.UNICOM to "com.sinovatech.unicom.ui",
        Carrier.MOBILE to "com.greenpoint.android.mc10086.activity",
        Carrier.TELECOM to "com.ct.client"
    )

    // ------------------------------------------------------------------ 一、清单本身

    @Test
    fun `清单里十一个软件一个都不少`() {
        assertEquals(expectedNames.size, SchoolAppsText.apps.size)
        for (name in expectedNames) {
            assertTrue("清单里少了" + name, SchoolAppsText.apps.any { it.name == name })
        }
    }

    @Test
    fun `清单里没有重名的软件`() {
        val names = SchoolAppsText.apps.map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `每个软件的标识非空而且互不相同`() {
        for (a in SchoolAppsText.apps) {
            assertTrue(a.name + " 没有标识", a.key.isNotBlank())
        }
        val keys = SchoolAppsText.apps.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `十一个标识就是界面认识的那十一个`() {
        val wanted = setOf(
            SchoolAppsText.KEY_PHONE_BILL,
            SchoolAppsText.KEY_CAMPUS_CARD,
            SchoolAppsText.KEY_PANGKUAI,
            SchoolAppsText.KEY_RUNNING,
            SchoolAppsText.KEY_HUYOU,
            SchoolAppsText.KEY_ALIPAY,
            SchoolAppsText.KEY_WECHAT,
            SchoolAppsText.KEY_CHAOXING,
            SchoolAppsText.KEY_CHSI,
            SchoolAppsText.KEY_CPDAILY,
            SchoolAppsText.KEY_DREAM
        )
        assertEquals(wanted, SchoolAppsText.apps.map { it.key }.toSet())
        assertEquals(expectedNames.size, wanted.size)
    }

    @Test
    fun `每个软件都有候选包名而且里面没有空白`() {
        for (a in SchoolAppsText.apps) {
            assertTrue(a.name + " 一个候选包名都没有", a.packages.isNotEmpty())
            for (pkg in a.packages) {
                assertTrue(a.name + " 的候选包名是空的", pkg.isNotBlank())
                assertEquals(a.name + " 的候选包名里夹了空白", pkg.trim(), pkg)
                assertFalse(a.name + " 的候选包名不是一个包名", pkg.contains(" "))
            }
        }
    }

    @Test
    fun `同一个包名不许出现在两个软件里`() {
        assertEquals(emptyList<String>(), SchoolAppsText.duplicatePackages())
    }

    @Test
    fun `重复的包名确实查得出来`() {
        val list = listOf(
            app(key = "a", name = "甲", packages = listOf("com.same.one", "com.only.a")),
            app(key = "b", name = "乙", packages = listOf("com.same.one", "com.only.b"))
        )
        assertEquals(listOf("com.same.one"), SchoolAppsText.duplicatePackages(list))
    }

    @Test
    fun `同一个软件里把同一个包名写两遍也算重复`() {
        val list = listOf(app(packages = listOf("com.same.one", "com.same.one")))
        assertEquals(listOf("com.same.one"), SchoolAppsText.duplicatePackages(list))
    }

    /**
     * 充话费认不出运营商那一支的商店包名是空串（它去商店是**搜**，不指向某一家），
     * 所以这一组用例把它跳过；那一支单独在下面 `清单里那张充话费` 那条里钉。
     */
    @Test
    fun `有具体去处的软件商店包名必须出现在候选里`() {
        for (a in SchoolAppsText.apps) {
            if (a.storePackage.isEmpty()) continue
            assertTrue(
                a.name + " 的商店包名不在候选里，点下去会去一个和判定无关的页面",
                a.packages.contains(a.storePackage)
            )
        }
    }

    @Test
    fun `每个软件的网页兜底地址非空而且是 https`() {
        for (a in SchoolAppsText.apps) {
            assertTrue(a.name + " 没有网页兜底地址", a.webUrl.isNotBlank())
            assertTrue(a.name + " 的网页兜底地址不是 https", a.webUrl.startsWith("https://"))
        }
    }

    @Test
    fun `有具体去处的软件网页兜底地址里带着那个包名`() {
        for (a in SchoolAppsText.apps) {
            if (a.storePackage.isEmpty()) continue
            assertTrue(
                a.name + " 的网页兜底地址里没有包名，点下去多半是个空页面",
                a.webUrl.contains(a.storePackage)
            )
        }
    }

    @Test
    fun `一句话说明都写了而且不是凑数的`() {
        for (a in SchoolAppsText.apps) {
            assertTrue(a.name + " 没有一句话说明", a.note.isNotBlank())
            assertTrue(a.name + " 的说明太短", a.note.length >= 6)
            assertFalse(a.name + " 的说明写成了软件名", a.note == a.name)
            assertFalse(a.name + " 的说明写成了没装那句话", a.note == SchoolAppsText.NOT_INSTALLED)
        }
    }

    @Test
    fun `商店用的包名与查证过的一致`() {
        val pins = mapOf(
            "充话费" to "",
            "完美校园" to "com.newcapec.mobile.ncp",
            "胖乖生活" to "com.qiekj.user",
            "闪动校园" to "com.huachenjie.shandong_school",
            "狐友" to "com.sohu.sohuhy",
            "支付宝" to "com.eg.android.AlipayGphone",
            "微信" to "com.tencent.mm",
            "超星学习通" to "com.chaoxing.mobile",
            "学信网" to "cn.com.chsi.chsiapp",
            "今日校园" to "com.wisedu.cpdaily",
            "到梦空间" to "com.jingcai.apps.qualitydev"
        )
        assertEquals(expectedNames.size, pins.size)
        for ((name, pkg) in pins) {
            assertEquals(name + " 的商店包名变了", pkg, named(name).storePackage)
        }
    }

    @Test
    fun `平板版与 Pro 版这些候选包名也留着`() {
        assertTrue(named("超星学习通").packages.contains("com.chaoxing.mobilehd"))
        assertTrue(named("闪动校园").packages.contains("com.huachenjie.shandong_school_pro"))
        assertTrue(named("到梦空间").packages.contains("com.pocketuni.app"))
    }

    @Test
    fun `支付宝微信与三家运营商都在清单里`() {
        val alipay = named("支付宝")
        assertEquals(SchoolAppsText.KEY_ALIPAY, alipay.key)
        assertTrue("支付宝的包名不是查到的那个", alipay.packages.contains("com.eg.android.AlipayGphone"))
        assertTrue("支付宝的说明没写清交费这件事", alipay.note.contains("交"))

        val wechat = named("微信")
        assertEquals(SchoolAppsText.KEY_WECHAT, wechat.key)
        assertTrue("微信的包名不是查到的那个", wechat.packages.contains("com.tencent.mm"))
        assertTrue("微信的说明没写清群这件事", wechat.note.contains("群"))
    }

    @Test
    fun `清单里那张充话费在认不出运营商时没有具体包名`() {
        val bill = named("充话费")
        assertEquals(SchoolAppsText.KEY_PHONE_BILL, bill.key)
        assertEquals("充话费那张卡在清单里只能有一条", 1, SchoolAppsText.apps.count { it.key == SchoolAppsText.KEY_PHONE_BILL })
        assertTrue("认不出运营商却挑了一个商店包名", bill.storePackage.isEmpty())
        assertEquals(
            "认不出运营商时网页兜底该是搜索页",
            SchoolAppsText.searchWebUri(SchoolAppsText.CARRIER_SEARCH),
            bill.webUrl
        )
    }

    // ------------------------------------------------------------------ 二、判据

    @Test
    fun `装上了就说这个软件在学校干什么用`() {
        for (a in SchoolAppsText.apps) {
            assertEquals(a.name + " 装上了却说别的话", a.note, SchoolAppsText.subtitle(a, true))
        }
    }

    @Test
    fun `没装上时说的是去下载`() {
        for (a in SchoolAppsText.apps) {
            assertEquals(
                a.name + " 没装上的那句话变了",
                SchoolAppsText.NOT_INSTALLED,
                SchoolAppsText.subtitle(a, false)
            )
        }
    }

    @Test
    fun `装与没装说的不是同一句话`() {
        for (a in SchoolAppsText.apps) {
            assertFalse(
                a.name + " 装没装说的是同一句话，用户看不出来",
                SchoolAppsText.subtitle(a, true) == SchoolAppsText.subtitle(a, false)
            )
        }
    }

    @Test
    fun `还没查完的时候只说这个软件是干什么的`() {
        for (a in SchoolAppsText.apps) {
            val text = SchoolAppsText.subtitle(a, null)
            assertEquals(a.name + " 还没查完就下结论了", a.note, text)
            assertFalse(
                a.name + " 还没查完就说本机没装上，那半秒里说的是句可能是假话",
                text == SchoolAppsText.NOT_INSTALLED
            )
        }
    }

    @Test
    fun `装上了的卡上不许出现没装那句话`() {
        for (a in SchoolAppsText.apps) {
            assertFalse(a.name + " 装上了却说没装", SchoolAppsText.subtitle(a, true).contains("没装"))
        }
    }

    @Test
    fun `没装那句提示必须说清点一下会发生什么`() {
        assertTrue(SchoolAppsText.NOT_INSTALLED.contains("下载"))
    }

    // ------------------------------------------------------------------ 三、充话费认运营商

    @Test
    fun `认得出联通`() {
        assertEquals(Carrier.UNICOM, SchoolAppsText.carrierOf("中国联通", ""))
        assertEquals(Carrier.UNICOM, SchoolAppsText.carrierOf("CHN-UNICOM", ""))
        assertEquals(Carrier.UNICOM, SchoolAppsText.carrierOf("UNICOM", ""))
    }

    @Test
    fun `认得出移动`() {
        assertEquals(Carrier.MOBILE, SchoolAppsText.carrierOf("中国移动", ""))
        assertEquals(Carrier.MOBILE, SchoolAppsText.carrierOf("CHN-MOBILE", ""))
        assertEquals(Carrier.MOBILE, SchoolAppsText.carrierOf("CMCC", ""))
        assertEquals(Carrier.MOBILE, SchoolAppsText.carrierOf("China Mobile", ""))
    }

    @Test
    fun `认得出电信`() {
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("中国电信", ""))
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("CHN-CT", ""))
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("CTCC", ""))
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("China Telecom", ""))
    }

    @Test
    fun `认不出时是 UNKNOWN`() {
        assertEquals(Carrier.UNKNOWN, SchoolAppsText.carrierOf("", ""))
        assertEquals(Carrier.UNKNOWN, SchoolAppsText.carrierOf("   ", "   "))
        assertEquals(Carrier.UNKNOWN, SchoolAppsText.carrierOf("中国广电", "中国广电"))
        assertEquals(Carrier.UNKNOWN, SchoolAppsText.carrierOf("Vodafone UK", "Vodafone"))
        assertEquals(Carrier.UNKNOWN, SchoolAppsText.carrierOf("46000", "46000"))
    }

    @Test
    fun `SIM 卡认不出才去看网络名字`() {
        assertEquals(Carrier.MOBILE, SchoolAppsText.carrierOf("", "中国移动"))
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("没见过的名字", "CTCC"))
    }

    @Test
    fun `SIM 卡说得清的时候不听网络的`() {
        assertEquals(Carrier.UNICOM, SchoolAppsText.carrierOf("CHN-UNICOM", "中国移动"))
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("CHN-CT", "中国联通"))
    }

    @Test
    fun `名字大小写不影响认得出来`() {
        assertEquals(Carrier.UNICOM, SchoolAppsText.carrierOf("chn-unicom", ""))
        assertEquals(Carrier.MOBILE, SchoolAppsText.carrierOf("cmcc", ""))
        assertEquals(Carrier.TELECOM, SchoolAppsText.carrierOf("ctcc", ""))
    }

    @Test
    fun `认不出运营商时不许冒充某一家`() {
        val name = SchoolAppsText.phoneBillName(Carrier.UNKNOWN)
        assertEquals("充话费", name)
        assertFalse("认不出却在标题里写了联通", name.contains("联通"))
        assertFalse("认不出却在标题里写了移动", name.contains("移动"))
        assertFalse("认不出却在标题里写了电信", name.contains("电信"))

        assertEquals(SchoolAppsText.PHONE_BILL_UNKNOWN_HINT, SchoolAppsText.phoneBillSubtitle(Carrier.UNKNOWN, true))
        assertEquals(SchoolAppsText.PHONE_BILL_UNKNOWN_HINT, SchoolAppsText.phoneBillSubtitle(Carrier.UNKNOWN, false))
        val hint = SchoolAppsText.phoneBillSubtitle(Carrier.UNKNOWN, true)
        assertTrue("认不出时没说清要去商店里搜", hint.contains("没认出"))
        assertTrue("认不出时没说清搜什么", hint.contains(SchoolAppsText.CARRIER_SEARCH))
        assertFalse(hint.contains("联通"))
        assertFalse(hint.contains("移动"))
        assertFalse(hint.contains("电信"))

        assertFalse("认不出运营商的商店地址里却出现了包名", SchoolAppsText.phoneBillStoreUri(Carrier.UNKNOWN).contains("com."))
        assertFalse("认不出运营商的网页地址里却出现了包名", SchoolAppsText.phoneBillWebUri(Carrier.UNKNOWN).contains("com."))
        assertFalse(SchoolAppsText.phoneBillStoreUri(Carrier.UNKNOWN).contains("unicom"))
    }

    @Test
    fun `认出来了标题里写的就是哪一家`() {
        assertEquals("充话费（联通）", SchoolAppsText.phoneBillName(Carrier.UNICOM))
        assertEquals("充话费（移动）", SchoolAppsText.phoneBillName(Carrier.MOBILE))
        assertEquals("充话费（电信）", SchoolAppsText.phoneBillName(Carrier.TELECOM))
        assertEquals("联通", SchoolAppsText.carrierName(Carrier.UNICOM))
        assertEquals("移动", SchoolAppsText.carrierName(Carrier.MOBILE))
        assertEquals("电信", SchoolAppsText.carrierName(Carrier.TELECOM))
        assertEquals("", SchoolAppsText.carrierName(Carrier.UNKNOWN))
    }

    @Test
    fun `认出来了三家各自指向哪一家`() {
        for ((carrier, pkg) in carrierPins) {
            assertEquals(pkg, SchoolAppsText.phoneBillApp(carrier).storePackage)
            assertTrue(SchoolAppsText.phoneBillApp(carrier).packages.contains(pkg))
            assertTrue(SchoolAppsText.phoneBillStoreUri(carrier).contains(pkg))
            assertTrue(SchoolAppsText.phoneBillWebUri(carrier).contains(pkg))
        }
        // 电信另一个常见写法也当候选，但不做商店目标（那个还没在商店页上核到）
        assertTrue(SchoolAppsText.phoneBillApp(Carrier.TELECOM).packages.contains("com.android.ct.client"))
        assertFalse(SchoolAppsText.phoneBillApp(Carrier.TELECOM).storePackage == "com.android.ct.client")
    }

    @Test
    fun `装了与没装对充话费说的也不是同一句话`() {
        for (carrier in carrierPins.keys) {
            val installed = SchoolAppsText.phoneBillSubtitle(carrier, true)
            val missing = SchoolAppsText.phoneBillSubtitle(carrier, false)
            assertEquals(SchoolAppsText.NOT_INSTALLED, missing)
            assertFalse(installed == missing)
            assertFalse("装上了却说没装", installed.contains("没装"))
        }
    }

    @Test
    fun `认不出运营商时那支的候选包名三家都列着`() {
        val bill = SchoolAppsText.phoneBillApp(Carrier.UNKNOWN)
        assertEquals(SchoolAppsText.KEY_PHONE_BILL, bill.key)
        assertTrue("认不出运营商那一支却没有具体的商店包名", bill.storePackage.isEmpty())
        assertTrue("三家的包名没都列上，判不出来本机装过哪一家", bill.packages.containsAll(carrierPins.values))
    }

    @Test
    fun `认不出运营商时汇总的分母少一个`() {
        assertEquals(SchoolAppsText.apps.size - 1, SchoolAppsText.totalFor(Carrier.UNKNOWN))
        assertEquals(SchoolAppsText.apps.size, SchoolAppsText.totalFor(Carrier.UNICOM))
        assertEquals(SchoolAppsText.apps.size, SchoolAppsText.totalFor(Carrier.MOBILE))
        assertEquals(SchoolAppsText.apps.size, SchoolAppsText.totalFor(Carrier.TELECOM))
        // 分母对得上时，「都装上了」那句话才说得出口
        val total = SchoolAppsText.totalFor(Carrier.UNKNOWN)
        assertEquals(
            "这几个软件本机都装上了，点一下就打开。",
            SchoolAppsText.summary(total, total)
        )
    }

    // ------------------------------------------------------------------ 四、地址

    @Test
    fun `商店地址是 market 深链而且带着包名`() {
        val pkg = "com.newcapec.mobile.ncp"
        assertEquals("market://details?id=" + pkg, SchoolAppsText.storeUri(pkg))
        assertTrue(SchoolAppsText.storeUri(pkg).contains(pkg))
        assertTrue(SchoolAppsText.MARKET_BASE.startsWith("market://"))
    }

    @Test
    fun `有具体去处的软件商店地址带着它自己的包名`() {
        for (a in SchoolAppsText.apps) {
            if (a.storePackage.isEmpty()) continue
            val uri = SchoolAppsText.storeUri(a)
            assertTrue(a.name + " 的商店地址里没有包名", uri.contains(a.storePackage))
            assertTrue(a.name + " 的商店地址不是 market 深链", uri.startsWith("market://details?id="))
        }
    }

    @Test
    fun `网页地址带着包名`() {
        val pkg = "cn.com.chsi.chsiapp"
        assertEquals("https://sj.qq.com/appdetail/" + pkg, SchoolAppsText.webUri(pkg))
        assertTrue(SchoolAppsText.webUri(pkg).contains(pkg))
        assertTrue(SchoolAppsText.WEB_BASE.startsWith("https://"))
    }

    @Test
    fun `网页兜底用的就是清单里写好的那一条`() {
        for (a in SchoolAppsText.apps) {
            assertEquals(a.name + " 的网页兜底地址被改了", a.webUrl, SchoolAppsText.webUri(a))
        }
    }

    @Test
    fun `搜索商店地址是 market 搜索深链而且中文转过义`() {
        val uri = SchoolAppsText.searchStoreUri(SchoolAppsText.CARRIER_SEARCH)
        assertEquals("market://search?q=%E6%89%8B%E6%9C%BA%E8%90%A5%E4%B8%9A%E5%8E%85", uri)
        assertTrue(uri.startsWith("market://search?q="))
        assertTrue(SchoolAppsText.MARKET_SEARCH_BASE.startsWith("market://"))
        assertFalse("中文没转义，地址在有些商店里会解析不出来", uri.contains(SchoolAppsText.CARRIER_SEARCH))
    }

    @Test
    fun `搜索网页地址也把中文转过义`() {
        val uri = SchoolAppsText.searchWebUri(SchoolAppsText.CARRIER_SEARCH)
        assertEquals("https://sj.qq.com/search?q=%E6%89%8B%E6%9C%BA%E8%90%A5%E4%B8%9A%E5%8E%85", uri)
        assertTrue(uri.startsWith("https://"))
        assertFalse(uri.contains(SchoolAppsText.CARRIER_SEARCH))
    }

    // ------------------------------------------------------------------ 五、文案

    @Test
    fun `汇总说清装了几个还差几个`() {
        assertEquals(
            "本机装了 3 个，另外 5 个点一下就带你去下载。",
            SchoolAppsText.summary(3, 8)
        )
    }

    @Test
    fun `一个都没装上时的汇总说的是点哪张卡都去下载`() {
        assertEquals("本机一个都没装上，点哪张卡都会带你去下载。", SchoolAppsText.summary(0, 8))
    }

    @Test
    fun `全都装上了时的汇总说的是点一下就打开`() {
        assertEquals("这几个软件本机都装上了，点一下就打开。", SchoolAppsText.summary(8, 8))
    }

    @Test
    fun `数目不对时也不胡说`() {
        assertEquals(SchoolAppsText.summary(8, 8), SchoolAppsText.summary(99, 8))
        assertEquals(SchoolAppsText.summary(0, 8), SchoolAppsText.summary(-1, 8))
        assertEquals("", SchoolAppsText.summary(0, 0))
    }

    @Test
    fun `打开失败的提示里点得出是哪个软件`() {
        val text = SchoolAppsText.openFailed("学信网")
        assertTrue(text.contains("学信网"))
        assertTrue(text.contains("没能打开"))
    }

    @Test
    fun `打开失败的提示不许说已打开`() {
        val text = SchoolAppsText.openFailed("狐友")
        assertFalse(text.contains("已打开"))
    }

    @Test
    fun `页面开头那句话把这一页说清楚了`() {
        assertTrue(SchoolAppsText.INTRO.isNotBlank())
        assertTrue(SchoolAppsText.INTRO.contains("学校"))
        assertTrue(SchoolAppsText.INTRO.contains("下载"))
    }
}
