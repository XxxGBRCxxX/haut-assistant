package com.haut.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 8.45.0：glob（B3）。`*` 不跨目录、`**` 跨层、`?` 单字符、`{a,b}` 二选一。 */
class GlobPlanTest {

    @Test
    fun `星号不跨目录`() {
        assertTrue(GlobPlan.match("*.kt", "Main.kt"))
        assertFalse(GlobPlan.match("*.kt", "src/Main.kt"))
    }

    @Test
    fun `双星跨目录`() {
        assertTrue(GlobPlan.match("**/*.kt", "Main.kt"))
        assertTrue(GlobPlan.match("**/*.kt", "a/b/c/Main.kt"))
        assertFalse(GlobPlan.match("**/*.kt", "a/b/c/Main.js"))
    }

    @Test
    fun `目录前缀`() {
        assertTrue(GlobPlan.match("src/*.js", "src/a.js"))
        assertFalse(GlobPlan.match("src/*.js", "src/sub/a.js"))
    }

    @Test
    fun `问号与花括号`() {
        assertTrue(GlobPlan.match("v?.txt", "v1.txt"))
        assertFalse(GlobPlan.match("v?.txt", "v12.txt"))
        assertTrue(GlobPlan.match("*.{kt,java}", "A.java"))
        assertFalse(GlobPlan.match("*.{kt,java}", "A.py"))
    }

    @Test
    fun `路径分隔符统一`() {
        assertTrue(GlobPlan.match("a/b/*.txt", "a\\b\\x.txt"))
        assertTrue(GlobPlan.match("**/*.md", "/docs/x.md"))
    }

    @Test
    fun `空 glob 不匹配任何东西`() {
        assertFalse(GlobPlan.match("", "a.txt"))
    }
}
