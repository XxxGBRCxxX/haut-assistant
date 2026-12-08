package com.haut.assistant.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 8.35.0：工程体检（离线可查「结构对不对」，真编译不在手机上下放）。
 */
class ProjectCheckTest {

    private fun all(vararg yes: String): (String) -> Boolean {
        val set = yes.toSet()
        return { it in set }
    }

    private fun texts(vararg kv: Pair<String, String>): (String) -> String? {
        val m = kv.toMap()
        return { m[it] }
    }

    @Test
    fun `认工程类型`() {
        assertEquals(ProjectCheck.Kind.FLUTTER, ProjectCheck.detect(listOf("pubspec.yaml", "lib")))
        assertEquals(ProjectCheck.Kind.DOTNET, ProjectCheck.detect(listOf("App.csproj", "src")))
        assertEquals(ProjectCheck.Kind.ANDROID, ProjectCheck.detect(listOf("gradlew", "app")))
        assertEquals(ProjectCheck.Kind.NODE, ProjectCheck.detect(listOf("package.json", "src")))
        assertEquals(ProjectCheck.Kind.PYTHON, ProjectCheck.detect(listOf("pyproject.toml")))
        assertEquals(ProjectCheck.Kind.UNKNOWN, ProjectCheck.detect(listOf("readme.md")))
    }

    @Test
    fun `Android 缺清单要报要修`() {
        val f = ProjectCheck.checks(
            ProjectCheck.Kind.ANDROID,
            all("settings.gradle", "gradlew", "app/build.gradle"),
            texts("app/build.gradle" to "android { applicationId 'x' versionCode 1 compileSdk 34 }")
        )
        assertTrue(f.any { it.level == ProjectCheck.Level.BAD && it.text.contains("AndroidManifest") })
    }

    @Test
    fun `Android 完整时不报问题`() {
        val f = ProjectCheck.checks(
            ProjectCheck.Kind.ANDROID,
            all(
                "settings.gradle", "gradlew", "app/build.gradle",
                "app/src/main/AndroidManifest.xml", "local.properties"
            ),
            texts("app/build.gradle" to "applicationId 'x' versionCode 1 compileSdk 34")
        )
        assertEquals(0, f.count { it.level == ProjectCheck.Level.BAD })
        assertTrue(f.any { it.text.contains("local.properties") })
    }

    @Test
    fun `Flutter 没平台目录就不能打包`() {
        val f = ProjectCheck.checks(
            ProjectCheck.Kind.FLUTTER,
            all("pubspec.yaml", "lib/main.dart"),
            texts("pubspec.yaml" to "name: x\nenvironment:\n  sdk: '>=3.0.0'")
        )
        assertTrue(f.any { it.level == ProjectCheck.Level.BAD && it.text.contains("平台目录") })
        assertTrue(f.any { it.text.contains(".dart_tool") })
    }

    @Test
    fun `dotnet 缺 TargetFramework 直接失败`() {
        val f = ProjectCheck.checks(
            ProjectCheck.Kind.DOTNET,
            all("__any_csproj__"),
            texts("__any_csproj__" to "<Project Sdk=\"Microsoft.NET.Sdk\"><PropertyGroup></PropertyGroup></Project>")
        )
        assertTrue(f.any { it.level == ProjectCheck.Level.BAD && it.text.contains("TargetFramework") })
    }

    @Test
    fun `dotnet 的 WPF 要提示只能在 Windows 打`() {
        val f = ProjectCheck.checks(
            ProjectCheck.Kind.DOTNET,
            all("__any_csproj__"),
            texts("__any_csproj__" to "<TargetFramework>net8.0-windows</TargetFramework><UseWPF>true</UseWPF>")
        )
        assertTrue(f.any { it.text.contains("Windows") })
        assertEquals(0, f.count { it.level == ProjectCheck.Level.BAD })
    }

    @Test
    fun `node 缺锁文件与测试脚本只是注意`() {
        val f = ProjectCheck.checks(
            ProjectCheck.Kind.NODE,
            all("package.json"),
            texts("package.json" to "{\"name\":\"x\"}")
        )
        assertEquals(0, f.count { it.level == ProjectCheck.Level.BAD })
        assertTrue(f.any { it.text.contains("锁文件") })
        assertTrue(f.any { it.text.contains("test 脚本") })
    }

    @Test
    fun `认不出类型时给一句人话`() {
        val f = ProjectCheck.checks(ProjectCheck.Kind.UNKNOWN, { false }, { null })
        assertEquals(1, f.size)
        assertEquals(ProjectCheck.Level.BAD, f[0].level)
        assertTrue(f[0].text.contains("认不出"))
    }

    @Test
    fun `汇总与行首标记`() {
        val f = listOf(
            ProjectCheck.Finding(ProjectCheck.Level.BAD, "坏"),
            ProjectCheck.Finding(ProjectCheck.Level.WARN, "注意"),
            ProjectCheck.Finding(ProjectCheck.Level.OK, "好")
        )
        assertEquals("1 个要修 · 1 个注意 · 1 个正常", ProjectCheck.summary(f))
        assertTrue(ProjectCheck.line(f[0]).startsWith("· ✗"))
        assertTrue(ProjectCheck.line(f[1]).startsWith("· !"))
        assertTrue(ProjectCheck.line(f[2]).startsWith("· ✓"))
    }

    @Test
    fun `每种工程都给了打包命令`() {
        assertTrue(ProjectCheck.buildHint(ProjectCheck.Kind.ANDROID).contains("gradlew"))
        assertTrue(ProjectCheck.buildHint(ProjectCheck.Kind.FLUTTER).contains("flutter build"))
        assertTrue(ProjectCheck.buildHint(ProjectCheck.Kind.DOTNET).contains("dotnet"))
        assertTrue(ProjectCheck.buildHint(ProjectCheck.Kind.NODE).contains("npm"))
        assertTrue(ProjectCheck.buildHint(ProjectCheck.Kind.PYTHON).contains("unittest"))
    }
}
