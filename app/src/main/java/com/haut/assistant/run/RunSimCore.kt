package com.haut.assistant.run

/**
 * **时间线的核心公式**（2026-11-20）。
 *
 * ## 为什么把它单独抽出来
 * `RunTrack.simulate` 里那个循环有 200 多行：GPS 噪声、偶发漂移、每圈错位、暂停、弱信号
 * 全搅在一起。想「让脚本侧算出一样的数」时，最麻烦的不是公式本身，而是
 * **每拍到底调了几次 `rng`**：少调一次「弱信号判定」，后面所有值就整体错位一格。
 *
 * 所以把**只跟时间有关**的那几项抽到这里：配速 AR(1)、暖身/疲劳/弯道修正、
 * 速度限幅、步频 AR(1)、步数累积。其余（噪声/漂移/暂停）留在 `simulate` 里 ——
 * 它们影响位置，不影响「这一拍该跑多快、该走几步」。
 *
 * ## 与 `simulate` 的关系
 * `simulate` **现在仍然用自己那份内联实现**（没有改成调这里）—— 因为改它风险太大，
 * 而这里的作用是**提供一个两侧都能复现的参照**：
 * 同一个种子、同一串 `gauss()`，这里算出什么速度与步数，`simulate` 在同样条件下也该算出什么。
 *
 * ## 调用顺序（改这里必须同时改脚本侧 `sd_sim_core.js`）
 * 每一拍按这个顺序消耗随机数：
 * ```
 * ① dt 抖动        → gauss()
 * ② 配速 AR(1)     → gauss()
 * ③ 步频 AR(1)     → gauss()
 * ```
 * **只有这三处**。少一处或多一处，后面全错位。
 */
object RunSimCore {

    /** 逐拍推进时带的状态。 */
    data class State(
        /** 配速的 AR(1) 累积项。 */
        val paceState: Double = 0.0,
        /** 步频的 AR(1) 累积项。 */
        val cadenceState: Double = 0.0,
        /** 尚未取整的步数累积（小数部分留到下一拍）。 */
        val stepAccum: Double = 0.0,
        /** 上一拍的速度（米/秒），速度限幅要用。 */
        val prevSpeed: Double = 0.0,
        /** 已跑距离（米）。 */
        val moved: Double = 0.0,
        /** 已用时间（秒）。 */
        val elapsed: Double = 0.0
    )

    /** 一拍的结果。 */
    data class Step(
        val state: State,
        /** 这一拍实际用时（秒），已含抖动。 */
        val dt: Double,
        /** 这一拍的速度（米/秒）。 */
        val speed: Double,
        /** 这一拍的步频（步/分）。 */
        val cadence: Double,
        /** 这一拍新增几步（整数）。 */
        val stepDelta: Int,
        /** 这一拍新增多少米。 */
        val delta: Double,
        /** 是否已经跑到目标（再跑就超了）。 */
        val finished: Boolean
    )

    /** `smoothstep`：0→1 的平滑过渡（暖身与疲劳曲线都用它）。 */
    fun smoothstep(x: Double): Double {
        val t = x.coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 推进一拍。
     *
     * @param cfg 生成参数
     * @param st 当前状态
     * @param targetM 目标距离
     * @param gauss 下一次正态随机（**调用方负责按顺序取**，见类注释）
     * @param turn 这一拍所处的弯道强度（0 = 直道，1 = 急弯）；默认 0
     */
    fun step(
        cfg: RunTrack.Config,
        st: State,
        targetM: Double,
        gauss: () -> Double,
        turn: Double = 0.0
    ): Step {
        val paceMid = (cfg.paceMinSec + cfg.paceMaxSec) / 2.0
        val cadMid = (cfg.cadenceMin + cfg.cadenceMax) / 2.0
        val strideMid = if (cfg.strideMinM > 0 && cfg.strideMaxM > 0)
            (cfg.strideMinM + cfg.strideMaxM) / 2.0 else 0.0

        val sampleSec: Double = if (cfg.sampleSec >= 1.0) cfg.sampleSec.toDouble() else 1.0
        // ① dt 抖动
        val dt = (sampleSec * (1.0 + gauss() * 0.08)).coerceIn(0.72, sampleSec * 1.28)

        val progress = if (targetM > 0) st.moved / targetM else 0.0
        val warmup = 0.91 + 0.09 * smoothstep((progress / 0.08).coerceIn(0.0, 1.0))
        val fatigue = 1.0 - 0.055 * smoothstep(((progress - 0.68) / 0.32).coerceIn(0.0, 1.0))
        val turnFactor = 1.0 - 0.09 * turn

        // ② 配速 AR(1)
        val rho = Math.exp(-dt / 22.0)
        val paceState = rho * st.paceState + Math.sqrt(1 - rho * rho) * 0.035 * gauss()
        val kmIdx = (st.moved / 1000.0).toInt()
        val kmOff = RunTrack.kmPaceOffset(kmIdx, cfg.kmPaceJitterSec, cfg.seed)
        val paceSec = (paceMid * warmup * fatigue * turnFactor * (1 + paceState) + kmOff)
            .coerceIn(cfg.paceMinSec.toDouble(), cfg.paceMaxSec.toDouble())
        val desired = 1000.0 / paceSec
        val maxDelta = 0.42 * dt
        val prevSpeed = if (st.prevSpeed > 0.0) st.prevSpeed else (1000.0 / paceMid) * 0.82
        val speed = desired
            .coerceIn(Math.max(0.0, prevSpeed - maxDelta), prevSpeed + maxDelta)
            .coerceIn(0.0, 7.5)

        var delta = speed * dt
        var finished = false
        if (st.moved + delta > targetM) {
            delta = targetM - st.moved
            finished = true
        }
        if (delta < 0) delta = 0.0
        val moved = st.moved + delta
        val elapsed = st.elapsed + dt

        // ③ 步频 AR(1) 与步数累积
        val cadRho = Math.exp(-dt / 12.0)
        val jitter = if (cfg.cadenceJitter.isFinite() && cfg.cadenceJitter >= 0.0) cfg.cadenceJitter else 1.8
        val cadenceState = cadRho * st.cadenceState + Math.sqrt(1 - cadRho * cadRho) * jitter * gauss()
        val cad = if (speed > 0.2) {
            val raw = if (strideMid > 0) speed * 60.0 / strideMid else cadMid + cadenceState + turn * 1.5
            raw.coerceIn(cfg.cadenceMin.toDouble(), cfg.cadenceMax.toDouble())
        } else cadMid
        val stepAccum = st.stepAccum + if (speed > 0.2) cad / 60.0 * dt else 0.0
        val stepWhole = Math.round(stepAccum).toInt()
        val stepDelta = (stepWhole - Math.round(st.stepAccum).toInt()).coerceAtLeast(0)

        return Step(
            state = State(
                paceState = paceState,
                cadenceState = cadenceState,
                stepAccum = stepAccum,
                prevSpeed = speed,
                moved = moved,
                elapsed = elapsed
            ),
            dt = dt,
            speed = speed,
            cadence = cad,
            stepDelta = stepDelta,
            delta = delta,
            finished = finished
        )
    }
}
