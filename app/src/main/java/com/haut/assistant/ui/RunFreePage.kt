package com.haut.assistant.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.net.NetResult
import com.haut.assistant.run.FreeRunForm
import com.haut.assistant.run.RunBadge
import com.haut.assistant.run.RunPatterns
import com.haut.assistant.run.RunPixelPath
import com.haut.assistant.run.RunSteps
import com.haut.assistant.run.RunTrack
import com.haut.assistant.ui.common.PreviewMath
import com.haut.assistant.ui.common.TrackSizing
import com.haut.assistant.ui.common.TrackPreview
import com.haut.assistant.ui.common.ZoomBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 自由跑独立页：不判围栏、不判打卡点，只要距离够。
 *
 * 与阳光跑页分开的理由：阳光跑要先拉围栏、选场地、查计划号，而自由跑**一个都不需要** ——
 * 混在一页里，用户会以为「自由跑也得先拉围栏」。
 *
 * ## 2026-10-27 这一版加了什么（用户点名要的六件事）
 * 1. **轨迹预览**：[RunTrackView] 画出来，外面套 [ZoomBox]（双指缩放、单指拖、双击复位）；
 * 2. **提交成功的提示**：不再是页面顶上闪一句，而是就地一张卡：记录号 + 距离/时长/步数 + 去哪看这条记录；
 * 3. **文字转轨迹**：输入框 → [RunPixelPath.fromText]（用 Canvas 写字再取深色像素）；
 * 4. **黑白图转轨迹**：系统选图 → 先算 `inSampleSize` 再解码（大图不再 OOM）→ [RunPixelPath.fromBitmap]；
 * 5. **更多内置模板**：心形/五角星/圆形/花瓣/笑脸/HAUT/日期/校徽（[RunBadge]，打包进 APK 的原图）；
 * 6. **改了参数会不会用旧轨迹提交**：提交前比一次，不一致就拦住（上一版只做到「能提交」）。
 *
 * 提交只走一条链：[com.haut.assistant.run.SdApi.pushFreeRun]（开跑 → 轨迹点/步数/配速一起交）。
 */
@Composable
fun RunFreePage(
    api: com.haut.assistant.run.SdApi,
    modifier: Modifier = Modifier,
    onNotice: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var distText by remember { mutableStateOf("2005") }
    var latText by remember { mutableStateOf("34.740300") }
    var lngText by remember { mutableStateOf("113.624800") }
    var busy by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<RunTrack.Result?>(null) }
    var doneText by remember { mutableStateOf("") }
    var shapeName by remember { mutableStateOf("") }
    // 提交成功后的回执：记录号 + 那一趟的三项数据（不靠页面顶上闪一句）
    var doneRecord by remember { mutableStateOf<String?>(null) }
    var doneSummary by remember { mutableStateOf("") }
    /** 轨迹在起点周围铺多大（米，直径）。滑杆可调；默认 400 米 ≈ 400×400 的操场级范围。 */
    var spanMeters by remember { mutableStateOf(400f) }
    /** 步频抖动（步/分，0 = 一条直线）；调大曲线更起伏。用户 2026-10-27 要「可配置」。 */
    var cadenceJitter by remember { mutableStateOf(1.8f) }
    /** 步数分布：真实形态（默认，与官方记录一致）/ 均匀（最保守）。与「跑步」页同一个可配置项。 */
    var stepsJitter by remember { mutableStateOf(true) }
    // ── 与阳光跑一致的四个参数（用户 2026-10-28：「自由跑支持和阳光跑一样的设置」）──
    /** 配速区间（秒/公里）：`335` 或 `335-349`；空 = 用默认 5'35"~5'49"。 */
    var paceText by remember { mutableStateOf("335-349") }
    /** 步频区间（步/分）：`146` 或 `140-152`。 */
    var cadenceText by remember { mutableStateOf("140-152") }
    /** 步幅区间（米）：空 = 由速度与步频自动推。 */
    var strideText by remember { mutableStateOf("1.18-1.28") }
    // 总时长：670（秒）或 11:10（分:秒）；留空 = 由距离与配速算（2026-11-19）
    var durationText by remember { mutableStateOf("") }
    // 热量（千卡）；留空 = 按距离估（2026-11-19）
    var kcalText by remember { mutableStateOf("") }
    /** 中途暂停：跑到第几米停、停几秒（服务端上限 120 秒）。 */
    var pauseAtText by remember { mutableStateOf("") }
    var pauseSecText by remember { mutableStateOf("") }
    /** 参数不合法时的提示（不弹窗，直接写在参数下面） */
    var paramNote by remember { mutableStateOf("") }
    /** 这一趟轨迹在地面上的「宽 × 高」（米），来自生成的路径本身，不是采样点估算 */
    var pathExtent by remember { mutableStateOf(0.0 to 0.0) }

    // 文字 → 轨迹
    var textInput by remember { mutableStateOf("HAUT") }
    var textNote by remember { mutableStateOf("") }

    /**
     * 用界面上的参数拼 Config；不合法就写提示并回 null（调用方直接 return）。
     *
     * 为什么单独一个函数：两处生成（图案/文字/图片 与 普通圆环）必须走**同一套**校验，
     * 否则会出现「图案那条拦住了、圆环那条悄悄用默认值」这种事。
     */
    fun configOrNull(dist: Double): RunTrack.Config? {
        val parsed = FreeRunForm.build(
            distM = dist,
            paceText = paceText,
            cadenceText = cadenceText,
            strideText = strideText,
            pauseAt = pauseAtText,
            pauseSec = pauseSecText,
            durationText = durationText,
            kcalText = kcalText,
            cadenceJitter = cadenceJitter.toDouble(),
            seed = System.currentTimeMillis() / 1000
        )
        val note = parsed.note
        if (parsed.cfg == null || note != null) {
            paramNote = note.orEmpty()
            onNotice(note.orEmpty())
            return null
        }
        paramNote = ""
        return parsed.cfg
    }

    /** 归一化点列 → 绕起点的轨迹（与图案按钮同一条路）。
     *
     * ## 三件这次必须做对的事（2026-10-27 用户截图反馈）
     * 1. **保持长宽比**：点列的外接框不一定是正方形，直接按 0..1 铺到方形范围里会把字拉长
     *    （HAUT 被拉成「163 米 × 282 米」就是这么来的）。这里用较长的一边当边长、居中放进方形，
     *    形状不变形；
     * 2. **文字/图片不闭合**：闭合会在「最后一笔终点 → 第一笔起点」之间硬拉一条长直线，把字糊掉；
     * 3. **跑够距离**：`simulate` 只走一遍路径，目标 2005 米而字形周长只有几百米时**只画一部分**。
     *    这里按需要把点列重复拼接（接缝处自然连一条线），保证整趟都在字形上。
     *
     * @param closed 图案（圆/星/心/花瓣）传 true；文字、图片、校徽传 false
     */
    fun applyNormalized(pts: List<Pair<Float, Float>>, label: String, closed: Boolean) {
        if (pts.isEmpty()) {
            onNotice("「" + label + "」没生成出点来，换一个试试")
            return
        }
        val dist = distText.toDoubleOrNull() ?: 2005.0
        val lat = latText.toDoubleOrNull() ?: 34.7403
        val lng = lngText.toDoubleOrNull() ?: 113.6248

        // ① 保持长宽比地放进 0..1 的方形（居中）—— 与预览同一套（TrackSizing）
        val shaped = TrackSizing.normalizeAspect(pts)
        // ② 换算成经纬度（方形范围，边长 = 轨迹大小）
        val ring = RunTrack.buildShape(
            RunTrack.Shape.DRAW, RunTrack.LatLng(lat, lng), 40.0,
            TrackSizing.toLatLng(shaped.points, lat, lng, spanMeters.toDouble()),
            closeDrawn = closed
        )

        // ③ 不够远就再来一遍（字形周长 < 目标距离时，保证整趟都贴着字形跑）
        val path = repeatToLength(ring, dist)

        // 参数走 FreeRunForm（与阳光跑同一套规则）：错了就当场说人话，不拿默认值糊过去
        val cfg = configOrNull(dist) ?: return
        val r = RunTrack.simulate(path, cfg, startMs = System.currentTimeMillis())
        result = r
        pathExtent = TrackSizing.extentMeters(path)
        shapeName = label
        doneRecord = null
        // 「绕几圈」= 目标距离 ÷ 字形周长（至少 1 圈），写进生成结果里，让人知道是不是描了多遍
        val laps = Math.max(1, Math.ceil(dist / pathLengthOf(ring).coerceAtLeast(1.0)).toInt())
        doneText = "已生成「" + label + "」：" + r.samples.size + " 个采样点（跨度约 " +
            Math.round(spanMeters) + " 米，绕 " + laps + " 圈）"
    }

    /** 按当前距离生成一个圆环（普通自由跑）。 */
    fun generateRing() {
        val dist = distText.toDoubleOrNull() ?: 2005.0
        val lat = latText.toDoubleOrNull() ?: 34.7403
        val lng = lngText.toDoubleOrNull() ?: 113.6248
        // 周长 = 2πr → r = d/6.28，夹到 30–120 米（太小绕不出一圈，太大出校区）
        val r = (dist / 6.2832).coerceIn(30.0, 120.0)
        val ring = RunTrack.circle(RunTrack.LatLng(lat, lng), r, 240)
        val cfg = configOrNull(dist) ?: return
        val sim = RunTrack.simulate(ring, cfg, startMs = System.currentTimeMillis())
        result = sim
        shapeName = "圆形"
        doneRecord = null
        doneText = "已生成：" + sim.samples.size + " 个采样点"
    }

    // 黑白图：先按 bounds 算采样比再解码（4000×3000 直解是 48MB，选一张就崩）
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bmp = decodeSampled(ctx, uri, 1200)
        if (bmp == null) {
            onNotice("这张图打不开，换一张（PNG/JPG）")
        } else {
            try {
                val pts = RunPixelPath.fromBitmap(bmp, maxPoints = 900)
                if (pts.isEmpty()) {
                    onNotice("整张图都是白的（或太淡），换一张对比强的")
                } else {
                    applyNormalized(pts, "黑白图", closed = false)
                }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    Column(modifier.fillMaxWidth()) {
        Text("自由跑", style = MaterialTheme.typography.titleMedium)
        Text(
            "不判围栏、不判打卡点，跑够距离就算；轨迹点/步数/配速在完赛时一次交。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = distText, onValueChange = { distText = it.trim() },
                label = { Text("距离（米）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = latText, onValueChange = { latText = it.trim() },
                label = { Text("起点纬度") }, singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = lngText, onValueChange = { lngText = it.trim() },
                label = { Text("起点经度") }, singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        // ── 跑法参数（与阳光跑同一套；用户 2026-10-28 要求「自由跑支持和阳光跑一样的设置」）──
        Spacer(Modifier.height(10.dp))
        Text("跑法参数（和阳光跑一样：配速 / 步频 / 步幅 / 中途暂停）",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = paceText, onValueChange = { paceText = it.trim() },
                label = { Text("配速 秒/公里") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = cadenceText, onValueChange = { cadenceText = it.trim() },
                label = { Text("步频 步/分") }, singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = strideText, onValueChange = { strideText = it.trim() },
            label = { Text("步幅 米（留空 = 按速度与步频自动推）") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = durationText, onValueChange = { durationText = it.trim() },
                label = { Text("总时长（670 或 11:10）") }, singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = kcalText, onValueChange = { kcalText = it.trim() },
                label = { Text("热量 千卡") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
        }
        RunPauseFields(
            pauseAt = pauseAtText,
            onPauseAtChange = { pauseAtText = it.trim() },
            pauseSec = pauseSecText,
            onPauseSecChange = { pauseSecText = it.trim() },
            modifier = Modifier.fillMaxWidth()
        )
        if (paramNote.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(paramNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        } else {
            Spacer(Modifier.height(4.dp))
            Text("配速 `335` 或 `335-349`；步频 `146` 或 `140-152`；时长与热量可留空。填了时长就按时长反算配速（配速框会被覆盖）。改完要重新生成才生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ── 模板（横向滚动，一格一个形状）──
        Spacer(Modifier.height(10.dp))
        Text("内置模板（点了就按这个形状跑）", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (p in RunPatterns.ALL) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { applyNormalized(p.build(), p.name, closed = p.name != "锯齿") }
                ) { Text(p.name) }
            }
            // 校徽是内置图片（不是代码生成的形状），所以单独一格
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    val pts = RunBadge.points(ctx)
                    if (pts.isEmpty()) {
                        onNotice("校徽图读不到（资源缺失），换别的模板试试")
                    } else {
                        applyNormalized(pts, "校徽", closed = false)
                    }
                }
            ) { Text("校徽") }
        }

        // ── 文字 / 黑白图 ──
        Spacer(Modifier.height(10.dp))
        Text("或者自己给形状", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = textInput, onValueChange = { textInput = it.take(8) },
                label = { Text("写字（≤8 个字符）") }, singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    val pts = RunPixelPath.fromText(textInput.trim(), 320)
                    textNote = if (pts.isEmpty()) "这几个字没画出笔画" else "已生成 " + pts.size + " 个点"
                    if (pts.isNotEmpty()) applyNormalized(pts, "文字「" + textInput.trim() + "」", closed = false)
                }
            ) { Text("文字变轨迹") }
        }
        if (textNote.isNotBlank()) {
            Text(textNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = { pickImage.launch("image/*") }) {
                Text("选一张黑白图")
            }
            OutlinedButton(enabled = !busy, onClick = { generateRing() }) { Text("普通圆环") }
        }

        // ── 轨迹大小（在地图上铺多大）──
        Spacer(Modifier.height(10.dp))
        Text(
            "轨迹大小：跨度约 " + Math.round(spanMeters) + " 米（改了以后要重新生成才生效）",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = spanMeters,
            onValueChange = { v ->
                // 50 米一档：拖起来跟手，又不会让「差 1 米」这种没意义的精度进到界面上
                spanMeters = (Math.round(v / 50f) * 50f).coerceIn(SPAN_MIN_M, SPAN_MAX_M)
            },
            valueRange = SPAN_MIN_M..SPAN_MAX_M,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "范围 " + SPAN_MIN_M.toInt() + "–" + SPAN_MAX_M.toInt() + " 米：太小会绕成一团，太大容易跑出校区边界。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ── 步数分布 + 步频抖动（记录详情里那条「步/分钟」曲线）──
        Spacer(Modifier.height(10.dp))
        Text(
            "步数分布：均匀是按时间摊平（我端到端跑通、计入成绩时用的形态）；" +
                "跟随步频抖动更像真跑，但没在服务端验过。",
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !stepsJitter,
                onClick = { stepsJitter = false },
                label = { Text("均匀（最保守）") }
            )
            FilterChip(
                selected = stepsJitter,
                onClick = { stepsJitter = true },
                label = { Text("真实形态（与官方一致）") }
            )
        }
        Text(
            "步频抖动幅度：±" + String.format(java.util.Locale.ROOT, "%.1f", cadenceJitter) + " 步/分（0 = 不抖；改完也要重新生成）",
            style = MaterialTheme.typography.bodySmall
        )
        Slider(
            value = cadenceJitter,
            onValueChange = { v -> cadenceJitter = (Math.round(v * 10f) / 10f).coerceIn(JITTER_MIN, JITTER_MAX) },
            valueRange = JITTER_MIN..JITTER_MAX,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "范围 0–6：太小曲线还是平的，太大会被机审判「步频异常」。默认 1.8（与真机抓包同一量级）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ── 预览（只画轨迹、可缩放）──
        result?.let { r ->
            Spacer(Modifier.height(10.dp))
            Text(
                "轨迹预览" + (if (shapeName.isNotBlank()) "（" + shapeName + "）" else "") +
                    " · 只画这一趟的线 · 双指缩放、拖动、双击复位",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            val previewPts = r.samples.map { RunTrack.LatLng(it.lat, it.lng) }
            ZoomBox(key = r.hashCode()) {
                TrackPreview(
                    points = previewPts,
                    height = 240.dp,
                    caption = extentTextOf(pathExtent) + " · " + r.samples.size + " 个采样点"
                )
            }
        }

        // ── 生成 / 提交 ──
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !busy, onClick = { generateRing() }) { Text("生成轨迹") }
            Button(enabled = !busy && result != null, onClick = {
                val r = result ?: return@Button
                val lat = latText.toDoubleOrNull() ?: 34.7403
                val lng = lngText.toDoubleOrNull() ?: 113.6248
                // 提交用的永远是「已生成」那份 result，而不是输入框的当前值：
                // 改了距离却忘了重新生成，就会拿着旧轨迹去提交（现场出现过「框里 2005、提交 750」）。
                val want = distText.toDoubleOrNull()
                if (want != null && Math.abs(want - r.distanceM) > 50.0) {
                    onNotice(
                        "输入框里是 " + Math.round(want) + " 米，但当前轨迹是按 " +
                            Math.round(r.distanceM) + " 米生成的。先点「生成轨迹」再提交。"
                    )
                    return@Button
                }
                busy = true
                doneRecord = null
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        api.pushFreeRun(
                            r, lat, lng,
                            stepsMode = if (stepsJitter) RunSteps.Mode.HUMAN else RunSteps.Mode.EVEN,
                            onStage = { s -> stage = s }
                        )
                    }
                    busy = false
                    stage = ""
                    if (res is NetResult.Ok) {
                        doneRecord = res.valueOrNull()
                        doneSummary = "距离 " + Math.round(r.distanceM) + " 米 · 时长 " + r.durationS +
                            " 秒 · 步数 " + r.stepCount
                        onNotice("自由跑提交成功")
                    } else {
                        onNotice("自由跑失败：" + res.message("未知原因"))
                    }
                }
            }) { Text(if (busy) (stage.ifBlank { "提交中…" }) else "提交自由跑") }
        }

        if (doneText.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(doneText, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        result?.let { r ->
            Spacer(Modifier.height(4.dp))
            Text(
                "距离 " + "%.0f".format(r.distanceM) + " 米 · 时长 " + r.durationS + " 秒 · 步数 " + r.stepCount,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ── 提交成功的回执 ──
        doneRecord?.let { code ->
            Spacer(Modifier.height(10.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("提交成功", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("记录号 " + code, style = MaterialTheme.typography.bodyMedium)
                    if (doneSummary.isNotBlank()) {
                        Text(doneSummary, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "这条已经算在服务端上了：到「记录」页点「加载最近记录」就能看到（含轨迹回放与配速）。",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

/**
 * 轨迹大小的一行字：按外接框算出「宽 × 高 米」。
 *
 * 用 [PreviewMath] 的同一套换算（经度按 cos(lat) 修正），所以这一行说的「跨多大」
 * 与预览图里看到的比例是一致的 —— 不会出现「图上很宽、数字却说很窄」。
 */
private fun extentTextOf(extent: Pair<Double, Double>): String {
    val (w, h) = extent
    if (w <= 0.0 && h <= 0.0) return "还没有轨迹"
    return Math.round(w).toString() + " 米 × " + Math.round(h) + " 米"
}

/** 步频抖动的滑杆范围（步/分）。 */
private const val JITTER_MIN = 0f
private const val JITTER_MAX = 6f

/** 轨迹大小时滑杆的范围（米）。太小绕成一团，太大容易跑出校区。 */
private const val SPAN_MIN_M = 100f
private const val SPAN_MAX_M = 1500f

/**
 * 按最长边 [maxSide] 采样解码（先只读 bounds 再算 `inSampleSize`）。
 * 为什么不用 `decodeStream` 一把梭：4000×3000 的照片原尺寸解出来是 48MB 位图，
 * 紧接着 `RunPixelPath` 还要一个同尺寸的 `IntArray` —— 选一张就崩。
 * 轨迹只取形状，最长边 1200 足够。解不出来回 null，由调用方如实说。
 */
private fun decodeSampled(ctx: android.content.Context, uri: Uri, maxSide: Int): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    }
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while (w / (sample * 2) >= maxSide || h / (sample * 2) >= maxSide) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()
}

/** 路径总长（米）。 */
private fun pathLengthOf(path: List<RunTrack.LatLng>): Double {
    var s = 0.0
    for (i in 1 until path.size) s += RunTrack.haversine(path[i - 1], path[i])
    return s
}

/**
 * 把路径重复拼接到至少 [wantM] 米长。
 *
 * 为什么要重复：`RunTrack.simulate` 只沿路径走一遍，走到「路径总长」就停 ——
 * 目标 2005 米而字形周长只有几百米时，**只画出字形的一部分**（用户看到「HAUT 显示不全」就是这个）。
 * 接缝不额外加点：上一遍的终点直接连下一遍的起点，画出来就是一条连接线
 * （用户原话「可用一条线将字母/文字连上」）。上限 40 遍，防止畸形输入把点列撑爆。
 */
private fun repeatToLength(path: List<RunTrack.LatLng>, wantM: Double): List<RunTrack.LatLng> {
    if (path.size < 2) return path
    val one = pathLengthOf(path)
    if (one <= 1.0 || one >= wantM) return path
    val laps = Math.min(40, Math.ceil(wantM / one).toInt())
    if (laps <= 1) return path
    val out = ArrayList<RunTrack.LatLng>(path.size * laps)
    repeat(laps) { out.addAll(path) }
    return out
}