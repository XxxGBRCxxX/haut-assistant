package com.haut.assistant.xxt

/**
 * 「自测签到」用的课程链接解析（**纯逻辑**，2026-12-11 用户要求「手动发布签到，用我的学习通账号给自己发送签到」）。
 *
 * ## 为什么做这一步
 *
 * 教师账号发布签到、学生账号再去签，是唯一能在**自己手上**把「识别方式 → 提交参数 → 回包 → 列表状态」
 * 这条链走通的验证办法。发签到在网页上点两下就行，所以这里不逆向发布接口，
 * 只做一件小事：**从用户粘的课程链接里把 courseId / classId 拿出来**，再拼回同一张课程页。
 *
 * ## 链接可以是课程页，也可以是群聊页（2026-12-11 用户提议）
 *
 * 用户的原话是「可以在群聊内而不是课程发布签到验证」——群聊里发一条签到，
 * 不会惊动整门课的学生，最适合自测。所以这里**不再只认课程页**：
 * 只要是 `chaoxing.com` 的 https 地址就放行；认得出 courseid/clazzid 就顺手带上，
 * 认不出就原样打开（群聊页的地址里本来就没有这两个参数）。
 * 参数名大小写都认（`courseid` / `courseId`），但**必须是纯数字**——
 * 认出来的 id 会直接拼进 URL，混进别的字符就是另一条路径。
 */
object SelfTest {

    /** 一条课程链接里我们要的两样东西。 */
    data class Course(
        val courseId: String,
        val classId: String
    ) {
        val usable: Boolean get() = courseId.isNotBlank() && classId.isNotBlank()
    }

    private val RX_COURSE = Regex("courseid=([0-9]{3,})", RegexOption.IGNORE_CASE)
    private val RX_CLASS = Regex("(?:clazzid|classid)=([0-9]{3,})", RegexOption.IGNORE_CASE)

    /**
     * 从链接里取 id。取不到就回空串（[Course.usable] 为 false），**不猜**。
     */
    fun parse(url: String): Course {
        val t = url.trim()
        if (t.isEmpty()) return Course("", "")
        return Course(
            courseId = RX_COURSE.find(t)?.groupValues?.get(1).orEmpty(),
            classId = RX_CLASS.find(t)?.groupValues?.get(1).orEmpty()
        )
    }

    /**
     * 教师视角的课程页：把 `mycourse/stu` 换成 `mycourse/teachercourse`，其余参数照搬。
     *
     * 换路径而不是自己拼参数，是因为原链接里还有 `cpi` / `enc` / `t` 这些**一次性票据**，
     * 少一个服务端就不认；原样带过去最稳。
     */
    fun teacherUrl(url: String): String {
        val t = url.trim()
        if (t.isEmpty()) return ""
        return t.replace("/mycourse/stu", "/mycourse/teachercourse")
    }

    /**
     * 这个地址能不能直接打开（2026-12-11）。
     *
     * 只收 `https://` 且主机是 `chaoxing.com` 或其子域 —— 别的域一律不塞进带登录态的 WebView，
     * 免得把学习通 Cookie 送到不相干的站点去。
     */
    fun acceptable(url: String): Boolean {
        val t = url.trim()
        if (!t.startsWith("https://", ignoreCase = true)) return false
        val host = t.removePrefix("https://").substringBefore("/").substringBefore("?")
        return host.equals("chaoxing.com", true) || host.endsWith(".chaoxing.com", true)
    }

    /** 群聊页（地址里没有 courseid）——界面与提示按它换词。 */
    fun isGroup(url: String): Boolean = !parse(url).usable

    /** 提示语：链接认不出来时告诉人该粘哪一种。 */
    fun hint(c: Course): String = when {
        c.usable -> ""
        c.courseId.isBlank() && c.classId.isBlank() ->
            "这条链接里没有课程 id —— 群聊页也可以直接打开；要按课程签的话，粘课程页地址（…/mycourse/stu?courseid=…&clazzid=…）。"
        c.classId.isBlank() -> "链接里有 courseid，但缺 clazzid（班级 id）。从课程页复制完整地址。"
        else -> "链接里有 clazzid，但缺 courseid。从课程页复制完整地址。"
    }
}
