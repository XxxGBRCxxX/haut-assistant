package com.haut.assistant.ai

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import com.haut.assistant.data.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * **传感器 / 手电筒 / 振动**（2026-12-02 用户要求「增加手机传感器（重力等）支持开关手电筒」）。
 *
 * 三件事都只做**当下这一刻**的读取或开关：
 * - 传感器采样最多 3 秒（长采样既费电、也没人看）；
 * - 手电筒走 `CameraManager.setTorchMode`，用完**不会自动关**，回话里会提醒；
 * - 振动只接受 ≤2 秒，且用系统 `Vibrator`，不需要额外权限（API 26+ 用 VibrationEffect）。
 *
 * 拿不到就如实说（没有传感器 / 没有闪光灯 / 被系统禁用），不编数据。
 */
object DeviceTools {

    suspend fun run(ctx: Context, tool: String, args: JSONObject): AgentTools.Result? = when (tool) {
        "device.sensors" -> listSensors(ctx)
        "device.sensor" -> readSensor(ctx, args)
        "device.flashlight" -> flashlight(ctx, args)
        "device.vibrate" -> vibrate(ctx, args)
        else -> null
    }

    // ────────────────────────── 传感器列表 ──────────────────────────

    private fun listSensors(ctx: Context): AgentTools.Result {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return AgentTools.Result(false, "这台设备没有 SensorManager")
        val all = runCatching { sm.getSensorList(Sensor.TYPE_ALL) }.getOrDefault(emptyList())
        if (all.isEmpty()) return AgentTools.Result(false, "这台设备没报出任何传感器")
        val sb = StringBuilder("共 " + all.size + " 个传感器：\n")
        for (s in all.take(30)) {
            sb.append("· ").append(s.name).append("（").append(typeName(s.type)).append("）")
                .append("  ").append(s.vendor).append("\n")
        }
        return AgentTools.Result(true, sb.toString().trim())
    }

    // ────────────────────────── 读一个传感器 ──────────────────────────

    private suspend fun readSensor(ctx: Context, args: JSONObject): AgentTools.Result {
        val raw = args.optString("type").ifBlank { args.optString("name") }
        val key = SensorText.canonical(raw)
            ?: return AgentTools.Result(
                false,
                "认不出「" + raw + "」。可用：加速度(重力)/陀螺/光/距离/磁场(指南针)/步数/气压/湿度/温度"
            )
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return AgentTools.Result(false, "这台设备没有 SensorManager")
        val type = when (key) {
            "accel" -> Sensor.TYPE_ACCELEROMETER
            "gyro" -> Sensor.TYPE_GYROSCOPE
            "light" -> Sensor.TYPE_LIGHT
            "proximity" -> Sensor.TYPE_PROXIMITY
            "magnetic" -> Sensor.TYPE_MAGNETIC_FIELD
            "step" -> Sensor.TYPE_STEP_COUNTER
            "pressure" -> Sensor.TYPE_PRESSURE
            "humidity" -> Sensor.TYPE_RELATIVE_HUMIDITY
            "temperature" -> Sensor.TYPE_AMBIENT_TEMPERATURE
            "gravity" -> Sensor.TYPE_GRAVITY
            else -> -1
        }
        val sensor = runCatching { sm.getDefaultSensor(type) }.getOrNull()
            ?: return AgentTools.Result(false, "这台设备没有「" + key + "」传感器")
        val ms = args.optInt("ms", 800).coerceIn(100, 3000)
        val samples = sample(sm, sensor, ms)
        if (samples.isEmpty()) {
            return AgentTools.Result(false, "「" + key + "」在 " + ms + "ms 内没有读数（可能被系统禁用，或传感器坏了）")
        }
        return when (key) {
            "accel", "gyro", "magnetic", "gravity" -> {
                val axes = samples.map { it.values.copyOf() }
                val last = axes.last()
                AgentTools.Result(
                    true,
                    key + "：" + SensorText.axisStats(axes) + "\n最新一帧：" + axes.last().joinToString(", ") {
                        String.format(java.util.Locale.US, "%.2f", it)
                    } + (if (key == "accel") "　" + SensorText.postureOf(last) else "") +
                        "\n（" + axes.size + " 个样本 / " + ms + "ms）"
                )
            }
            else -> {
                val scalars = samples.map { it.values.firstOrNull() ?: 0f }
                AgentTools.Result(
                    true,
                    key + "：" + SensorText.scalarStats(scalars) + "（" + scalars.size + " 个样本 / " + ms + "ms）"
                )
            }
        }
    }

    private data class Sample(val values: FloatArray)

    private suspend fun sample(sm: SensorManager, sensor: Sensor, ms: Int): List<Sample> =
        withContext(Dispatchers.Main) {
            val out = java.util.Collections.synchronizedList(ArrayList<Sample>())
            val listener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    if (out.size < 200) out.add(Sample(e.values.copyOf()))
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            }
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            withTimeoutOrNull(ms.toLong() + 500) { kotlinx.coroutines.delay(ms.toLong()) }
            runCatching { sm.unregisterListener(listener) }
            out.toList()
        }

    // ────────────────────────── 手电筒 ──────────────────────────

    private fun flashlight(ctx: Context, args: JSONObject): AgentTools.Result {
        val cam = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return AgentTools.Result(false, "拿不到相机服务")
        val id = runCatching {
            cam.cameraIdList.firstOrNull { cid ->
                cam.getCameraCharacteristics(cid)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull() ?: return AgentTools.Result(false, "这台设备没有闪光灯（或相机被占用）")

        // 给了 on 就按它；没给就按「上一次是开还是关」切换（系统读不到手电筒状态，只能自己记）
        val target = if (args.has("on")) {
            args.optBoolean("on", true)
        } else {
            !Prefs.flashlightOn(ctx)
        }
        return runCatching {
            cam.setTorchMode(id, target)
            runCatching { Prefs.setFlashlightOn(ctx, target) }
            AgentTools.Result(
                true,
                (if (target) "手电筒已打开" else "手电筒已关闭") +
                    (if (target) "（它不会自动关，记得说一句「关掉手电筒」）" else "")
            )
        }.getOrElse {
            AgentTools.Result(false, "切手电筒失败：" + (it.message ?: it.javaClass.simpleName))
        }
    }

    // ────────────────────────── 振动 ──────────────────────────

    private fun vibrate(ctx: Context, args: JSONObject): AgentTools.Result {
        val ms = args.optInt("ms", 200).coerceIn(20, 2000)
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = ctx.getSystemService(android.os.VibratorManager::class.java)
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
        } ?: return AgentTools.Result(false, "这台设备没有振动器")
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(android.os.VibrationEffect.createOneShot(ms.toLong(), android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(ms.toLong())
            }
            AgentTools.Result(true, "振动了 " + ms + "ms")
        }.getOrElse { AgentTools.Result(false, "振动失败：" + (it.message ?: it.javaClass.simpleName)) }
    }

    private fun typeName(t: Int): String = when (t) {
        Sensor.TYPE_ACCELEROMETER -> "加速度"
        Sensor.TYPE_GYROSCOPE -> "陀螺仪"
        Sensor.TYPE_LIGHT -> "光"
        Sensor.TYPE_PROXIMITY -> "距离"
        Sensor.TYPE_MAGNETIC_FIELD -> "磁场"
        Sensor.TYPE_STEP_COUNTER -> "计步"
        Sensor.TYPE_PRESSURE -> "气压"
        Sensor.TYPE_RELATIVE_HUMIDITY -> "湿度"
        Sensor.TYPE_AMBIENT_TEMPERATURE -> "温度"
        Sensor.TYPE_GRAVITY -> "重力"
        else -> "类型 " + t
    }
}
