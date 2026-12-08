package com.haut.assistant.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 钉住「学校常用软件」那张清单与 `AndroidManifest.xml` 里的 `<queries>` 不许走散。
 *
 * 为什么要这条：Android 11 起查「这个包装没装」要先在清单里声明过包名。声明漏了不会报错，
 * 只会让**装了的软件被说成没装** —— 界面照样能点、也能退到商店，但说的是假话。
 * 而清单在 `app/src/main/` 下，改清单的人未必记得去改 [SchoolAppsText]。
 */
class SchoolAppsManifestTest {

    private fun manifestText(): String {
        val rel = "app/src/main/AndroidManifest.xml"
        val file = listOf(File(rel), File("../$rel")).firstOrNull { it.isFile }
            ?: throw AssertionError("找不到 $rel，测试的工作目录可能不对")
        return file.readText()
    }

    @Test
    fun `清单里把每个候选包名都声明了`() {
        val text = manifestText()
        val missing = SchoolAppsText.apps
            .flatMap { app -> app.packages.map { app.name to it } }
            .filter { (_, pkg) -> !text.contains("<package android:name=\"$pkg\" />") }
            .map { (name, pkg) -> "$name 的 $pkg" }
        assertTrue(
            "这些包名没写进清单的 <queries>，装了也会被当成没装：$missing",
            missing.isEmpty()
        )
    }

    @Test
    fun `清单里有一段查询声明而且在应用声明之前`() {
        val text = manifestText()
        val queries = text.indexOf("<queries>")
        val application = text.indexOf("<application")
        assertTrue("清单里没有 <queries> 段", queries >= 0)
        assertTrue("清单里没有 <application>", application >= 0)
        assertTrue("Android 要求 <queries> 是 <manifest> 的直接子元素，必须写在 <application> 之前", queries < application)
    }

    @Test
    fun `查证过的那些商店包名也都在清单里`() {
        val text = manifestText()
        val missing = SchoolAppsText.apps
            .map { it.name to it.storePackage }
            // 「充话费」认不出运营商时 storePackage 是空串（那一支走商店搜索页，
            // 不指向任何一家），空串当然不该去清单里找。
            .filter { (_, pkg) -> pkg.isNotBlank() }
            .filter { (_, pkg) -> !text.contains("<package android:name=\"$pkg\" />") }
            .map { (name, pkg) -> "$name 的 $pkg" }
        assertTrue("送去商店用的包名也得能查到，否则「打开」那一步会误判：$missing", missing.isEmpty())
    }

    /**
     * 「充话费」三条支路各自的候选包名也必须声明。
     *
     * 这条单独拎出来是因为那张卡不是从 `apps` 里逐条来的：`apps` 里放的是
     * `phoneBillApp(Carrier.UNKNOWN)`，它的 `packages` 是三家的全集，
     * 但用户真用起来时按 `carrierPackages(运营商)` 挑 —— 少声明一个（比如
     * 电信那个 `com.ct.client`），电信用户就会被画成「没装」。
     */
    @Test
    fun `充话费三家营业厅的候选包名都在清单里`() {
        val text = manifestText()
        val missing = Carrier.entries
            .flatMap { carrier -> SchoolAppsText.carrierPackages(carrier).map { carrier to it } }
            .filter { (_, pkg) -> !text.contains("<package android:name=\"$pkg\" />") }
            .map { (carrier, pkg) -> "${SchoolAppsText.carrierName(carrier)} 的 $pkg" }
        assertTrue("充话费要按运营商认「装了没」，这些包名缺一个就会把装了的说成没装：$missing", missing.isEmpty())
    }
}
