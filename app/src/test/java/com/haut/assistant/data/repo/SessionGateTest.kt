package com.haut.assistant.data.repo

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「拿到会话」只许有一份实现 —— 这条用**源码扫描**钉住。
 *
 * 为什么值得写测试：`ExamCheck` 与 `GradeCheck` 曾经各抄了一份完全相同的 20 行 `sessionFor`，
 * 两份都编译得过、都跑得动，错法只在「以后有人改了其中一份」时才出现，
 * 而那时用户看到的是「考试提醒能自动重登、成绩提醒永远说登录过期」。
 * 这种错没有编译期信号，只能靠这条扫描兜住。
 */
class SessionGateTest {

    private fun file(rel: String): File {
        // 单测的工作目录是 app/（Gradle 的默认 workingDir），源码树在 app/../app/src 下，
        // 所以从当前目录往上找，最多退到含 settings.gradle 的仓库根。
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f
            if (File(dir, "settings.gradle").isFile || File(dir, "settings.gradle.kts").isFile) break
            dir = dir.parentFile
        }
        throw AssertionError("找不到源码文件：$rel（user.dir=" + System.getProperty("user.dir") + "）")
    }

    private fun read(rel: String): String = file(rel).readText(Charsets.UTF_8)

    @Test
    fun `两个后台检查都只委托给人的会话门`() {
        for (rel in listOf(
            "src/main/java/com/haut/assistant/exam/ExamCheck.kt",
            "src/main/java/com/haut/assistant/data/repo/GradeCheck.kt"
        )) {
            val text = read(rel)
            assertTrue("$rel 里没有 SessionGate.open", text.contains("SessionGate.open(ctx, accountId, forceLogin)"))
            // 那条规则里最关键的一步：从保险柜取密码 → 只有 SessionGate 能出现
            assertFalse("$rel 又自己取密码了", text.contains("CredentialVault.load("))
            assertFalse("$rel 又自己登录了", text.contains("LoginApi(session).login("))
            assertFalse("$rel 又自己开 Cookie 罐了", text.contains("AccountCookieJar()"))
        }
    }

    @Test
    fun `会话门里那三步的顺序没被调换`() {
        val text = read("src/main/java/com/haut/assistant/data/repo/SessionGate.kt")
        val mem = text.indexOf("sessions.session(accountId)")
        val jar = text.indexOf("SessionRepo.load(ctx, accountId, jar)")
        val vault = text.indexOf("CredentialVault.load(")
        val login = text.indexOf("LoginApi(session).login(")
        assertTrue("内存会话在最前", mem in 0 until jar)
        assertTrue("Cookie 罐在保险柜之前", jar in 0 until vault)
        assertTrue("保险柜在登录之前", vault in 0 until login)
        // forceLogin 只挡前两步（内存会话 / Cookie 罐），**不许连「取密码」那一步一起挡掉** ——
        // 否则会话过期一次就再也救不回来，后台检查会永久停在「登录过期」。
        // 判据就是「forceLogin 只出现在两处 if 里」：多一处就说明它把后面某一步也挡掉了。
        // 不逐行比对上下文，是因为「往前看三行」这种写法会被空行与换行符骗过去（实测踩过）。
        val lines = text.lines()
        assertEquals(
            "forceLogin 应当只挡前两步，不许再多挡一处",
            2,
            lines.count { it.contains("if (!forceLogin") }
        )
        // 取密码那一步必须真的在文件里（上面两条守卫之外无条件执行）
        assertTrue("取密码那一步不见了", text.contains("CredentialVault.load("))
    }
}
