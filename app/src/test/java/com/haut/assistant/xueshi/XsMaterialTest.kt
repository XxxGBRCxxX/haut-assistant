package com.haut.assistant.xueshi

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 材料按类落盘（2026-11-30 第二批）。
 *
 * 这一批的坑都在「文件真的写到哪儿、叫什么名字」上，所以这里用**真的临时目录**验，
 * 不用 mock —— 目录层级与序号命名错了，用户在文件管理器里第一眼就能看出来。
 */
class XsMaterialTest {

    private fun tmp(): File = Files.createTempDirectory("xsmat").toFile()

    private fun jpeg(): ByteArray = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00, 0x01)

    private fun png(): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00
    )

    // ------------------------------------------------------------ 类型识别

    @Test
    fun `按字节头认得出四种常见图片`() {
        assertEquals("jpg", XsMaterial.extOfBytes(jpeg()))
        assertEquals("png", XsMaterial.extOfBytes(png()))
        assertEquals("gif", XsMaterial.extOfBytes("GIF89a....".toByteArray(Charsets.US_ASCII)))
        val webp = "RIFF".toByteArray(Charsets.US_ASCII) + ByteArray(4) +
            "WEBP".toByteArray(Charsets.US_ASCII) + ByteArray(4)
        assertEquals("webp", XsMaterial.extOfBytes(webp))
        val heic = ByteArray(4) + "ftypheic".toByteArray(Charsets.US_ASCII) + ByteArray(4)
        assertEquals("heic", XsMaterial.extOfBytes(heic))
    }

    @Test
    fun `认不出的字节回空串而不是瞎猜`() {
        assertEquals("", XsMaterial.extOfBytes(null))
        assertEquals("", XsMaterial.extOfBytes(ByteArray(0)))
        assertEquals("", XsMaterial.extOfBytes("hello world".toByteArray(Charsets.US_ASCII)))
        // 只有前两个字节能对上 JPEG 也不行，必须三个字节都对
        assertEquals("", XsMaterial.extOfBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }

    @Test
    fun `文件名里的扩展名只认图片`() {
        assertEquals("jpg", XsMaterial.extOfName("团日活动1.JPG"))
        assertEquals("jpg", XsMaterial.extOfName("a.jpeg"))
        assertEquals("png", XsMaterial.extOfName("截图.png"))
        assertEquals("heic", XsMaterial.extOfName("IMG_0001.heif"))
        assertEquals("", XsMaterial.extOfName("存档.zip"))
        assertEquals("", XsMaterial.extOfName("没有扩展名"))
        assertEquals("", XsMaterial.extOfName("以点结尾."))
    }

    @Test
    fun `扩展名先看字节再看文件名最后才用默认值`() {
        // 相册里叫 jpg，其实是 PNG：按字节存成 .png
        assertEquals("png", XsMaterial.extFor(png(), "IMG_1.jpg"))
        // 字节认不出（比如加密相册的缩略图），退回文件名
        assertEquals("webp", XsMaterial.extFor(ByteArray(0), "a.webp"))
        // 两边都认不出：给一个能打开的默认值，不留没有扩展名的文件
        assertEquals(XsMaterial.DEFAULT_EXT, XsMaterial.extFor(null, "什么都没有"))
    }

    // ------------------------------------------------------------ 目录与命名

    @Test
    fun `序号从一并带扩展名`() {
        assertEquals("1.jpg", XsMaterial.fileNameOf(1, "jpg"))
        assertEquals("3.png", XsMaterial.fileNameOf(3, "png"))
        // 传 0 或负数也当第一张，绝不生成 0.jpg
        assertEquals("1.jpg", XsMaterial.fileNameOf(0, "jpg"))
        assertEquals("1.jpg", XsMaterial.fileNameOf(-5, ""))
    }

    @Test
    fun `目录是六大类下面一条活动一个文件夹`() {
        val root = tmp()
        val dir = XsMaterial.dirOf(root, XsCategory.IDEOLOGY, "团日活动七一讲话1学时")
        assertEquals(
            "思想政治与道德素养类/团日活动七一讲话1学时",
            dir.relativeTo(root).invariantSeparatorsPath
        )
    }

    @Test
    fun `类别里不许出现的字符会被换成下划线`() {
        val root = tmp()
        val dir = XsMaterial.dirOf(root, "无法确定", "A/B:1学时")
        assertTrue(dir.relativeTo(root).invariantSeparatorsPath.contains("A_B_1学时"))
    }

    @Test
    fun `写进去的图能原样读回来且落在对应文件夹`() {
        val root = XsStoreRoot()
        val bytes = jpeg()
        val path = XsMaterial.save(root.dir, XsCategory.ART, "校庆音乐会2学时", 2, bytes, "IMG_0002.jpg")
        assertNotNull(path)
        val f = File(path!!)
        assertTrue("文件没写出来", f.isFile)
        assertEquals(bytes.size.toLong(), f.length())
        assertEquals("2.jpg", f.name)
        val rel = requireNotNull(f.parentFile).relativeTo(root.dir).invariantSeparatorsPath
        assertEquals("文体艺术与身心发展类/校庆音乐会2学时", rel)
        assertTrue(f.readBytes().contentEquals(bytes))
    }

    @Test
    fun `空内容不写文件`() {
        val root = XsStoreRoot()
        assertNull(XsMaterial.save(root.dir, XsCategory.TECH, "材料创新大赛3学时", 1, ByteArray(0)))
    }

    // ------------------------------------------------------------ 收空目录

    @Test
    fun `只收空文件夹非空的一动不动`() {
        val root = tmp()
        val keepDir = File(root, "文体艺术与身心发展类/校庆音乐会2学时").apply { mkdirs() }
        File(keepDir, "1.jpg").writeBytes(jpeg())
        val emptyInner = File(root, "思想政治与道德素养类/团日活动1学时").apply { mkdirs() }
        assertTrue(emptyInner.isDirectory)

        val removed = XsMaterial.pruneEmpty(root)

        assertTrue("空的那条该被收掉", !emptyInner.exists())
        assertTrue("有图的那条不许动", keepDir.isDirectory)
        assertTrue(File(keepDir, "1.jpg").isFile)
        assertTrue("根目录自己不许删", root.isDirectory)
        assertTrue("至少删掉两层（活动文件夹 + 空的类文件夹）", removed >= 2)
    }

    @Test
    fun `根目录不存在时不炸`() {
        assertEquals(0, XsMaterial.pruneEmpty(File(tmp(), "并没有这个目录")))
    }

    /** 包一层，单纯为了让测试里 `.dir` 读起来像界面上那个 imageDir(ctx)。 */
    private class XsStoreRoot {
        val dir: File = Files.createTempDirectory("xsimg").toFile()
    }

    // ------------------------------------------------------------ 与切条那一层对齐

    @Test
    fun `文件夹名与条目那边的写法一致`() {
        val d = XsAuto.Draft(XsCategory.ART, "校庆音乐会", 2.0)
        assertEquals("校庆音乐会2学时", XsAuto.folderNameOf(d))
        // 学时没填时按 0 算：这种条目本来也进不了库，名字只是给人看的
        assertEquals("没填学时0学时", XsAuto.folderNameOf(XsAuto.Draft(XsCategory.UNKNOWN, "没填学时", null)))
        // 与 XsEntry.folderName 同一个规则
        val e = XsEntry(id = "x", category = XsCategory.ART, title = "校庆音乐会", hours = 2.0)
        assertEquals(e.folderName, XsAuto.folderNameOf(d))
    }

    @Test
    fun `写盘失败的条目不该把材料数说得像成功`() {
        val d = XsAuto.Draft(XsCategory.TECH, "材料创新大赛", 3.0, listOf("a.jpg"))
        val e = XsAuto.entryOf(d, emptyList())
        assertNotNull(e)
        assertTrue("要说清材料没写进去", e!!.note.contains("没写进手机"))
        assertFalse(e.note.contains("1 份材料）"))
    }
}
