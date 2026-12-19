package com.haut.assistant.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.repo.Mappers
import com.haut.assistant.lib.BookingArchive

/**
 * 非敏感偏好。**一个 key 只有一处定义**，全部以 `KEY_` 开头的常量写在本文件里；
 * 界面与后台服务都不许自己拼字符串 key（拼错的后果是「设置没保存」这种最难查的问题）。
 *
 * ## 这里绝对不放什么
 *   - **密码 / 任何凭据** → 走 [com.haut.assistant.data.crypto.CredentialVault]（要加密）。
 *   - **Cookie** → 走 [SessionRepo]（另一个 prefs 文件；退出登录要能按账号单独清）。
 * 这条线要守住：一旦有明文密码落进 `gongda_prefs`，「加密存储」这层就白做了。
 *
 * ## 两种「份」
 *   - 全局一份：时间规则、主题、抢课默认参数、公告与启动标记。
 *   - **按账号一份**（key 里带 accountId）：学期的起止与当前学期。换账号必须看到各自的，
 *     否则 A 同学设的第一周周一会被 B 同学的课表拿去用。
 *
 * ## 读写失败的约定
 * 读不出/认不出的值一律回落到**安全默认值**（不抛异常、不猜）：
 * 时间规则回 [TimeEngine.TimeRule] 的默认构造，布尔回 false，数字回 -1 或 0。
 * 写操作全部用 `apply()`（异步落盘）：这些偏好没有「必须立即落盘」的语义，
 * 而 `commit()` 在主线程上是磁盘 IO，卡的就是滚动课表的帧率。
 */
object Prefs {

    /** 非敏感偏好的文件名 */
    private const val FILE = "gongda_prefs"

    // ---------------------------------------------------------------- key 常量

    private const val KEY_CUR_ACCOUNT = "cur_account_id"

    private const val KEY_TIME_RULE = "time_rule_json"

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"

    /** 按时间自动：19:00–07:00 深色，其余浅色（2026-11-30）。 */
    const val THEME_AUTO = "auto"

    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_FONT_SCALE = "font_scale"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"

/** 六种主色调的 key。与 `ui/theme/Theme.kt` 的 `ACCENTS` 一一对应。 */
val ACCENT_KEYS = listOf("blue", "green", "purple", "orange", "red", "teal")

private const val KEY_ACCENT = "accent_color"
private const val KEY_AMOLED = "amoled_black"

    /**
     * 悬浮导航栏（2026-12-10 用户要求，参考明途助手）。
     *
     * 开着时底部那条主栏**不摆**，改成浮在内容上方的一颗胶囊 —— 把最下面那条
     * 44dp 还给内容。关着（默认）与以前完全一样。
     */
    private const val KEY_FLOAT_NAV = "float_nav"

    /** 按账号分份的学期设置，完整 key 是 `sem_<accountId>` */
    private const val KEY_SEMESTER_PREFIX = "sem_"
    /** 当前学期的学年/学期（全局记一份「当前」，各账号的起止日仍按账号分份） */
    private const val KEY_CUR_XNM = "cur_xnm"
    /** 教务写着的学期最后一天（校历页解出来的），学时统计用；按账号分份。 */
    private const val KEY_TERM_END = "term_end_"
    /** 教务写着的学期第一天（校历原文，不换算成周一）；按账号分份。 */
    private const val KEY_TERM_START = "term_start_"
    private const val KEY_CUR_XQM = "cur_xqm"

    /** 课表显示第几周（0 表示「自动按今天算」） */
    private const val KEY_CURRENT_WEEK = "current_week"
    /** 「开学第一周周一」，yyyy-MM-dd；空串表示还没设 */
    private const val KEY_FIRST_MONDAY = "first_monday"

    /** 「抢场地」页允不允许真提交（见 [venueRealGrab]） */
    private const val KEY_VENUE_REAL = "venue_real_grab"

    private const val KEY_GRAB_INTERVAL = "grab_interval_ms"
    private const val KEY_GRAB_MAX_ATTEMPTS = "grab_max_attempts"

    private const val KEY_ANNOUNCEMENT_SEEN = "announcement_seen"
    private const val KEY_FIRST_LAUNCH_DONE = "first_launch_done"

    /**
     * 「请勿外传」这条提示看过了没有（见 [com.haut.assistant.ui.NoticeText]）。
     * **默认 false**：装完第一次启动就要弹一次；看过之后写 true，之后不再打扰。
     */
    private const val KEY_PRIVACY_NOTICE_SEEN = "privacy_notice_seen"

    /**
     * 课表上要不要把校历事件画出来（按天的事件标在列头上、精确到时间段的画进格子）。
     *
     * **默认 true**：不标出来用户就不知道那几天有考试/放假（这是校历存在的意义）；
     * 关掉留一条路，是给「格子本来就挤」的人用的 —— 关掉只影响画不画，不影响数据。
     */
    private const val KEY_SHOW_CALENDAR_EVENTS = "show_calendar_events"

    /**
     * 「第一次使用时要申请的权限」那一页看过没有（见 [com.haut.assistant.ui.PermissionPlan]）。
     * **默认 false**；看过（或点过其中任何一项）之后写 true，之后从「设置」里还能再进。
     */
    private const val KEY_PERMISSION_INTRO_SEEN = "permission_intro_seen"

    /**
     * 新版首次引导（2026-12-10，用户要求「重新设计首次使用引导」）。
     *
     * 三屏：能干什么 / 要哪些权限 / 登录一次就够。看完（或跳过）就记成 true。
     * 与老的 [KEY_PERMISSION_INTRO_SEEN] 是**两个独立标记**：老用户升级时这一屏不弹
     * （老标记已是 true 就不该再被拽一遍），新装用户两屏都弹、顺序固定在 Shell 里。
     */
    private const val KEY_ONBOARD_V2_SEEN = "onboard_v2_seen"

    /**
     * 「考试安排」自动检查：**已经通知过**的那些考试，逐行存一行指纹（按账号分份：
     * `exam_seen_<accountId>`）。
     *
     * 为什么存指纹而不是存整页：教务那页表格每次拉回来的字段顺序、空白、行数都可能变，
     * 但「哪几条考试」是稳定的 —— 拿每行拼出来的一句话当身份，
     * 才有资格说「这一条是新出现的」。指纹怎么算见 [com.haut.assistant.exam.ExamPlan]。
     */
    private const val KEY_EXAM_SEEN_PREFIX = "exam_seen_"
    private const val KEY_EXAM_REMINDED_PREFIX = "exam_reminded_"
    private const val KEY_EXAM_TEXTS_PREFIX = "exam_texts_"
    private const val KEY_UTILITY_ALERT_YUAN = "utility_alert_yuan"
    private const val KEY_UTILITY_WARNED = "utility_warned"

    /** 「考试安排」上次自动检查的时刻（按账号分份：`exam_checked_<accountId>`） */
    private const val KEY_EXAM_CHECKED_PREFIX = "exam_checked_"

    /**
     * 「考试安排」要不要每天自动检查、有新安排就通知（全局，**默认 true**）。
     *
     * 默认开的理由：用户要的就是「有新的会告诉我」；关掉之后不检查也不通知，
     * 已经记下的指纹留着（再打开时不会把老考试当成新的报一遍）。
     */
    private const val KEY_EXAM_NOTIFY = "exam_notify"

    /**
     * **成绩变化提醒**（2026-12-14）：上次看到的那份成绩指纹（按账号分份）。
     *
     * 与 [KEY_EXAM_SEEN_PREFIX] 同一个思路，但比对的是**课程代码 + 学年学期 + 分数 + 绩点**，
     * 判据收在 [com.haut.assistant.data.repo.GradeFresh] 一处。
     * 空串不代表「没有成绩」：0 条成绩时指纹串本身就是空串，
     * 「查没查过」一律看 [KEY_GRADE_CHECKED_PREFIX]（0 = 从没查过）。
     */
    private const val KEY_GRADE_SEEN_PREFIX = "grade_seen_"

    /** 上次检查成绩的时刻（按账号分份：`grade_checked_<accountId>`）。 */
    private const val KEY_GRADE_CHECKED_PREFIX = "grade_checked_"

    /**
     * 要不要每天自动看一次成绩、有新成绩就通知（全局，**默认 true**）。
     *
     * 默认开的理由与考试提醒一致：这件事的全部价值就在「不用自己天天去翻」。
     * 关掉之后不检查也不通知，已记下的指纹留着（再打开不会把老成绩当新的报一遍）。
     */
    private const val KEY_GRADE_NOTIFY = "grade_notify"

    /**
     * 起床闹钟「上次选的时间」（小时 / 分钟，全局，不分账号）。
     *
     * 为什么存下来：快捷入口那一格每次进来都从头选一遍时间就不叫快捷了；存的
     * **只是**这两颗数字，闹钟本身交给系统时钟 App（见 `ui/ProfileScreen` 的
     * `launchWakeAlarm`）—— 我们既没有闹钟服务也没有任何定时权限。
     */
    private const val KEY_WAKE_HOUR = "wake_alarm_hour"
    private const val KEY_WAKE_MINUTE = "wake_alarm_minute"

    /**
     * 每个账号的教务 `route` 参数（按账号分份：`route_<accountId>`）。
     *
     * 为什么必须单独存一份：`route` 是正方负载均衡用来粘住会话的查询参数，
     * 登录时由教务下发、之后**每个业务请求都要原样带上**（见 [com.haut.assistant.net.ZfHttp.withRoute]）。
     * 它原本只活在 `SessionStore.Session` 的内存字段里 —— 进程一重启就没了，
     * 而 Cookie 是从盘上恢复的，于是「Cookie 还在、route 丢了」，
     * 后台抢课与小组件（它们都在新进程里跑）请求会掉到别的节点上，
     * 表现是**偶发的「没登录」**，用户完全无法理解为什么刚登录过又要登录。
     */
    private const val KEY_ROUTE_PREFIX = "route_"

    /** 抢课默认参数的出厂值，与 [com.haut.assistant.data.db.GrabTaskEntity] 的默认值一致 */
    const val DEFAULT_GRAB_INTERVAL_MS = 3000L
    const val DEFAULT_GRAB_MAX_ATTEMPTS = 100

    /** 轮询间隔下限：1 秒。再快不是「更努力」，是**更容易被教务封 IP**。 */
    const val MIN_GRAB_INTERVAL_MS = 1000L

    /** 认不出的时间规则回落到这个（与 TimeEngine.TimeRule 的默认构造一致） */
    val DEFAULT_TIME_RULE: TimeEngine.TimeRule = TimeEngine.TimeRule()

    // ---------------------------------------------------------------- 基础读写

    private fun pref(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * 给「基础设施模块」用的原始偏好（2026-12-08）。
     *
     * 快递平台的上次单号、上次用的平台这类**非敏感**小状态，放在 `express` 包里自己读写；
     * 与其在那里复制一份文件名（复制就会漂），不如把同一个实例交出去。凭据仍然一律走
     * `CredentialVault`，这里只允许出现「上次用的平台」这种字符串。
     */
    fun raw(ctx: Context): SharedPreferences = pref(ctx)

    // ---------------------------------------------------------------- 当前账号

    /** 没有当前账号时回 -1（**不是 0**：0 是 Room 里还没插入的行才会用的 id，用它当哨兵会撞上） */
    fun curAccountId(ctx: Context): Long = pref(ctx).getLong(KEY_CUR_ACCOUNT, -1L)

    fun setCurAccountId(ctx: Context, id: Long) {
        pref(ctx).edit().putLong(KEY_CUR_ACCOUNT, id).apply()
    }

    /** 退出登录 / 账号被删时清掉「当前账号」 */
    fun clearCurAccount(ctx: Context) {
        pref(ctx).edit().remove(KEY_CUR_ACCOUNT).apply()
    }

    // ---------------------------------------------------------------- 时间规则

    /**
     * 整张课表的时间规则。
     *
     * 编码方式是 `Mappers.mapToJson` 那一套 JSON（把 [TimeEngine.TimeRule] 摊平成字符串字段，
     * `fixedSlots` 的键转成字符串写进去）。之所以不引入 kotlinx.serialization：
     * 工程里已经有这一套 JSON 工具、并且它已经过单测；再引一个序列化库纯属加依赖。
     *
     * 认不出的内容（坏 JSON、缺字段）会回落到默认规则：**宁可让课表按默认时间显示，
     * 也不要因为一条坏偏好让整页打不开**。注意 [TimeEngine.TimeRule.sane] 为 false 时
     * 仍然返回它自己（用户可能正把它填成错的值然后想改回来），由界面去提示。
     */
    fun loadTimeRule(ctx: Context): TimeEngine.TimeRule {
        val raw = pref(ctx).getString(KEY_TIME_RULE, null)
        if (raw.isNullOrBlank()) return DEFAULT_TIME_RULE
        return try {
            val m = Mappers.jsonToMap(raw)
            if (m.isEmpty()) return DEFAULT_TIME_RULE
            val def = DEFAULT_TIME_RULE
            TimeEngine.TimeRule(
                baseMorning = m["baseMorning"] ?: def.baseMorning,
                baseAfternoon = m["baseAfternoon"] ?: def.baseAfternoon,
                baseEvening = m["baseEvening"] ?: def.baseEvening,
                durationMinutes = m["durationMinutes"]?.toIntOrNull() ?: def.durationMinutes,
                breakInCourse = m["breakInCourse"]?.toIntOrNull() ?: def.breakInCourse,
                breakBetweenCourses = m["breakBetweenCourses"]?.toIntOrNull()
                    ?: def.breakBetweenCourses,
                eveningTailGap = m["eveningTailGap"]?.toIntOrNull() ?: def.eveningTailGap,
                fixedSlots = parseFixedSlots(m["fixedSlots"])
            )
        } catch (e: Exception) {
            DEFAULT_TIME_RULE
        }
    }

    fun saveTimeRule(ctx: Context, rule: TimeEngine.TimeRule) {
        val m = linkedMapOf(
            "baseMorning" to rule.baseMorning,
            "baseAfternoon" to rule.baseAfternoon,
            "baseEvening" to rule.baseEvening,
            "durationMinutes" to rule.durationMinutes.toString(),
            "breakInCourse" to rule.breakInCourse.toString(),
            "breakBetweenCourses" to rule.breakBetweenCourses.toString(),
            "eveningTailGap" to rule.eveningTailGap.toString(),
            // 内层再套一层 JSON：键是节次号，外层 map 的值必须是字符串
            "fixedSlots" to Mappers.mapToJson(
                rule.fixedSlots.entries.associate { it.key.toString() to it.value }
            )
        )
        pref(ctx).edit().putString(KEY_TIME_RULE, Mappers.mapToJson(m)).apply()
    }

    /**
     * 与 [loadTimeRule] 完全同一件事，只是名字短一点。
     * 保留两个名字是因为任务/界面两边都在用，**实现只有一份**（这里直接转发）。
     */
    fun timeRule(ctx: Context): TimeEngine.TimeRule = loadTimeRule(ctx)

    /** 与 [saveTimeRule] 同一件事的短名字。实现只有一份。 */
    fun setTimeRule(ctx: Context, rule: TimeEngine.TimeRule) = saveTimeRule(ctx, rule)

    /**
     * `fixedSlots` 是「节次号 -> HH:mm」。节次号认不出的整条丢掉（**不猜成第 1 节**，
     * 那会把用户设的「第 3 节 9:50」画到早八上）；时间字符串原样保留，
     * 由 [TimeEngine.toMinutes] 在使用时判定 —— 它认不出会回 null 并跳过这条规则。
     */
    private fun parseFixedSlots(raw: String?): Map<Int, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val m = Mappers.jsonToMap(raw)
        if (m.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Int, String>()
        for ((k, v) in m) {
            val period = k.trim().toIntOrNull() ?: continue
            if (period < 1) continue
            if (v.isBlank()) continue
            out[period] = v
        }
        return out
    }

    // ---------------------------------------------------------------- 主题

    /** 只回三个常量之一；认不出的值（旧版本写过别的）回落到跟随系统 */
    fun themeMode(ctx: Context): String {
        val v = pref(ctx).getString(KEY_THEME_MODE, THEME_SYSTEM) ?: THEME_SYSTEM
        return if (v == THEME_LIGHT || v == THEME_DARK || v == THEME_AUTO) v else THEME_SYSTEM
    }

    fun setThemeMode(ctx: Context, mode: String) {
        val v = if (mode == THEME_LIGHT || mode == THEME_DARK || mode == THEME_AUTO) mode else THEME_SYSTEM
        pref(ctx).edit().putString(KEY_THEME_MODE, v).apply()
    }

    /**
     * 动态取色（Material You）。默认 **false**：minSdk 26 的机器上大部分没有这套取色，
     * 默认打开会让「同一个 App 在两台手机上长得完全不一样」，先让用户自己选。
     */
    // ── 群聊弹窗：首次启动弹一次
    fun groupInviteShown(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_GROUP_INVITE, false)

    fun setGroupInviteShown(ctx: Context, shown: Boolean) {
        pref(ctx).edit().putBoolean(KEY_GROUP_INVITE, shown).apply()
    }

    private const val KEY_GROUP_INVITE = "group_invite_shown"

    /**
 * 主色调。六种预设，对应 `ui/theme/Theme.kt` 的 `ACCENTS`。
 *
 * 存的是**名字**（`blue`/`green`…）不是颜色值 —— 以后调整某个预设的色值，
 * 用户的选择不会失效。认不出的值一律回 `blue`。
 */
fun accentColor(ctx: Context): String {
    val v = pref(ctx).getString(KEY_ACCENT, "blue") ?: "blue"
    return if (v in ACCENT_KEYS) v else "blue"
}

fun setAccentColor(ctx: Context, key: String) {
    val v = if (key in ACCENT_KEYS) key else "blue"
    pref(ctx).edit().putString(KEY_ACCENT, v).apply()
}

/**
 * AMOLED 纯黑。开着的时候深色主题的页面底用 `#000000`。
 *
 * **只在深色下生效** —— 浅色主题配纯黑底是白底黑字的反面，没人要那个。
 */
fun amoledBlack(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_AMOLED, false)

fun setAmoledBlack(ctx: Context, on: Boolean) {
    pref(ctx).edit().putBoolean(KEY_AMOLED, on).apply()
}

fun floatNav(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_FLOAT_NAV, true)

fun setFloatNav(ctx: Context, on: Boolean) {
    pref(ctx).edit().putBoolean(KEY_FLOAT_NAV, on).apply()
}

fun dynamicColor(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_DYNAMIC_COLOR, false)

    fun setDynamicColor(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_DYNAMIC_COLOR, on).apply()
    }

    // ---------------------------------------------------------------- 学期设置（按账号分份）

    private fun semesterKeyOf(accountId: Long): String = KEY_SEMESTER_PREFIX + accountId

    /**
     * 清掉某个账号**专属**的偏好（新增，给删账号用）。
     *
     * 只删按账号分份的那几个 key（`sem_<accountId>` 与 `route_<accountId>`），
     * **全局的那几个一个都不动**：主题、时间规则、当前账号号、抢课默认参数
     * 是「这台手机」的属性，不是「这个账号」的。把时间规则跟着账号删掉的话，
     * 用户删掉一个不用的账号，会发现自己辛苦调过的上课时间全被重置了。
     *
     * `route_<accountId>` 必须跟着删：它是教务负载均衡的粘性标记，只在有会话
     * 时才有意义，账号都删了还留着只会让后人误用（详见 [setRoute]）。
     */
    fun clearAccount(ctx: Context, accountId: Long) {
        pref(ctx).edit()
            .remove(semesterKeyOf(accountId))
            .remove(routeKeyOf(accountId))
            .remove(examSeenKeyOf(accountId))
            .remove(KEY_EXAM_CHECKED_PREFIX + accountId)
            .remove(KEY_GRADE_SEEN_PREFIX + accountId)
            .remove(KEY_GRADE_CHECKED_PREFIX + accountId)
            .apply()
    }

    /**
     * 某个账号的学期起始设置。读不出来回 [Semester] 的空构造
     * （调用方用 [Semester.xnm] 是否为空来判断「这个账号还没设置过」）。
     */
    fun semester(ctx: Context, accountId: Long): Semester {
        val raw = pref(ctx).getString(semesterKeyOf(accountId), null)
        if (raw.isNullOrBlank()) return Semester("", "")
        return try {
            val m = Mappers.jsonToMap(raw)
            if (m.isEmpty()) return Semester("", "")
            Semester(
                xnm = m["xnm"] ?: "",
                xqm = m["xqm"] ?: "",
                startDate = m["startDate"] ?: ""
            )
        } catch (e: Exception) {
            Semester("", "")
        }
    }

    /**
     * 保存某个账号的学期起始设置。
     *
     * `startDate` 一起存进同一个 key：它是「这一学期」的属性（教务处换了学期、
     * 第一周周一就跟着换），跟 xnm/xqm 拆成两个 key 迟早会出现
     * 「学年换了但周次还按上学期算」的错位。
     */
    /**
     * 教务写着的**学期最后一天**（校历页从「20xx-20xx学年N学期(起至止)」里解出来的）。
     *
     * 单独存一个 key，不塞进 [Semester]：那个数据类被课表、成绩、导出多处用着，
     * 加字段会牵连一圈序列化；而「学期结束日」目前只有学时统计要看。
     * 没拉到过校历就是空串 —— 调用方据此退回「开学日 + 20 周」的估算，并说明这是估算。
     */
    fun termEndOf(ctx: Context, accountId: Long): String =
        pref(ctx).getString(KEY_TERM_END + accountId, "") ?: ""

    fun setTermEnd(ctx: Context, accountId: Long, end: String) {
        pref(ctx).edit().putString(KEY_TERM_END + accountId, end.trim()).apply()
    }

    /**
     * 教务写着的**学期第一天**（校历那句区间里的起日，原样保存，不换算成周一）。
     * 学期进度条按它起算；没有时调用方依次退回课表第一周周一、学期设置里的起始日。
     */
    fun termStartOf(ctx: Context, accountId: Long): String =
        pref(ctx).getString(KEY_TERM_START + accountId, "") ?: ""

    fun setTermStart(ctx: Context, accountId: Long, start: String) {
        pref(ctx).edit().putString(KEY_TERM_START + accountId, start.trim()).apply()
    }

    /** 学期进度条起点：校历原文开学日 → 第一周周一（含校历换算/用户手填）→ 学期设置。 */
    fun termClockStartOf(ctx: Context, accountId: Long): String =
        com.haut.assistant.xueshi.XsTerm.clockStart(
            termStartOf(ctx, accountId), firstMonday(ctx), semester(ctx, accountId).startDate
        )

    fun saveSemester(ctx: Context, accountId: Long, semester: Semester) {
        val m = linkedMapOf(
            "xnm" to semester.xnm,
            "xqm" to semester.xqm,
            "startDate" to semester.startDate
        )
        pref(ctx).edit().putString(semesterKeyOf(accountId), Mappers.mapToJson(m)).apply()
    }

    /**
     * 「当前学期」的学年与学期号。**故意只存 xnm/xqm 这两个全局值**，
     * 各账号的第一周周一仍按账号读 [semester]：换账号时学期号可以沿用，
     * 但开学日期必须各算各的。
     *
     * 从没设置过时回 [Semester] 的空构造（`xnm`/`xqm` 都是空串），
     * 由调用方决定要不要用 [Semester.guess] 去猜一个初始选中项 ——
     * **猜这一步不放在偏好层**，因为「读偏好」不该有副作用式的推断，
     * 而且猜出来的值一旦被当成已设置，用户就再也分不清「这是默认的还是我设的」。
     */
    fun curSemester(ctx: Context): Semester = Semester(
        xnm = pref(ctx).getString(KEY_CUR_XNM, "") ?: "",
        xqm = pref(ctx).getString(KEY_CUR_XQM, "") ?: ""
    )

    fun setCurSemester(ctx: Context, semester: Semester) {
        pref(ctx).edit()
            .putString(KEY_CUR_XNM, semester.xnm)
            .putString(KEY_CUR_XQM, semester.xqm)
            .apply()
    }

    // ---------------------------------------------------------------- 课表周次

    /**
     * 课表「显示第几周」。0 表示自动（按第一周周一与今天算，见 [currentWeek]）。
     */
    fun currentWeek(ctx: Context): Int = pref(ctx).getInt(KEY_CURRENT_WEEK, 0)

    fun setCurrentWeek(ctx: Context, week: Int) {
        pref(ctx).edit().putInt(KEY_CURRENT_WEEK, if (week < 0) 0 else week).apply()
    }

    /**
     * 本机课表是用哪一版周次解析器存下来的。
     *
     * 为什么要记这个：2026-10-22 修掉了混合周次（「9周,12周,15-17周(单)」）的解析错误 ——
     * 旧解析器把那一串存成「15,17」，周二晚上那门大学英语（一）的第 9 周、第 12 周整段丢失，
     * 用户看到的症状就是「第九周晚上应该有课，软件里没有」。
     * Room 里存的是**解析之后**的周次串，没有原始 `zcd` 可供就地重算，
     * 所以只能重新从教务拉一次课表覆盖。这个版本号就是「该不该自动重拉」的判据。
     */
    private const val KEY_WEEK_PARSER_VERSION = "week_parser_version"

    /**
     * 当前周次解析器的版本号。改了解析口径就把这里 +1，旧数据会被自动重拉一次。
     *
     * 版本历史：
     *  · 1（隐含，未记录）—— 旧实现，混合周次会丢周
     *  · 2 —— 2026-10-22 按逗号分段解析，单双标记只在所在段生效
     */
    const val WEEK_PARSER_VERSION = 2

    fun weekParserVersion(ctx: Context): Int = pref(ctx).getInt(KEY_WEEK_PARSER_VERSION, 0)

    fun setWeekParserVersion(ctx: Context, version: Int) {
        pref(ctx).edit().putInt(KEY_WEEK_PARSER_VERSION, version).apply()
    }

    /**
     * 查水电时用的学号（完美校园按学号查，和教务账号是两个体系）。
     *
     * 单独存一份的理由：水电走的是完美校园，**不需要教务登录态**，
     * 所以没登录教务的人也该能查；而学号本身是可以公开的那部分信息（不是密码）。
     * 第一次用时由页面自动带出当前登录账号的学号，之后记住用户改过的那个。
     */

    /**
     * **作业提醒**（2026-11-30）：开关（默认开）、今天提醒过哪天、课程未交数缓存。
     *
     * 缓存是 `课程名|未交数;…`，给课表页与课程详情「对上号」用 ——
     * 那两页不该为了显示一个数字就去联网。
     */
    fun homeworkNotify(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_HOMEWORK_NOTIFY, true)

    fun setHomeworkNotify(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_HOMEWORK_NOTIFY, on).apply()
    }

    fun homeworkNotifiedDay(ctx: Context): String =
        pref(ctx).getString(KEY_HOMEWORK_NOTIFIED_DAY, "") ?: ""

    fun setHomeworkNotifiedDay(ctx: Context, day: String) {
        pref(ctx).edit().putString(KEY_HOMEWORK_NOTIFIED_DAY, day).apply()
    }

    fun homeworkCache(ctx: Context): String =
        pref(ctx).getString(KEY_HOMEWORK_CACHE, "") ?: ""

    fun setHomeworkCache(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_HOMEWORK_CACHE, text).apply()
    }

    /** **常用电话**（2026-11-30）：`key=number;…`，校内号码由用户自己填。 */
    fun phoneBook(ctx: Context): String =
        pref(ctx).getString(KEY_PHONE_BOOK, "") ?: ""

    fun setPhoneBook(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_PHONE_BOOK, text).apply()
    }

    /** **宿舍用电采样**（2026-11-30）：`dayMs,kwh;…`。 */
    fun powerSamples(ctx: Context): String =
        pref(ctx).getString(KEY_POWER_SAMPLES, "") ?: ""

    fun setPowerSamples(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_POWER_SAMPLES, text).apply()
    }

    // ── AI 智能体设置（2026-11-30）────────────────────────────────────────

    /** 模式：`normal` / `pro`。 */
    fun agentMode(ctx: Context): String = pref(ctx).getString(KEY_AGENT_MODE, "normal") ?: "normal"

    fun setAgentMode(ctx: Context, v: String) {
        pref(ctx).edit().putString(KEY_AGENT_MODE, v).apply()
    }

    /** 执行档：`noroot` / `a11y` / `root`。 */
    fun agentTier(ctx: Context): String = pref(ctx).getString(KEY_AGENT_TIER, "noroot") ?: "noroot"

    fun setAgentTier(ctx: Context, v: String) {
        pref(ctx).edit().putString(KEY_AGENT_TIER, v).apply()
    }

    /** 授权策略：`ask` / `trust` / `deny`。 */
    fun agentPermission(ctx: Context): String = pref(ctx).getString(KEY_AGENT_PERM, "ask") ?: "ask"

    fun setAgentPermission(ctx: Context, v: String) {
        pref(ctx).edit().putString(KEY_AGENT_PERM, v).apply()
    }

    /** 工作区（SAF 目录 uri + 显示名）。 */
    fun agentWorkspaceUri(ctx: Context): String = pref(ctx).getString(KEY_AGENT_WS_URI, "") ?: ""

    fun agentWorkspaceName(ctx: Context): String = pref(ctx).getString(KEY_AGENT_WS_NAME, "") ?: ""

    fun setAgentWorkspace(ctx: Context, uri: String, name: String) {
        pref(ctx).edit().putString(KEY_AGENT_WS_URI, uri).putString(KEY_AGENT_WS_NAME, name).apply()
    }

    fun agentDeepThink(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_AGENT_DEEP, false)

    fun setAgentDeepThink(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_AGENT_DEEP, v).apply()
    }

    fun agentWebSearch(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_AGENT_WEB, false)

    fun setAgentWebSearch(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_AGENT_WEB, v).apply()
    }

    /**
     * **把联网搜索默认关掉（一次性迁移）**（2026-12-03 用户要求）。
     *
     * 默认值本来就是 false；但老版本里有人打开过、也有版本把它带成 true，
     * 升级上来会继续联网。这里只强制改**一次**（`web_off_migrated` 记住），
     * 之后用户自己在输入框上点开「智能搜索」仍然有效。
     */
    fun migrateWebSearchDefaultOff(ctx: Context) {
        val p = pref(ctx)
        if (p.getBoolean("web_off_migrated", false)) return
        p.edit().putBoolean(KEY_AGENT_WEB, false).putBoolean("web_off_migrated", true).apply()
    }

    fun agentSpeakAnswer(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_AGENT_SPEAK, false)

    fun setAgentSpeakAnswer(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_AGENT_SPEAK, v).apply()
    }

    /**
     * **允许 AI 执行 sh 脚本**（2026-11-30）：默认关。
     *
     * 关着时 `shell.run` 根本不在白名单里；打开后命令仍受白名单与目录限制。
     */
    /** 工大 AI 的 Console 票（粘贴/网页登录拿到的；重启不用重登）。 */
    fun aiConsoleToken(ctx: Context): String = pref(ctx).getString("ai_console_token", "") ?: ""

    fun setAiConsoleToken(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_console_token", v).apply()
    }

    /** 工大 AI 的 app_code（登录时从 /console/api/apps 动态取到就存，之后每个请求都带）。 */
    fun aiAppCode(ctx: Context): String = pref(ctx).getString("ai_app_code", "") ?: ""

    fun setAiAppCode(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_app_code", v).apply()
    }

    /**
     * **工大 AI 走哪条通道**：
     * `always`（**默认**，2026-12-03 用户要求「工大 AI 默认走 WebVPN」）/ `auto` / `off`。
     *
     * 为什么默认改成 always：校外用直连时，学校网关时不时回 403 / 空页，
     * 表现是「登录成功但发不出去」；走 WebVPN 慢一点，但一直是通的。
     * 老用户存过的 `auto` / `off` 照旧读出来，不强行改他们的选择。
     */
    fun aiVpnMode(ctx: Context): String = pref(ctx).getString("ai_vpn_mode", "always") ?: "always"

    fun setAiVpnMode(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_vpn_mode", v).apply()
    }

    // ── 定时任务（2026-12-01）──

    fun scheduleTasks(ctx: Context): String = pref(ctx).getString("schedule_tasks", "") ?: ""

    fun setScheduleTasks(ctx: Context, v: String) {
        pref(ctx).edit().putString("schedule_tasks", v).apply()
    }

    // ── 事件触发规则（2026-12-01：有通知 / 电量低 / 充电 / 亮屏…）──

    /** 操作审计日志（2026-12-01）：一行一条，只留最近 200 条。 */
    fun auditLog(ctx: Context): String = pref(ctx).getString("audit_log", "") ?: ""

    fun setAuditLog(ctx: Context, v: String) {
        pref(ctx).edit().putString("audit_log", v).apply()
    }

    /** 会话的置顶/归档态度（2026-12-01）。 */
    fun chatMeta(ctx: Context): String = pref(ctx).getString("chat_meta", "") ?: ""

    fun setChatMeta(ctx: Context, v: String) {
        pref(ctx).edit().putString("chat_meta", v).apply()
    }

    /** 学期第一周的周一（`yyyy-MM-dd`，课表导出 ics 用）。 */
    fun termStartDate(ctx: Context): String = pref(ctx).getString("term_start_date", "") ?: ""

    fun setTermStartDate(ctx: Context, v: String) {
        pref(ctx).edit().putString("term_start_date", v).apply()
    }

    fun eventRules(ctx: Context): String = pref(ctx).getString("event_rules", "") ?: ""

    fun setEventRules(ctx: Context, v: String) {
        pref(ctx).edit().putString("event_rules", v).apply()
    }

    // ── 校历（2026-12-01：第几周的唯一权威）──

    /** 开学第一天（`yyyy-MM-dd`）；空串 = 没设过。 */
    fun schoolStartDate(ctx: Context): String = pref(ctx).getString("school_start_date", "") ?: ""

    fun setSchoolStartDate(ctx: Context, v: String) {
        pref(ctx).edit().putString("school_start_date", v).apply()
    }

    /** 一学期多少周（默认 20，学校常改就改这里）。 */
    fun schoolWeeks(ctx: Context): Int =
        pref(ctx).getInt("school_weeks", 20).takeIf { it in 8..30 } ?: 20

    fun setSchoolWeeks(ctx: Context, v: Int) {
        pref(ctx).edit().putInt("school_weeks", v).apply()
    }

    // ── AI 的记忆（2026-12-01：memory.set / memory.get，键值对存本机）──

    /** 记一条 AI 偏好（key 前缀统一加 `mem_`，不跟别的偏好撞）。 */
    fun memorySet(ctx: Context, key: String, value: String) {
        pref(ctx).edit().putString("mem_" + key.trim(), value).apply()
    }

    fun memoryGet(ctx: Context, key: String): String =
        pref(ctx).getString("mem_" + key.trim(), "") ?: ""

    /**
     * **清空 AI 记忆**（2026-12-02 用户要求「增加清除上下文记忆」）。
     *
     * 只删 `mem_` 前缀的键 —— 别的偏好（票、工作区、开关）一个都不动。
     *
     * @return 删掉了几条
     */
    fun memoryClear(ctx: Context): Int {
        val keys = pref(ctx).all.keys.filter { it.startsWith("mem_") }
        if (keys.isEmpty()) return 0
        val e = pref(ctx).edit()
        for (k in keys) e.remove(k)
        e.apply()
        return keys.size
    }

    /** 全部记忆（只回 `mem_` 开头的那些）。 */
    fun memoryAll(ctx: Context): Map<String, String> =
        pref(ctx).all.entries
            .filter { it.key.startsWith("mem_") && it.value is String }
            .associate { it.key.removePrefix("mem_") to (it.value as String) }
            .toSortedMap()

    /** 上课提醒的规则文本（给人看的那句）。 */
    fun remindPlan(ctx: Context): String = pref(ctx).getString("remind_plan", "") ?: ""

    /**
     * **「所有文件访问」开关**（2026-12-01 用户要求：像 MT 管理器一样访问整个 /sdcard/）。
     *
     * 真正的授权在系统设置里（`MANAGE_EXTERNAL_STORAGE`），这里只是"用户愿不愿意给 AI 用"。
     */
    fun allFilesOn(ctx: Context): Boolean = pref(ctx).getBoolean("ai_all_files", false)

    fun setAllFilesOn(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("ai_all_files", v).apply()
    }

    /** 朗读语速（0.6–1.6，默认 1.0）。 */
    fun speechRate(ctx: Context): Float =
        pref(ctx).getFloat("speech_rate", 1.0f).takeIf { it in 0.5f..2.0f } ?: 1.0f

    fun setSpeechRate(ctx: Context, v: Float) {
        pref(ctx).edit().putFloat("speech_rate", v).apply()
    }

    /** 朗读音调（0.7–1.4，默认 1.0）；系统 TTS 的"音色"只能靠调 pitch 近似。 */
    fun speechPitch(ctx: Context): Float =
        pref(ctx).getFloat("speech_pitch", 1.0f).takeIf { it in 0.5f..2.0f } ?: 1.0f

    fun setSpeechPitch(ctx: Context, v: Float) {
        pref(ctx).edit().putFloat("speech_pitch", v).apply()
    }

    /**
     * **长回答折叠的字数阈值**（2026-12-01 做成可调）：400 / 600（默认）/ 1600。
     *
     * 折起来的是显示，不影响「复制」（复制读的是原文）。
     */
    fun aiFoldLimit(ctx: Context): Int =
        pref(ctx).getInt("ai_fold_limit", 600).takeIf { it in 200..5000 } ?: 600

    fun setAiFoldLimit(ctx: Context, v: Int) {
        pref(ctx).edit().putInt("ai_fold_limit", v).apply()
    }

    /** WebVPN 网关那一段 Cookie（登录时 A 步拿到的，改走网关时要用）。 */
    fun aiWebVpnCookie(ctx: Context): String = pref(ctx).getString("ai_webvpn_cookie", "") ?: ""

    fun setAiWebVpnCookie(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_webvpn_cookie", v).apply()
    }

    /** 工大 AI 的 Web 票（聊天时放 authorizationother）。 */
    fun aiWebToken(ctx: Context): String = pref(ctx).getString("ai_web_token", "") ?: ""

    fun setAiWebToken(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_web_token", v).apply()
    }

    fun agentShellOn(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_AGENT_SHELL, false)

    /** **各平台「记住登录」**（2026-11-30）：`remember.xxt=1;remember.lib=0`。 */
    fun platformRemember(ctx: Context): String =
        pref(ctx).getString(KEY_PLATFORM_REMEMBER, "") ?: ""

    fun setPlatformRemember(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_PLATFORM_REMEMBER, text).apply()
    }

    fun setAgentShellOn(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_AGENT_SHELL, v).apply()
    }

    /**
     * **AI 步骤浮窗**（2026-12-01 用户要求：显示当前的步骤/操作/进度/思考）。
     *
     * 默认开：它只在 AI 真干活的时候才画出来，平时一个像素都没有。
     * 但**没有悬浮窗权限时它会自己退场**（不硬画），页内那条轨迹照常显示 ——
     * 所以这里开着不等于一定能看见，设置页要把这句话写出来。
     */
    fun agentHudOn(ctx: Context): Boolean = pref(ctx).getBoolean("agent_hud", true)

    fun setAgentHudOn(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("agent_hud", v).apply()
    }

    /**
     * **允许 AI 追问、给选项**（2026-12-01 用户要求「可开关」）。
     *
     * 开着时 `ask.user` 在工具白名单里：遇到岔口它会弹一张选项卡等你点；
     * 关掉时这个工具**根本不出现**（不是出现后再拦），提示词里也一个字不提。
     */
    fun agentAskUser(ctx: Context): Boolean = pref(ctx).getBoolean("agent_ask_user", true)

    fun setAgentAskUser(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("agent_ask_user", v).apply()
    }

    /** 步骤浮窗离顶部的距离（像素；用户拖动后记住）。 */
    fun hudY(ctx: Context): Int = pref(ctx).getInt("agent_hud_y", 120)

    /** 浮窗横向位置（2026-12-02 F3）：0 = 居中。 */
    fun hudX(ctx: Context): Int = pref(ctx).getInt("agent_hud_x", 0)

    fun setHudX(ctx: Context, x: Int) {
        pref(ctx).edit().putInt("agent_hud_x", x).apply()
    }

    fun setHudY(ctx: Context, y: Int) {
        pref(ctx).edit().putInt("agent_hud_y", y).apply()
    }

    // ── 子代理 / 值守 / 流程编排（2026-12-02）───────────────────────────

    /**
     * **允许 AI 调用子代理**（并行提几条小问题）。
     *
     * 默认开、上限 8：它只在模型**主动**拆活时才用，且每条都要算额度，
     * 所以设置页要能关、也能把上限调小。
     */
    fun agentSubAgentOn(ctx: Context): Boolean = pref(ctx).getBoolean("agent_subagent_on", true)

    fun setAgentSubAgentOn(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("agent_subagent_on", v).apply()
    }

    /** 子代理一次最多几个（1–8；0 当默认 8）。 */
    fun agentSubAgentLimit(ctx: Context): Int = pref(ctx).getInt("agent_subagent_limit", 8)

    fun setAgentSubAgentLimit(ctx: Context, v: Int) {
        pref(ctx).edit().putInt("agent_subagent_limit", v.coerceIn(1, 8)).apply()
    }

    /**
     * **子代理能不能用只读工具**（2026-12-02 用户要求）。
     *
     * 默认开：查课表、读文件、搜文档这类问题交给它去查，主代理不用代跑。
     * 关掉就退回「纯问答」——一个字都不调工具。**点屏幕/改文件永远不给它**（见 `SubAgentPlan.toolAllowed`）。
     */
    fun agentSubAgentToolsOn(ctx: Context): Boolean =
        pref(ctx).getBoolean("agent_subagent_tools", true)

    fun setAgentSubAgentToolsOn(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("agent_subagent_tools", v).apply()
    }

    /** 值守规则（[com.haut.assistant.ai.WatchPlan] 的编码串）。 */
    fun watchRules(ctx: Context): String = pref(ctx).getString("watch_rules", "") ?: ""

    fun setWatchRules(ctx: Context, v: String) {
        pref(ctx).edit().putString("watch_rules", v).apply()
    }

    /** 值守命中日志（只留最近 60 条）。 */
    fun watchLog(ctx: Context): String = pref(ctx).getString("watch_log", "") ?: ""

    fun setWatchLog(ctx: Context, v: String) {
        pref(ctx).edit().putString("watch_log", v).apply()
    }

    /** 跨应用流程（[com.haut.assistant.ai.FlowPlan] 的编码串）。 */
    fun agentFlows(ctx: Context): String = pref(ctx).getString("agent_flows", "") ?: ""

    fun setAgentFlows(ctx: Context, v: String) {
        pref(ctx).edit().putString("agent_flows", v).apply()
    }

    // ── 悬浮球与语音（2026-11-30）────────────────────────────────────────

    /** 悬浮球开关（默认关：这是覆盖层，得用户自己开）。 */
    /** 悬浮球显示范围：仅本软件内（默认）/ 全局（其他应用上也显示）。 */
    /** 首次进入软件时是否已经引导过一次「统一登录」（只弹一次）。 */
    fun unifiedLoginIntroSeen(ctx: Context): Boolean =
        pref(ctx).getBoolean("unified_login_intro", false)

    fun setUnifiedLoginIntroSeen(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("unified_login_intro", v).apply()
    }

    /** 悬浮球每次提问是否单开一个新对话（默认是）。关掉就沿用上一次那条。 */
    fun ballNewConversation(ctx: Context): Boolean =
        pref(ctx).getBoolean("ball_new_conv", true)

    fun setBallNewConversation(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean("ball_new_conv", v).apply()
    }

    fun ballScope(ctx: Context): String = pref(ctx).getString("ball_scope", BALL_SCOPE_INAPP) ?: BALL_SCOPE_INAPP

    fun setBallScope(ctx: Context, v: String) {
        pref(ctx).edit().putString("ball_scope", v).apply()
    }

    fun floatingBallOn(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_BALL_ON, true)

    fun setFloatingBallOn(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_BALL_ON, v).apply()
    }

    /** 悬浮球那一路的朗读开关（与功能页分开设）。 */
    fun speakFloating(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_SPEAK_BALL, false)

    fun setSpeakFloating(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_SPEAK_BALL, v).apply()
    }

    /** 功能页（工大 AI 页）那一路的朗读开关。 */
    fun speakFeature(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_SPEAK_FEATURE, false)

    fun setSpeakFeature(ctx: Context, v: Boolean) {
        pref(ctx).edit().putBoolean(KEY_SPEAK_FEATURE, v).apply()
    }

    /** 悬浮球停在屏幕上的位置（拖动后记住；负值表示还没放过）。 */
    fun ballX(ctx: Context): Int = pref(ctx).getInt(KEY_BALL_X, 24)

    fun ballY(ctx: Context): Int = pref(ctx).getInt(KEY_BALL_Y, 240)

    fun setBallPos(ctx: Context, x: Int, y: Int) {
        pref(ctx).edit().putInt(KEY_BALL_X, x).putInt(KEY_BALL_Y, y).apply()
    }

    /**
     * 悬浮球的输入方式（2026-11-30 用户要求）：
     * `voice` = 语音模式（点一下直接说话，默认）；`type` = 打字模式（弹对话气泡式输入框）。
     */
    fun ballInputMode(ctx: Context): String = pref(ctx).getString(KEY_BALL_MODE, BALL_MODE_VOICE) ?: BALL_MODE_VOICE

    fun setBallInputMode(ctx: Context, v: String) {
        pref(ctx).edit().putString(KEY_BALL_MODE, if (v == BALL_MODE_TYPE) BALL_MODE_TYPE else BALL_MODE_VOICE)
            .apply()
    }

    /** 两种输入方式的键（界面上的选中判断也用它）。 */
    const val BALL_MODE_VOICE = "voice"
    const val BALL_MODE_TYPE = "type"

    /** 学号（悬浮球要用它去换 AI 凭据）。 */
    fun studentNo(ctx: Context): String = pref(ctx).getString(KEY_STUDENT_NO, "") ?: ""

    /** 统一登录页填过的手机号（学习通 / 闪动 / 胖乖都要它）。 */
    fun loginPhone(ctx: Context): String = pref(ctx).getString("login_phone", "") ?: ""

    fun setLoginPhone(ctx: Context, v: String) {
        pref(ctx).edit().putString("login_phone", v).apply()
    }

    /** 学习通密码（明文存，与教务页同一个风险口径；用户可随时清）。 */
    fun loginXxtPassword(ctx: Context): String = pref(ctx).getString("login_xxt_pwd", "") ?: ""

    fun setLoginXxtPassword(ctx: Context, v: String) {
        pref(ctx).edit().putString("login_xxt_pwd", v).apply()
    }

    /** 闪动校园密码。 */
    fun loginSdPassword(ctx: Context): String = pref(ctx).getString("login_sd_pwd", "") ?: ""

    fun setLoginSdPassword(ctx: Context, v: String) {
        pref(ctx).edit().putString("login_sd_pwd", v).apply()
    }

    fun setStudentNo(ctx: Context, v: String) {
        pref(ctx).edit().putString(KEY_STUDENT_NO, v).apply()
    }

    /** 多会话索引（`id\u0001title\u0001atMs` 一行一条）。 */
    fun aiConversations(ctx: Context): String = pref(ctx).getString(KEY_AI_CONVS, "") ?: ""

    fun setAiConversations(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_AI_CONVS, text).apply()
    }

    /** 当前选中的会话 id（空 = 新会话）。 */
    fun aiCurrentConversation(ctx: Context): String =
        pref(ctx).getString(KEY_AI_CUR_CONV, "") ?: ""

    fun setAiCurrentConversation(ctx: Context, id: String) {
        pref(ctx).edit().putString(KEY_AI_CUR_CONV, id).apply()
    }

    /** **AI 对话记录**（2026-11-30）：`会话id\u0001角色\u0001文本` 一行一条，最多 400 条。 */
    fun aiMessages(ctx: Context): String = pref(ctx).getString(KEY_AI_MSGS, "") ?: ""

    fun setAiMessages(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_AI_MSGS, text).apply()
    }

    /** **借着的书**（2026-11-30 还书提醒）：一行一本 `书名\u0001到期日`。 */
    fun libLoans(ctx: Context): String = pref(ctx).getString(KEY_LIB_LOANS, "") ?: ""

    fun setLibLoans(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_LIB_LOANS, text).apply()
    }

    fun libRemindDays(ctx: Context): Int = pref(ctx).getInt(KEY_LIB_REMIND_DAYS, 2).coerceIn(1, 7)

    fun setLibRemindDays(ctx: Context, days: Int) {
        pref(ctx).edit().putInt(KEY_LIB_REMIND_DAYS, days.coerceIn(1, 7)).apply()
    }

    /** 还书提醒上次发的日期（同一天不重复发）。 */
    fun libDueNotifiedDay(ctx: Context): String =
        pref(ctx).getString(KEY_LIB_DUE_NOTIFIED, "") ?: ""

    fun setLibDueNotifiedDay(ctx: Context, day: String) {
        pref(ctx).edit().putString(KEY_LIB_DUE_NOTIFIED, day).apply()
    }

    /** **校园网流量采样**（2026-11-30）：`ts,bytes;ts,bytes`。 */
    fun trafficSamples(ctx: Context): String =
        pref(ctx).getString(KEY_TRAFFIC_SAMPLES, "") ?: ""

    fun setTrafficSamples(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_TRAFFIC_SAMPLES, text).apply()
    }

    private const val KEY_WANXIAO_SID = "wanxiao_sid"
    private const val KEY_WANXIAO_ROOM_VERIFY = "wanxiao_room_verify"
    private const val KEY_WANXIAO_ROOM_NAME = "wanxiao_room_name"
    private const val KEY_WANXIAO_TOKEN = "wanxiao_token"
    private const val KEY_WANXIAO_PHONE = "wanxiao_phone"
    private const val KEY_WANXIAO_OUTID = "wanxiao_outid"
    private const val KEY_WANXIAO_OPENID = "wanxiao_openid"
    private const val KEY_QUZHI_PHONE = "quzhi_phone"
    private const val KEY_TICE_COOKIE = "tice_cookie"
    private const val KEY_EXPRESS100_CUSTOMER = "express100_customer"
    private const val KEY_EXPRESS100_KEY = "express100_key"
    private const val KEY_HOMEWORK_NOTIFY = "homework_notify"
    private const val KEY_HOMEWORK_NOTIFIED_DAY = "homework_notified_day"
    private const val KEY_HOMEWORK_CACHE = "homework_cache"
    private const val KEY_TRAFFIC_SAMPLES = "traffic_samples"
    private const val KEY_PHONE_BOOK = "phone_book"
    private const val KEY_POWER_SAMPLES = "power_samples"
    private const val KEY_AGENT_MODE = "agent_mode"
    private const val KEY_AGENT_TIER = "agent_tier"
    private const val KEY_AGENT_PERM = "agent_perm"
    private const val KEY_AGENT_WS_URI = "agent_ws_uri"
    private const val KEY_AGENT_WS_NAME = "agent_ws_name"
    private const val KEY_AGENT_DEEP = "agent_deep"
    private const val KEY_AGENT_WEB = "agent_web"
    private const val KEY_AGENT_SPEAK = "agent_speak"
    private const val KEY_AGENT_SHELL = "agent_shell"
    private const val KEY_PLATFORM_REMEMBER = "platform_remember"
    /** 只在软件内画（Shell 里的 Compose 浮层）。 */
    const val BALL_SCOPE_INAPP = "inapp"

    /** 全局：由 FloatingBallService 画系统覆盖层，其他应用上也看得见。 */
    const val BALL_SCOPE_GLOBAL = "global"

    private const val KEY_BALL_ON = "ball_on"
    private const val KEY_SPEAK_BALL = "speak_ball"
    private const val KEY_SPEAK_FEATURE = "speak_feature"
    private const val KEY_BALL_X = "ball_x"
    private const val KEY_BALL_Y = "ball_y"
    private const val KEY_BALL_MODE = "ball_mode"
    private const val KEY_STUDENT_NO = "student_no"
    private const val KEY_AI_CONVS = "ai_convs"
    private const val KEY_AI_CUR_CONV = "ai_cur_conv"
    private const val KEY_AI_MSGS = "ai_msgs"
    private const val KEY_LIB_LOANS = "lib_loans"
    private const val KEY_LIB_DUE_NOTIFIED = "lib_due_notified"
    private const val KEY_LIB_REMIND_DAYS = "lib_remind_days"

    fun wanxiaoSid(ctx: Context): String = pref(ctx).getString(KEY_WANXIAO_SID, "") ?: ""

    /**
     * **上次查过的那间宿舍**（2026-11-30，仪表盘一键查询用）。
     *
     * 存 `verify`（接口要的那个房间标识）与给人看的房间名。
     * 仪表盘不该为了查一次电费就先把房间列表拉一遍 —— 那是两次请求，
     * 而且用户往往只关心自己那间。
     */
    fun wanxiaoRoomVerify(ctx: Context): String =
        pref(ctx).getString(KEY_WANXIAO_ROOM_VERIFY, "") ?: ""

    fun wanxiaoRoomName(ctx: Context): String =
        pref(ctx).getString(KEY_WANXIAO_ROOM_NAME, "") ?: ""

    fun setWanxiaoRoom(ctx: Context, verify: String, name: String) {
        pref(ctx).edit()
            .putString(KEY_WANXIAO_ROOM_VERIFY, verify)
            .putString(KEY_WANXIAO_ROOM_NAME, name)
            .apply()
    }

    fun setWanxiaoSid(ctx: Context, sid: String) {
        pref(ctx).edit().putString(KEY_WANXIAO_SID, sid.trim()).apply()
    }

    /** 完美校园登录令牌；只在官方 H5 内缴费时使用，不写日志。 */
    fun wanxiaoToken(ctx: Context): String = pref(ctx).getString(KEY_WANXIAO_TOKEN, "") ?: ""

    fun setWanxiaoToken(ctx: Context, token: String) {
        pref(ctx).edit().putString(KEY_WANXIAO_TOKEN, token.trim()).apply()
    }

    fun clearWanxiaoToken(ctx: Context) {
        pref(ctx).edit().remove(KEY_WANXIAO_TOKEN).apply()
    }

    fun wanxiaoPhone(ctx: Context): String = pref(ctx).getString(KEY_WANXIAO_PHONE, "") ?: ""

    fun setWanxiaoPhone(ctx: Context, phone: String) {
        pref(ctx).edit().putString(KEY_WANXIAO_PHONE, phone.trim()).apply()
    }

    /** 完美校园 H5 下单所需的身份字段（来自登录回包 user；没有就是空串）。 */
    fun wanxiaoOutid(ctx: Context): String = pref(ctx).getString(KEY_WANXIAO_OUTID, "") ?: ""

    fun wanxiaoOpenid(ctx: Context): String = pref(ctx).getString(KEY_WANXIAO_OPENID, "") ?: ""

    fun setWanxiaoIdentity(ctx: Context, outid: String, openid: String) {
        pref(ctx).edit()
            .putString(KEY_WANXIAO_OUTID, outid.trim())
            .putString(KEY_WANXIAO_OPENID, openid.trim())
            .apply()
    }

    fun clearWanxiaoIdentity(ctx: Context) {
        pref(ctx).edit().remove(KEY_WANXIAO_OUTID).remove(KEY_WANXIAO_OPENID).apply()
    }

    /** 快递100 官方签名查询的 customer（授权码）与 key（密钥）。 */
    fun express100Customer(ctx: Context): String = pref(ctx).getString(KEY_EXPRESS100_CUSTOMER, "") ?: ""

    fun express100Key(ctx: Context): String = pref(ctx).getString(KEY_EXPRESS100_KEY, "") ?: ""

    fun setExpress100Key(ctx: Context, customer: String, key: String) {
        pref(ctx).edit()
            .putString(KEY_EXPRESS100_CUSTOMER, customer.trim())
            .putString(KEY_EXPRESS100_KEY, key.trim())
            .apply()
    }

    fun clearExpress100Key(ctx: Context) {
        pref(ctx).edit().remove(KEY_EXPRESS100_CUSTOMER).remove(KEY_EXPRESS100_KEY).apply()
    }

    /** U校园追踪课程的键（courseId 或 courseInstanceId），每行一条。 */
    fun unipusTracked(ctx: Context): List<String> =
        (pref(ctx).getString("unipus_tracked", "") ?: "").lineSequence()
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun setUnipusTracked(ctx: Context, keys: List<String>) {
        val v = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12).joinToString("\n")
        pref(ctx).edit().putString("unipus_tracked", v).apply()
    }

    /** 工大体质监测（体测 H5）的 CookieJar dump；只供只读成绩查询复用。 */
    fun ticeCookie(ctx: Context): String = pref(ctx).getString(KEY_TICE_COOKIE, "") ?: ""

    fun setTiceCookie(ctx: Context, value: String) {
        pref(ctx).edit().putString(KEY_TICE_COOKIE, value).apply()
    }

    fun clearTiceCookie(ctx: Context) {
        pref(ctx).edit().remove(KEY_TICE_COOKIE).apply()
    }

    /** 趣智校园登录手机号（密码在 SecureStore，键为 手机号.quzhi）。 */
    fun quzhiPhone(ctx: Context): String = pref(ctx).getString(KEY_QUZHI_PHONE, "") ?: ""

    fun setQuzhiPhone(ctx: Context, phone: String) {
        pref(ctx).edit().putString(KEY_QUZHI_PHONE, phone.trim()).apply()
    }

    /** 本地模型的上下文窗口（字符，2026-12-02 A1/A2）：只算占用，不算钱。 */
    fun modelMaxChars(ctx: Context): Int =
        pref(ctx).getInt("ai_model_max_chars", com.haut.assistant.ai.ContextPlan.DEFAULT_MAX_CHARS)
            .coerceIn(4000, 2_000_000)

    fun setModelMaxChars(ctx: Context, v: Int) {
        pref(ctx).edit().putInt("ai_model_max_chars", v.coerceIn(4000, 2_000_000)).apply()
    }

    /** 被关掉的工具域（2026-12-02 H6）：`phone,net` 这种逗号串。 */
    fun disabledToolDomains(ctx: Context): Set<String> =
        (pref(ctx).getString("ai_tool_off", "") ?: "")
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun setDisabledToolDomains(ctx: Context, set: Set<String>) {
        pref(ctx).edit().putString("ai_tool_off", set.sorted().joinToString(",")).apply()
    }

    /**
     * **被逐个关掉的工具名**（2026-12-03，技能/工具管理器里的复选框）。
     *
     * 与 [disabledToolDomains] 分开存：域开关是"整组关"，这一份是"一颗一颗关"。
     * 名字里都带点（`file.list`），所以分隔符用换行，不用逗号 —— 免得以后有人
     * 加一个带逗号参数的插件名就悄悄读歪。
     */
    fun disabledTools(ctx: Context): Set<String> =
        (pref(ctx).getString("ai_tool_names_off", "") ?: "")
            .split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun setDisabledTools(ctx: Context, set: Set<String>) {
        pref(ctx).edit().putString("ai_tool_names_off", set.sorted().joinToString("\n")).apply()
    }

    /** 某个会话的额外规则（2026-12-02 A11）：只对这条会话生效。 */
    fun convPrompt(ctx: Context, conv: String): String =
        if (conv.isBlank()) "" else pref(ctx).getString("conv_prompt_" + conv, "") ?: ""

    /**
     * **上一条回答的 message_id**（2026-12-03，照浏览器抓包）。
     *
     * Dify 的 `parent_message_id` 指向上一条回答；带上它服务端才认「这是同一条分支」。
     * 按会话存，空会话 / 新会话就是空串（发 null）。
     */
    fun aiParentMsg(ctx: Context, conv: String): String =
        if (conv.isBlank()) "" else pref(ctx).getString("ai_parent_msg_" + conv, "") ?: ""

    fun setAiParentMsg(ctx: Context, conv: String, id: String) {
        if (conv.isBlank() || id.isBlank()) return
        pref(ctx).edit().putString("ai_parent_msg_" + conv, id).apply()
    }

    /**
     * **提示词注入计数**（2026-12-03）：0 = 这条会话还没注入过能力表；
     * 1 = 刚注入；之后每问一条 +1，到 `PromptSeed.MAX_AGE` 再补注。
     */
    fun promptSeedCount(ctx: Context, conv: String): Int =
        if (conv.isBlank()) 0 else pref(ctx).getInt("ai_seed_" + conv, 0)

    fun setPromptSeedCount(ctx: Context, conv: String, n: Int) {
        if (conv.isBlank()) return
        pref(ctx).edit().putInt("ai_seed_" + conv, n).apply()
    }

    fun bumpPromptSeed(ctx: Context, conv: String) {
        if (conv.isBlank()) return
        setPromptSeedCount(ctx, conv, promptSeedCount(ctx, conv) + 1)
    }

    /**
     * **提示词注入模式**（2026-12-03 用户要求双模式）：
     * - `false`（默认）= A 模式：只在新会话/旧会话首次注入，之后靠上下文；
     * - `true` = B 模式：每条消息都重发一次能力表（稳，但慢、费 token）。
     */
    /**
     * **每条消息都注入提示词**（2026-12-04 用户要求「改成默认每个对话都注入提示词」）。
     *
     * 默认就是 `every`：模型不会一直记得住工具格式，隔轮只发工具返回时它会退化成
     * 「我无法访问你的设备/文件」那种答法（9.17 实测五连）。每轮都把规范带上，
     * 代价是每条请求多 3～4 KB —— 用 [com.haut.assistant.ai.PromptSeed] 的精简版控制。
     *
     * 设置里仍可改回 `once`（只在新会话第一轮注入）；只有显式存过 `once` 才算 once，
     * 键不存在 = every（老用户升级后直接吃到新默认值）。
     */
    fun aiInjectEvery(ctx: Context): Boolean =
        pref(ctx).getString("ai_inject_mode", "every") != "once"

    fun setAiInjectEvery(ctx: Context, every: Boolean) {
        pref(ctx).edit().putString("ai_inject_mode", if (every) "every" else "once").apply()
    }

    /** 上一次真正注入出去的能力表（预览/排查用；只存最近一次）。 */
    fun lastInjectPrompt(ctx: Context): String =
        pref(ctx).getString("ai_last_inject_prompt", "") ?: ""

    fun setLastInjectPrompt(ctx: Context, text: String) {
        pref(ctx).edit().putString("ai_last_inject_prompt", text.take(20000)).apply()
    }

    /**
     * 上一轮实际发出去的四段长度（2026-12-04 用户要求「设置里能看到每轮发了多少字」）。
     * 值形如 `640,0,0,22,1733300000000`，解析在 [com.haut.assistant.ai.PromptSize]。
     */
    fun promptSizes(ctx: Context): String =
        pref(ctx).getString("ai_prompt_sizes", "") ?: ""

    fun setPromptSizes(ctx: Context, text: String) {
        pref(ctx).edit().putString("ai_prompt_sizes", text.take(200)).apply()
    }

    fun setConvPrompt(ctx: Context, conv: String, text: String) {
        if (conv.isBlank()) return
        pref(ctx).edit().putString("conv_prompt_" + conv, text.take(2000)).apply()
    }

    /** 固定到上下文的几句（2026-12-02 A10）：每条会话最多 5 句。 */
    fun pinned(ctx: Context, conv: String): List<String> {
        if (conv.isBlank()) return emptyList()
        val raw = pref(ctx).getString("pin_" + conv, "") ?: ""
        return raw.split("\u0001").map { it.trim() }.filter { it.isNotEmpty() }.take(5)
    }

    fun pinAdd(ctx: Context, conv: String, text: String): List<String> {
        if (conv.isBlank() || text.isBlank()) return emptyList()
        val cur = pinned(ctx, conv).toMutableList()
        if (cur.none { it == text }) cur.add(text.trim().take(400))
        val next = cur.takeLast(5)
        pref(ctx).edit().putString("pin_" + conv, next.joinToString("\u0001")).apply()
        return next
    }

    fun pinClear(ctx: Context, conv: String) {
        if (conv.isBlank()) return
        pref(ctx).edit().remove("pin_" + conv).apply()
    }

    /** 当前目标（2026-12-02 C3）：一行正文 + `[x] 步骤`，空 = 没有目标。 */
    fun goalText(ctx: Context): String = pref(ctx).getString("ai_goal", "") ?: ""

    fun setGoalText(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_goal", v).apply()
    }

    /** 待办清单（C4）：一行一条，`id\u0001done\u0001正文`。 */
    fun todos(ctx: Context): String = pref(ctx).getString("ai_todos", "") ?: ""

    fun setTodos(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_todos", v).apply()
    }

    /** 手电筒上次的状态（系统读不到，只能自己记；2026-12-02）。 */
    fun flashlightOn(ctx: Context): Boolean = pref(ctx).getBoolean("flashlight_on", false)

    fun setFlashlightOn(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("flashlight_on", on).apply()
    }

    /** 快速模式（2026-12-02）：提示词更短、工具结果更少，首字更快。默认开。 */
    fun agentFastMode(ctx: Context): Boolean = pref(ctx).getBoolean("agent_fast", true)

    fun setAgentFastMode(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("agent_fast", on).apply()
    }

    /** MCP 端点（C11）：HTTP JSON-RPC 地址；token 在 CredentialVault。 */
    fun mcpUrl(ctx: Context): String = pref(ctx).getString("mcp_url", "") ?: ""

    fun setMcpUrl(ctx: Context, url: String) {
        pref(ctx).edit().putString("mcp_url", url.trim()).apply()
    }

    /** 用户自写工具插件（JSON 数组串，见 ToolPlugin）。 */
    fun toolPlugins(ctx: Context): String = pref(ctx).getString("ai_tool_plugins", "") ?: ""

    fun setToolPlugins(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_tool_plugins", v).apply()
    }

    /** 允许 AI 自己创建工具（默认关；开了也要用户点确认）。 */
    fun allowAiPlugins(ctx: Context): Boolean = pref(ctx).getBoolean("ai_allow_plugins", false)

    fun setAllowAiPlugins(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("ai_allow_plugins", on).apply()
    }

    /** 极速模式（2026-12-02）：少写推理、少解析计划卡，换首字与整轮更快。 */

    // ── 消息中心 / 自动登录 / AI 润色（2026-12-08）────────────────────────

    /** 进入软件后自动登录一次（闪动 + 学习通已有账号时；默认关）。 */
    fun autoLoginOnce(ctx: Context): Boolean = pref(ctx).getBoolean("auto_login_once", false)

    fun setAutoLoginOnce(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("auto_login_once", on).apply()
    }

    /** 本次启动是否已经自动登录过（防重复）。 */
    fun autoLoginDone(ctx: Context): Boolean = pref(ctx).getBoolean("auto_login_done", false)

    fun setAutoLoginDone(ctx: Context, done: Boolean) {
        pref(ctx).edit().putBoolean("auto_login_done", done).apply()
    }

    /** 全局「AI 润色/算法辅助」开关：关掉后刷跑不平滑、不调 AI 改文案。 */
    /** 校园网掉线提醒（2026-12-08）：默认关，开了才起 [com.haut.assistant.campusnet.ReconnectService]。 */
    fun netAutoReconnect(ctx: Context): Boolean = pref(ctx).getBoolean("net_auto_reconnect", false)

    fun setNetAutoReconnect(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("net_auto_reconnect", on).apply()
    }

    fun aiAssist(ctx: Context): Boolean = pref(ctx).getBoolean("ai_assist", false)

    fun setAiAssist(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("ai_assist", on).apply()
    }

    fun fastThink(ctx: Context): Boolean = pref(ctx).getBoolean("ai_fast_think", false)

    fun setFastThink(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean("ai_fast_think", on).apply()
    }

    /** 提示词预设（E7 轻量）：JSON 数组串 + 当前启用哪条。 */
    fun promptPresets(ctx: Context): String = pref(ctx).getString("ai_prompts", "") ?: ""

    fun setPromptPresets(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_prompts", v).apply()
    }

    fun activePreset(ctx: Context): String = pref(ctx).getString("ai_prompt_active", "") ?: ""

    fun setActivePreset(ctx: Context, name: String) {
        pref(ctx).edit().putString("ai_prompt_active", name).apply()
    }

    /** 技能库（C2）：JSON 数组串。 */
    fun skills(ctx: Context): String = pref(ctx).getString("ai_skills", "") ?: ""

    fun setSkills(ctx: Context, v: String) {
        pref(ctx).edit().putString("ai_skills", v).apply()
    }

    /** 教室 → 经纬度的小表（[com.haut.assistant.ai.RoomGeo] 的编码串，2026-12-02）。 */
    fun roomGeo(ctx: Context): String = pref(ctx).getString("room_geo", "") ?: ""

    fun setRoomGeo(ctx: Context, v: String) {
        pref(ctx).edit().putString("room_geo", v).apply()
    }

    /**
     * 学习通登录用的账号（手机号或学号）。
     *
     * **只记账号，不记密码**：学习通的密码在这一版里只活在登录那一刻的内存里，
     * 不写偏好、不进 Keystore、不进日志 —— 那张会话票据也没落盘（见 `net/api/XxtApi` 的类头）。
     */
    private const val KEY_XXT_UNAME = "xxt_uname"

    fun xxtUname(ctx: Context): String = pref(ctx).getString(KEY_XXT_UNAME, "") ?: ""

    fun setXxtUname(ctx: Context, uname: String) {
        pref(ctx).edit().putString(KEY_XXT_UNAME, uname.trim()).apply()
    }

    /**
     * 闪动校园用的设备指纹（`deviceId`，32 位十六进制）。
     *
     * 空串表示「按本机 android_id 派生」（见 `run/DeviceId.kt`）；
     * 用户把真机上抓到的那一串填进来之后就存这份，**换账号也不清** ——
     * 闪动后台按「账号 + 设备」记账，一个账号一学期最多绑 3 台，
     * 每次换一个 id 等于每次都冒充新手机，试几次这个账号就绑不上了。
     */
    // ── 自动签到 / 自动跑（2026-11-08）──
    private const val KEY_XS_AUTO_SIGN = "xs_auto_sign"
    private const val KEY_XS_SIGN_INTERVAL = "xs_sign_interval_min"
    private const val KEY_RUN_AUTO = "run_auto"
    private const val KEY_RUN_AUTO_TIME = "run_auto_time"
    private const val KEY_RUN_AUTO_JITTER = "run_auto_jitter_min"
    private const val KEY_RUN_AUTO_DISTANCE = "run_auto_distance_m"
    private const val KEY_RUN_AUTO_PACE = "run_auto_pace_sec"


    private const val KEY_CLASS_COUNTDOWN = "class_countdown_on"
    private const val KEY_RUN_GOAL = "run_goal_per_week"
    private const val KEY_XXT_PRIMARY = "xxt_primary_account"
    private const val KEY_XS_LAST_AUTO_SIGN = "xxt_last_auto_sign_at"
    private const val KEY_XS_SIGNED = "xxt_signed_acts"
    private const val KEY_SD_DEVICE_BOOK = "shandong_device_book"
    private const val KEY_SD_DEVICE_ID = "shandong_device_id"

    fun shandongDeviceId(ctx: Context): String =
        pref(ctx).getString(KEY_SD_DEVICE_ID, "") ?: ""

    fun setShandongDeviceId(ctx: Context, id: String) {
        pref(ctx).edit().putString(KEY_SD_DEVICE_ID, id.trim()).apply()
    }

    /**
     * 「账号 → 设备 id」账本（`账号=id;账号=id`）。
     *
     * 2026-10-29 用户要求「每个账号配一台设备」：闪动按账号+设备记账，
     * 同一台设备在多账号间倒腾既容易撞 1532（账号一天设备数上限），也更容易被判脚本。
     * 账本只存**用户手填过**的那几个；没填的由 `DeviceBook.generate` 按账号算固定值。
     */
    fun shandongDeviceBook(ctx: Context): String = pref(ctx).getString(KEY_SD_DEVICE_BOOK, "") ?: ""

    fun setShandongDeviceBook(ctx: Context, book: String) {
        pref(ctx).edit().putString(KEY_SD_DEVICE_BOOK, book.trim()).apply()
    }

    /**
     * 某个账号该用的设备 id：账本里有就用，没有就按账号算一个固定的。
     * 空账号回空串（调用方退回本机默认 id）。
     */
    fun deviceIdForAccount(ctx: Context, account: String): String =
        com.haut.assistant.run.DeviceBook.deviceFor(account, com.haut.assistant.run.DeviceBook.parse(shandongDeviceBook(ctx)))

    /**
     * 闪动校园的登录票据（`token`），只在内存里用 —— 这里存的是**用户从网页版复制过来的**
     * 那一个（App 内不做滑块登录，理由见 `ui/RunScreen.kt` 的类头）。
     * 空串表示没有。
     */
    private const val KEY_SD_TOKEN = "shandong_token"

    fun shandongToken(ctx: Context): String = pref(ctx).getString(KEY_SD_TOKEN, "") ?: ""

    fun setShandongToken(ctx: Context, token: String) {
        pref(ctx).edit().putString(KEY_SD_TOKEN, token.trim()).apply()
    }

    /** 闪动登录用的手机号（只记账号，密码不落盘）。 */
    private const val KEY_SD_MOBILE = "shandong_mobile"

    fun shandongMobile(ctx: Context): String = pref(ctx).getString(KEY_SD_MOBILE, "") ?: ""

    /* ── 闪动 satoken ──
     *
     * 服务端有两个头：`Authorization`（token）和 `satoken`。缺 satoken 时会回
     * 1516「请登录后操作！」—— 看着像没登录，其实是少了第二个凭证。
     * 以前只存了 token，所以"登录成功、下一屏全 1516"，这是 2026-10-26 真机实测到的坑。
     */
    /* ── 学校编码 ──
     * 围栏接口（school/querySchoolFences）**必须带 schoolCode**，空体会回 1001 参数为空。
     * 登录回包里就有，存下来就不必每次再问一遍。
     */
    private const val KEY_SD_SCHOOL = "shandong_school_code"

    fun shandongSchoolCode(ctx: Context): String = pref(ctx).getString(KEY_SD_SCHOOL, "") ?: ""

    fun setShandongSchoolCode(ctx: Context, code: String) {
        pref(ctx).edit().putString(KEY_SD_SCHOOL, code.trim()).apply()
    }

    private const val KEY_SD_SATOKEN = "shandong_satoken"

    fun shandongSatoken(ctx: Context): String = pref(ctx).getString(KEY_SD_SATOKEN, "") ?: ""

    fun setShandongSatoken(ctx: Context, satoken: String) {
        pref(ctx).edit().putString(KEY_SD_SATOKEN, satoken.trim()).apply()
    }


    fun setShandongMobile(ctx: Context, mobile: String) {
        pref(ctx).edit().putString(KEY_SD_MOBILE, mobile.trim()).apply()
    }



    /** 「开学第一周周一」的 yyyy-MM-dd；没设过回空串 */
    fun firstMonday(ctx: Context): String = pref(ctx).getString(KEY_FIRST_MONDAY, "") ?: ""

    fun setFirstMonday(ctx: Context, yyyyMMdd: String) {
        pref(ctx).edit().putString(KEY_FIRST_MONDAY, yyyyMMdd).apply()
    }

    // ---------------------------------------------------------------- 抢课默认参数

    /**
     * 抢课默认轮询间隔（毫秒）。读到 0 或负数（被别的版本写坏）回出厂值 ——
     * 轮询间隔为 0 会把教务打成风控。
     */
    fun grabIntervalMs(ctx: Context): Long {
        val v = pref(ctx).getLong(KEY_GRAB_INTERVAL, DEFAULT_GRAB_INTERVAL_MS)
        return if (v < MIN_GRAB_INTERVAL_MS) DEFAULT_GRAB_INTERVAL_MS else v
    }

    fun setGrabIntervalMs(ctx: Context, ms: Long) {
        val v = if (ms < MIN_GRAB_INTERVAL_MS) DEFAULT_GRAB_INTERVAL_MS else ms
        pref(ctx).edit().putLong(KEY_GRAB_INTERVAL, v).apply()
    }

    fun grabMaxAttempts(ctx: Context): Int {
        val v = pref(ctx).getInt(KEY_GRAB_MAX_ATTEMPTS, DEFAULT_GRAB_MAX_ATTEMPTS)
        return if (v < 1) DEFAULT_GRAB_MAX_ATTEMPTS else v
    }

    fun setGrabMaxAttempts(ctx: Context, n: Int) {
        val v = if (n < 1) DEFAULT_GRAB_MAX_ATTEMPTS else n
        pref(ctx).edit().putInt(KEY_GRAB_MAX_ATTEMPTS, v).apply()
    }

    // ---------------------------------------------------------------- 场地预约

    /**
     * 「抢场地」页的「约」按钮要不要真发提交请求。
     *
     * **默认 false**：这一版只查余量。真提交要用户自己去设置里打开一次 ——
     * 场地是一人一号的实名资源，误点一次就是替别人占了一个位置。
     */
    fun venueRealGrab(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_VENUE_REAL, false)

    fun setVenueRealGrab(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_VENUE_REAL, on).apply()
    }

    // ---------------------------------------------------------------- 公告与启动标记

    /** 公告读过了没有。默认 **false**（没读过），第一次启动时会把公告弹出来。 */
    fun announcementSeen(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_ANNOUNCEMENT_SEEN, false)

    fun setAnnouncementSeen(ctx: Context, seen: Boolean = true) {
        pref(ctx).edit().putBoolean(KEY_ANNOUNCEMENT_SEEN, seen).apply()
    }

    /** 首次启动引导做完了没有。默认 **true** 会漏掉新装的用户，所以这里的默认是 false。 */
    fun firstLaunchDone(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_FIRST_LAUNCH_DONE, false)

    fun setFirstLaunchDone(ctx: Context, done: Boolean = true) {
        pref(ctx).edit().putBoolean(KEY_FIRST_LAUNCH_DONE, done).apply()
    }

    /**
     * 「请勿外传」看过了没有。默认 **false** ⇒ 装完第一次启动弹一次
     * （[com.haut.assistant.ui.NoticeText.shouldShow] 就是取反）。
     */
    fun privacyNoticeSeen(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_PRIVACY_NOTICE_SEEN, false)

    fun setPrivacyNoticeSeen(ctx: Context, seen: Boolean = true) {
        pref(ctx).edit().putBoolean(KEY_PRIVACY_NOTICE_SEEN, seen).apply()
    }

    /**
     * 课表上要不要画校历事件。默认 **true**（不画出来用户就不知道哪几天有考试、放假）。
     *
     * 关掉只是「画不画」，数据照旧拉、缓存照旧在；下次打开还在关着的状态。
     */
    fun showCalendarEvents(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_SHOW_CALENDAR_EVENTS, true)

    fun setShowCalendarEvents(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_SHOW_CALENDAR_EVENTS, on).apply()
    }

    /**
     * 「第一次使用时的权限说明」看过没有。默认 **false** ⇒ 装完第一次启动摆一次
     * （[com.haut.assistant.ui.PermissionPlan.shouldShow] 就是取反）。
     */
    fun onboardV2Seen(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_ONBOARD_V2_SEEN, false)

    fun setOnboardV2Seen(ctx: Context, seen: Boolean) {
        pref(ctx).edit().putBoolean(KEY_ONBOARD_V2_SEEN, seen).apply()
    }

    fun permissionIntroSeen(ctx: Context): Boolean =
        pref(ctx).getBoolean(KEY_PERMISSION_INTRO_SEEN, false)

    fun setPermissionIntroSeen(ctx: Context, seen: Boolean = true) {
        pref(ctx).edit().putBoolean(KEY_PERMISSION_INTRO_SEEN, seen).apply()
    }

    // ---------------------------------------------------------------- 考试安排（按账号分份）

    /**
     * 这个账号**已经通知过**的考试指纹，一行一条。
     *
     * 读不出来（从没检查过）回空串 —— 调用方**不能只靠这一串**区分「第一次检查」与
     * 「检查过、当时一条都没有」：0 条时指纹串本身就是空串（[setExamSeen] 会把这条删掉）。
     * 两件事的分界去看 [examCheckedAt]（0 = 从没查过），判据收在
     * [com.haut.assistant.exam.ExamPlan.seenBefore] 一处。
     */
    fun examSeen(ctx: Context, accountId: Long): String =
        pref(ctx).getString(examSeenKeyOf(accountId), "") ?: ""

    private fun examSeenKeyOf(accountId: Long): String = KEY_EXAM_SEEN_PREFIX + accountId

    /** 存考试指纹。空串删掉这条记录（下次当「第一次」处理）。 */
    fun setExamSeen(ctx: Context, accountId: Long, text: String) {
        val editor = pref(ctx).edit()
        if (text.isBlank()) editor.remove(examSeenKeyOf(accountId))
        else editor.putString(examSeenKeyOf(accountId), text)
        editor.apply()
    }

    /** 上次检查考试安排的时刻（毫秒）；从没检查过回 0。界面拿它显示「上次检查：…」。 */
    fun examCheckedAt(ctx: Context, accountId: Long): Long =
        pref(ctx).getLong(KEY_EXAM_CHECKED_PREFIX + accountId, 0L)

    fun setExamCheckedAt(ctx: Context, accountId: Long, at: Long) {
        pref(ctx).edit().putLong(KEY_EXAM_CHECKED_PREFIX + accountId, at).apply()
    }

    /** 要不要每天自动检查考试安排、有新安排就通知。默认 **true**（用户要的就是这个）。 */
    fun examNotify(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_EXAM_NOTIFY, true)

    /**
     * **宿舍电费低余额提醒**（2026-11-30）：阈值（元，0 = 关掉）。
     *
     * 默认 10 元 —— 够撑两三天电，夏天一晚空调就是这个量级；设 0 就是不提醒。
     */
    fun utilityAlertYuan(ctx: Context): Double =
        pref(ctx).getFloat(KEY_UTILITY_ALERT_YUAN, 10f).toDouble()

    fun setUtilityAlertYuan(ctx: Context, yuan: Double) {
        pref(ctx).edit().putFloat(KEY_UTILITY_ALERT_YUAN, yuan.coerceIn(0.0, 1000.0).toFloat()).apply()
    }

    /** 今天已经提醒过哪些房间：`2026-11-30|verify1,verify2`。 */
    fun utilityWarned(ctx: Context): String =
        pref(ctx).getString(KEY_UTILITY_WARNED, "") ?: ""

    fun setUtilityWarned(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_UTILITY_WARNED, text).apply()
    }

    /**
     * **考前提醒发过哪些**（2026-11-30）：一行一个 `考试指纹|D1` 或 `|D0`。
     *
     * 与 [examSeen] 分开存：那个记的是「这场考试第一次被看到」，这里记的是
     * 「前一天/当天那次提醒已经发过」 —— 两个时刻不同，混在一起会导致重复弹或漏弹。
     */
    fun examReminded(ctx: Context, accountId: Long): String =
        pref(ctx).getString(KEY_EXAM_REMINDED_PREFIX + accountId, "") ?: ""

    fun setExamReminded(ctx: Context, accountId: Long, text: String) {
        val e = pref(ctx).edit()
        if (text.isBlank()) e.remove(KEY_EXAM_REMINDED_PREFIX + accountId)
        else e.putString(KEY_EXAM_REMINDED_PREFIX + accountId, text)
        e.apply()
    }

    private fun examRemindedKeyOf(accountId: Long): String = KEY_EXAM_REMINDED_PREFIX + accountId

    /**
     * **考试条目原文**（2026-11-30）：一行一场，`text` 原样（教务那页压平后的整行）。
     *
     * 为什么另存文本：`examSeen` 存的是指纹（key），界面上要显示科目、日期、考场，
     * 光有 key 显示不出来。存文本也便于「我的」页那张倒计时卡直接解析日期。
     */
    fun examTexts(ctx: Context, accountId: Long): String =
        pref(ctx).getString(KEY_EXAM_TEXTS_PREFIX + accountId, "") ?: ""

    fun setExamTexts(ctx: Context, accountId: Long, text: String) {
        val e = pref(ctx).edit()
        if (text.isBlank()) e.remove(KEY_EXAM_TEXTS_PREFIX + accountId)
        else e.putString(KEY_EXAM_TEXTS_PREFIX + accountId, text)
        e.apply()
    }

    fun setExamNotify(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_EXAM_NOTIFY, on).apply()
    }

    /**
     * 这个账号上次看到的成绩指纹（一行一条 `课程代码|学年|学期|分数|绩点`，见
     * [com.haut.assistant.data.repo.GradeFresh.fingerprint]）。
     *
     * 读不出来回空串。空串**不能**当成「没有成绩」：一条成绩都没有时指纹串本身就是空串。
     * 「查没查过」看 [gradeCheckedAt]。
     */
    fun gradeSeen(ctx: Context, accountId: Long): String =
        pref(ctx).getString(KEY_GRADE_SEEN_PREFIX + accountId, "") ?: ""

    /** 存成绩指纹；空串删掉这条记录（下次当「第一次」处理）。 */
    fun setGradeSeen(ctx: Context, accountId: Long, text: String) {
        val editor = pref(ctx).edit()
        if (text.isBlank()) editor.remove(KEY_GRADE_SEEN_PREFIX + accountId)
        else editor.putString(KEY_GRADE_SEEN_PREFIX + accountId, text)
        editor.apply()
    }

    /** 上次检查成绩的时刻（毫秒）；从没检查过回 0。 */
    fun gradeCheckedAt(ctx: Context, accountId: Long): Long =
        pref(ctx).getLong(KEY_GRADE_CHECKED_PREFIX + accountId, 0L)

    fun setGradeCheckedAt(ctx: Context, accountId: Long, at: Long) {
        pref(ctx).edit().putLong(KEY_GRADE_CHECKED_PREFIX + accountId, at).apply()
    }

    /** 要不要每天自动看一次成绩、有新成绩就通知。默认 **true**。 */
    fun gradeNotify(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_GRADE_NOTIFY, true)

    fun setGradeNotify(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_GRADE_NOTIFY, on).apply()
    }

    /**
     * 起床闹钟上次选的时间。没存过回 7:00 —— 多数人的起床时间，也是「选中之后这一次
     * 点一下就能改」的那个起点。
     */
    fun wakeAlarmHour(ctx: Context): Int = pref(ctx).getInt(KEY_WAKE_HOUR, 7)

    fun wakeAlarmMinute(ctx: Context): Int = pref(ctx).getInt(KEY_WAKE_MINUTE, 0)

    /** 记下这一次选的时间；越界的值一律夹回 0..23 / 0..59，不许把脏值原样存进去。 */
    fun setWakeAlarm(ctx: Context, hour: Int, minute: Int) {
        pref(ctx).edit()
            .putInt(KEY_WAKE_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_WAKE_MINUTE, minute.coerceIn(0, 59))
            .apply()
    }

    // ---------------------------------------------------------------- 教务 route

    /**
     * 这个账号上次登录时教务下发的 `route`；没存过回空串（空串时请求不带这个参数）。
     */
    fun route(ctx: Context, accountId: Long): String =
        pref(ctx).getString(routeKeyOf(accountId), "") ?: ""

    private fun routeKeyOf(accountId: Long): String = KEY_ROUTE_PREFIX + accountId

    /** 存 `route`。空串时会把这个账号的记录删掉，而不是写一个空值留在地上。 */
    fun setRoute(ctx: Context, accountId: Long, route: String) {
        val editor = pref(ctx).edit()
        if (route.isBlank()) {
            editor.remove(routeKeyOf(accountId))
        } else {
            editor.putString(routeKeyOf(accountId), route)
        }
        editor.apply()
    }

    /** 退出登录 / 删账号时把这个账号的 `route` 一起清掉。 */
    fun clearRoute(ctx: Context, accountId: Long) {
        pref(ctx).edit().remove(routeKeyOf(accountId)).apply()
    }

    // ---------------------------------------------------------------- 课表：课间显示

    private const val KEY_SHOW_BREAKS = "show_breaks"

    /**
     * 课表格子里要不要把「课间」那几行画出来（5 分钟小课间 / 20 分钟大课间 / 1 小时以上的午休与晚饭）。
     *
     * **默认显示**：课间是与「这节课几点下课、下一节几点上课」同一个问题的答案，
     * 默认藏起来等于默认少说一句话。关掉它换来的是一屏能多露出两节课。
     */
    fun showBreaks(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_SHOW_BREAKS, true)

    fun setShowBreaks(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_SHOW_BREAKS, on).apply()
    }

    // ---------------------------------------------------------------- 抢课：随机延迟与自动接下一门

    private const val KEY_GRAB_JITTER_MS = "grab_jitter_ms"
    private const val KEY_GRAB_AUTO_NEXT = "grab_auto_next"
    private const val KEY_GRAB_AUTO_NEXT_ROUNDS = "grab_auto_next_rounds"

    /** 随机延迟的**上限**（毫秒）；每一轮在 `0..这个值` 之间真随机。0 = 不加抖动。 */
    const val DEFAULT_GRAB_JITTER_MS = 800L

    /** 自动接着抢队列里下一门时的默认最多门数 */
    const val DEFAULT_GRAB_AUTO_NEXT_ROUNDS = 3

    fun grabJitterMs(ctx: Context): Long = pref(ctx).getLong(KEY_GRAB_JITTER_MS, DEFAULT_GRAB_JITTER_MS)

    fun setGrabJitterMs(ctx: Context, ms: Long) {
        pref(ctx).edit().putLong(KEY_GRAB_JITTER_MS, ms.coerceIn(0L, 10_000L)).apply()
    }

    /** 这一门没抢到时，要不要自动接着抢「抢课队列」里的下一门。**默认关**（用户没点名就不替用户决定）。 */
    fun grabAutoNext(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_GRAB_AUTO_NEXT, false)

    fun setGrabAutoNext(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_GRAB_AUTO_NEXT, on).apply()
    }

    /** 自动接着抢的时候，一轮最多再抢几门（1..8） */
    fun grabAutoNextRounds(ctx: Context): Int =
        pref(ctx).getInt(KEY_GRAB_AUTO_NEXT_ROUNDS, DEFAULT_GRAB_AUTO_NEXT_ROUNDS).coerceIn(1, 8)

    fun setGrabAutoNextRounds(ctx: Context, n: Int) {
        pref(ctx).edit().putInt(KEY_GRAB_AUTO_NEXT_ROUNDS, n.coerceIn(1, 8)).apply()
    }

    // ---------------------------------------------------------------- 本机删掉的预约记录

    /** 本机删掉的预约记录 id（一行一条，编解码见 [BookingArchive]） */
    private const val KEY_HIDDEN_BOOKINGS = "hidden_bookings"

    /**
     * 本机删掉的预约记录 id。从没删过、读不出来、存坏了都回空列表（当没删过，记录照旧显示）。
     *
     * **这是本机的记录，不是平台上的**：在这里删掉一条，只是不再把它显示在「我的预约」里，
     * 学校平台那边那条预约**该怎么着还怎么着**（该签到还是要签到、该被收回还是会被收回）。
     * 所以这既不是「取消预约」，也不是「删除预约」—— 平台上取消预约是另一个入口。
     * [setHiddenBookings] 也就不是「撤销删除」的接口：恢复只是把这一行重新显示出来。
     */
    fun hiddenBookings(ctx: Context): List<String> =
        BookingArchive.parse(pref(ctx).getString(KEY_HIDDEN_BOOKINGS, "") ?: "")

    /**
     * 写回这份清单（编码走 [BookingArchive.encode]）。
     *
     * 认不出的 id（空串、夹空白的整行）与重复项会被 [BookingArchive.encode] 滤掉，
     * 免得偏好文件里躺着一行 [hiddenBookings] 读不回来的脏数据。
     * 清单为空时写进去的是空串（不是删掉这个 key）：两者读出来都是「一条都没删过」。
     */
    fun setHiddenBookings(ctx: Context, ids: List<String>) {
        pref(ctx).edit().putString(KEY_HIDDEN_BOOKINGS, BookingArchive.encode(ids)).apply()
    }

    // ---------------------------------------------------------------- 预约助手 / 到点没来就取消

    /** 预约助手的任务账本原文（编解码在 `assistant/BookPlan.kt` 的 `encode` / `parse`） */
    private const val KEY_BOOK_TASKS = "book_assistant_tasks"

    /**
     * 预约助手那几条自动预约任务。
     *
     * 这里只负责**存取原文**，认不认得出交给 [com.haut.assistant.assistant.BookPlan.parse]
     * —— 与 `hiddenBookings` 同一套分工：偏好层不解释内容，解析层不碰磁盘。
     */
    fun bookTasks(ctx: Context): String = pref(ctx).getString(KEY_BOOK_TASKS, "").orEmpty()

    fun setBookTasks(ctx: Context, text: String) {
        pref(ctx).edit().putString(KEY_BOOK_TASKS, text).apply()
    }

    /** 「到点没来就取消」的分钟数；**0 = 关着**（默认），可选 1 / 5 / 10（见 `BookWatch.AHEAD_CHOICES`） */
    private const val KEY_AUTO_CANCEL_MINUTES = "auto_cancel_minutes"

    fun autoCancelMinutes(ctx: Context): Int =
        pref(ctx).getInt(KEY_AUTO_CANCEL_MINUTES, 0).coerceIn(0, 60)

    fun setAutoCancelMinutes(ctx: Context, minutes: Int) {
        pref(ctx).edit().putInt(KEY_AUTO_CANCEL_MINUTES, minutes.coerceIn(0, 60)).apply()
    }

    // ---------------------------------------------------------------- 记住密码 / 掉线自动登录

    /** 登录成功之后要不要把密码存进保险柜（[Prefs] 只记这个开关，密文在 `CredentialVault`） */
    private const val KEY_KEEP_PASSWORD = "keep_password"

    /**
     * 「记住教务密码」。默认 **true**。
     *
     * 为什么默认开着：抢课任务在会话过期后要靠它重新登录（`grab/GrabEngine` 的既有行为），
     * 关掉之后那条路会退化成「停下来并提示重新登录」。关掉的代价必须在设置页写清楚。
     */
    fun keepPassword(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_KEEP_PASSWORD, true)

    fun setKeepPassword(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_KEEP_PASSWORD, on).apply()
    }

    /** 「会话掉了就自动登录一次」*/
    private const val KEY_AUTO_RELOGIN = "auto_relogin"

    /**
     * 掉线后自动登录。默认 **false**（用户 2026-10-15 要求加这个开关）。
     *
     * 默认关着的理由写在设置页那段风险提示里，也是本工程 §五 那条老口径：
     * 拿存下来的密码去撞教务，撞多了会**锁号**。打开之后也只试**一次**，
     * 密码被拒就停手（见 `RootViewModel.tryAutoRelogin`）。
     */
    fun autoRelogin(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_AUTO_RELOGIN, false)

    fun setAutoRelogin(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_AUTO_RELOGIN, on).apply()
    }

    // ---------------------------------------------------------------- 校外走 WebVPN

    /** 「校外走 WebVPN」：图书馆的两个站直连没走通时，允不允许改成经学校 WebVPN 转发 */
    private const val KEY_WEB_VPN = "lib_web_vpn"

    /**
     * 校外走 WebVPN。默认 **true**。
     *
     * 为什么默认开着：校外直连**本来就不通**（会被学校的网络准入页截住，回一页 HTML），
     * 开着它只是多一条备用路，而且这条备用路**只在直连确实没走到服务器时**才用
     * （校内直连更快、也不经学校服务器，一个字都不改，见 `LibHttp.call` 的口径）。
     *
     * ⚠️ 它**不是**「强制走代理」；关掉之后校外就只能靠直连（会失败得很老实）。
     */
    fun webVpnEnabled(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_WEB_VPN, true)

    fun setWebVpnEnabled(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_WEB_VPN, on).apply()
    }
    // ══════════════════════ 自动签到（学习通）══════════════════════

    /** 自动签到开关。默认关 —— 这是会替人做事的开关，不开就不动。 */
    fun autoSignOn(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_XS_AUTO_SIGN, false)

    fun setAutoSignOn(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_XS_AUTO_SIGN, on).apply()
    }

    /** 轮询间隔（分钟）。默认 5，夹在 1..60。 */
    fun autoSignInterval(ctx: Context): Int =
        pref(ctx).getInt(KEY_XS_SIGN_INTERVAL, 5).coerceIn(1, 60)

    fun setAutoSignInterval(ctx: Context, minutes: Int) {
        pref(ctx).edit().putInt(KEY_XS_SIGN_INTERVAL, minutes.coerceIn(1, 60)).apply()
    }

    // ══════════════════════ 每天自动跑（校园跑）══════════════════════

    fun autoRunOn(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_RUN_AUTO, false)

    fun setAutoRunOn(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_RUN_AUTO, on).apply()
    }

    /** 每天几点开跑，形如 06:30。默认 06:30。 */
    fun autoRunTime(ctx: Context): String = pref(ctx).getString(KEY_RUN_AUTO_TIME, "06:30") ?: "06:30"

    fun setAutoRunTime(ctx: Context, hhmm: String) {
        // 只收「两位时:两位分」的形状；别的写法一个字都不写（写了也是错的时刻）
        val ok = Regex("""^([01]\d|2[0-3]):([0-5]\d)$""").matches(hhmm.trim())
        if (ok) pref(ctx).edit().putString(KEY_RUN_AUTO_TIME, hhmm.trim()).apply()
    }

    /** 开跑时刻的抖动（分钟）：真实在 ±N 分钟内随机，别每天 06:30:00 一秒不差。默认 15。 */
    fun autoRunJitter(ctx: Context): Int =
        pref(ctx).getInt(KEY_RUN_AUTO_JITTER, 15).coerceIn(0, 120)

    fun setAutoRunJitter(ctx: Context, minutes: Int) {
        pref(ctx).edit().putInt(KEY_RUN_AUTO_JITTER, minutes.coerceIn(0, 120)).apply()
    }

    /** 自动跑的距离（米）。默认 2005 —— 4.66 实测能计入成绩的那个值。 */
    fun autoRunDistanceM(ctx: Context): Int =
        pref(ctx).getInt(KEY_RUN_AUTO_DISTANCE, 2005).coerceIn(1000, 10000)

    fun setAutoRunDistanceM(ctx: Context, meters: Int) {
        pref(ctx).edit().putInt(KEY_RUN_AUTO_DISTANCE, meters.coerceIn(1000, 10000)).apply()
    }

    /** 自动跑的配速（秒/公里）。默认 335（5 分 35 秒），与成功那次一致。 */
    fun autoRunPace(ctx: Context): Int =
        pref(ctx).getInt(KEY_RUN_AUTO_PACE, 335).coerceIn(240, 600)

    fun setAutoRunPace(ctx: Context, secPerKm: Int) {
        pref(ctx).edit().putInt(KEY_RUN_AUTO_PACE, secPerKm.coerceIn(240, 600)).apply()
    }

    /** 上课倒计时开关（通知栏常驻那条）。默认关 —— 常驻通知会占着状态栏，不开就不占。 */
    fun classCountdownOn(ctx: Context): Boolean = pref(ctx).getBoolean(KEY_CLASS_COUNTDOWN, false)

    fun setClassCountdownOn(ctx: Context, on: Boolean) {
        pref(ctx).edit().putBoolean(KEY_CLASS_COUNTDOWN, on).apply()
    }

    // ── 自动签到（2026-11-08）──

    /** 上一次真正跑自动签到的时刻（0 = 从没跑过）。用来实现「两次之间至少隔一分钟」。 */
    fun xxtLastAutoSignAt(ctx: Context): Long =
        pref(ctx).getLong(KEY_XS_LAST_AUTO_SIGN, 0L)

    fun setXxtLastAutoSignAt(ctx: Context, atMs: Long) {
        pref(ctx).edit().putLong(KEY_XS_LAST_AUTO_SIGN, atMs).apply()
    }

    /**
     * 这个活动 24 小时内签过没有。
     *
     * 记录形如 `id1@1699000000000;id2@…`；读的时候顺手把超过 24 小时的丢掉，
     * 免得这份偏好无限长（一个学期下来上千条）。
     */
    fun xxtSignedRecently(ctx: Context, activeId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (activeId.isBlank()) return false
        val day = 24L * 60 * 60 * 1000
        return signedMap(ctx).any { (id, at) -> id == activeId && nowMs - at <= day }
    }

    /** 记一条「签过了」。顺带清掉过期的（同一次写入里做，不额外多写一遍）。 */
    fun markXxtSigned(ctx: Context, activeId: String, nowMs: Long = System.currentTimeMillis()) {
        if (activeId.isBlank()) return
        val day = 24L * 60 * 60 * 1000
        val keep = signedMap(ctx).filter { (_, at) -> nowMs - at <= day }.toMutableList()
        keep.removeAll { it.first == activeId }
        keep.add(activeId to nowMs)
        val text = keep.joinToString(";") { it.first + "@" + it.second }
        pref(ctx).edit().putString(KEY_XS_SIGNED, text).apply()
    }

    /** 解析那份记录；坏条目直接跳过（不因为一条脏数据让整个自动签到瘫掉）。 */
    private fun signedMap(ctx: Context): List<Pair<String, Long>> {
        val text = pref(ctx).getString(KEY_XS_SIGNED, "") ?: ""
        if (text.isBlank()) return emptyList()
        return text.split(";").mapNotNull { seg ->
            val i = seg.indexOf('@')
            if (i <= 0) return@mapNotNull null
            val id = seg.substring(0, i).trim()
            val at = seg.substring(i + 1).trim().toLongOrNull() ?: return@mapNotNull null
            if (id.isEmpty()) null else id to at
        }
    }

    // ── 跑步目标（2026-11-19）──

    /** 每周想跑几次。0 = 没设目标（界面上会提示去设一个）。 */
    fun runGoalPerWeek(ctx: Context): Int =
        pref(ctx).getInt(KEY_RUN_GOAL, 0).coerceIn(0, 14)

    fun setRunGoalPerWeek(ctx: Context, times: Int) {
        pref(ctx).edit().putInt(KEY_RUN_GOAL, times.coerceIn(0, 14)).apply()
    }
    // ── 学习通主账号（2026-11-19）──

    /**
     * 主账号的登录名（手机号）。空 = 还没设。
     *
     * 「主账号」只决定**拉课程与拉活动用谁的视角** —— 批量签到时所有账号都会签，
     * 但「有哪些课」这件事必须先有一个账号去问服务端。
     */
    fun xxtPrimaryAccount(ctx: Context): String =
        pref(ctx).getString(KEY_XXT_PRIMARY, "").orEmpty()

    fun setXxtPrimaryAccount(ctx: Context, uname: String) {
        pref(ctx).edit().putString(KEY_XXT_PRIMARY, uname.trim()).apply()
    }
    // ── 字号（2026-11-19）──

    /** 可选的四档字号倍数。1.0 = 系统默认，不改任何东西。 */
    val FONT_SCALES = listOf(0.90f, 1.00f, 1.15f, 1.30f)

    /**
     * 当前字号倍数。
     *
     * 只影响**应用内的文字**（`GdTypography` 那一层），不碰系统字号 ——
     * 系统字号是系统设置页的事，我们改了会与它打架。
     */
    fun fontScale(ctx: Context): Float {
        val v = pref(ctx).getFloat(KEY_FONT_SCALE, 1.0f)
        // 只认这四档，别的值（老数据/手改）一律回 1.0，免得界面被搞成 0.2 倍看不清
        return if (FONT_SCALES.any { Math.abs(it - v) < 0.001f }) v else 1.0f
    }

    fun setFontScale(ctx: Context, scale: Float) {
        pref(ctx).edit().putFloat(KEY_FONT_SCALE, scale).apply()
    }

    // ---------------------------------------------------------------- 课表星标

    /** 某账号星标课程的 id 集合；账号为空、没有星标都回空集。 */
    fun starredCourseIds(ctx: Context, accountId: Long): Set<Long> {
        if (accountId <= 0L) return emptySet()
        return pref(ctx).getStringSet("starred_courses_" + accountId, emptySet())
            .orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun setCourseStarred(ctx: Context, accountId: Long, courseId: Long, starred: Boolean) {
        if (accountId <= 0L || courseId <= 0L) return
        val now = starredCourseIds(ctx, accountId).toMutableSet()
        if (starred) now.add(courseId) else now.remove(courseId)
        pref(ctx).edit().putStringSet("starred_courses_" + accountId, now.map { it.toString() }.toSet()).apply()
    }

}
