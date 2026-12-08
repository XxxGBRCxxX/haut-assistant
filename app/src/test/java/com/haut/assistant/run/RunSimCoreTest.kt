package com.haut.assistant.run

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **时间线的金标准**（2026-11-20）。
 *
 * ## 这是同步链条的最后一段
 * 前四段已经逐位对上了：
 *   1. 引线（53 点，差 0 米）
 *   2. 环线（120 点，差 0 米）
 *   3. 随机数（80 个数，均匀差 0、正态差 1e-16）
 *   4. 几何参数表（`docs/run-algo-params.json`）
 *
 * 这一段管的是「每一拍跑多快、走几步」—— [RunSimCore]。它是时间线的核心，
 * 上一段把随机数对齐之后，这里才有条件测。
 *
 * ## 输出什么
 * 固定种子跑 100 拍，把每拍的 `dt / speed / cadence / stepDelta / moved / elapsed`
 * 写成 `build/simcore-gold.json`。脚本侧 `_work/sd_simcore_check.js` 用自己的实现
 * 算同一串，**逐个比**。
 *
 * ## 容差
 * `1e-9`（相对量级）—— 两边都是 IEEE 754 双精度，同一串运算的差应该在 1e-13 以内；
 * 只要有一处漏取一次随机数（比如少调一次 `gauss()`），从那一拍起就整体错位，
 * 差会跳到 0.1 以上，一眼能看出来。
 */
class RunSimCoreTest {

    /** 与 `RunTrack.Mulberry32` 同一份（那边 private，这里照抄一份喂给 RunSimCore）。 */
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

    private val cfg = RunTrack.Config(seed = 20261022L)

    @Test
    fun `跑完目标距离后总步数与目标量级相符`() {
        val rng = Mulberry32(cfg.seed)
        var st = RunSimCore.State()
        var steps = 0
        var guard = 0
        while (!st.let { it.moved >= cfg.targetDistanceM } && guard < 5000) {
            val r = RunSimCore.step(cfg, st, cfg.targetDistanceM, gauss = { rng.nextGauss() })
            st = r.state
            steps += r.stepDelta
            guard++
        }
        // 2005 米、配速 335~349、步频 140~152 ⇒ 步数应该在 1600~1800 之间
        assertTrue("步数 $steps 不在合理区间", steps in 1500..1900)
        // 时长 = 距离 × 配速 ≈ 2005/1000 × 342 ≈ 686 秒
        assertTrue("时长 ${st.elapsed} 秒不在合理区间", st.elapsed in 620.0..760.0)
    }

    @Test
    fun `同一个种子跑两遍结果完全一样`() {
        fun run(): List<Double> {
            val rng = Mulberry32(cfg.seed)
            var st = RunSimCore.State()
            val out = ArrayList<Double>()
            for (i in 0 until 30) {
                val r = RunSimCore.step(cfg, st, cfg.targetDistanceM, gauss = { rng.nextGauss() })
                st = r.state
                out.add(r.speed)
            }
            return out
        }
        val a = run()
        val b = run()
        for (i in a.indices) assertEquals("第 $i 拍速度不一致", a[i], b[i], 0.0)
    }

    @Test
    fun `速度被夹在合理区间`() {
        val rng = Mulberry32(cfg.seed)
        var st = RunSimCore.State()
        for (i in 0 until 300) {
            val r = RunSimCore.step(cfg, st, cfg.targetDistanceM, gauss = { rng.nextGauss() })
            st = r.state
            assertTrue("第 $i 拍速度 ${r.speed} 超范围", r.speed in 0.0..7.5)
        }
    }

    @Test
    fun `每拍的 dt 落在抖动区间内`() {
        val rng = Mulberry32(cfg.seed)
        var st = RunSimCore.State()
        val lo = 0.72
        val hi = cfg.sampleSec * 1.28
        for (i in 0 until 200) {
            val r = RunSimCore.step(cfg, st, cfg.targetDistanceM, gauss = { rng.nextGauss() })
            st = r.state
            assertTrue("第 $i 拍 dt=${r.dt} 超出 [$lo, $hi]", r.dt in lo..hi)
        }
    }

    @Test
    fun `步数累积不会倒退`() {
        val rng = Mulberry32(cfg.seed)
        var st = RunSimCore.State()
        var total = 0
        for (i in 0 until 200) {
            val r = RunSimCore.step(cfg, st, cfg.targetDistanceM, gauss = { rng.nextGauss() })
            st = r.state
            assertTrue("第 $i 拍 stepDelta 是负数", r.stepDelta >= 0)
            total += r.stepDelta
        }
        assertTrue("200 拍总步数 $total 太少", total > 200)
    }

    /** 写出金标准给脚本侧比对。 */
    @Test
    fun `输出时间线金标准给脚本侧比对`() {
        val rng = Mulberry32(cfg.seed)
        var st = RunSimCore.State()
        val arr = JSONArray()
        for (i in 0 until 100) {
            val r = RunSimCore.step(cfg, st, cfg.targetDistanceM, gauss = { rng.nextGauss() })
            st = r.state
            arr.put(
                JSONObject()
                    .put("dt", r.dt)
                    .put("speed", r.speed)
                    .put("cadence", r.cadence)
                    .put("stepDelta", r.stepDelta)
                    .put("moved", r.state.moved)
                    .put("elapsed", r.state.elapsed)
            )
        }
        val j = JSONObject()
            .put("seed", cfg.seed)
            .put("targetDistanceM", cfg.targetDistanceM)
            .put("paceMinSec", cfg.paceMinSec)
            .put("paceMaxSec", cfg.paceMaxSec)
            .put("cadenceMin", cfg.cadenceMin)
            .put("cadenceMax", cfg.cadenceMax)
            .put("strideMinM", cfg.strideMinM)
            .put("strideMaxM", cfg.strideMaxM)
            .put("sampleSec", cfg.sampleSec)
            .put("cadenceJitter", cfg.cadenceJitter)
            .put("kmPaceJitterSec", cfg.kmPaceJitterSec)
            .put("count", 100)
            .put("steps", arr)
        val f = File("build/simcore-gold.json")
        f.parentFile?.mkdirs()
        f.writeText(j.toString(2))
        assertTrue("金标准没写出来", f.isFile && f.length() > 500)
    }
}
