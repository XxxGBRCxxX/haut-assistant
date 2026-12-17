package com.haut.assistant.ui

import com.haut.assistant.data.model.InfoPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ProfileDetailText] 的纯逻辑单测。
 *
 * 这里**不碰 Room、不碰 SharedPreferences、不碰任何 android 类**，只喂 `InfoPage`。
 * 教务的个人信息页在各个年级的排版都不一样（两列表、四列并排、纯段落），
 * 这些形态在真机上很难凑齐，只能靠一张张表把它们钉住。
 *
 * 测试名一律用反引号包起来写中文描述，**不写半角冒号与斜杠**
 * （JVM 的测试名里 `:`、`/`、`[` 这些是非法字符，要写时刻就写「10 点 10 分」）。
 */
class ProfileDetailTextTest {

    /** 造一页信息。只填与取值有关的字段，其余留默认。 */
    private fun page(
        rows: List<List<String>> = emptyList(),
        paragraphs: List<String> = emptyList(),
        fetchedAt: Long = 0L
    ): InfoPage = InfoPage(
        key = "student_info",
        title = "个人信息",
        path = "/jwglxt/xsxxx/xsxxx_cxXsxx.html?gnmkdm=N1051",
        rows = rows,
        paragraphs = paragraphs,
        fetchedAt = fetchedAt
    )

    // ------------------------------------------------------------ fields

    @Test
    fun `两列的行按标签值成对`() {
        val f = ProfileDetailText.fields(
            page(rows = listOf(listOf("姓名", "张三"), listOf("学号", "2021001")))
        )
        assertEquals(listOf("姓名" to "张三", "学号" to "2021001"), f)
    }

    @Test
    fun `四列的行拆成两组标签值`() {
        val f = ProfileDetailText.fields(
            page(rows = listOf(listOf("姓名", "张三", "学号", "2021001")))
        )
        assertEquals(listOf("姓名" to "张三", "学号" to "2021001"), f)
    }

    @Test
    fun `段落里的全角冒号也认`() {
        val f = ProfileDetailText.fields(page(paragraphs = listOf("班级：计算机 2101 班")))
        assertEquals(listOf("班级" to "计算机 2101 班"), f)
    }

    @Test
    fun `段落里的半角冒号也认`() {
        val f = ProfileDetailText.fields(page(paragraphs = listOf("学院: 信息科学与工程学院")))
        assertEquals(listOf("学院" to "信息科学与工程学院"), f)
    }

    @Test
    fun `冒号在句子最前面不算字段`() {
        // 正文里的列表项（以冒号开头）拆出来会得到一个空标签，这种一律不要
        val f = ProfileDetailText.fields(page(paragraphs = listOf("：这不是字段", "详见教务处通知")))
        assertTrue(f.isEmpty())
    }

    @Test
    fun `同一个标签只保留第一次出现的`() {
        val f = ProfileDetailText.fields(
            page(
                rows = listOf(listOf("姓名", "张三"), listOf("姓名", "李四")),
                paragraphs = listOf("姓名：王五")
            )
        )
        assertEquals(listOf("姓名" to "张三"), f)
    }

    @Test
    fun `空标签或空值的项直接丢掉`() {
        val f = ProfileDetailText.fields(
            page(
                rows = listOf(
                    listOf("", "张三"),
                    listOf("学号", "   "),
                    listOf("  班级  ", "  计算机 2101  ")
                )
            )
        )
        assertEquals(listOf("班级" to "计算机 2101"), f)
    }

    @Test
    fun `两列与四列之外的行不动`() {
        // 1 列是纯文字、3 列分不清哪一列是值：硬猜会把说明文字当成字段名
        val f = ProfileDetailText.fields(
            page(rows = listOf(listOf("只是一句话"), listOf("甲", "乙", "丙")))
        )
        assertTrue(f.isEmpty())
    }

    @Test
    fun `行与段落混在一起时按页面顺序排`() {
        val f = ProfileDetailText.fields(
            page(
                rows = listOf(listOf("姓名", "张三")),
                paragraphs = listOf("学号：2021001")
            )
        )
        assertEquals(listOf("姓名" to "张三", "学号" to "2021001"), f)
    }

    // ------------------------------------------------------------ pick

    @Test
    fun `pick 完全相等优先于包含`() {
        val f = listOf("学院名称" to "信息科学与工程学院", "学院" to "信息学院")
        assertEquals("信息学院", ProfileDetailText.pick(f, "学院"))
    }

    @Test
    fun `pick 忽略大小写与所有空白`() {
        val f = listOf("X H" to "2021001")
        assertEquals("2021001", ProfileDetailText.pick(f, " xh "))
        assertEquals("2021001", ProfileDetailText.pick(f, "XH"))
    }

    @Test
    fun `pick 找不到回空串而不是默认值`() {
        val f = listOf("姓名" to "张三")
        assertEquals("", ProfileDetailText.pick(f, "考生号"))
        assertEquals("", ProfileDetailText.pick(f, "考生号", "学号"))
        assertEquals("", ProfileDetailText.pick(emptyList(), "姓名"))
        // 认不出来就是空串，界面上要能分清「教务没给」与「给了但读不出来」
        assertEquals("张三", ProfileDetailText.pick(f, "姓名"))
    }

    @Test
    fun `pick 完全相等落空时退一步按包含`() {
        val f = listOf("学生姓名（曾用名）" to "李四")
        assertEquals("李四", ProfileDetailText.pick(f, "姓名"))
    }

    @Test
    fun `pick 的候选按先后定优先级`() {
        val f = listOf("xm" to "张三", "姓名" to "李四")
        // 候选名单里先写的是 xm，就该拿到 xm 那一行
        assertEquals("张三", ProfileDetailText.pick(f, "xm", "姓名"))
    }

    // ------------------------------------------------------------ basicFields

    @Test
    fun `basicFields 按固定顺序挑而不是按页面顺序`() {
        val p = page(
            rows = listOf(
                listOf("校区", "莲花街校区"),
                listOf("班级", "计算机 2101"),
                listOf("姓名", "张三"),
                listOf("学号", "2021001")
            )
        )
        assertEquals(
            listOf("姓名" to "张三", "学号" to "2021001", "班级" to "计算机 2101", "校区" to "莲花街校区"),
            ProfileDetailText.basicFields(p)
        )
    }

    @Test
    fun `basicFields 挑不到的项不出现`() {
        val p = page(rows = listOf(listOf("学号", "2021001")))
        val got = ProfileDetailText.basicFields(p)
        assertEquals(1, got.size)
        assertEquals("学号" to "2021001", got[0])
    }

    @Test
    fun `basicFields 不拿考生号冒充学号`() {
        val p = page(rows = listOf(listOf("考生号", "211101001"), listOf("姓名", "张三")))
        val got = ProfileDetailText.basicFields(p)
        assertEquals(listOf("姓名" to "张三"), got)
    }

    @Test
    fun `basicFields 认得出拼音标签`() {
        val p = page(
            rows = listOf(
                listOf("xm", "张三"),
                listOf("xh", "2021001"),
                listOf("bjmc", "计算机 2101")
            )
        )
        assertEquals(
            listOf("姓名" to "张三", "学号" to "2021001", "班级" to "计算机 2101"),
            ProfileDetailText.basicFields(p)
        )
    }

    // ------------------------------------------------------------ otherFields

    @Test
    fun `otherFields 不再重复基本信息`() {
        val p = page(
            rows = listOf(
                listOf("姓名", "张三"),
                listOf("身高", "178"),
                listOf("联系电话", "13800000000")
            )
        )
        val basic = ProfileDetailText.basicFields(p)
        val rest = ProfileDetailText.otherFields(p, basic)
        assertEquals(listOf("身高" to "178", "联系电话" to "13800000000"), rest)
    }

    @Test
    fun `otherFields 连拼音标签也一起遮掉`() {
        // 教务把姓名写成 xm 时，界面上显示的是中文「姓名」，
        // 折叠区里绝不能再出现一次 xm 那一行
        val p = page(rows = listOf(listOf("xm", "张三"), listOf("sfzh", "410000000000000000")))
        val basic = ProfileDetailText.basicFields(p)
        val rest = ProfileDetailText.otherFields(p, basic)
        assertEquals(listOf("sfzh" to "410000000000000000"), rest)
    }

    @Test
    fun `otherFields 传空的已展示列表时仍然遮住基本信息`() {
        val p = page(rows = listOf(listOf("姓名", "张三"), listOf("身高", "178")))
        assertEquals(listOf("身高" to "178"), ProfileDetailText.otherFields(p, emptyList()))
    }

    // ------------------------------------------------------------ freshnessText

    @Test
    fun `freshnessText 没拉取过时如实说没拉过`() {
        assertEquals("还没有拉取过", ProfileDetailText.freshnessText(0L, 1_000_000_000_000L))
        assertEquals("还没有拉取过", ProfileDetailText.freshnessText(-5L, 1_000_000_000_000L))
    }

    @Test
    fun `freshnessText 复用个人主页那套相对时间`() {
        val now = 1_000_000_000_000L
        assertEquals("刚刚", ProfileDetailText.freshnessText(now - 30_000L, now))
        assertEquals("5 分钟前", ProfileDetailText.freshnessText(now - 5L * 60_000L, now))
        assertEquals("3 小时前", ProfileDetailText.freshnessText(now - 3L * 3_600_000L, now))
        assertEquals("昨天", ProfileDetailText.freshnessText(now - 30L * 3_600_000L, now))
        assertEquals("5 天前", ProfileDetailText.freshnessText(now - 5L * 86_400_000L, now))
    }

    // ------------------------------------------------------------ photoHint

    @Test
    fun `photoHint 三种情况`() {
        assertEquals(
            "这张照片是教务里的入学照片",
            ProfileDetailText.photoHint(hasPhoto = true, saved = false)
        )
        assertEquals(
            "已经存成本机头像",
            ProfileDetailText.photoHint(hasPhoto = true, saved = true)
        )
        assertEquals("教务没有给照片", ProfileDetailText.photoHint(hasPhoto = false, saved = false))
    }

    @Test
    fun `photoHint 没有照片时不谎称已经存成头像`() {
        assertEquals("教务没有给照片", ProfileDetailText.photoHint(hasPhoto = false, saved = true))
    }

    // ------------------------------------------------------------ 姓名与英文名

    @Test
    fun `looksChineseName 只认中文姓名`() {
        assertTrue(ProfileDetailText.looksChineseName("王晗宁"))
        assertTrue(ProfileDetailText.looksChineseName("  王晗宁  "))
        // 少数民族姓名里的间隔号是姓名的一部分，不能因此不认
        assertTrue(ProfileDetailText.looksChineseName("阿依古丽·买买提"))
        // 真账号上教务回的英文名，绝不能当姓名
        assertFalse(ProfileDetailText.looksChineseName("Wang Hanning"))
        assertFalse(ProfileDetailText.looksChineseName("wanghanning"))
        assertFalse(ProfileDetailText.looksChineseName("2021001"))
        assertFalse(ProfileDetailText.looksChineseName("王"))
        assertFalse(ProfileDetailText.looksChineseName(""))
        assertFalse(ProfileDetailText.looksChineseName("   "))
        // 一整段中文说明不是姓名（长度这一关要挡得住）
        assertFalse(ProfileDetailText.looksChineseName("河南工业大学材料科学与工程学院辅导员办公室"))
        // **值本身是标签词**时不算姓名：真账号的学籍页表格里就有一行是「姓名 | 拼音」，
        // 少这道闸门就会把「拼音」当成学生的中文姓名写进账号资料（用户看到名字成了「拼音」）
        assertFalse(ProfileDetailText.looksChineseName("拼音"))
        assertFalse(ProfileDetailText.looksChineseName("姓名"))
        assertFalse(ProfileDetailText.looksChineseName("英文名"))
        assertFalse(ProfileDetailText.looksChineseName("姓名拼音"))
        assertFalse(ProfileDetailText.looksChineseName(" xm "))
    }

    @Test
    fun `namesByParagraphs 用本机学号当锚点从散段里认姓名`() {
        // 真账号上的散段就是这个顺序：学号 → 中文姓名 → 英文名（教务那张学籍卡）
        val p = page(
            paragraphs = listOf(
                "202600000000", "王晗宁", "Wang Hanning", "男", "汉族",
                "411282200803060277", "13839861389"
            )
        )
        val n = ProfileDetailText.namesByParagraphs(p, "202600000000")
        assertEquals("王晗宁", n.chinese)
        assertEquals("Wang Hanning", n.english)
    }

    @Test
    fun `namesByParagraphs 学号对不上时一个字都不认`() {
        // 锚点必须是**这个账号自己的学号**：不然手机号、家长电话后面跟着的学校名
        // （教务那一页里就排在后面）会被当成姓名
        val p = page(paragraphs = listOf("13839861389", "西安市第七十五中学", "何凤霞"))
        val n = ProfileDetailText.namesByParagraphs(p, "202600000000")
        assertEquals("", n.chinese)
        assertEquals("", n.english)
    }

    @Test
    fun `namesByParagraphs 认姓名这个标签后面的那一段`() {
        val p = page(paragraphs = listOf("学号", "2021001", "姓名", "王晗宁", "英文名", "Wang Hanning"))
        val n = ProfileDetailText.namesByParagraphs(p, "2021001")
        assertEquals("王晗宁", n.chinese)
        assertEquals("Wang Hanning", n.english)
    }

    @Test
    fun `names 表格里只有姓名拼音这一行时改从散段里认`() {
        // 真账号上抓到的 rowsJson 就是这两行：打印表头把「姓名」与「拼音」配成了一对
        val p = page(
            rows = listOf(listOf("姓名", "拼音"), listOf("学院", "材料科学与工程学院")),
            paragraphs = listOf("202600000000", "王晗宁", "Wang Hanning", "男")
        )
        val n = ProfileDetailText.names(p, "202600000000")
        assertEquals("王晗宁", n.chinese)
        assertEquals("Wang Hanning", n.english)
    }

    @Test
    fun `names 表格里已经有中文姓名时就不看散段`() {
        val p = page(
            rows = listOf(listOf("姓名", "张三")),
            paragraphs = listOf("2021001", "李四", "Li Si")
        )
        val n = ProfileDetailText.names(p, "2021001")
        assertEquals("张三", n.chinese)
        assertEquals("", n.english)
    }

    @Test
    fun `displayNameOf 存着的那份是拼音标签时当没存`() {
        // 已经被写坏过的账号资料（realName 是「拼音」）不能再摆到标题上
        assertEquals("", ProfileDetailText.displayNameOf("拼音", ""))
        assertEquals("", ProfileDetailText.displayNameOf("姓名", ""))
        // 一旦本页认出了中文姓名，就用中文姓名盖掉
        assertEquals("王晗宁", ProfileDetailText.displayNameOf("拼音", "王晗宁"))
    }

    @Test
    fun `grouped 从散段里认出的姓名会顶掉姓名拼音那一行`() {
        val p = page(
            rows = listOf(listOf("姓名", "拼音")),
            paragraphs = listOf("202600000000", "王晗宁", "Wang Hanning")
        )
        val basic = ProfileDetailText.grouped(p, "202600000000")
            .first { it.cat == ProfileDetailText.Cat.BASIC }
        assertEquals(listOf("姓名" to "王晗宁", "英文名" to "Wang Hanning"), basic.rows)
    }

    @Test
    fun `looksEnglishName 只认英文字母的名字`() {
        assertTrue(ProfileDetailText.looksEnglishName("Wang Hanning"))
        assertTrue(ProfileDetailText.looksEnglishName("ZHANG SAN"))
        assertTrue(ProfileDetailText.looksEnglishName("O'Neil"))
        assertFalse(ProfileDetailText.looksEnglishName("王晗宁"))
        assertFalse(ProfileDetailText.looksEnglishName("2021001"))
        assertFalse(ProfileDetailText.looksEnglishName(""))
        assertFalse(ProfileDetailText.looksEnglishName("A"))
    }

    @Test
    fun `namesOf 把中文姓名与英文名分开`() {
        val f = listOf(
            "姓名" to "王晗宁",
            "英文名" to "Wang Hanning",
            "学号" to "2021001"
        )
        val n = ProfileDetailText.namesOf(f)
        assertEquals("王晗宁", n.chinese)
        assertEquals("Wang Hanning", n.english)
    }

    @Test
    fun `namesOf 认得出姓名拼音这种标签`() {
        // README 里记着教务的字段是 XM 与 YWXM（英文姓名），页面上很可能写成「姓名拼音」
        val f = listOf("姓名" to "王晗宁", "姓名拼音" to "Wang Hanning")
        val n = ProfileDetailText.namesOf(f)
        assertEquals("王晗宁", n.chinese)
        assertEquals("Wang Hanning", n.english)
    }

    @Test
    fun `namesOf 只有拼音时中文姓名为空`() {
        val n = ProfileDetailText.namesOf(listOf("姓名拼音" to "Wang Hanning"))
        assertEquals("", n.chinese)
        assertEquals("Wang Hanning", n.english)
    }

    @Test
    fun `namesOf 找不出来时两项都是空串`() {
        val n = ProfileDetailText.namesOf(listOf("学号" to "2021001"))
        assertEquals("", n.chinese)
        assertEquals("", n.english)
        assertTrue(n.isEmpty)
    }

    @Test
    fun `displayNameOf 永远优先中文姓名`() {
        // 账号里存的是教务回的拼音名时，标题上要换成中文姓名
        assertEquals("王晗宁", ProfileDetailText.displayNameOf("Wang Hanning", "王晗宁"))
        // 账号里已经是中文姓名时不动它
        assertEquals("王晗宁", ProfileDetailText.displayNameOf("王晗宁", "张三"))
        // 认不出中文姓名时宁可显示拼音，也不凭空造一个名字
        assertEquals("Wang Hanning", ProfileDetailText.displayNameOf("Wang Hanning", ""))
        assertEquals("", ProfileDetailText.displayNameOf("", ""))
    }

    @Test
    fun `basicFields 只有拼音时不拿拼音当姓名`() {
        val p = page(
            rows = listOf(listOf("姓名拼音", "Wang Hanning"), listOf("学号", "2021001"))
        )
        assertEquals(listOf("学号" to "2021001"), ProfileDetailText.basicFields(p))
    }

    @Test
    fun `basicFields 的中文姓名优先于拼音`() {
        val p = page(
            rows = listOf(listOf("姓名拼音", "Wang Hanning"), listOf("姓名", "王晗宁"))
        )
        assertEquals(listOf("姓名" to "王晗宁"), ProfileDetailText.basicFields(p))
    }

    // ------------------------------------------------------------ 栏目分组

    @Test
    fun `categoryOf 把栏目分到该去的那一组`() {
        assertEquals(ProfileDetailText.Cat.BASIC, ProfileDetailText.categoryOf("姓名"))
        assertEquals(ProfileDetailText.Cat.BASIC, ProfileDetailText.categoryOf("学号"))
        assertEquals(ProfileDetailText.Cat.BASIC, ProfileDetailText.categoryOf("身高"))
        assertEquals(ProfileDetailText.Cat.BASIC, ProfileDetailText.categoryOf("出生日期"))
        assertEquals(ProfileDetailText.Cat.SCHOOL, ProfileDetailText.categoryOf("学院"))
        assertEquals(ProfileDetailText.Cat.SCHOOL, ProfileDetailText.categoryOf("专业名称"))
        assertEquals(ProfileDetailText.Cat.SCHOOL, ProfileDetailText.categoryOf("班级"))
        assertEquals(ProfileDetailText.Cat.SCHOOL, ProfileDetailText.categoryOf("入学日期"))
        assertEquals(ProfileDetailText.Cat.CONTACT, ProfileDetailText.categoryOf("联系电话"))
        assertEquals(ProfileDetailText.Cat.CONTACT, ProfileDetailText.categoryOf("邮编"))
        assertEquals(ProfileDetailText.Cat.FAMILY, ProfileDetailText.categoryOf("家庭成员"))
        assertEquals(ProfileDetailText.Cat.FAMILY, ProfileDetailText.categoryOf("父亲姓名"))
        // 认不出的一律进「其他」，绝不丢
        assertEquals(ProfileDetailText.Cat.OTHER, ProfileDetailText.categoryOf("一个教务新加的栏目"))
        assertEquals(ProfileDetailText.Cat.OTHER, ProfileDetailText.categoryOf(""))
    }

    @Test
    fun `家庭住址算联系方式而不是家庭成员`() {
        // 归到「家庭成员」会让用户以为教务给了家人信息；它其实只是一个地址
        assertEquals(ProfileDetailText.Cat.CONTACT, ProfileDetailText.categoryOf("家庭住址"))
        assertEquals(ProfileDetailText.Cat.CONTACT, ProfileDetailText.categoryOf("家庭电话"))
    }

    @Test
    fun `grouped 把姓名与拼音写成姓名与英文名两行`() {
        val p = page(
            rows = listOf(listOf("姓名拼音", "Wang Hanning"), listOf("姓名", "王晗宁"))
        )
        val basic = ProfileDetailText.grouped(p).first { it.cat == ProfileDetailText.Cat.BASIC }
        assertEquals(
            listOf("姓名" to "王晗宁", "英文名" to "Wang Hanning"),
            basic.rows
        )
    }

    @Test
    fun `grouped 只有拼音时一行姓名都不出现`() {
        val p = page(rows = listOf(listOf("姓名拼音", "Wang Hanning")))
        for (g in ProfileDetailText.grouped(p)) {
            for (row in g.rows) {
                assertFalse("不能把拼音摆成姓名：" + row.first + " = " + row.second, row.first == "姓名")
            }
        }
    }

    @Test
    fun `grouped 姓名行里两样都没认出来时原样留着`() {
        // 名字那一行也是教务写的内容：既不像中文姓名也不像英文名时，
        // **不许因为「认不出」就把它吞掉**（宁可原样摆出来）。
        val p = page(rows = listOf(listOf("姓名", "2021001")))
        val basic = ProfileDetailText.grouped(p).first { it.cat == ProfileDetailText.Cat.BASIC }
        assertEquals(listOf("姓名" to "2021001"), basic.rows)
    }

    @Test
    fun `grouped 认不出的栏目落到其他组`() {
        val p = page(
            rows = listOf(listOf("身高", "178"), listOf("教务新加的栏目", "abc")),
            paragraphs = listOf("这一段没写成标签冒号的样子")
        )
        val other = ProfileDetailText.grouped(p).first { it.cat == ProfileDetailText.Cat.OTHER }
        assertEquals(listOf("教务新加的栏目" to "abc"), other.rows)
        assertEquals(listOf("这一段没写成标签冒号的样子"), other.texts)
    }

    @Test
    fun `grouped 按固定顺序给组而且空组不出现`() {
        val p = page(
            rows = listOf(
                listOf("联系电话", "13800000000"),
                listOf("姓名", "王晗宁"),
                listOf("家庭成员", "父亲 张大山"),
                listOf("学院", "材料科学与工程学院")
            )
        )
        assertEquals(
            listOf(
                ProfileDetailText.Cat.BASIC,
                ProfileDetailText.Cat.SCHOOL,
                ProfileDetailText.Cat.CONTACT,
                ProfileDetailText.Cat.FAMILY
            ),
            ProfileDetailText.grouped(p).map { it.cat }
        )
    }

    @Test
    fun `grouped 什么都不认得时连组都不给`() {
        assertTrue(ProfileDetailText.grouped(page()).isEmpty())
    }

    @Test
    fun `grouped 里每一组都有标题`() {
        for (cat in ProfileDetailText.Cat.values()) {
            assertTrue(cat.title.isNotBlank())
        }
        assertEquals("基本信息", ProfileDetailText.Cat.BASIC.title)
        assertEquals("学籍信息", ProfileDetailText.Cat.SCHOOL.title)
        assertEquals("联系方式", ProfileDetailText.Cat.CONTACT.title)
        assertEquals("家庭成员", ProfileDetailText.Cat.FAMILY.title)
        assertEquals("其他", ProfileDetailText.Cat.OTHER.title)
    }

    // ------------------------------------------------- 散段的形状判据与标注

    @Test
    fun `身份证号靠校验位认出来 改了最后一位就不算`() {
        assertTrue(ProfileDetailText.looksIdCard("411282200803060277"))
        // 把校验位 7 改成 8：位数一样、形状一样，但加权和模 11 对不上
        assertFalse(ProfileDetailText.looksIdCard("411282200803060278"))
        assertFalse(ProfileDetailText.looksIdCard("41128220080306027"))
        // 学籍页上真有的 12 位学号与 14 位考生号都不是身份证号
        assertFalse(ProfileDetailText.looksIdCard("202600000000"))
        assertFalse(ProfileDetailText.looksIdCard("1046320260579"))
    }

    @Test
    fun `身份证里嵌的那一天能取出来`() {
        assertEquals("2008-03-06", ProfileDetailText.idCardDay("411282200803060277"))
        assertEquals("", ProfileDetailText.idCardDay("411282200803060278"))
        assertEquals("", ProfileDetailText.idCardDay("202600000000"))
    }

    @Test
    fun `日期几种写法都读成同一天 认不出的回空串`() {
        assertEquals("2008-03-06", ProfileDetailText.dayOf("2008-03-06"))
        assertEquals("2008-03-06", ProfileDetailText.dayOf("20080306"))
        assertEquals("2008-03-06", ProfileDetailText.dayOf("2008年3月6日"))
        assertEquals("2008-03-06", ProfileDetailText.dayOf("2008/3/6"))
        assertEquals("", ProfileDetailText.dayOf("2026"))
        assertEquals("", ProfileDetailText.dayOf("526"))
        assertEquals("", ProfileDetailText.dayOf("1899-01-01"))
        assertEquals("", ProfileDetailText.dayOf("2008-13-01"))
    }

    @Test
    fun `手机号看形状 座机与短号都不算`() {
        assertTrue(ProfileDetailText.looksPhone("18639861389"))
        assertTrue(ProfileDetailText.looksPhone("13939889758"))
        assertFalse(ProfileDetailText.looksPhone("1863986138"))
        assertFalse(ProfileDetailText.looksPhone("28639861389"))
        assertFalse(ProfileDetailText.looksPhone("1863986138a"))
        assertFalse(ProfileDetailText.looksPhone(""))
    }

    @Test
    fun `学院与中学看结尾 专业看括号里的数字`() {
        assertTrue(ProfileDetailText.looksCollege("材料科学与工程学院"))
        assertTrue(ProfileDetailText.looksCollege("材料学部"))
        // 毕业中学也以「学」结尾，但绝不能当成二级学院
        assertFalse(ProfileDetailText.looksCollege("西安市第七十五中学"))
        assertTrue(ProfileDetailText.looksMajor("材料科学与工程(0107010)"))
        assertFalse(ProfileDetailText.looksMajor("材料科学与工程学院"))
        assertFalse(ProfileDetailText.looksMajor("材料科学与工程(010)"))
    }

    @Test
    fun `班级要汉字打头再跟数字 单蹦的数字不算班级`() {
        assertTrue(ProfileDetailText.looksClassName("材料2606"))
        assertFalse(ProfileDetailText.looksClassName("2026"))
        assertFalse(ProfileDetailText.looksClassName("2601"))
        assertFalse(ProfileDetailText.looksClassName("202600000000"))
    }

    @Test
    fun `人名要有姓氏打头 正常生与陕西都不是人名`() {
        assertTrue(ProfileDetailText.looksPersonName("刘君侠"))
        assertTrue(ProfileDetailText.looksPersonName("何凤霞"))
        assertTrue(ProfileDetailText.looksPersonName("何勇波"))
        assertFalse(ProfileDetailText.looksPersonName("正常生"))
        assertFalse(ProfileDetailText.looksPersonName("陕西"))
        assertFalse(ProfileDetailText.looksPersonName("姓名"))
    }

    @Test
    fun `民族与政治面貌只认教务那几种写法`() {
        assertTrue(ProfileDetailText.looksEthnic("汉族"))
        assertTrue(ProfileDetailText.looksEthnic("回族"))
        assertFalse(ProfileDetailText.looksEthnic("民族"))
        assertFalse(ProfileDetailText.looksEthnic("汉"))
        assertTrue(ProfileDetailText.looksPolitical("中国共产主义青年团团员"))
        assertTrue(ProfileDetailText.looksPolitical("群众"))
        assertFalse(ProfileDetailText.looksPolitical("在读"))
    }

    // ------------------------------------------------- 页首那四项

    @Test
    fun `页首那一块只放认出来的四项 按固定顺序`() {
        val p = page(
            rows = listOf(listOf("姓名", "拼音")),
            paragraphs = listOf(
                "202600000000", "王晗宁", "Wang Hanning",
                "411282200803060277", "2008-03-06"
            )
        )
        assertEquals(
            listOf(
                "姓名" to "王晗宁",
                "英文名" to "Wang Hanning",
                "出生日期" to "2008-03-06",
                "学号" to "202600000000"
            ),
            ProfileDetailText.headline(p, "202600000000")
        )
    }

    @Test
    fun `认不出就不给那一行 不用空值凑数`() {
        val p = page(
            rows = listOf(
                listOf("姓名", "张三"),
                listOf("学院", "材料科学与工程学院")
            )
        )
        assertEquals(listOf("姓名" to "张三"), ProfileDetailText.headline(p, ""))
    }

    @Test
    fun `出生日期先看教务写的标签 再拿身份证兜底`() {
        assertEquals(
            "2008-03-06",
            ProfileDetailText.birthday(page(rows = listOf(listOf("出生日期", "2008-03-06"))))
        )
        assertEquals(
            "2008-03-06",
            ProfileDetailText.birthday(page(paragraphs = listOf("411282200803060277")))
        )
        // 教务那页上还有别的日期（多半是入学日期），只凭形状分不出是不是生日 ⇒ 不给
        assertEquals("", ProfileDetailText.birthday(page(paragraphs = listOf("2026-09-01"))))
    }

    @Test
    fun `学号只认这一页自己写着的`() {
        assertEquals(
            "2021001",
            ProfileDetailText.studentNumberOf(page(rows = listOf(listOf("学号", "2021001"))), "999")
        )
        assertEquals(
            "202600000000",
            ProfileDetailText.studentNumberOf(page(paragraphs = listOf("202600000000")), "202600000000")
        )
        // 页面上没写、只有账号里存着的那个号 ⇒ 不许拿它冒充这一页给的学号
        assertEquals("", ProfileDetailText.studentNumberOf(page(), "202600000000"))
    }

    // ------------------------------------------------- 标注与分组

    @Test
    fun `只有一个手机号时不给它编号`() {
        val marks = ProfileDetailText.marks(page(paragraphs = listOf("18639861389")), "")
        assertEquals(
            listOf(ProfileDetailText.Mark(ProfileDetailText.Cat.CONTACT, "电话", "18639861389")),
            marks
        )
    }

    @Test
    fun `两个手机号按页面上出现的先后编号`() {
        val marks = ProfileDetailText.marks(
            page(paragraphs = listOf("18639861389", "13939889758")), ""
        )
        assertTrue(
            marks.contains(
                ProfileDetailText.Mark(ProfileDetailText.Cat.CONTACT, "电话 1", "18639861389")
            )
        )
        assertTrue(
            marks.contains(
                ProfileDetailText.Mark(ProfileDetailText.Cat.CONTACT, "电话 2", "13939889758")
            )
        )
    }

    @Test
    fun `学籍卡那种散段能标出该标的项`() {
        val p = page(
            paragraphs = listOf(
                "202600000000", "王晗宁", "Wang Hanning", "男", "居民身份证",
                "411282200803060277", "2008-03-06", "汉族", "中国共产主义青年团团员",
                "材料科学与工程学院", "材料科学与工程(0107010)", "材料2606",
                "在读", "已报到已注册", "本科", "非定向", "普通本科生",
                "普通高考", "城市应届", "18639861389", "西安市第七十五中学", "刘君侠",
                "正常生", "陕西省", "2026"
            )
        )
        val marks = ProfileDetailText.marks(p, "202600000000")
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.BASIC, "姓名", "王晗宁")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.BASIC, "学号", "202600000000")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.BASIC, "身份证号", "411282200803060277")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.BASIC, "出生日期", "2008-03-06")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.BASIC, "性别", "男")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.BASIC, "民族", "汉族")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.SCHOOL, "学院", "材料科学与工程学院")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.SCHOOL, "专业", "材料科学与工程(0107010)")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.SCHOOL, "班级", "材料2606")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.SCHOOL, "培养层次", "本科")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.CONTACT, "电话", "18639861389")))
        assertTrue(marks.contains(ProfileDetailText.Mark(ProfileDetailText.Cat.OTHER, "人名", "刘君侠")))
        // 认不出的一个标签都不贴（贴错比不贴更糟）
        assertFalse(marks.any { it.value == "居民身份证" })
        assertFalse(marks.any { it.value == "正常生" })
        assertFalse(marks.any { it.value == "陕西省" })
        assertFalse(marks.any { it.value == "2026" })
    }

    @Test
    fun `散段里认出来的项补进它该在的组 认不出的原样留在其他`() {
        val p = page(paragraphs = listOf("男", "汉族", "居民身份证"))
        val g = ProfileDetailText.profileGroups(p, "")
        val basic = g.first { it.cat == ProfileDetailText.Cat.BASIC }
        assertEquals(listOf("性别" to "男", "民族" to "汉族"), basic.rows)
        val other = g.first { it.cat == ProfileDetailText.Cat.OTHER }
        assertTrue(other.rows.isEmpty())
        assertEquals(listOf("居民身份证"), other.texts)
    }

    @Test
    fun `行里已经有的栏目 散段那条不再挂同一个标签但值不丢`() {
        val p = page(
            rows = listOf(listOf("学院", "信息科学与工程学院")),
            paragraphs = listOf("材料科学与工程学院")
        )
        val g = ProfileDetailText.profileGroups(p, "")
        val school = g.first { it.cat == ProfileDetailText.Cat.SCHOOL }
        assertEquals(listOf("学院" to "信息科学与工程学院"), school.rows)
        val other = g.first { it.cat == ProfileDetailText.Cat.OTHER }
        assertEquals(listOf("材料科学与工程学院"), other.texts)
    }

    @Test
    fun `没认出栏目名的段一条都不丢`() {
        val p = page(paragraphs = listOf("202600000000", "王晗宁", "居民身份证", "陕西省"))
        val g = ProfileDetailText.profileGroups(p, "202600000000")
        val other = g.first { it.cat == ProfileDetailText.Cat.OTHER }
        assertEquals(listOf("居民身份证", "陕西省"), other.texts)
    }

    @Test
    fun `三种没内容的原因分开说`() {
        val notLogged = ProfileDetailText.emptyReason(false, page())
        val emptyPage = ProfileDetailText.emptyReason(true, null)
        val noField = ProfileDetailText.emptyReason(true, page())
        assertTrue(notLogged.contains("还没有登录"))
        assertTrue(emptyPage.contains("HTML"))
        assertTrue(noField.contains("一条字段都没读出来"))
        assertTrue(notLogged != emptyPage && emptyPage != noField && notLogged != noField)
    }

    @Test
    fun `一项都没认出来时不写那句标注`() {
        assertEquals("", ProfileDetailText.marksNote(page()))
        assertTrue(
            ProfileDetailText.marksNote(page(paragraphs = listOf("汉族"))).contains("没写栏目名")
        )
    }

    @Test
    fun `页首来源这一行说清是哪一页`() {
        assertTrue(ProfileDetailText.sourceLine(page()).contains("个人信息"))
        assertTrue(ProfileDetailText.sourceLine(page()).contains("不上传"))
    }

    // ------------------------------------------- 2026-12 真账号那两行（打印表头 + 别人的姓名）

    /**
     * 真账号 2026-12 抓下来的那一页：表格里第一行是教务那张打印表的表头 `姓名 | 拼音`，
     * 真正的姓名在散段里写着 `姓名：王晗宁`。表头那一对必须被丢掉 —— 留着它，
     * 「姓名」这个键就先被「拼音」占了（同一标签只留第一次）。
     */
    @Test
    fun `打印表头那一行不许顶掉真正的姓名`() {
        val p = page(
            rows = listOf(listOf("姓名", "拼音"), listOf("学院", "材料科学与工程学院")),
            paragraphs = listOf(
                "学号：202600000000",
                "姓名：王晗宁",
                "姓名拼音：Wang Hanning",
                "英文姓名：Wang Hanning",
                "性别：男"
            )
        )
        assertEquals("王晗宁", ProfileDetailText.names(p, "202600000000").chinese)
        assertEquals("Wang Hanning", ProfileDetailText.names(p, "202600000000").english)
        assertFalse(ProfileDetailText.fields(p).any { it.first == "姓名" && it.second == "拼音" })
        assertEquals("王晗宁", ProfileDetailText.pick(ProfileDetailText.fields(p), "姓名"))
    }

    /**
     * 真账号上还写着「高中班主任姓名：刘君侠」「监护人1姓名：何凤霞」—— 标签里都含「姓名」。
     * 名字前面带着「班主任 / 监护人 / 家长」这类词的，写的是**别人**，一个字都不能认成学生的。
     */
    @Test
    fun `班主任与监护人的姓名不当成学生的姓名`() {
        val p = page(
            rows = listOf(listOf("姓名", "拼音")),
            paragraphs = listOf(
                "学号：202600000000",
                "性别：男",
                "高中班主任姓名：刘君侠",
                "毕业中学：西安市第七十五中学",
                "监护人1姓名：何凤霞",
                "监护人2姓名：何勇波"
            )
        )
        assertEquals("", ProfileDetailText.names(p, "202600000000").chinese)
    }

    /** 页面只有「姓名：W」这种同段写法（老版式那种单独一段的「姓名」标签一个都没有）时也认得出 */
    @Test
    fun `同段的姓名写法也认得出`() {
        val p = page(paragraphs = listOf("姓名：王晗宁", "姓名拼音：Wang Hanning"))
        val ns = ProfileDetailText.namesByParagraphs(p, "202600000000")
        assertEquals("王晗宁", ns.chinese)
        assertEquals("Wang Hanning", ns.english)
    }

    /** 同段的写法里，带着别人名字的标签一样不算 */
    @Test
    fun `同段写法里班主任那一条也不算`() {
        val p = page(paragraphs = listOf("高中班主任姓名：刘君侠", "监护人1姓名：何凤霞"))
        assertEquals("", ProfileDetailText.namesByParagraphs(p, "202600000000").chinese)
    }

    // --------------------------------------------- 学年下拉框那一行（真账号上占四行）

    @Test
    fun `学年下拉框那一长串收成一句话`() {
        val v = "2026-2027 2025-2026 2024-2025 2023-2024 2022-2023 2021-2022"
        assertEquals(6, ProfileDetailText.yearOptions(v))
        assertEquals("教务这一栏是个下拉框，6 个学年可选", ProfileDetailText.displayValue(v))
    }

    @Test
    fun `不超过两段的学年写法照原样显示`() {
        assertEquals("2026-2027", ProfileDetailText.displayValue("2026-2027"))
        assertEquals(1, ProfileDetailText.yearOptions("2026-2027"))
        assertEquals("2026-2027 2025-2026", ProfileDetailText.displayValue("2026-2027 2025-2026"))
        // 别的值一个字都不改
        assertEquals("王晗宁", ProfileDetailText.displayValue("王晗宁"))
        assertEquals("", ProfileDetailText.displayValue(""))
        // 只认「四个数字-四个数字」，学号那种一连串数字不算
        assertEquals(0, ProfileDetailText.yearOptions("202600000000"))
    }
}
