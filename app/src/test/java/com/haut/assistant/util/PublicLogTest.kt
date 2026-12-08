package com.haut.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日志落点（`util/PublicLog.kt`）—— 2026-10-29 用户要求「把日志放到 /sdcard/haut_assistant 目录」。
 *
 * `save()` 要用 Android 的 Context / MediaStore，JVM 单测里跑不了；这里只钉**纯字符串那一层**：
 * 目录名、以及「这个路径该不该提示用户去别处取」的判断。
 */
class PublicLogTest {

    @Test
    fun `目录名就是 haut_assistant`() {
        assertEquals("haut_assistant", PublicLog.DIR_NAME)
    }

    @Test
    fun `sdcard 下的路径原样显示`() {
        val p = "/storage/emulated/0/haut_assistant/submit-snapshot.txt"
        assertEquals(p, PublicLog.hintOf(p))
    }

    @Test
    fun `下载目录里的也原样显示`() {
        val p = "Download/haut_assistant/netlog-20261029-190000.txt"
        assertEquals(p, PublicLog.hintOf(p))
    }

    @Test
    fun `私有目录要提示需要 adb 或分享`() {
        val p = "/data/user/0/com.haut.assistant/files/submit-snapshot.txt"
        assertTrue(PublicLog.hintOf(p).contains("应用私有目录"))
        assertTrue(PublicLog.hintOf(p).contains("adb"))
    }

    @Test
    fun `空路径不冒充成功`() {
        assertTrue(PublicLog.hintOf("").contains("没写成功"))
    }
}
