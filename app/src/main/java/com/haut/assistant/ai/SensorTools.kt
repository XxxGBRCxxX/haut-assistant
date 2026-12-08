package com.haut.assistant.ai

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * **传感器与手电筒**（2026-12-02）。
 *
 * 传感器：读一次「最近 400ms 的平均值」而不是单帧 —— 单帧抖动大，模型拿到的数字会像噪声。
 * 手电筒：`CameraManager.setTorchMode`（不需要 CAMERA 之外的权限；没有闪光灯的机器如实说）。
 *
 * 两条都**不常驻**：读完就注销监听，不占电池。
 */
object SensorTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = when (tool) {
        "device.sensor" -> sensor(ctx, args)
        "device.sensorList" -> list(ctx)
        "device.flashlight" -> flashlight(ctx, args)
        else -> null
    }

    // ────────────────────────── 传感器 ──────────────────────────

    /** 名字 → Sensor 类型（认不出回 -1）。 */
    fun typeOf(name: String): Int = when (name.trim().lowercase()) {
        "accel", "accelerometer", "加速度", "加速度计" -> Sensor.TYPE_ACCELEROMETER
        "gravity", "重力" -> Sensor.TYPE_GRAVITY
        "gyro", "gyroscope", "陀螺仪" -> Sensor.TYPE_GYROSCOPE
        "light", "光照", "光线" -> Sensor.TYPE_LIGHT
        "proximity", "距离" -> Sensor.TYPE_PROXIMITY
        "magnetic", "磁场", "罗盘" -> Sensor.TYPE_MAGNETIC_FIELD
        "pressure", "气压" -> Sensor.TYPE_PRESSURE
        "step", "计步" -> Sensor.TYPE_STEP_COUNTER
        "rotation", "旋转" -> Sensor.TYPE_ROTATION_VECTOR
        else -> -1
    }

    /** 给人看的单位。 */
    fun unitOf(type: Int): String = when (type) {
        Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GRAVITY -> "m/s²"
        Sensor.TYPE_GYROSCOPE -> "rad/s"
        Sensor.TYPE_LIGHT -> "lx"
        Sensor.TYPE_PROXIMITY -> "cm"
        Sensor.TYPE_MAGNETIC_FIELD -> "μT"
        Sensor.TYPE_PRESSURE -> "hPa"
        Sensor.TYPE_STEP_COUNTER -> "步"
        else -> ""
    }

    fun labelOf(type: Int): String = when (type) {
        Sensor.TYPE_ACCELEROMETER -> "加速度"
        Sensor.TYPE_GRAVITY -> "重力"
        Sensor.TYPE_GYROSCOPE -> "陀螺仪"
        Sensor.TYPE_LIGHT -> "光照"
        Sensor.TYPE_PROXIMITY -> "距离"
        Sensor.TYPE_MAGNETIC_FIELD -> "磁场"
        Sensor.TYPE_PRESSURE -> "气压"
        Sensor.TYPE_STEP_COUNTER -> "计步"
        Sensor.TYPE_ROTATION_VECTOR -> "旋转矢量"
        else -> "传感器"
    }

    private fun list(ctx: Context): AgentTools.Result {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return AgentTools.Result(false, "这台机器没有传感器服务")
        val all = sm.getSensorList(Sensor.TYPE_ALL)
        if (all.isEmpty()) return AgentTools.Result(false, "没有可用传感器")
        val known = all.mapNotNull { s ->
            val name = when (s.type) {
                Sensor.TYPE_ACCELEROMETER -> "accel"
                Sensor.TYPE_GRAVITY -> "gravity"
                Sensor.TYPE_GYROSCOPE -> "gyro"
                Sensor.TYPE_LIGHT -> "light"
                Sensor.TYPE_PROXIMITY -> "proximity"
                Sensor.TYPE_MAGNETIC_FIELD -> "magnetic"
                Sensor.TYPE_PRESSURE -> "pressure"
                Sensor.TYPE_STEP_COUNTER -> "step"
                Sensor.TYPE_ROTATION_VECTOR -> "rotation"
                else -> null
            }
            name?.let { it to s.name }
        }
        return AgentTools.Result(
            true,
            "能读的传感器：" + known.joinToString("、") { it.first } +
                "\n（共 " + all.size + " 个传感器）用 device.sensor{type:\"accel\"} 读一次。"
        )
    }

    private suspend fun sensor(ctx: Context, args: JSONObject): AgentTools.Result {
        val name = args.optString("type").ifBlank { args.optString("name") }.trim()
        val type = typeOf(name)
        if (type < 0) {
            return AgentTools.Result(false, "不认识的传感器：「$name」。可用：accel / gravity / gyro / light / proximity / magnetic / pressure / step / rotation")
        }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return AgentTools.Result(false, "这台机器没有传感器服务")
        val s = sm.getDefaultSensor(type) ?: return AgentTools.Result(false, "这台机器没有「" + labelOf(type) + "」传感器")
        val ms = args.optInt("ms", 400).coerceIn(100, 2000)
        val values = readAverage(sm, s, ms)
            ?: return AgentTools.Result(false, "读「" + labelOf(type) + "」超时（可能被系统限制）")
        val unit = unitOf(type)
        val nums = values.joinToString(", ") { String.format(java.util.Locale.US, "%.3f", it) }
        return AgentTools.Result(
            true,
            labelOf(type) + "（最近 " + ms + "ms 平均）：" + nums + (if (unit.isBlank()) "" else " " + unit)
        )
    }

    /** 采样一段时间取平均；拿不到任何一帧回 null。 */
    private suspend fun readAverage(sm: SensorManager, s: Sensor, ms: Int): FloatArray? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val sum = HashMap<Int, Double>()
                var count = 0
                val l = object : SensorEventListener {
                    override fun onSensorChanged(e: SensorEvent) {
                        count++
                        for (i in e.values.indices) sum[i] = (sum[i] ?: 0.0) + e.values[i]
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                sm.registerListener(l, s, SensorManager.SENSOR_DELAY_UI)
                val scope = CoroutineScope(Dispatchers.Main)
                val job = scope.launch {
                    kotlinx.coroutines.delay(ms.toLong())
                    runCatching { sm.unregisterListener(l) }
                    if (!cont.isActive) return@launch
                    if (count == 0) cont.resume(null)
                    else cont.resume(FloatArray(sum.size) { i -> (sum[i] ?: 0.0).toFloat() / count })
                }
                cont.invokeOnCancellation {
                    job.cancel()
                    runCatching { sm.unregisterListener(l) }
                }
            }
        }

    // ────────────────────────── 手电筒 ──────────────────────────

    private fun flashlight(ctx: Context, args: JSONObject): AgentTools.Result {
        val on = args.optBoolean("on", args.optString("state").equals("on", true))
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return AgentTools.Result(false, "拿不到相机服务")
        val id = runCatching {
            cm.cameraIdList.firstOrNull { camId ->
                cm.getCameraCharacteristics(camId)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull() ?: return AgentTools.Result(false, "这台机器没有闪光灯")
        return runCatching {
            cm.setTorchMode(id, on)
            AgentTools.Result(true, if (on) "手电筒已打开" else "手电筒已关闭")
        }.getOrElse {
            AgentTools.Result(false, "切不了手电筒：" + (it.message ?: it.javaClass.simpleName) + "（可能被别的应用占着相机）")
        }
    }
}
