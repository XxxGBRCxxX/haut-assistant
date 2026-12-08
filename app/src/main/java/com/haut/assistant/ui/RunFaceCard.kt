package com.haut.assistant.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.net.NetResult
import com.haut.assistant.run.FaceCheckPoint
import com.haut.assistant.run.FacePlan
import com.haut.assistant.run.FaceSign
import com.haut.assistant.run.RunFaceConfig
import com.haut.assistant.run.SdApi
import com.haut.assistant.run.SdFace
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * L5 人脸校验的**界面**（纯逻辑在 `run/FaceSign.kt`，链路在 `run/SdFace.kt`）。
 *
 * ## 这一块按真实链路分成四步，界面也照着分
 * 1. **读账号底图**（`face/getUserFaceImg`）—— 底图为空就是没录过人脸，比对必挂，先看到再谈提交；
 * 2. **起跑预检**（`run/checkSunRunConfig`）—— 这条决定**这次到底查不查人脸**、查几次、跑到第几米查；
 * 3. **准备这次要交的照片** —— 两条路：把底图原样传上去（协议上合法，相似度必然 100），
 *    或从相册选一张（想用真脸就走这条）；
 * 4. **试校验一次** —— 现在就能看到相似度，不用等提交完才发现没过。
 *
 * 四步都做完，卡片把结果打包成 [FacePlan] 交给主页；提交时 `SdApi.pushRun(face = …)`
 * 会按预检给的次数逐次上传+比对，把每一次写进 finish 的 `faceCheckRecordList`。
 *
 * ## 没做完也要能提交
 * 这条链路上任何一步没准备好，[onPlan] 收 null，提交照旧（`faceCheckRecordList` 发空表 = 4.44.0 之前的行为）。
 * **不假装配好了** —— 那会让「提交成功但被判无效」这种事变得没法追。
 */
@Composable
fun RunFaceCard(
    token: String,
    deviceId: String,
    schoolCode: String,
    targetDistanceM: Double,
    fenceCode: String,
    plan: FacePlan?,
    onPlan: (FacePlan?) -> Unit,
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
    activityCode: String = ""
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var stepText by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var threshold by remember { mutableStateOf(FaceSign.DEFAULT_SIMILARITY) }
    var cfg by remember { mutableStateOf<RunFaceConfig?>(null) }
    var image by remember { mutableStateOf<ByteArray?>(null) }
    var imageFrom by remember { mutableStateOf("") }
    var lastCheck by remember { mutableStateOf("") }

    fun api(): SdApi = SdApi(
        token = token,
        satoken = Prefs.shandongSatoken(ctx),
        deviceId = deviceId
    )

    /** 手头三样齐了就交计划出去；缺一样就交 null（不拿半成品冒充）。 */
    fun publish() {
        val img = image
        val c = cfg
        if (img == null || img.isEmpty() || baseUrl.isBlank() || c == null || !c.required) {
            onPlan(null)
            return
        }
        val ct = FaceSign.contentTypeOf(img)
        if (ct.isBlank()) {
            onPlan(null)
            onNotice("这张图的格式认不出来（只认 jpeg/png/webp），换一张。")
            return
        }
        onPlan(
            FacePlan(
                baseUrl = baseUrl,
                image = img,
                contentType = ct,
                threshold = if (c.similarity > 0) c.similarity else threshold,
                checks = c.checks
            )
        )
    }

    /** 拉一次计划号：预检必须带 runPlanCode，而主页只在提交那一刻才去拉。 */
    suspend fun resolvePlanCode(): String {
        val plans = withContext(Dispatchers.IO) { api().runPlans() }
        val j = (plans as? NetResult.Ok)?.data ?: return ""
        return j.optJSONObject("data")?.optJSONArray("list")?.optJSONObject(0)
            ?.optString("runPlanCode")
            ?: j.optJSONArray("list")?.optJSONObject(0)?.optString("runPlanCode").orEmpty()
    }

    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(6.dp))
        GdSection("人脸校验（L5）")
        Text(
            text = "闪动的阳光跑可能要人脸核验：跑到某几米弹一次，把这一张照片跟账号底图比，相似度够了才计入成绩。" +
                "这一步在提交前自己先做一遍，比交上去被判无效便宜得多。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(enabled = !busy && token.isNotBlank(), onClick = {
                busy = true
                stepText = "正在读账号底图…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) { api().faceBase() }
                    val j = (r as? NetResult.Ok)?.data
                    if (j == null) {
                        stepText = "读底图失败：" + r.message("未知原因")
                    } else {
                        val (url, th) = SdFace.baseOf(j)
                        val d = j.optJSONObject("data") ?: j
                        baseUrl = url
                        threshold = th
                        stepText = if (url.isBlank()) {
                            "账号没有底图（faceImg 是空的）：这次人脸比对做不了，先去闪动 App 里录一次人脸。"
                        } else {
                            "底图已读到：阈值 " + th + "，faceAuth=" + d.optBoolean("faceAuth", false) +
                                "，faceEnabled=" + d.optInt("faceEnabled", -1) +
                                "，faceModelType=" + d.optInt("faceModelType", -1)
                        }
                        publish()
                    }
                    busy = false
                }
            }) { Text("读账号底图") }

            OutlinedButton(enabled = !busy && token.isNotBlank(), onClick = {
                busy = true
                stepText = "正在做起跑预检…"
                scope.launch {
                    val planCode = resolvePlanCode()
                    if (planCode.isBlank()) {
                        stepText = "拉不到跑步计划（run/plan/selectList），先重新登录一次"
                        busy = false
                        return@launch
                    }
                    if (fenceCode.isBlank()) {
                        stepText = "还没有围栏码：先点「拉围栏」，预检要带 fenceCode"
                        busy = false
                        return@launch
                    }
                    val r = withContext(Dispatchers.IO) {
                        api().checkRunConfig(
                            schoolCode = schoolCode,
                            subSchoolCode = "",
                            targetDistance = Math.round(targetDistanceM).toInt(),
                            runPlanCode = planCode,
                            fenceCode = fenceCode,
                            activityCode = activityCode
                        )
                    }
                    val j = (r as? NetResult.Ok)?.data
                    if (j == null) {
                        // 2021「学期阳光跑还没开始」也走这里：照实说，不假装验过了
                        stepText = "预检没通过：" + r.message("未知原因")
                    } else {
                        val c = SdFace.configOf(j)
                        cfg = c
                        if (c.faceImg.isNotBlank() && baseUrl.isBlank()) baseUrl = c.faceImg
                        if (c.similarity > 0) threshold = c.similarity
                        stepText = buildString {
                            append("预检：faceAuth=").append(c.faceAuth)
                            append("，runScene=").append(c.runScene)
                            append("，阈值 ").append(c.similarity)
                            append("，校验次数 ").append(c.checks.size)
                            if (c.checks.isNotEmpty()) {
                                append("（")
                                append(
                                    c.checks.joinToString("、") {
                                        it.lowerLimit.toString() + "-" + it.upperLimit + " 米"
                                    }
                                )
                                append("）")
                            }
                            append(
                                if (c.required) "。这次要人脸，下面备一张照片。"
                                else "。这次不需要人脸（faceAuth 关着或不是阳光跑场景）。"
                            )
                        }
                        publish()
                    }
                    busy = false
                }
            }) { Text("起跑预检") }
        }

        if (stepText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                stepText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                busy = true
                val bytes = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
                if (bytes == null || bytes.isEmpty()) {
                    stepText = "这张图读不出来（权限或格式问题），换一张再选。"
                } else if (bytes.size > FaceSign.MAX_IMAGE_BYTES) {
                    stepText = "这张图 " + bytes.size + " 字节，超过 8 MB 上限，换一张小的。"
                } else {
                    image = bytes
                    imageFrom = "相册"
                    stepText = "已选好一张照片（" + bytes.size + " 字节，" +
                        FaceSign.contentTypeOf(bytes).ifBlank { "格式认不出" } + "）"
                    publish()
                }
                busy = false
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(enabled = !busy && baseUrl.isNotBlank(), onClick = {
                busy = true
                stepText = "正在把底图下回来…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) { SdFace.downloadImage(baseUrl) }
                    val bytes = r.valueOrNull()
                    if (bytes == null) {
                        stepText = "下底图失败：" + r.message("未知原因")
                    } else {
                        image = bytes
                        imageFrom = "账号底图"
                        stepText = "已用账号底图当本次照片（" + bytes.size + " 字节）——" +
                            "协议上合法：比对发生在阿里云侧，两张是同一个 URL 的内容，相似度是满分。"
                        publish()
                    }
                    busy = false
                }
            }) { Text("用底图当本次照片") }

            OutlinedButton(enabled = !busy, onClick = { picker.launch("image/*") }) {
                Text("从相册选一张")
            }

            TextButton(
                enabled = !busy && image != null,
                onClick = {
                    image = null
                    imageFrom = ""
                    lastCheck = ""
                    stepText = "已清掉备好的照片。"
                    onPlan(null)
                }
            ) { Text("不用人脸") }
        }

        val img = image
        if (img != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "本次照片：" + imageFrom + " · " + img.size + " 字节 · " +
                    FaceSign.contentTypeOf(img).ifBlank { "格式认不出" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Button(
                enabled = !busy && token.isNotBlank() && img != null && baseUrl.isNotBlank(),
                onClick = {
                    val bytes = image ?: return@Button
                    busy = true
                    stepText = "正在上传并比对（两条接口：OSS 上传 → 阿里云 CompareFace）…"
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            SdFace.check(
                                api = api(),
                                image = bytes,
                                contentType = FaceSign.contentTypeOf(bytes),
                                baseUrl = baseUrl,
                                threshold = threshold
                            )
                        }
                        val hit = r.valueOrNull()
                        if (hit == null) {
                            lastCheck = "试校验没成：" + r.message("未知原因")
                        } else {
                            lastCheck = if (hit.passed) {
                                "试校验通过：相似度 " + String.format(java.util.Locale.ROOT, "%.1f", hit.confidence) +
                                    " ≥ 阈值 " + hit.threshold + "。RequestId " + hit.requestId.take(12) +
                                    "…；这张图已经在 face/run/ 里了。"
                            } else {
                                "试校验没过：相似度 " + String.format(java.util.Locale.ROOT, "%.1f", hit.confidence) +
                                    " 低于阈值 " + hit.threshold + "。换一张照片（或用账号底图）再试。"
                            }
                        }
                        stepText = ""
                        busy = false
                    }
                }
            ) { Text(if (busy) "正在跑…" else "试校验一次") }
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.height(18.dp).padding(start = 8.dp),
                    strokeWidth = 2.dp
                )
            }
        }

        if (lastCheck.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Text(
                    lastCheck,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (plan != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "提交时会按预检做 " + plan.checksOrHalfway(targetDistanceM).size + " 次人脸校验，" +
                    "每一次都写进 finish 的 faceCheckRecordList（次数与距离来自 run/checkSunRunConfig）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
