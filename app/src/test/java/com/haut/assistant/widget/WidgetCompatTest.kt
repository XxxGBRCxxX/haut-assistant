package com.haut.assistant.widget

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 桌面小组件的「小米能搜到」几条硬规矩，钉在源码文本上。
 *
 * ## 为什么要用读源码的方式测
 * 这几条全是**清单与 XML 里的声明**：`exported`、开机广播、`previewImage`、`minWidth`。
 * 它们在真机上出问题的表现是「MIUI 的小部件列表里根本搜不到这个组件」——
 * 没有崩溃、没有日志、单测也构造不出一个小米桌面，所以只能反过来盯住声明本身。
 * 用户给的那份小米适配文档里，能被机械核对的正是下面这几条。
 *
 * 路径相对 app 模块与工程根各试一次（Gradle 跑单测时两种工作目录都见过）；
 * 找不到就抛出来，不静默跳过 —— 静默跳过等于这条断言从来没跑过。
 */
class WidgetCompatTest {

    private fun source(pathFromApp: String): String {
        val candidates = listOf(File(pathFromApp), File("../$pathFromApp"))
        for (f in candidates) {
            if (f.isFile) return f.readText()
        }
        throw IllegalStateException("找不到源码文件，试过：" + candidates.joinToString(" 与 "))
    }

    /** 在 res 的各个 drawable 目录里找有没有这个名字的资源（png / xml 都算） */
    private fun drawableExists(name: String): Boolean {
        val dirs = listOf(
            "src/main/res/drawable",
            "src/main/res/drawable-nodpi",
            "src/main/res/drawable-v24",
            "src/main/res/mipmap-anydpi-v26",
            "src/main/res/mipmap-hdpi",
            "src/main/res/mipmap-xhdpi",
            "src/main/res/mipmap-xxhdpi",
            "src/main/res/mipmap-xxxhdpi"
        )
        for (d in dirs) {
            val roots = listOf(File(d), File("../$d"))
            for (root in roots) {
                if (!root.isDirectory) continue
                val hit = root.listFiles()?.any { it.name.startsWith(name + ".") } ?: false
                if (hit) return true
            }
        }
        return false
    }

    private val manifest: String by lazy { source("src/main/AndroidManifest.xml") }

    private val infos: List<Pair<String, String>> by lazy {
        listOf(
            "gongda_widget_info.xml" to source("src/main/res/xml/gongda_widget_info.xml"),
            "gongda_widget_now_info.xml" to source("src/main/res/xml/gongda_widget_now_info.xml"),
            "gongda_widget_overview_info.xml" to source("src/main/res/xml/gongda_widget_overview_info.xml")
        )
    }

    /** 清单里所有带 APPWIDGET_UPDATE 的 receiver 段 */
    private fun widgetReceivers(): List<String> =
        Regex("<receiver[\\s\\S]*?</receiver>")
            .findAll(manifest)
            .map { it.value }
            .filter { it.contains("android.appwidget.action.APPWIDGET_UPDATE") }
            .toList()

    @Test
    fun `两个小组件都在清单里显式声明 exported 与换包广播`() {
        val receivers = widgetReceivers()
        assertEquals(3, receivers.size)
        for (r in receivers) {
            // 少了 exported，小米桌面在枚举可添加的组件时会直接把它过滤掉
            assertTrue(
                "有一个小组件 receiver 没写 android:exported=\"true\"：" + r.take(200),
                r.contains("android:exported=\"true\"")
            )
            // 应用换包（升级）之后要重新算一遍，否则桌面上那块会一直显示旧内容
            assertTrue(
                "有一个小组件 receiver 没监听 MY_PACKAGE_REPLACED：" + r.take(200),
                r.contains("android.intent.action.MY_PACKAGE_REPLACED")
            )
            assertTrue(
                "有一个小组件 receiver 没给 provider 的 meta-data：" + r.take(200),
                r.contains("android.appwidget.provider")
            )
        }
    }

    @Test
    fun `清单里有开机广播权限`() {
        assertTrue(manifest.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
    }

    @Test
    fun `两份小组件信息都给了预览图 而且那张图真的在`() {
        for ((name, text) in infos) {
            val m = Regex("android:previewImage=\"@(drawable|mipmap)/([A-Za-z0-9_]+)\"").find(text)
            assertTrue("$name 没写 android:previewImage（小米的小部件选择器只认它）", m != null)
            val res = m!!.groupValues[2]
            assertTrue("$name 指向的预览图 $res 在 res 里找不到", drawableExists(res))
        }
    }

    @Test
    fun `小组件宽度不低于 100dp 且分类是桌面`() {
        for ((name, text) in infos) {
            val m = Regex("android:minWidth=\"(\\d+)dp\"").find(text)
            assertTrue("$name 没写 android:minWidth", m != null)
            val w = m!!.groupValues[1].toInt()
            assertTrue("$name 的 minWidth=$w dp 小于 100dp，小米会认为放不下", w >= 100)
            assertTrue("$name 必须声明 home_screen 分类", text.contains("home_screen"))
        }
    }

    @Test
    fun `不许出现小米不认的动态特性与动态列表控件`() {
        for ((name, text) in infos) {
            assertTrue(
                "$name 里出现了 widgetFeatures —— Android 12 专属特性，小米桌面会因此不列这个组件",
                !text.contains("widgetFeatures")
            )
        }
        // 组件布局必须是纯基础 View：动态列表（RemoteViewsAdapter 那一套）在小米桌面上不可靠
        val layouts = listOf(
            "src/main/res/layout/widget_timetable.xml",
            "src/main/res/layout/widget_timetable_small.xml",
            "src/main/res/layout/widget_timetable_large.xml",
            "src/main/res/layout/widget_course_now.xml"
        )
        for (p in layouts) {
            val text = source(p)
            for (bad in listOf("RemoteViewsAdapter", "ListView", "StackView", "GridView")) {
                assertTrue("$p 里出现了 $bad，动态列表组件在小米桌面上不可靠", !text.contains(bad))
            }
        }
    }
}
