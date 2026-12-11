package com.haut.assistant.xxt

import com.haut.assistant.net.api.XxtSignApi
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 群聊签到的两个地址（2026-12-11，参考 cxOrz/chaoxing-signin 的 `CHAT_GROUP`）。
 *
 * 这两个 URL 是「群聊里没有课程 id」时唯一的入口，参数错一个就会被服务端当成课程签到。
 */
class XxtChatSignTest {

    @Test
    fun chatPreUrlCarriesGroupMarkers() {
        val u = XxtSignApi.chatPreUrl("1234567", "467410769", chatId = "888", tuid = "999")
        assertTrue(u.startsWith("https://mobilelearn.chaoxing.com/sign/preStuSign?"))
        assertTrue(u.contains("activeId=1234567"))
        assertTrue(u.contains("uid=467410769"))
        // 这四个「像占位符」的值正是服务端识别群聊的判据，不能省
        assertTrue(u.contains("courseId=null"))
        assertTrue(u.contains("classId=0"))
        assertTrue(u.contains("atype=null"))
        assertTrue(u.contains("appType=0"))
        assertTrue(u.contains("chatId=888"))
        assertTrue(u.contains("tid=999"))
    }

    @Test
    fun chatPreUrlWithoutChatIdStillValid() {
        val u = XxtSignApi.chatPreUrl("42", "7")
        assertTrue(u.contains("chatId=&"))
        assertTrue(u.contains("tid=&atype=null"))
    }

    @Test
    fun chatSignUrlIsTheSignPathNotPptSign() {
        val u = XxtSignApi.chatSignUrl("1234567", "467410769")
        assertTrue(u.startsWith("https://mobilelearn.chaoxing.com/sign/stuSignajax?"))
        assertTrue(!u.contains("/pptSign/"))
        assertTrue(u.contains("activeId=1234567"))
        assertTrue(u.contains("uid=467410769"))
        assertTrue(u.endsWith("clientip="))
    }

    @Test
    fun chatSignUrlDoesNotPretendToBeCourseSign() {
        val u = XxtSignApi.chatSignUrl("9", "7")
        // 群聊接口一旦带上课程参数就会被判成课程签到
        assertTrue(!u.contains("courseId="))
        assertTrue(!u.contains("classId="))
    }
}
