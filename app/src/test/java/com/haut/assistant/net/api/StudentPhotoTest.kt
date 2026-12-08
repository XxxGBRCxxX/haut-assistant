package com.haut.assistant.net.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [StudentPhoto] 的纯逻辑单测。
 *
 * 这里钉住两件事：
 * 1. 照片地址是**拿学号自己拼**出来的（不是从页面 HTML 里抠的）——
 *    真账号上 `/jwglxt/xsxxx/xsxxx_cxXsxx.html` 是 404，抠不到地址，照片就一直空白；
 * 2. 拿回来的字节**要看文件头**：类型值写错时教务可能回一个 HTML 页面（HTTP 200），
 *    只按状态码判断会把「教务没给这张照片」显示成一张错图。
 *
 * 测试名一律用反引号包起来写中文描述，**不写半角冒号与斜杠**。
 */
class StudentPhotoTest {

    private fun bytes(vararg v: Int): ByteArray {
        val out = ByteArray(v.size)
        for (i in v.indices) out[i] = v[i].toByte()
        return out
    }

    // ------------------------------------------------------------ 拼地址

    @Test
    fun `照片地址按学号与照片类型拼`() {
        // 路径是**小写 s**：2026-10-14 实测大写 S 那份回的是正方「警告提示」错误页（text/html）
        assertEquals(
            "/jwglxt/xtgl/photo_cxXszp4.html?xh_id=202600000000&zplx=rxhzp",
            StudentPhoto.url("202600000000", "rxhzp")
        )
        assertEquals("/jwglxt/xtgl/photo_cxXszp4.html", StudentPhoto.PATH)
        assertEquals(StudentPhoto.PATH, StudentPhoto.PATHS.first())
    }

    @Test
    fun `两种大小写都要试而且小写的排在前面`() {
        val all = StudentPhoto.urls("202600000000")
        assertEquals(StudentPhoto.ZPLX.size * StudentPhoto.PATHS.size, all.size)
        assertTrue(all[0].contains("photo_cxXszp4.html"))
        // 大写那份仍然留着（别的学校/别的届可能是这个写法），但排在后面
        assertTrue(all.any { it.contains("photo_cxXSzp4.html") })
        assertTrue(all.indexOfFirst { it.contains("photo_cxXSzp4.html") } >= StudentPhoto.ZPLX.size)
    }

    @Test
    fun `默认头像认得出来而真照片不会误判`() {
        // 教务那张：GIF89a、70×95、1,906 字节
        assertTrue(StudentPhoto.looksLikeDefaultAvatar(bytes(0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x46, 0x00)))
        // 大一点的 GIF 也不算默认头像（只看大小与文件头）
        assertFalse(StudentPhoto.looksLikeDefaultAvatar(ByteArray(StudentPhoto.DEFAULT_AVATAR_MAX + 1) { 0x47 }))
        // JPEG / PNG 一律不算（教务的真照片就是这两种）
        assertFalse(StudentPhoto.looksLikeDefaultAvatar(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46)))
        assertFalse(StudentPhoto.looksLikeDefaultAvatar(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertFalse(StudentPhoto.looksLikeDefaultAvatar(null))
        assertFalse(StudentPhoto.looksLikeDefaultAvatar(ByteArray(0)))
    }

    @Test
    fun `第一个参数是学号第二个参数是照片类型`() {
        // 顺序反了在真教务上会拿到「别人的照片」或者干脆 404，所以这条必须钉住
        val u = StudentPhoto.url("202600000000", "xszp")
        assertTrue(u.contains("xh_id=202600000000"))
        assertTrue(u.contains("zplx=xszp"))
        assertTrue(u.indexOf("xh_id") < u.indexOf("zplx"))
    }

    @Test
    fun `学号或照片类型空着时一个字都不拼`() {
        assertEquals("", StudentPhoto.url("", "rxhzp"))
        assertEquals("", StudentPhoto.url("   ", "rxhzp"))
        assertEquals("", StudentPhoto.url("202600000000", ""))
        assertEquals("", StudentPhoto.url("202600000000", "  "))
        assertEquals("", StudentPhoto.url("", ""))
    }

    @Test
    fun `两头的空白不算学号的一部分`() {
        assertEquals(
            StudentPhoto.url("202600000000", "rxhzp"),
            StudentPhoto.url("  202600000000  ", " rxhzp ")
        )
    }

    @Test
    fun `要试的地址按类型候选的顺序给全`() {
        val all = StudentPhoto.urls("202600000000")
        // 小写路径那一轮：类型顺序与 ZPLX 一模一样
        assertEquals(StudentPhoto.url("202600000000", "rxhzp"), all[0])
        for (i in StudentPhoto.ZPLX.indices) {
            assertEquals(StudentPhoto.ZPLX[i], all[i].substringAfter("zplx="))
        }
    }

    @Test
    fun `学号空着时一个地址都不试`() {
        assertTrue(StudentPhoto.urls("").isEmpty())
        assertTrue(StudentPhoto.urls("   ").isEmpty())
        // 入学照片必须在第一个：真账号上验过的只有它
        assertEquals("rxhzp", StudentPhoto.ZPLX.first())
    }

    @Test
    fun `类型值对应的人话`() {
        assertEquals("入学照片", StudentPhoto.labelOf("rxhzp"))
        assertEquals("学生照片", StudentPhoto.labelOf("xszp"))
        assertEquals("照片", StudentPhoto.labelOf("zp"))
        // 认不出的类型值也要给一句人话，不能回空串（界面上会出现「教务没给：」这种半截话）
        assertEquals("照片", StudentPhoto.labelOf("自己编的类型"))
    }

    // ------------------------------------------------------------ 认图片字节

    @Test
    fun `认得出常见的几种图片头`() {
        assertTrue(StudentPhoto.looksLikeImage(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10)))
        assertTrue(StudentPhoto.looksLikeImage(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A)))
        assertTrue(StudentPhoto.looksLikeImage(bytes(0x47, 0x49, 0x46, 0x38, 0x39, 0x61)))
        assertTrue(StudentPhoto.looksLikeImage(bytes(0x42, 0x4D, 0x36, 0x00)))
    }

    @Test
    fun `WebP 要够长才认`() {
        val webp = bytes(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50)
        assertTrue(StudentPhoto.looksLikeImage(webp))
        // 只有 RIFF 开头、还没读到 WEBP 四个字节时不许认（短数组也不能越界）
        assertFalse(StudentPhoto.looksLikeImage(webp.copyOfRange(0, 11)))
        assertFalse(StudentPhoto.looksLikeImage(bytes(0x52, 0x49, 0x46, 0x46)))
    }

    @Test
    fun `教务回的 HTML 页面不算照片`() {
        // 真账号上学籍页 404 时回的就是一张 HTML：<!DOCTYPE html>
        assertFalse(StudentPhoto.looksLikeImage(bytes(0x3C, 0x21, 0x44, 0x4F, 0x43, 0x54)))
        assertFalse(StudentPhoto.looksLikeImage(bytes(0x7B, 0x22, 0x6F, 0x6B, 0x22, 0x7D)))
    }

    @Test
    fun `空字节与过短的字节不认`() {
        assertFalse(StudentPhoto.looksLikeImage(null))
        assertFalse(StudentPhoto.looksLikeImage(ByteArray(0)))
        assertFalse(StudentPhoto.looksLikeImage(bytes(0xFF)))
        assertFalse(StudentPhoto.looksLikeImage(bytes(0xFF, 0xD8)))
        assertFalse(StudentPhoto.looksLikeImage(bytes(0xFF, 0xD8, 0xFF)))
    }

    @Test
    fun `三条 JPEG 头字节必须连着`() {
        assertTrue(StudentPhoto.looksLikeImage(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        // 只是碰巧以 FF D8 开头、第三个字节不是 FF 的，不是 JPEG
        assertFalse(StudentPhoto.looksLikeImage(bytes(0xFF, 0xD8, 0x00, 0x10)))
        // 三个字节的「照片」不认（与上面的「过短的字节不认」是同一条约定：
        // 真回包不可能只有三个字节，短到解不出来的东西不假装是照片）
        assertFalse(StudentPhoto.looksLikeImage(bytes(0xFF, 0xD8, 0xFF)))
    }
}
