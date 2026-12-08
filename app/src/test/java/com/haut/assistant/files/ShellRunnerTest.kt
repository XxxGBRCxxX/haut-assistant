package com.haut.assistant.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 免 root 跑 sh 的白名单（2026-11-30）。
 *
 * 只测 `check`（纯逻辑）：真正的执行要 /system/bin/sh，单测环境里没有，
 * 所以「能跑」不在这一层验证 —— 但「不该跑的必须拦住」可以。
 */
class ShellRunnerTest {

    @Test
    fun `允许常用命令`() {
        for (s in listOf("ls", "ls -l", "cat a.txt", "echo hi", "mkdir d", "rm a.txt", "date", "du -k .")) {
            assertTrue(s, ShellRunner.check(s).isEmpty())
        }
    }

    @Test
    fun `多段脚本每段都检查`() {
        assertTrue(ShellRunner.check("ls; echo ok && cat a").isEmpty())
    }

    @Test
    fun `危险命令一律拒绝`() {
        for (s in listOf("su", "su -c id", "reboot", "pm uninstall com.x", "settings put a b", "sh -c id")) {
            assertTrue(s, ShellRunner.check(s).isNotEmpty())
        }
    }

    @Test
    fun `不许往上爬目录`() {
        assertTrue(ShellRunner.check("cat ../../databases/x.db").isNotEmpty())
    }

    @Test
    fun `带路径的命令只看命令名`() {
        assertTrue(ShellRunner.check("/system/bin/ls -l").isEmpty())
        assertTrue(ShellRunner.check("/system/bin/su").isNotEmpty())
    }

    @Test
    fun `空脚本拒绝`() {
        assertTrue(ShellRunner.check("").isNotEmpty())
        assertTrue(ShellRunner.check("   ").isNotEmpty())
    }

    @Test
    fun `前置赋值跳过`() {
        assertTrue(ShellRunner.check("FOO=1; ls").isEmpty())
    }

    @Test
    fun `run 也会先过白名单`() {
        val r = ShellRunner.run("su -c id", null, 1000L)
        assertFalse(r.ok)
        assertTrue(r.text().contains("不在允许清单"))
    }
}
