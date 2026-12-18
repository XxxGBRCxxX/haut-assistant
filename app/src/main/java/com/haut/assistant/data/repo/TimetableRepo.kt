package com.haut.assistant.data.repo

import android.content.Context
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.core.time.WeekParser
import com.haut.assistant.data.db.AppDb
import com.haut.assistant.data.db.CourseEntity
import com.haut.assistant.data.db.SectionEntity
import com.haut.assistant.data.db.ScheduleEntity
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Semester
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * 课表（[CourseEntity] + [SectionEntity] 两张表合起来才是一门课）。
 *
 * ## 为什么对外只给领域模型 [Course]
 * 界面要的是「这门课周三 3-4 节、第 1-8 周」这种组合体，而不是两张表的行。
 * 把拼装收到这一层，界面与后台服务就不会各写一遍 `sections.filter { it.courseId == ... }`
 * （那种代码每写一遍就多一处「忘了过滤」的机会）。
 *
 * ## 单独写 `setXxx` 而不是让界面 `repo.upsert(course.copy(...))`
 * `upsert` 会**先删掉全部分段再重插**（见 [upsert]），开销大、还会让分段的 id 全变。
 * 「只改颜色」「只改备注」这类操作必须走定点 UPDATE，
 * 否则用户在设置页拨一下立即提醒，背后其实是全表重写。
 */
class TimetableRepo(private val db: AppDb) {

    private val dao = db.courseDao()

    // ---------------------------------------------------------------- 日程

    fun observeSchedules(accountId: Long): Flow<List<ScheduleEntity>> =
        db.scheduleDao().observeSchedules(accountId)

    suspend fun schedule(accountId: Long, id: Long): ScheduleEntity? =
        db.scheduleDao().schedule(accountId, id)

    /** 新增或保存日程；id 非 0 时按账号校验后替换，绝不改到别的账号的日程。 */
    suspend fun saveSchedule(accountId: Long, event: ScheduleEntity): Long {
        val clean = event.copy(accountId = accountId)
        if (clean.id != 0L) {
            db.scheduleDao().schedule(accountId, clean.id) ?: return 0L
            db.scheduleDao().deleteSchedule(accountId, clean.id)
        }
        return db.scheduleDao().insertSchedule(clean.copy(id = 0))
    }

    suspend fun deleteSchedule(accountId: Long, id: Long): Boolean =
        db.scheduleDao().deleteSchedule(accountId, id) > 0

    // ---------------------------------------------------------------- 读

    /**
     * 课程与分段**两个 Flow 一起观察**再拼。
     *
     * 只观察 `course` 表是不够的：写完一门课的分段与课程本身是两次写入，
     * 中间那一瞬会渲染出「有课、没有时间」的中间态（用户看到的就是课表闪一下空白）。
     * 两个 Flow 都用 Room 的失效通知，谁先到都会重新组合一次。
     *
     * 顺序按「先 day 后 startPeriod」在 [Mappers.course] 里已经排好，
     * 这里不再排（避免两处排序规则不一致）。
     */
    fun observeCourses(accountId: Long): Flow<List<Course>> =
        combine(dao.observeCourses(accountId), dao.observeSections(accountId)) { courses, sections ->
            courses.map { Mappers.course(it, sections) }
        }

    suspend fun courses(accountId: Long): List<Course> {
        val c = dao.courses(accountId)
        val s = dao.sections(accountId)
        return c.map { Mappers.course(it, s) }
    }

    /**
     * 「全部课程」页归类用的证据（理论课 / 特殊课）。
     *
     * ## 为什么要看实体、而不是看拼好的 [Course]
     * 判据里有两条**只有实体上才有**：`course.customStart/customEnd/customDuration`
     * （整门课单独设过时间）与 `course_section.periodsRaw`（教务给的原样节次串）。
     * [Course] 是拼出来给界面看的模型，它按 `slotKey` 那样把节次整理过了，
     * 「教务当时写的是什么」在那一步就丢了 —— 拿它去判「节次缺了/跳着」会判不出来。
     *
     * 拼装的全部规则仍然只有 [com.haut.assistant.ui.AllCoursesText.tagsOf] 一处，
     * 这里只负责把两张表读出来。
     *
     * 与 [observeCourses] 一样两个 Flow 一起观察：改一门课的时间覆盖是一次写入、
     * 改分段是另一次写入，只看一张表会渲出一个「两边对不上」的中间态。
     */
    fun observeTags(accountId: Long): Flow<com.haut.assistant.ui.AllCoursesText.CourseTags> =
        combine(dao.observeCourses(accountId), dao.observeSections(accountId)) { courses, sections ->
            com.haut.assistant.ui.AllCoursesText.tagsOf(courses, sections)
        }

    /**
     * 某个学期的课。
     *
     * 学期 key 用 [Mappers.semesterKey]（`xnm@xqm`）；`xnm`/`xqm` 都为空时 key 是空串，
     * 那会匹配到「手工加的临时课」—— 这是**故意的**：手工课不属于任何学期，
     * 界面上把它归到「当前学期」那一栏才看得见。KDoc 在这里写清，免得有人以为是 bug。
     */
    suspend fun coursesIn(accountId: Long, semester: Semester): List<Course> {
        val key = Mappers.semesterKey(semester)
        val c = dao.coursesIn(accountId, key)
        val s = dao.sections(accountId)
        return c.map { Mappers.course(it, s) }
    }

    /** 单门课。DAO 里 `byId` 是新增的（原文件没有），但**不拿它当「按账号过滤」用** —— 见 [setNote] 的说明。 */
    suspend fun course(accountId: Long, courseId: Long): Course? {
        val e = dao.byId(courseId) ?: return null
        if (e.accountId != accountId) return null
        return Mappers.course(e, dao.sectionsOf(courseId))
    }

    // ---------------------------------------------------------------- 写

    /**
     * 新增或整门替换。
     *
     * - `course.id == 0` 走 insert，拿回新 id 之后再把分段插进去；
     * - 否则走 `updateCourse`，并且**先把这门课的分段全删了再重插**。
     *
     * 为什么替换时先删再插而不是「对得上 id 的 update、多出来的 delete」：
     * 分段是 `@PrimaryKey(autoGenerate)`，从教务拉回来的分段本来就没有 id，
     * 逐条 diff 需要拿「星期 + 节次」当业务键，而教务真的会出现
     * 「同一天同一节被拆成两条、教室不同」的数据 —— 那时 diff 会把两条合成一条。
     * 整删整插最简单、也最不容易出错；代价是分段的 id 会变（没有别的表引用它）。
     *
     * 分段会用 [Mappers.sectionEntities] 过滤一遍（非法段直接丢掉：
     * day 不在 1..7、endPeriod < startPeriod），脏数据不进库。
     *
     * @return 课程的 id
     *
     * ## 一个容易出事的细节
     * 走 update 分支时是按**主键**更新的（`@Update` 认 id），`accountId` 只是写回行里的字段。
     * 也就是说：把 A 账号的 `Course`（带 id）配上 B 账号的 accountId 传进来，
     * 结果是**把 A 的那门课搬到 B 名下**，不会报错。调用方必须保证
     * `course.accountId` 与参数一致（本地列表里拿出来的对象天然一致）。
     */
    suspend fun upsert(course: Course, accountId: Long): Long {
        val now = System.currentTimeMillis()
        if (course.id == 0L) {
            val newId = dao.insertCourse(Mappers.courseEntity(course, accountId, now))
            val sections = Mappers.sectionEntities(course, newId, accountId)
            if (sections.isNotEmpty()) dao.insertSections(sections)
            return newId
        }
        dao.updateCourse(Mappers.courseEntity(course, accountId, now))
        dao.deleteSections(course.id)
        val sections = Mappers.sectionEntities(course, course.id, accountId)
        if (sections.isNotEmpty()) dao.insertSections(sections)
        return course.id
    }

    /**
     * 删一门课：**先删分段、再删课程**。
     *
     * 反过来的话，两条语句之间出现异常就会留下没有主课的分段行；
     * 更糟的是 `course_section.courseId` 上的索引还在，那个 id 若被复用
     * （SQLite 的 autoincrement 在 2.6.1 的 `@PrimaryKey(autoGenerate=true)` 下
     * 通常会复用最大 rowid + 1），新课会凭空多出旧课的分段。
     */
    suspend fun delete(courseId: Long) {
        dao.deleteSections(courseId)
        dao.deleteCourse(courseId)
    }

    /**
     * 用教务拉回来的整张课表替换掉「来自教务」的课（本地手加的课一门不动，
     * [com.haut.assistant.data.db.CourseDao.replaceRemote] 的 SQL 保证了这一点）。
     *
     * ## 传进去的两个 list 必须自己对齐 id（**这里最容易错**）
     * `replaceRemote` 的实现是：
     * ```
     * for (c in courses) {
     *     val newId = insertCourse(c)          // 注意：插入时 c.id 被忽略，用的是自增
     *     val mine = sections.filter { it.courseId == c.id }   // 却拿 c.id 去匹配
     *     ...
     * }
     * ```
     * 也就是说：**传给它的 [CourseEntity.id] 并不是要写进库的 id，而是「用来把分段分组的临时标签」**。
     * 如果全部传 0（[Mappers.courseEntity] 对 `id == 0` 正好会填 0），
     * 那么每门课都会匹配到**同一批分段**，结果是第一门课吃下了所有分段、
     * 后面的课全部没有时间 —— 这个 bug 不会报错，只会让课表看起来「乱七八糟」。
     *
     * 所以我们在这里**自己写临时的负数 id**（`-1, -2, -3 ...`），
     * 并且用同一个临时 id 去生成分段。负数不是随便挑的：
     *   - 数据库里真实 id 一定 >= 1，负数永远不会与真行撞上；
     *   - 万一日后有人把 `replaceRemote` 改成「按 id 更新」，拿负数去更新也只会匹配不到，
     *     而不是误改某一行真实数据（`insertCourse` 里负数 id 会走 autoGenerate）。
     * `startIndex` 从 -1 往下给，是为了让「一个学期一次调用」时简单；
     * 同时调两次时由 `dao.replaceRemote` 的事务串行化，不会互相干扰（临时 id 只是内存里的组标签）。
     */
    suspend fun replaceRemote(accountId: Long, courses: List<Course>, semester: Semester) {
        val now = System.currentTimeMillis()
        val entities = ArrayList<CourseEntity>(courses.size)
        val sections = ArrayList<SectionEntity>()
        var tempId = -1L
        for (c in courses) {
            // 已存在的本地课/手改过的课不在这里替换（调用方应当只把「来自教务」的课传进来）；
            // 保险起见，把 isLocal 的课剔掉 —— 它们是本地真相，绝不能被教务覆盖
            if (c.isLocal) continue
            val e = Mappers.courseEntity(c.copy(id = tempId, semester = semester), accountId, now)
            entities.add(e)
            sections.addAll(Mappers.sectionEntities(c, tempId, accountId))
            tempId -= 1
        }
        if (entities.isEmpty()) return
        dao.replaceRemote(accountId, entities, sections)
    }

    // ---------------------------------------------------------------- 定点改单字段

    /**
     * 课前提醒。
     *
     * `minutes` 会被夹到 **`1..120`**：
     * - 上界 120：教务的课间最多也就两小时，用户手输 99999 的话提醒会在前一天就弹出来
     *   （真发生过）。
     * - **下界是 1 而不是 0**：这一栏的**关闭开关是 `enabled`，不是「0 分钟」**。
     *   允许存 0 会让两处说法打架 —— 界面把 0 念成「不提醒」，而闹钟排班那边
     *   （`reminder.ReminderPlan.saneAhead`）把 0/负数当成「没填」修回 15 分钟，
     *   于是用户看到「不提醒」却在课前 15 分钟收到通知。夹到 1 之后库里不可能再有 0，
     *   「开着提醒但提前 0 分钟」这种自相矛盾的状态从数据层就消失了。
     *   （库里若已有历史 0，`saneAhead` 的 15 分钟是兜底修复，不是新写入。）
     */
    suspend fun setRemind(courseId: Long, enabled: Boolean, minutes: Int): Boolean {
        val e = dao.byId(courseId) ?: return false
        val m = minutes.coerceIn(1, 120)
        dao.updateCourse(e.copy(remindEnabled = enabled, remindMinutes = m, updatedAt = System.currentTimeMillis()))
        return true
    }

    /** 课程颜色（ARGB）。传 0 表示「按课程名哈希自动取色」。 */
    suspend fun setColor(courseId: Long, argb: Int): Boolean {
        val e = dao.byId(courseId) ?: return false
        dao.updateCourse(e.copy(colorOverride = argb, updatedAt = System.currentTimeMillis()))
        return true
    }

    /**
     * 这门课的时间覆盖项。
     *
     * 传 `TimeEngine.CourseOverride()`（全部字段为 null）就是**清除覆盖、回到全局规则**。
     * 五个字段一律整组写：只写其中两个的话，上一次设过的 `durationMinutes`
     * 会悄悄留在库里继续生效，用户看到的是「我明明清掉了，怎么还是 40 分钟」。
     */
    suspend fun setOverride(courseId: Long, override: TimeEngine.CourseOverride): Boolean {
        val e = dao.byId(courseId) ?: return false
        dao.updateCourse(
            e.copy(
                customStart = override.startTime,
                customEnd = override.endTime,
                customDuration = override.durationMinutes,
                customBreakInCourse = override.breakInCourse,
                customBreakBetween = override.breakBetweenCourses,
                updatedAt = System.currentTimeMillis()
            )
        )
        return true
    }

    /**
     * 备注。
     *
     * **不**在这里截断长度：备注是用户自己写给自己看的，砍掉一半比留着更糟；
     * 长度限制应该由界面输入框决定（那里能看到自己写了多少字）。
     */
    suspend fun setNote(courseId: Long, text: String): Boolean {
        val e = dao.byId(courseId) ?: return false
        dao.updateCourse(e.copy(note = text, updatedAt = System.currentTimeMillis()))
        return true
    }

    // ---------------------------------------------------------------- 冲突检测

    /**
     * 找时间冲突。
     *
     * @param week `null` = 不管周次，只看同一天时间是否重叠；非 null = 只看这一周，
     *   两边都在这一周上才有冲突（教务的课常有「单双周各一门」的排法，
     *   它们从来不算冲突）。
     * @param ctx 全局时间规则从 [Prefs.loadTimeRule] 取 —— 所以必须传 Context。
     *   规则读不出来时会用默认规则（见 `Prefs.loadTimeRule`），**不会抛异常**。
     * @return 冲突列表；顺序按「星期几、再按当天的先后」由 [TimeEngine.conflicts] 决定。
     *
     * ## 为什么 key 要拼 `courseId#序号`
     * [TimeEngine.conflicts] 两边都拿 `weeksOf[course.key]` 查周次，而
     * `weeksOf` 的键取自 [TimeEngine.CourseTime.key]。一门课有多段时，
     * 若用课程名或课程 id 当 key，两段就会共用一个周次集合，
     * 于是「A 课第 1-8 周」和「A 课第 9-16 周」这两段自己跟自己算冲突。
     * 所以 key 必须**一段一个**：`<courseId>#<段序号>`。
     */
    suspend fun findConflicts(ctx: Context, accountId: Long, week: Int?): List<TimeEngine.Conflict> {
        val all = courses(accountId)
        val rule = Prefs.loadTimeRule(ctx)
        val byDay = LinkedHashMap<Int, MutableList<TimeEngine.CourseTime>>()
        val weeksOf = LinkedHashMap<String, Set<Int>>()
        for (c in all) {
            for ((i, s) in c.sections.withIndex()) {
                if (!s.valid) continue
                val key = "${c.id}#$i"
                val weeks = WeekParser.weeks(s.weeks)
                // 指定周次时，这一周不上的段直接不进候选（省掉后面每一步的周次求交）
                if (week != null && weeks.isNotEmpty() && week !in weeks) continue
                val list = byDay.getOrPut(s.day) { ArrayList() }
                list.add(
                    TimeEngine.CourseTime(
                        key = key,
                        name = c.name,
                        startPeriod = s.startPeriod,
                        endPeriod = s.endPeriod,
                        override = c.override
                    )
                )
                weeksOf[key] = weeks
            }
        }
        if (week != null) {
            // 把 weeksOf 统一成「只看本周」：指定了周次之后，判断「这两门课会不会撞上」
            // 等价于「它们在本周都上」，所以冲突跨度就是这一周本身。
            // 这么写也让「没写周次的段」（学期全程都上）与「写了 1-8 周的段」在第 5 周
            // 能正确判为冲突 —— 反过来若保留原周次集合，没写周次的段是空集，
            // 求交永远是空，冲突就一条都报不出来。
            val only = setOf(week)
            for (k in weeksOf.keys.toList()) weeksOf[k] = only
        }
        return TimeEngine.conflicts(byDay, weeksOf, rule)
    }
}
