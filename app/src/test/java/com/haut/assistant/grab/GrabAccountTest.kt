package com.haut.assistant.grab

import com.haut.assistant.data.db.GRAB_TASK_ACCOUNT_BACKFILL_SQL
import com.haut.assistant.data.db.GRAB_TASK_ACCOUNT_INDEX_SQL
import com.haut.assistant.data.db.GRAB_TASK_ACCOUNT_SQL
import com.haut.assistant.data.db.GrabTaskAccountEntity
import com.haut.assistant.data.repo.GrabStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「多账号抢同一门课」的单测。
 *
 * 这一组盯的是**单账号时代看不出来、多账号下天天发生**的几件事：
 *  - 两个账号的文案分不清是谁（通知、日志、任务行）；
 *  - 同一个账号在一个 tick 里被打了两次（同一个会话串行，白打一次还可能被风控）；
 *  - 关掉的账号还在被抢；
 *  - 老库升级上来一条关联行都没有 ⇒ 任务「还在、就是不动了」。
 *
 * 判据全在 [GrabDecision] 这一层（零 Android 依赖），所以这些都能在 JVM 上跑；
 * Compose 那一层（`ui/GrabScreen.kt` / `ui/GrabTasksScreen.kt`）只负责画，
 * 判断一行都不写在那里 —— 那里没法单测。
 */
class GrabAccountTest {

    // ── 账号叫什么：学号优先，四样都没有才退到 id ──────────────────────────────

    @Test
    fun `有学号就用学号，昵称再花哨也不看`() {
        assertEquals("2024001", GrabDecision.accountLabel("2024001", "张三", "小张", 7L))
    }

    @Test
    fun `没有学号才用姓名`() {
        assertEquals("张三", GrabDecision.accountLabel("", "张三", "小张", 7L))
    }

    @Test
    fun `只有昵称时用昵称`() {
        assertEquals("小张", GrabDecision.accountLabel("  ", " ", "小张", 7L))
    }

    @Test
    fun `什么都没有时退到账号 id`() {
        assertEquals("账号 7", GrabDecision.accountLabel("", "", "", 7L))
    }

    // ── 文案带账号：通知、日志、任务行共用这一条 ──────────────────────────────

    @Test
    fun `一句话前面缀上账号`() {
        assertEquals(
            "账号「2024001」：第 3 次没成功",
            GrabDecision.withAccount("2024001", "第 3 次没成功")
        )
    }

    @Test
    fun `已经带前缀的不再叠一层`() {
        val once = GrabDecision.withAccount("2024001", "正在抢")
        assertEquals(once, GrabDecision.withAccount("2024001", once))
        assertEquals(once, GrabDecision.withAccount("另一个账号", once))
    }

    @Test
    fun `账号读不出来时原样返回，不写假的账号名`() {
        assertEquals("正在抢", GrabDecision.withAccount("   ", "正在抢"))
    }

    @Test
    fun `正文是空的时时候只回账号`() {
        assertEquals("账号「2024001」", GrabDecision.withAccount("2024001", "  "))
    }

    @Test
    fun `通知标题带上账号`() {
        assertEquals("抢到了：高数（账号「2024001」）", GrabDecision.accountTitle("抢到了：高数", "2024001"))
    }

    @Test
    fun `账号为空的通知标题不带括号`() {
        assertEquals("抢到了：高数", GrabDecision.accountTitle("抢到了：高数", ""))
    }

    @Test
    fun `剥账号前缀只认开头那一段`() {
        assertEquals("【排队中】等第 1 门", GrabDecision.withoutAccount("账号「甲」：【排队中】等第 1 门"))
        assertEquals("正文里有「」也留着", GrabDecision.withoutAccount("正文里有「」也留着"))
        assertEquals("没有冒号也要剥掉", GrabDecision.withoutAccount("账号「甲」没有冒号也要剥掉"))
    }

    @Test
    fun `只有半边引号时不吃掉正文`() {
        assertEquals("账号「甲：正在抢", GrabDecision.withoutAccount("账号「甲：正在抢"))
    }

    @Test
    fun `带账号前缀的排队消息仍然认得出排队中`() {
        assertTrue(
            GrabDecision.isQueuedWaiting(
                GrabStatus.PAUSED,
                "账号「甲」：【排队中】排在第 2 门，等前面那门有结果"
            )
        )
    }

    @Test
    fun `用户自己按的暂停不算排队`() {
        assertFalse(GrabDecision.isQueuedWaiting(GrabStatus.PAUSED, "账号「甲」：等 3 秒再试"))
        assertFalse(
            GrabDecision.isQueuedWaiting(
                GrabStatus.RUNNING,
                "账号「甲」：【排队中】排在第 2 门"
            )
        )
    }

    // ── 建任务时的勾选列表 ─────────────────────────────────────────────────

    @Test
    fun `勾选列表那一行知道谁是当前账号、谁没存密码`() {
        val c = GrabDecision.accountChoice(3L, "2024003", "", "", currentAccountId = 3L, canAutoLogin = false)
        assertEquals("2024003", c.label)
        assertTrue(c.current)
        assertFalse(c.canAutoLogin)
        assertEquals(
            "当前账号；这台手机没存它的密码，后台抢课时它会先要你去登录一次",
            GrabDecision.accountChoiceHint(c)
        )
    }

    @Test
    fun `不是当前账号也没存密码时只说不存密码`() {
        val c = GrabDecision.accountChoice(4L, "2024004", "", "", currentAccountId = 3L, canAutoLogin = false)
        assertFalse(c.current)
        assertEquals("这台手机没存它的密码，后台抢课时它会先要你去登录一次", GrabDecision.accountChoiceHint(c))
    }

    @Test
    fun `没什么可说的时不乱补一句正常`() {
        val c = GrabDecision.accountChoice(4L, "2024004", "", "", currentAccountId = 3L, canAutoLogin = true)
        assertEquals("", GrabDecision.accountChoiceHint(c))
    }

    @Test
    fun `勾了当前账号时当前账号排第一`() {
        assertEquals(listOf(3L, 2L, 5L), GrabDecision.orderAccounts(listOf(5L, 2L, 3L), 3L))
    }

    @Test
    fun `没勾当前账号时按 id 升序，顺序每次都一样`() {
        assertEquals(listOf(2L, 5L), GrabDecision.orderAccounts(setOf(5L, 2L), 3L))
    }

    @Test
    fun `非法 id 被过滤、重复的被去掉`() {
        assertEquals(listOf(1L, 2L), GrabDecision.orderAccounts(listOf(0L, -1L, 2L, 2L, 1L), 9L))
    }

    @Test
    fun `一个账号的说法`() {
        val one = listOf(GrabDecision.AccountChoice(1L, "甲"))
        assertEquals(
            "就用这一个账号抢：账号「甲」。每个账号各自抢、各自记次数；谁抢到了都会单独记在「抢课任务」里。",
            GrabDecision.accountSelectionText(one)
        )
    }

    @Test
    fun `多个账号逐字列出，一个都不许省`() {
        val many = listOf(
            GrabDecision.AccountChoice(1L, "甲"),
            GrabDecision.AccountChoice(2L, "乙"),
            GrabDecision.AccountChoice(3L, "丙")
        )
        val text = GrabDecision.accountSelectionText(many)
        assertTrue(text.startsWith("用这 3 个账号抢同一门课："))
        assertTrue(text.contains("账号「甲」"))
        assertTrue(text.contains("账号「乙」"))
        assertTrue(text.contains("账号「丙」"))
        // 「一个抢到别的也停」是这里最容易被误解的一件事，文案必须说清各抢各的。
        assertTrue(text.contains("各自抢"))
    }

    @Test
    fun `一个都没勾时没有交代可说`() {
        assertEquals("", GrabDecision.accountSelectionText(emptyList()))
    }

    @Test
    fun `一个都没勾时说明为什么不能建任务`() {
        val text = GrabDecision.noAccountChosenText()
        assertTrue(text.contains("一个账号都没勾"))
        assertTrue(text.contains("至少要选一个"))
    }

    // ── 一个 tick 到底打哪几行 ─────────────────────────────────────────────

    private fun view(
        taskId: Long,
        accountId: Long,
        enabled: Boolean = true,
        status: String = GrabStatus.PENDING,
        nextAt: Long = 0L
    ) = GrabDecision.AccountTaskView(
        taskId = taskId,
        accountId = accountId,
        account = "账号$accountId",
        enabled = enabled,
        status = status,
        nextAt = nextAt
    )

    @Test
    fun `关掉的账号一个都不打`() {
        val plan = GrabDecision.tickPlan(listOf(view(1L, 1L, enabled = false)), 1000L)
        assertTrue(plan.isEmpty())
    }

    @Test
    fun `还没到点的账号不打`() {
        val plan = GrabDecision.tickPlan(listOf(view(1L, 1L, nextAt = 5000L)), 1000L)
        assertTrue(plan.isEmpty())
        assertEquals(1, GrabDecision.tickPlan(listOf(view(1L, 1L, nextAt = 5000L)), 5000L).size)
    }

    @Test
    fun `已经结束的账号不再打`() {
        for (s in listOf(GrabStatus.SUCCESS, GrabStatus.FAILED, GrabStatus.CANCELLED)) {
            assertTrue(GrabDecision.tickPlan(listOf(view(1L, 1L, status = s)), 1000L).isEmpty())
        }
    }

    @Test
    fun `暂停的账号不打`() {
        assertTrue(GrabDecision.tickPlan(listOf(view(1L, 1L, status = GrabStatus.PAUSED)), 1000L).isEmpty())
    }

    @Test
    fun `同一个账号一个 tick 里只打一次`() {
        // 同一个账号挂了两门课：一份会话，不能在这一轮里对着教务打两枪。
        val plan = GrabDecision.tickPlan(
            listOf(view(1L, 1L), view(2L, 1L), view(3L, 1L)),
            1000L
        )
        assertEquals(1, plan.size)
        assertEquals(1L, plan[0].taskId)
    }

    @Test
    fun `不同账号在同一个 tick 里各自打各的`() {
        val plan = GrabDecision.tickPlan(
            listOf(view(1L, 1L), view(1L, 2L), view(2L, 3L)),
            1000L
        )
        assertEquals(3, plan.size)
        assertEquals(listOf(1L, 2L, 3L), plan.map { it.accountId })
    }

    @Test
    fun `被同一账号挡下的那一行等下一个 tick`() {
        val first = GrabDecision.tickPlan(listOf(view(1L, 1L), view(2L, 1L)), 1000L)
        assertEquals(listOf(1L), first.map { it.taskId })
        // 下一个 tick 里第一行已经到点并且刚打完（nextAt 被推后），第二行才轮到。
        val second = GrabDecision.tickPlan(
            listOf(view(1L, 1L, nextAt = 9000L), view(2L, 1L)),
            1000L
        )
        assertEquals(listOf(2L), second.map { it.taskId })
    }

    @Test
    fun `先到点的先打，同一时刻按任务与账号排`() {
        val plan = GrabDecision.tickPlan(
            listOf(
                view(9L, 2L, nextAt = 100L),
                view(3L, 1L, nextAt = 100L),
                view(5L, 3L, nextAt = 50L)
            ),
            1000L
        )
        assertEquals(listOf(5L, 3L, 9L), plan.map { it.taskId })
    }

    // ── 每个账号那一行 ─────────────────────────────────────────────────────

    @Test
    fun `关掉的账号行说的是已关掉，而不是照抄上一次的状态`() {
        val v = view(1L, 1L, enabled = false, status = GrabStatus.RUNNING).copy(account = "甲")
        val text = GrabDecision.rowLineText(v)
        assertTrue(text.startsWith("账号「甲」："))
        assertTrue(text.contains("已关掉"))
        assertFalse(text.contains("正在抢"))
    }

    @Test
    fun `正常那一行带状态与次数`() {
        val v = view(1L, 1L, status = GrabStatus.RUNNING)
            .copy(account = "2024001", attempts = 3, maxAttempts = 100, lastMessage = "人数已满")
        assertEquals(
            "账号「2024001」：抢课中 · 已试 3 次 / 上限 100 次 · 人数已满",
            GrabDecision.rowLineText(v)
        )
    }

    @Test
    fun `不限次数的账号行如实写不限次数`() {
        val v = view(1L, 1L).copy(account = "甲", attempts = 3, maxAttempts = 0)
        assertTrue(GrabDecision.rowLineText(v).contains("已试 3 次（不限次数）"))
    }

    @Test
    fun `还没有消息的账号行不画空尾巴`() {
        // 上限是 0 表示不限次数，所以这一行如实写「不限次数」。
        val v = view(1L, 1L).copy(account = "甲")
        assertEquals("账号「甲」：等待中 · 已试 0 次（不限次数）", GrabDecision.rowLineText(v))
    }

    @Test
    fun `上限写正数时这一行带上限`() {
        val v = view(1L, 1L).copy(account = "甲", maxAttempts = 100, lastMessage = "   ")
        assertEquals("账号「甲」：等待中 · 已试 0 次 / 上限 100 次", GrabDecision.rowLineText(v))
    }

    @Test
    fun `排队中的账号行写排队中`() {
        val v = view(1L, 1L, status = GrabStatus.PAUSED)
            .copy(account = "甲", lastMessage = GrabDecision.QUEUE_WAIT_MARK + "排在第 2 门")
        assertTrue(GrabDecision.rowLineText(v).startsWith("账号「甲」：排队中 ·"))
    }

    @Test
    fun `账号全关掉时告诉用户怎么恢复`() {
        val text = GrabDecision.allAccountsOffText()
        assertTrue(text.contains("都被关掉了"))
        assertTrue(text.contains("开关") || text.contains("放回来"))
    }

    // ── 任务级的汇总（写回 grab_task.status / lastMessage） ────────────────

    @Test
    fun `账号全关掉时任务汇总成暂停`() {
        assertEquals(
            GrabStatus.PAUSED,
            GrabDecision.rollupStatus(listOf(view(1L, 1L, enabled = false, status = GrabStatus.RUNNING)))
        )
    }

    @Test
    fun `没有任何账号时也回暂停，不许猜成成功`() {
        assertEquals(GrabStatus.PAUSED, GrabDecision.rollupStatus(emptyList()))
    }

    @Test
    fun `有人还在跑任务就是正在跑`() {
        assertEquals(
            GrabStatus.RUNNING,
            GrabDecision.rollupStatus(
                listOf(view(1L, 1L, status = GrabStatus.SUCCESS), view(1L, 2L, status = GrabStatus.RUNNING))
            )
        )
    }

    @Test
    fun `有人还在等就别说已经结束`() {
        assertEquals(
            GrabStatus.PENDING,
            GrabDecision.rollupStatus(
                listOf(view(1L, 1L, status = GrabStatus.FAILED), view(1L, 2L, status = GrabStatus.PENDING))
            )
        )
    }

    @Test
    fun `只要有一个账号抢到，这门课就算到手`() {
        assertEquals(
            GrabStatus.SUCCESS,
            GrabDecision.rollupStatus(
                listOf(view(1L, 1L, status = GrabStatus.SUCCESS), view(1L, 2L, status = GrabStatus.FAILED))
            )
        )
    }

    @Test
    fun `认不出的状态按还在跑处理，不许说成结束了`() {
        assertEquals(GrabStatus.PENDING, GrabDecision.rollupStatus(listOf(view(1L, 1L, status = "SOMETHING"))))
    }

    @Test
    fun `汇总消息优先取正在跑那个账号的话，并且带上账号`() {
        val text = GrabDecision.rollupMessage(
            listOf(
                view(1L, 1L, status = GrabStatus.PENDING).copy(account = "甲", lastMessage = "等 3 秒再试"),
                view(1L, 2L, status = GrabStatus.RUNNING).copy(account = "乙", lastMessage = "人数已满")
            )
        )
        assertEquals("账号「乙」：人数已满", text)
    }

    @Test
    fun `关掉的账号的话不参与汇总`() {
        val text = GrabDecision.rollupMessage(
            listOf(
                view(1L, 1L, enabled = false).copy(account = "甲", lastMessage = "我先说的"),
                view(1L, 2L, status = GrabStatus.PENDING).copy(account = "乙", lastMessage = "我说的")
            )
        )
        assertEquals("账号「乙」：我说的", text)
    }

    @Test
    fun `一个账号都没消息时汇总消息是空的`() {
        assertEquals("", GrabDecision.rollupMessage(listOf(view(1L, 1L).copy(account = "甲"))))
    }

    // ── 引擎的日志与通知文案 ───────────────────────────────────────────────

    @Test
    fun `写给关联行的那版自动接抢文案不带账号前缀`() {
        val raw = GrabDecision.autoNextRawText("高数", "线代")
        assertFalse(raw.startsWith(GrabDecision.ACCOUNT_MARK))
        assertTrue(raw.contains("高数"))
        assertTrue(raw.contains("线代"))
    }

    @Test
    fun `日志里的自动接抢文案带账号`() {
        assertTrue(
            GrabDecision.accountNextText("甲", "高数", "线代").startsWith("账号「甲」：")
        )
    }

    @Test
    fun `日志里取消后面几门也带账号`() {
        val text = GrabDecision.accountCancelText("甲", "高数", 2)
        assertTrue(text.startsWith("账号「甲」："))
        assertTrue(text.contains("2"))
    }

    @Test
    fun `建完任务那句把参与的账号逐字列出来`() {
        val text = GrabDecision.multiAccountNoticeText(listOf("甲", "乙"))
        assertTrue(text.contains("账号「甲」"))
        assertTrue(text.contains("账号「乙」"))
        assertTrue(text.contains("关掉"))
    }

    @Test
    fun `没有账号时那句是空的，不编一个账号出来`() {
        assertEquals("", GrabDecision.multiAccountNoticeText(emptyList()))
        assertEquals("", GrabDecision.multiAccountNoticeText(listOf("  ")))
    }

    @Test
    fun `多账号的进度要把账号数也报出来`() {
        assertEquals("正在抢课：2 个任务、3 个账号在跑", GrabDecision.progressText(2, 3))
        assertEquals("正在抢课：1 个任务、3 个账号在跑", GrabDecision.progressText(0, 3))
        assertEquals("没有在跑的任务", GrabDecision.progressText(0, 0))
    }

    // ── 建表 SQL 与实体逐列对齐（exportSchema = false，只能这么钉） ──────────

    /** 建表语句里主键之前那一段的列名，按出现顺序。第一个是表名，所以丢掉。 */
    private fun columnsOf(sql: String): List<String> =
        Regex("`([A-Za-z_]+)`")
            .findAll(sql.substringBefore("PRIMARY KEY"))
            .map { it.groupValues[1] }
            .toList()
            .drop(1)

    @Test
    fun `建表 SQL 的列与实体逐列对齐`() {
        assertEquals(
            listOf("taskId", "accountId", "enabled", "status", "attempts", "lastMessage", "nextAt"),
            columnsOf(GRAB_TASK_ACCOUNT_SQL)
        )
        // 实体上确实是这几个字段（改字段名忘了改 SQL，这一条就红）。
        val row = GrabTaskAccountEntity(
            taskId = 1L,
            accountId = 2L,
            enabled = false,
            status = GrabStatus.PAUSED,
            attempts = 3,
            lastMessage = "等下一次",
            nextAt = 9L
        )
        assertEquals(1L, row.taskId)
        assertEquals(2L, row.accountId)
        assertFalse(row.enabled)
        assertEquals(GrabStatus.PAUSED, row.status)
        assertEquals(3, row.attempts)
        assertEquals("等下一次", row.lastMessage)
        assertEquals(9L, row.nextAt)
    }

    @Test
    fun `建表 SQL 一字不差`() {
        assertEquals(
            "CREATE TABLE IF NOT EXISTS `grab_task_account` (" +
                "`taskId` INTEGER NOT NULL, " +
                "`accountId` INTEGER NOT NULL, " +
                "`enabled` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`attempts` INTEGER NOT NULL, " +
                "`lastMessage` TEXT NOT NULL, " +
                "`nextAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`taskId`, `accountId`))",
            GRAB_TASK_ACCOUNT_SQL
        )
        // 主键顺序也是 Room 会比对的：taskId 在前。
        assertTrue(GRAB_TASK_ACCOUNT_SQL.endsWith("PRIMARY KEY(`taskId`, `accountId`))"))
    }

    @Test
    fun `索引名必须是 Room 自己会生成的那一个`() {
        assertEquals(
            "CREATE INDEX IF NOT EXISTS `index_grab_task_account_accountId` " +
                "ON `grab_task_account` (`accountId`)",
            GRAB_TASK_ACCOUNT_INDEX_SQL
        )
    }

    @Test
    fun `回填把每个老任务都变成一条启用着的关联行`() {
        assertEquals(
            "INSERT OR IGNORE INTO `grab_task_account` " +
                "(`taskId`, `accountId`, `enabled`, `status`, `attempts`, `lastMessage`, `nextAt`) " +
                "SELECT `id`, `accountId`, 1, `status`, `attempts`, `lastMessage`, 0 FROM `grab_task`",
            GRAB_TASK_ACCOUNT_BACKFILL_SQL
        )
        // 回填的列顺序要与建表一致，否则进度会串列（老库升级后「试了 3 次」变成别的东西）。
        val insertCols = GRAB_TASK_ACCOUNT_BACKFILL_SQL.substringAfter("(").substringBefore(")")
        assertEquals(
            listOf("taskId", "accountId", "enabled", "status", "attempts", "lastMessage", "nextAt"),
            Regex("`([A-Za-z]+)`").findAll(insertCols).map { it.groupValues[1] }.toList()
        )
    }

    @Test
    fun `回填一条都不许漏，也不许只给部分任务回填`() {
        // 老库升上来任务一条都不能少：没有 WHERE 才是「每个老任务一条」。
        assertFalse(GRAB_TASK_ACCOUNT_BACKFILL_SQL.uppercase().contains("WHERE"))
        // 回填出来的关联行必须是开着的，否则升级之后用户什么也没动、抢课却停了。
        assertTrue(GRAB_TASK_ACCOUNT_BACKFILL_SQL.contains("1, `status`"))
        // INSERT OR IGNORE：万一迁移被重复执行，也不该把进度覆盖回去。
        assertTrue(GRAB_TASK_ACCOUNT_BACKFILL_SQL.startsWith("INSERT OR IGNORE"))
    }
}
