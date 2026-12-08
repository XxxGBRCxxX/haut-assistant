package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **随机数发生器的金标准**（2026-11-20）。
 *
 * ## 为什么时间层卡在这一步
 * 几何层（引线 + 环线）已经两侧逐点一致了，差值是零。但时间层一直同步不了，
 * 根子是**随机数**：App 的 `RunTrack.simulate` 每一拍都在用 `rng.nextGauss()`
 * 抖速度、抖步频、抖 GPS 噪声，而脚本用的是另一套 `rnd()` / `gauss()`。
 * 随机数不同，后面所有算出来的位置、步数、配速就全都不同。
 *
 * App 用的是 [RunTrack] 内部的 `Mulberry32` —— **自实现**，不是 `java.util.Random`，
 * 所以它**可以跨语言复现**（JS 用 `Math.imul` + `>>> 0` 就能逐位对上）。
 *
 * ## 这个测试干什么
 * 把 `Mulberry32` 在固定 seed 下的前 40 个输出写成 `build/rng-gold.json`，
 * 脚本侧 `_work/sd_rng_check.js` 用自己的实现算一遍、**逐个比**。
 *
 * 差值容差取 `1e-15` —— 两边都是 IEEE 754 双精度，同一个式子的差应该在 1e-16 量级；
 * 只要有一处少写 `>>> 0`（或 `and 0xFFFFFFFF`），就会差到 1e-3 以上，一眼看得出来。
 *
 * ## 为什么用 0x12345678 这个 seed
 * 它既不是 0 也不是 1，高位有内容 —— 能测出「忘记把 64 位截成 32 位」这类错。
 * `20261022`（App 的默认 seed）也测一组，防止「小 seed 对了、大 seed 错」。
 */
class RunRngTest {

    /** 与 `RunTrack.Mulberry32` 同一份实现（那边是 private，这里照抄一份用来生成金标准）。 */
    private class Mulberry32(seed: Long) {
        private var state: Long = seed and 0xFFFFFFFFL

        fun next(): Double {
            state += 0x6D2B79F5L
            var t = state
            t = (t xor (t ushr 15)) * (t or 1L)
            t = t xor (t + (t xor (t ushr 7)) * (t or 61L))
            return (((t xor (t ushr 14)) and 0xFFFFFFFFL).toDouble()) / 4294967296.0
        }

        fun nextGauss(): Double {
            var u = next()
            if (u < 1e-12) u = 1e-12
            val v = next()
            return Math.sqrt(-2.0 * Math.log(u)) * Math.cos(2 * Math.PI * v)
        }
    }

    private fun dump(seed: Long, n: Int): JSONObject {
        val r = Mulberry32(seed)
        val arr = JSONArray()
        for (i in 0 until n) arr.put(r.next())
        val g = Mulberry32(seed)
        val gArr = JSONArray()
        for (i in 0 until n) gArr.put(g.nextGauss())
        return JSONObject()
            .put("seed", seed)
            .put("count", n)
            .put("uniform", arr)
            .put("gauss", gArr)
    }

    @Test
    fun `同一个种子出同一串数`() {
        val a = Mulberry32(20261022L)
        val b = Mulberry32(20261022L)
        for (i in 0 until 20) {
            assertEquals(a.next(), b.next(), 0.0)
        }
    }

    @Test
    fun `输出落在零到一之间`() {
        val r = Mulberry32(0x12345678L)
        for (i in 0 until 200) {
            val v = r.next()
            assertTrue("第 $i 个输出 $v 不在 [0,1)", v >= 0.0 && v < 1.0)
        }
    }

    @Test
    fun `不同种子出不同串`() {
        val a = Mulberry32(1L)
        val b = Mulberry32(2L)
        var same = 0
        for (i in 0 until 20) if (a.next() == b.next()) same++
        assertTrue("两个种子出了 $same 个相同值，随机性有问题", same < 3)
    }

    @Test
    fun `正态分布均值接近零`() {
        val r = Mulberry32(20261022L)
        var sum = 0.0
        val n = 2000
        for (i in 0 until n) sum += r.nextGauss()
        val mean = sum / n
        // 2000 个标准正态的均值标准误约 0.022，容差给 0.12 足够宽松
        assertTrue("均值 $mean 偏离 0 太远", Math.abs(mean) < 0.12)
    }

    /** 写出金标准给脚本侧比对。 */
    @Test
    fun `输出随机数金标准给脚本侧比对`() {
        val j = JSONObject()
        j.put("a", dump(0x12345678L, 40))
        j.put("b", dump(20261022L, 40))
        val f = File("build/rng-gold.json")
        f.parentFile?.mkdirs()
        f.writeText(j.toString(2))
        assertTrue("金标准没写出来", f.isFile && f.length() > 200)
    }
}
