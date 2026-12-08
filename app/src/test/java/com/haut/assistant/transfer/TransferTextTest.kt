package com.haut.assistant.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TransferText] 的纯逻辑单测：这一摊要说给用户听的**每一句话**都在这里钉住。
 *
 * 这个文件的重点不是「函数算得对」，而是**话有没有说错**：
 *   - 「设备隔离」那一句是用户点名要的逐字文案，少一个字、软一个字都算没做到；
 *   - 「连不上」与「没连 WiFi」与「本机自己都没听上」是三件不同的事，
 *     绝不许塌成同一句「连接失败」；
 *   - 所有给人看的说明句里**不许有冒号**（一句人话里出现冒号，用户会以为后面还有一半），
 *     也**不许出现加密那种地址的开头**（这个服务根本不提供那一层）。
 */
class TransferTextTest {

    /** 半角双引号与冒号的判据都用字符比，免得测试自己踩上工程那条书写约定。 */
    private val colon = ':'

    @Test
    fun `设备隔离那一句是逐字要的那一句`() {
        val want = "这个 WiFi 可能开了设备隔离（同一 WiFi 下的设备互相连不上）。" +
            "换成没开隔离的 WiFi，或者用一台手机开热点、另一台连它，就能互传。"
        assertEquals(want, TransferText.ISOLATION)
    }

    @Test
    fun `隔离那一句里必须给得出照做的办法`() {
        assertTrue(TransferText.ISOLATION.contains("设备隔离"))
        assertTrue(TransferText.ISOLATION.contains("热点"))
        assertTrue(TransferText.ISOLATION.contains("换成没开隔离的 WiFi"))
    }

    @Test
    fun `地址是内网地址这件事要写清`() {
        assertEquals("只有同一个局域网里的设备能打开这个地址。", TransferText.SAME_LAN)
    }

    @Test
    fun `读不到本机地址时是那句原话`() {
        assertEquals("没读到本机 IP，可能是没连 WiFi。", TransferText.NO_IP)
        assertEquals(TransferText.NO_IP, TransferText.ipLine(null))
        assertEquals(TransferText.NO_IP, TransferText.ipLine(""))
        assertEquals(TransferText.NO_IP, TransferText.ipLine("   "))
    }

    @Test
    fun `读到地址时把它原样报出来`() {
        assertTrue(TransferText.ipLine("192.168.1.5").contains("192.168.1.5"))
    }

    @Test
    fun `地址按地址与端口拼出来`() {
        assertEquals("http://192.168.1.5:8080/", TransferText.addressUrl("192.168.1.5", 8080))
        assertEquals("http://10.0.0.2:1/", TransferText.addressUrl(" 10.0.0.2 ", 1))
    }

    @Test
    fun `没有地址或端口不成样子时不拼残缺的地址`() {
        assertNull(TransferText.addressUrl(null, 8080))
        assertNull(TransferText.addressUrl("", 8080))
        assertNull(TransferText.addressUrl("192.168.1.5", 0))
        assertNull(TransferText.addressUrl("192.168.1.5", -1))
        assertNull(TransferText.addressUrl("192.168.1.5", 70000))
    }

    @Test
    fun `二维码里只放地址不放说明句`() {
        assertEquals("http://192.168.1.5:8080/", TransferText.qrPayload("http://192.168.1.5:8080/"))
        assertEquals("http://192.168.1.5:8080/", TransferText.qrPayload("  http://192.168.1.5:8080/  "))
        assertNull(TransferText.qrPayload(null))
        assertNull(TransferText.qrPayload(""))
        assertNull(TransferText.qrPayload("192.168.1.5:8080"))
        assertNull(TransferText.qrPayload("扫我"))
    }

    @Test
    fun `自检的四种结果说的是四件不同的事`() {
        val ok = TransferText.selfCheckNote(SelfCheck.OK)
        val failed = TransferText.selfCheckNote(SelfCheck.FAILED)
        val noIp = TransferText.selfCheckNote(SelfCheck.NO_IP)
        val unknown = TransferText.selfCheckNote(SelfCheck.UNKNOWN)
        val all = listOf(ok, failed, noIp, unknown)
        assertEquals("四句话不该有重复", 4, all.toSet().size)
        assertTrue("通过了要说是本机连自己通了", ok.contains("本机"))
        assertTrue("没过要给出下一步", failed.contains("停止"))
        assertTrue("没地址那一句要接上原话", noIp.contains(TransferText.NO_IP))
        assertTrue("没开服务要说没开", unknown.contains("服务"))
    }

    @Test
    fun `自检通过也不许说别人连得上`() {
        val ok = TransferText.selfCheckNote(SelfCheck.OK)
        assertTrue("不许承诺对端", !ok.contains("别人"))
        assertTrue("不许承诺对端", !ok.contains("另一台"))
    }

    @Test
    fun `还没人来取时不许说成等待中`() {
        val none = TransferText.visitorNote(0)
        assertTrue(none.contains("还没有设备来取过"))
        assertTrue("不许说成还在连", !none.contains("等待"))
        assertTrue(TransferText.visitorNote(3).contains("3"))
    }

    @Test
    fun `探不到对端时先怀疑设备隔离并给出原话`() {
        val note = TransferText.unreachableNote("192.168.1.5")
        assertTrue(note.contains("192.168.1.5"))
        assertTrue("必须把隔离那句原话带上", note.contains(TransferText.ISOLATION))
        assertTrue("不许含糊成连接失败", !note.contains("连接失败"))
    }

    @Test
    fun `三种地址问题各有各的话`() {
        val bad = TransferText.badAddress()
        val encrypted = TransferText.encryptedAddress()
        val noPort = TransferText.noPortAddress()
        assertEquals("三句话不该有重复", 3, listOf(bad, encrypted, noPort).toSet().size)
        assertTrue(noPort.contains("端口"))
        assertTrue(encrypted.contains("加密"))
    }

    @Test
    fun `大小按档位写成人话`() {
        assertEquals(TransferText.SIZE_UNKNOWN, TransferText.sizeText(-1L))
        assertEquals("0 字节", TransferText.sizeText(0L))
        assertEquals("512 字节", TransferText.sizeText(512L))
        assertEquals("2.0 KB", TransferText.sizeText(2048L))
        assertEquals("1.0 MB", TransferText.sizeText(1024L * 1024L))
        assertEquals("1.50 GB", TransferText.sizeText(1536L * 1024L * 1024L))
    }

    @Test
    fun `对端没说多大时不报百分比`() {
        val text = TransferText.progress(2048L, -1L)
        assertTrue(text.contains("对面没说文件多大"))
        assertTrue(!text.contains("%"))
    }

    @Test
    fun `知道多大时报已下与总量`() {
        val text = TransferText.progress(2048L, 4096L)
        assertTrue(text.contains("2.0 KB"))
        assertTrue(text.contains("4.0 KB"))
    }

    @Test
    fun `存好之后要报出完整路径与大小`() {
        val path = "/storage/emulated/0/Android/data/com.haut.assistant/files/Download/a.txt"
        val text = TransferText.saved(path, 2048L)
        assertTrue(text.contains(path))
        assertTrue(text.contains("2.0 KB"))
    }

    @Test
    fun `失败那句必须把原因接上`() {
        val text = TransferText.downloadFailed("对面回的是 404")
        assertTrue(text.contains("对面回的是 404"))
        assertTrue("不许只说下载失败", text.length > "没下成。原因是 ".length)
    }

    @Test
    fun `连上之前只报在连谁不报百分比`() {
        val text = TransferText.connecting("192.168.1.5")
        assertTrue(text.contains("192.168.1.5"))
        assertTrue(!text.contains("%"))
    }

    @Test
    fun `所有给人看的说明句里都没有冒号`() {
        val texts = userFacing()
        for (text in texts) {
            assertTrue("这一句里有冒号 " + text, !text.contains(colon))
            assertTrue("这一句里有全角冒号 " + text, !text.contains('\uFF1A'))
        }
    }

    @Test
    fun `所有给人看的文字里都不出现加密地址的开头`() {
        // 这个服务不提供加密那一层，正文里出现它的开头就是让人以为我们支持
        for (text in userFacing()) {
            assertTrue("这一句里有加密地址 " + text, !text.contains("https"))
        }
    }

    /**
     * 把所有给人看的文字收成一份清单。**代入的值都取不带冒号的那种**
     * （真实路径在安卓上也不带冒号），这样「说明句没有冒号」这条判据才只考文案本身。
     */
    private fun userFacing(): List<String> = listOf(
        TransferText.ISOLATION,
        TransferText.SAME_LAN,
        TransferText.TEMPORARY,
        TransferText.NO_IP,
        TransferText.SIZE_UNKNOWN,
        TransferText.START_FAILED,
        TransferText.NOTHING_PICKED,
        TransferText.INTRO,
        TransferText.SEND_HINT,
        TransferText.QR_NOTE,
        TransferText.LIST_HINT,
        TransferText.MORE_PICK_HINT,
        TransferText.QR_FAILED,
        TransferText.RECEIVE_HINT,
        TransferText.RECEIVE_SCOPE,
        TransferText.SAVE_DIR_NOTE,
        TransferText.visitorNote(0),
        TransferText.visitorNote(3),
        TransferText.ipLine(null),
        TransferText.ipLine("192.168.1.5"),
        TransferText.selfCheckNote(SelfCheck.OK),
        TransferText.selfCheckNote(SelfCheck.FAILED),
        TransferText.selfCheckNote(SelfCheck.NO_IP),
        TransferText.selfCheckNote(SelfCheck.UNKNOWN),
        TransferText.unreachableNote("192.168.1.5"),
        TransferText.badAddress(),
        TransferText.encryptedAddress(),
        TransferText.noPortAddress(),
        TransferText.connecting("192.168.1.5"),
        TransferText.progress(2048L, -1L),
        TransferText.progress(2048L, 4096L),
        TransferText.saved("/storage/emulated/0/Download/a.txt", 2048L),
        TransferText.downloadFailed("对面回的是 404")
    )
}
