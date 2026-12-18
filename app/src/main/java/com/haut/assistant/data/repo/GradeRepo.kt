package com.haut.assistant.data.repo

import com.haut.assistant.data.db.AppDb
import com.haut.assistant.data.db.GradeEntity
import com.haut.assistant.data.model.Grade
import com.haut.assistant.data.model.Semester
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 成绩缓存（`grade` 表）与绩点统计。
 *
 * ## 「只缓存，不当作真相」
 * 与 `GradeEntity` 的 KDoc 一致：用户点刷新时以教务返回为准**整体替换**当学期
 * （见 [replaceTerm]）。唯一不受刷新影响的是 [setMark] 写进去的「学生自己的标记」——
 * 那一列存的是「要重修」「争取保研」这种用户决策，教務把它冲掉是不可接受的。
 *
 * ## 为什么不在这里做「绩点算不出来时的兜底」
 * 统计口径全部集中在 [GpaStat]，它是一个**纯函数 + 纯数据类**，
 * 不依赖 Room、不依赖 Context —— 于是它能在 JVM 上被一条条单测钉住
 * （见 `app/src/test/.../GpaStatTest.kt`）。教务口径这种东西，
 * 错了没人当场看得见，只能靠测试。
 */
class GradeRepo(private val db: AppDb) {

    private val dao = db.gradeDao()

    fun observeAll(accountId: Long): Flow<List<GradeEntity>> = dao.observeAll(accountId)

    suspend fun all(accountId: Long): List<GradeEntity> = dao.all(accountId)

    /** 领域模型版本，给界面与 [GpaStat] 用 */
    suspend fun allGrades(accountId: Long): List<Grade> =
        dao.all(accountId).map { Mappers.grade(it) }

    fun observeGrades(accountId: Long): Flow<List<Grade>> =
        dao.observeAll(accountId).map { list -> list.map { Mappers.grade(it) } }

    /**
     * 用教务返回的当学期成绩**整体替换**某个学期。
     *
     * 顺序是「先 [clearTerm] 再 upsert」，不能反：
     * `upsert` 是 `OnConflictStrategy.REPLACE`（按 `accountId + kch + xnm + xqm` 主键覆盖），
     * 它只保证「教务给的这些课是最新的」，**不会删掉教务已经撤掉的课**。
     * 反过来的话，学生退掉的课会以幽灵成绩的形式永远留在统计里 ——
     * 那会直接把 GPA 算低，而用户完全看不出来是哪一门在作怪。
     *
     * @param grades 本学期的成绩；空列表表示「教务说这学期没课」，
     *   这时 [clearTerm] 会清空该学期（**是清空，不是保留旧值**）
     */
    suspend fun replaceTerm(accountId: Long, xnm: String, xqm: String, grades: List<Grade>) {
        dao.clearTerm(accountId, xnm, xqm)
        if (grades.isEmpty()) return
        dao.upsert(grades.map { Mappers.gradeEntity(it, accountId) })
    }

    /**
     * 用户自己的标记（"争取保研" / "要重修" 这类）。
     *
     * 传空串＝取消标记。定向 UPDATE，**不会**动 detailsJson / cj 等教务字段
     * （「读出来 copy 再写回」会把这些字段一起重写，别的地方同时刷新成绩就丢了）。
     */
    suspend fun setMark(
        accountId: Long,
        kch: String,
        xnm: String,
        xqm: String,
        mark: String
    ) = dao.setMark(accountId, kch, xnm, xqm, mark)

    /** 清掉一个账号的全部成绩（退出/注销时调；注意这不影响课表） */
    suspend fun clearAccount(accountId: Long) = dao.clearAccount(accountId)

    /** 当前成绩的绩点统计，口径见 [GpaStat.compute] */
    suspend fun gpa(accountId: Long): GpaStat.Result = GpaStat.compute(allGrades(accountId))

    /** 按学期分开的绩点，最近的学期排最前；口径与 [gpa] 完全一致 */
    suspend fun gradeTerms(accountId: Long): List<GpaStat.TermRow> = GpaStat.terms(allGrades(accountId))
}

/**
 * 绩点与学分统计。**零 Android 依赖**，可被 JVM 单测直接调用。
 *
 * ## 口径（按优先级，一条一条试）
 *   1. **教务给的绩点**（`grade.jd`）：直接采信，按学分加权平均。
 *      这是最准的，因为绩点的换算规则各校各专业可能不同。
 *   2. **五分制换算**：教务没给绩点时，用国内最常见的线性口径
 *      `绩点 = (成绩 - 50) / 10`，夹到 `0..5`。
 *      （60 分 → 1.0，70 分 → 2.0，80 分 → 3.0，90 分 → 4.0，100 分 → 5.0）
 *   3. **学分绩点反推**：`grade.xfjd` 是「学分 × 绩点」时，`绩点 = xfjd / 学分`。
 *      这一条放在最后，因为它依赖学分也能解析出来。
 *
 * ## 参与 / 不参与
 *   - **不参与绩点**：不及格的课（成绩 < 60）；成绩含「缓」或「免」的（缓考、免修）；
 *     成绩为空或非数字（"优秀"、"合格"）且教务没给绩点时。
 *   - **学分总额**：所有课都计（包括挂科与缓考）——「总学分」是课表负担，
 *     不是「已获得学分」。已获得的单独在 [Result.earnedCredit]。
 *
 * ## 我们**做不到**的事（如实写在返回值里）
 *   河南工业大学（本工程对接的教务）实际用什么公式、缓考/免修算不算、
 *   重修怎么记 —— **一律以学校教务处规定为准**。我们只是把「教务回了什么」
 *   按上面三种可解释的口径算一遍，并把用的是哪一种写进 [Result.formula]。
 *   所以界面上必须把 [Result.formula] 一起显示出来，不能只报一个数字。
 */
object GpaStat {

    /** 单次统计的结果。`gpa` / `weighted` 算不出来时是 **null 而不是 0.0**。 */
    data class Result(
        /** 本学期全部课程的学分之和（含挂科、缓考、免修） */
        val totalCredit: Double,
        /** 成绩达到及格线且不缓不免的学分之和 */
        val earnedCredit: Double,
        /** 按学分加权的平均绩点；没有任何一门能算出绩点时是 null */
        val gpa: Double?,
        /** 与 [gpa] 同源（加权平均分）。留这个字段是因为界面上有时要分开显示 */
        val weighted: Double?,
        /** 参与统计的课程门数（**合并同课多考次之后**的全部条目，不只是能算绩点的） */
        val count: Int,
        /** 挂科门数 */
        val failedCount: Int,
        /** 用了哪种口径的人话说明，**必须显示给用户**，不要只给数字 */
        val formula: String,
        /** 只用「教务给了绩点」的课算出的加权平均；一门都没有时是 null */
        val gpaJw: Double? = null,
        /** 只用「本地换算」的课（五分制换算 / 学分绩点反推）算出的加权平均；一门都没有时是 null */
        val gpaLocal: Double? = null,
        /** 教务口径参与加权的门数 */
        val jwCourses: Int = 0,
        /** 本地估算口径参与加权的门数 */
        val localCourses: Int = 0,
        /**
         * 两种口径**都有货**时的那一句人话；只有一种时是空串 ——
         * 那时 [gpa] 本身就是那一种，再补一句会让人以为还有别的口径。
         */
        val caliber: String = ""
    )

    /** 学分认不出时的哨兵值。**故意回负数而不是 0**：0 会让它看起来像一门「没学分的课」 */
    private const val NO_CREDIT = -1.0

    /** 这些「绩点」值表示教务没给，不能当数字用 */
    private val NO_JW = setOf("", "-", "--", "—", "无", "null", "NULL", "None")

    const val FORMULA_JW = "按教务给的绩点"
    const val FORMULA_FIVE = "按 (成绩-50)/10 换算成五分制绩点"
    const val FORMULA_XFJD = "按教务的学分绩点反推"
    const val FORMULA_NONE = "这一次没有任何一门课能算出绩点"

    /**
     * 主入口。**纯函数**：不改入参、不读外部状态、可重复调用得到同一结果。
     */
    fun compute(input: List<Grade>): Result {
        // 先把「同一门课的多条考试记录」合并（重修 / 补考 / 刷分），
        // 否则学分被算两遍、平均绩点被旧的低分拖住、挂科数也多算（见 [GradeMerge]）
        val merged = GradeMerge.byBest(input)
        val grades = merged.list

        var totalCredit = 0.0
        var earnedCredit = 0.0
        var failed = 0

        // 按学分加权的分子与分母；三种来源合在一起算一个加权平均
        var jwCredit = 0.0
        var jwSum = 0.0
        var jwCount = 0
        var fiveCredit = 0.0
        var fiveSum = 0.0
        var fiveCount = 0
        var xfjdCredit = 0.0
        var xfjdSum = 0.0
        var xfjdCount = 0
        var skipped = 0

        for (g in grades) {
            val credit = creditOf(g)
            if (credit > 0.0) totalCredit += credit

            // 缓考 / 免修：学分照算，绩点不参与，也不影响任何加权。
            // 判据在 Grade.exemptFromGpa 一处（成绩列 / 考试性质 / 课程性质三列都看），
            // 界面上的「不计入绩点」标记用的是同一个属性。
            val isDeferredOrExempt = g.exemptFromGpa
            val score = g.score
            val isFail = score?.let { it < 60.0 } ?: (g.cj.contains("不及格"))
            if (isFail) failed++
            if (!isFail && !isDeferredOrExempt && credit > 0.0) earnedCredit += credit

            // 缓考 / 免修：学分照算，绩点不参与，也不影响任何加权
            if (isDeferredOrExempt) {
                skipped++
                continue
            }
            if (isFail) continue

            val jw = jwOf(g.jd)
            if (jw != null) {
                if (credit > 0.0) {
                    jwCredit += credit
                    jwSum += jw * credit
                    jwCount++
                } else {
                    // 没学分也要算进去：至少让用户看到一门课的绩点，
                    // 但它不能进加权平均（分母 +0 会除爆），所以只计数不参与
                    jwCount++
                }
                continue
            }

            if (score != null && score >= 60.0) {
                val five = localPoint(score)
                // 学分认不出的课也要计数（至少让口径说明里出现「换算 1 门」），
                // 但它进不了加权：credit 是负数，进分母会算错
                if (credit > 0.0) {
                    fiveCredit += credit
                    fiveSum += five * credit
                }
                fiveCount++
                continue
            }

            val back = xfjdOf(g.xfjd, credit)
            if (back != null) {
                xfjdCredit += credit
                xfjdSum += back * credit
                xfjdCount++
                continue
            }

            // 到这儿说明这门课既没有可用的绩点、也没有可用分数或学分绩点
            skipped++
        }

        val gpaCredit = jwCredit + fiveCredit + xfjdCredit
        val gpaSum = jwSum + fiveSum + xfjdSum
        val hasAny = jwCount > 0 || fiveCount > 0 || xfjdCount > 0
        val gpa = if (hasAny && gpaCredit > 0.0) gpaSum / gpaCredit else null

        // 同一张表里，有的课教务给了绩点、有的只能本地换算。混在一个平均里，
        // 那个数字**既不是教务口径也不是本地口径**，保研/评优时说不清来源。
        // 所以分开各算一个，两者都有货时把两个都摆出来（见 [caliberText]）。
        val gpaJw = if (jwCredit > 0.0) jwSum / jwCredit else null
        val localCredit = fiveCredit + xfjdCredit
        val gpaLocal = if (localCredit > 0.0) (fiveSum + xfjdSum) / localCredit else null

        return Result(
            totalCredit = totalCredit,
            earnedCredit = earnedCredit,
            gpa = gpa,
            weighted = gpa,
            count = grades.size,
            failedCount = failed,
            formula = describe(jwCount, fiveCount, xfjdCount, skipped) + merged.note,
            gpaJw = gpaJw,
            gpaLocal = gpaLocal,
            jwCourses = jwCount,
            localCourses = localCourseCount(fiveCount, xfjdCount),
            caliber = caliberText(gpaJw, jwCount, gpaLocal, localCourseCount(fiveCount, xfjdCount))
        )
    }

    /**
     * 一个学期的统计。
     *
     * 与累计值走**同一份** [compute]（同一套学分/缓免/合并规则），
     * 差别只在输入被按 (学年, 学期) 切开了 —— 所以两个数字之间不会出现「口径不一样」的问题。
     */
    data class TermRow(
        val xnm: String,
        val xqm: String,
        /** 界面上直接显示的人话，例如 `2025-2026 学年 第一学期` */
        val label: String,
        val stat: Result
    )

    /**
     * 按学期分组各算一次，**最近的学期排最前**。
     *
     * 为什么要有：保研 / 评优看的是「学年绩点」与「累计绩点」两种，
     * 而 [compute] 只给累计值 —— 学生拿着一个 3.55 分不清自己这学期到底涨了还是掉了。
     * 这里不改 [compute] 的任何行为，只是把同一份输入切开各算一遍。
     *
     * 学年学期**没给**的记录单独成一组（`xnm`/`xqm` 都是空串），排在最后 ——
     * 混进任何一个真实学期都会把那个学期的绩点算错。
     */
    fun terms(input: List<Grade>): List<TermRow> {
        val groups = LinkedHashMap<String, MutableList<Grade>>()
        for (g in input) {
            val key = g.xnm.trim() + "|" + g.xqm.trim()
            groups.getOrPut(key) { mutableListOf() }.add(g)
        }
        return groups.values.map { list ->
            val xnm = list.first().xnm.trim()
            val xqm = list.first().xqm.trim()
            TermRow(xnm, xqm, Semester(xnm, xqm).label, compute(list))
        }.sortedWith(
            compareByDescending<TermRow> { startYearOf(it.xnm) }.thenByDescending { termNoOf(it.xqm) }
        )
    }

    /**
     * 「最近学期 vs 累计」那一句人话；**只有一个学期时回空串**
     * （那时两个数字必然相同，写出来只会让人以为有两套数）。
     *
     * 只说「最近学期」不说「本学期」：我们不知道教务那边现在是第几学期，
     * 数据里最新的一个学期也可能是上学期的。
     */
    fun termLine(overall: Result, rows: List<TermRow>): String {
        if (rows.size < 2) return ""
        val latest = rows.first()
        val a = latest.stat.gpa?.let { two(it) } ?: "—"
        val b = overall.gpa?.let { two(it) } ?: "—"
        return "最近学期 ${latest.label}：$a（${latest.stat.count} 门）｜累计 $b（${overall.count} 门）"
    }

    /** 学年里的起始年份（`2025-2026` → 2025）；认不出时给一个很小的数，好让它排到最后 */
    private fun startYearOf(xnm: String): Int =
        Regex("""(\d{4})""").find(xnm)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MIN_VALUE

    /** 学期序号（`1` / `第一学期` 里第一个数字）；认不出时 0，排在同学年的后面 */
    private fun termNoOf(xqm: String): Int =
        Regex("""\d+""").find(xqm)?.value?.toIntOrNull() ?: 0

    /** 本地换算口径的门数 = 五分制换算 + 学分绩点反推 */
    private fun localCourseCount(fiveCount: Int, xfjdCount: Int): Int = fiveCount + xfjdCount

    /**
     * 「两种口径」那一段人话；**只有一种口径时回空串**。
     *
     * 为什么要有：同一个学期里教务可能给一部分课绩点、另一部分不给。
     * 只报一个混算的数字，用户没法判断「3.4 到底是教务的绩点加权，还是我们按 (成绩-50)/10 估的」——
     * 这两种在保研评定上可能是两个结果。
     */
    fun caliberText(jw: Double?, jwCourses: Int, local: Double?, localCourses: Int): String {
        if (jw == null || local == null) return ""
        return "教务口径 ${two(jw)}（$jwCourses 门）｜本地估算 ${two(local)}（$localCourses 门）"
    }

    /** 两位小数（固定 ROOT locale，别让小数点跟着系统语言变） */
    private fun two(v: Double): String = String.format(java.util.Locale.ROOT, "%.2f", v)

    /**
     * 从 [Grade.xf] 解析学分。
     *
     * 教务的学分列是字符串，真实见过这些形态：`"5"`、`"2.5"`、`" 5.0"`、`"5.0分"`、`""`。
     * 用「抽第一个数字」而不是 `toDoubleOrNull`，就是为了容错后缀；
     * **认不出一律回 [NO_CREDIT]（负数），绝不回 0** —— 0 会静默让一门课不参与加权，
     * 而负数是显式的「不知道」，调用方必须自己决定怎么处理。
     */
    fun creditOf(g: Grade): Double = creditOfText(g.xf)

    /**
     * 本地五分制换算：`(成绩 - 50) / 10`，夹在 `0..5`。
     *
     * **全工程只此一份**：成绩页的加权、成绩总览的本地口径、单门课的「本地估算」都走这里。
     * 这条与 [GradeApi.pointOf] 曾经各写一套（一处查表 85→3.7、一处按公式 85→3.5），
     * 同一个学生会在两个页面看到两个「本地估算」，所以现在查表那套删掉了。
     */
    fun localPoint(score: Double): Double = ((score - 50.0) / 10.0).coerceIn(0.0, 5.0)

    /** 见 [creditOf] 的说明。公开出来是给界面单独解析用。 */
    fun creditOfText(xf: String): Double {
        val t = xf.trim()
        if (t.isEmpty()) return NO_CREDIT
        val m = Regex("""\d+(\.\d+)?""").find(t) ?: return NO_CREDIT
        val v = m.value.toDoubleOrNull() ?: return NO_CREDIT
        return if (v <= 0.0) NO_CREDIT else v
    }

    /**
     * 教务的绩点列。认不出回 null。
     * `"0"` 是**合法值**（有的学校及格线就是 0 绩点），必须与「没给」区分开。
     */
    fun jwOf(jd: String): Double? {
        val t = jd.trim()
        if (t in NO_JW) return null
        return t.toDoubleOrNull()
    }

    /**
     * 用「学分绩点」反推单门课的绩点：`xfjd / credit`。
     * 学分认不出、或结果明显不合理（负数、超过 5）时回 null。
     */
    private fun xfjdOf(xfjd: String, credit: Double): Double? {
        val t = xfjd.trim()
        if (t in NO_JW) return null
        val v = t.toDoubleOrNull() ?: return null
        if (credit <= 0.0) return null
        val g = v / credit
        if (g < 0.0 || g > 5.0) return null
        return g
    }

    /**
     * 把「用了哪几种口径」拼成一句人话。
     *
     * 为什么必须有这一句：同一个学期里，教务可能给一部分课绩点、另一部分不给。
     * 只报一个数字的话，用户看到 3.2 完全无法判断「这是教务的绩点加权，
     * 还是我们按 (成绩-50)/10 算的」—— 而这两种口径在保研评定上可能是两个结果。
     */
    private fun describe(jwCount: Int, fiveCount: Int, xfjdCount: Int, skipped: Int): String {
        val parts = ArrayList<String>(3)
        if (jwCount > 0) parts.add("$FORMULA_JW $jwCount 门")
        if (fiveCount > 0) parts.add("$FORMULA_FIVE $fiveCount 门")
        if (xfjdCount > 0) parts.add("$FORMULA_XFJD $xfjdCount 门")
        if (parts.isEmpty()) return FORMULA_NONE
        val head = parts.joinToString("，")
        return if (skipped > 0) {
            "$head；另有 $skipped 门没有可用的绩点，只计学分不计绩点"
        } else {
            head
        }
    }
}
