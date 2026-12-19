package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.haut.assistant.run.RunTrack
import com.haut.assistant.run.SdApi
import com.haut.assistant.run.SunRunProgress
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 记录页：「我的跑步记录」列表 + 点开后的详情（轨迹图、回放、每公里配速、步频曲线）。
 *
 * 从 `ui/RunScreen.kt` 整段搬出来的（`docs/run-screen-split-plan.md` 第 1 步），
 * **零功能变化**：一个字段、一句话都没改，只是换了个文件、把跨页状态改成参数。
 *
 * ## 为什么单独一页
 * RunScreen.kt 原来 2000 行，一天里三次按行号往中间插控件都把外层括号打破、整页编不过。
 * 记录这块是唯一「与提交链路无关」的整块（只读服务端，不写任何东西），先搬它风险最低。
 *
 * ## 跨页只拿两个参数
 * - [token]：登录态变了要重新取记录（父页面在登录成功后 recompose，这里跟着刷新）；
 * - [deviceId]：闪动按「账号 + 设备」记账，取记录时也必须带同一串。
 *
 * 页面自己不持有跨页状态（拆分方案第二节）：`recBusy`/`recs`/`detail` 全是这一页的临时 UI 状态，
 * 只在页面内部 remember，切出去再回来重新拉一次就好。
 */
@Composable
fun RunRecordPage(
    token: String,
    deviceId: String,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    // 每页各建一个 scope（拆分方案第六节）：别和提交链路共用一个，
    // 否则离开这一页时正在取详情的协程会被连坐取消、`recBusy` 永远卡在 true。
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxWidth()) {
        var recBusy by remember { mutableStateOf(false) }
        var recs by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
        var recNote by remember { mutableStateOf("") }
        var openCode by remember { mutableStateOf("") }
        var detail by remember { mutableStateOf<org.json.JSONObject?>(null) }
        Spacer(Modifier.height(6.dp))
        GdSection("我的跑步记录")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(enabled = !recBusy, onClick = {
                recBusy = true; recNote = "正在取…"
                scope.launch {
                    val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = deviceId)
                    val bob = withContext(Dispatchers.IO) { api.sunRecords(1, 10) }
                    when (bob) {
                        is NetResult.Ok -> {
                            val arr = (bob.data.optJSONObject("data") ?: bob.data).optJSONArray("list")
                            val rows = ArrayList<org.json.JSONObject>()
                            if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { rows.add(it) }
                            recs = rows
                            recNote = if (rows.isEmpty()) "服务器没有返回记录" else "共 " + rows.size + " 条"
                        }
                        is NetResult.NeedLogin -> recNote = "取记录失败：" + bob.hint
                        is NetResult.Rejected -> recNote = "取记录失败：" + bob.message
                        is NetResult.Failed -> recNote = "取记录失败：" + bob.message
                    }
                    recBusy = false
                }
            }) { Text(if (recBusy) "取记录…" else "加载最近记录") }
            if (recNote.isNotBlank()) Text(recNote, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        recs.forEach { o ->
            val code = o.optString("runRecordCode")
            val distKm = SunRunProgress.distanceOf(o) / 1000.0
            val pace = o.optInt("pace", 0)
            val freq = o.optInt("frequency", 0)
            val counted = SunRunProgress.isCounted(o)
            val day = runCatching {
                java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.CHINA)
                    .format(java.util.Date(o.optString("startTime").toLong()))
            }.getOrDefault("?")
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                onClick = {
                    if (openCode == code) { openCode = ""; detail = null }
                    else {
                        openCode = code; detail = null; recBusy = true
                        scope.launch {
                            val api = SdApi(token = token, satoken = Prefs.shandongSatoken(ctx), deviceId = deviceId)
                            val d = withContext(Dispatchers.IO) { api.recordDetail(code) }
                            // 连点两条记录时两个协程会并发：**只认最后一个被点开的**，
                            // 否则后回来的会把先回来的盖掉（B 卡下面显示 A 的轨迹/用时）。
                            if (openCode == code) {
                                detail = (d as? NetResult.Ok)?.data
                                recBusy = false
                            }
                        }
                    }
                }
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("%.3f km · %d'%02d\"/km · 步频 %d · %s".format(
                        distKm, pace / 60, pace % 60, freq, if (counted) "计入成绩" else "未计入"),
                        style = MaterialTheme.typography.bodyMedium)
                    Text(day + " · " + code, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (openCode == code) {
                        val d = detail
                        if (d == null) {
                            Text(if (recBusy) "取详情…" else "详情没拿到", style = MaterialTheme.typography.bodySmall)
                        } else {
                            // 照官方记录详情页的口径：轨迹图 + 四项关键数据 + 每公里配速 + 步频曲线
                            val poisArr = d.optJSONArray("pois")
                            val track = ArrayList<Pair<Double, Double>>()
                            if (poisArr != null) for (i in 0 until poisArr.length()) {
                                val p = poisArr.optJSONObject(i) ?: continue
                                // **必须带默认值**：`optDouble("lat")` 缺键时给的是 NaN，
                                // NaN 进了画布会让整条轨迹的坐标都算成 NaN（图上一片空白）。
                                val la = p.optDouble("lat", Double.NaN)
                                val ln = p.optDouble("lng", Double.NaN)
                                if (la.isNaN() || ln.isNaN()) continue
                                track.add(la to ln)
                            }
                            val tpArr = d.optJSONArray("targetPoints")
                            val marks = ArrayList<Pair<Double, Double>>()
                            if (tpArr != null) for (i in 0 until tpArr.length()) {
                                val p = tpArr.optJSONObject(i) ?: continue
                                val la = p.optDouble("lat", Double.NaN)
                                val ln = p.optDouble("lng", Double.NaN)
                                if (la.isNaN() || ln.isNaN()) continue
                                marks.add(la to ln)
                            }
                            val paceArr = d.optJSONArray("paceList")
                            val paces = ArrayList<Int>()
                            if (paceArr != null) for (i in 0 until paceArr.length()) paces.add(paceArr.optInt(i))
                            val stepArr = d.optJSONArray("stepList")
                            val stepIntv = d.optInt("stepInterval", 60).coerceAtLeast(1)
                            val steps = ArrayList<Int>()
                            // stepList 是「每 stepInterval 秒的步数」，换算成步频（步/分）再画
                            if (stepArr != null) for (i in 0 until stepArr.length()) {
                                steps.add(Math.round(stepArr.optInt(i) * 60f / stepIntv))
                            }

                            val dur = d.optInt("duration", 0)
                            val cal = d.optInt("calorie", 0)
                            val stepTotal = d.optInt("totalStep", 0)
                            val avgPace = d.optInt("pace", 0)

                            val times = ArrayList<Long>()
                            if (poisArr != null) for (i in 0 until poisArr.length()) {
                                val p = poisArr.optJSONObject(i) ?: continue
                                times.add(p.optString("collectTime").toLongOrNull() ?: 0L)
                            }
                            // 服务端只存了头部（用时/步数/轨迹点全是 0）= 这条是提交中断留下的，
                            // 闪动那边也画不出轨迹。这种记录不要显示「0/0 点 + 回放按钮」，
                            // 那看起来像我们算错了。
                            val incomplete = track.isEmpty() && stepTotal == 0 && dur == 0
                            if (incomplete) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                ) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text("这条记录服务端没存全", style = MaterialTheme.typography.bodyMedium)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "用时、步数、轨迹点在服务端都是 0（pois 为空），说明当时提交中途断了。" +
                                                "闪动 App 里这条也同样画不出轨迹，所以不是这边算错。以服务端记录为准，重跑一条就行。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                            var postNote by remember(code) { mutableStateOf("") }
                            var playIdx by remember(code) { mutableStateOf(track.size) }
                            var playing by remember(code) { mutableStateOf(false) }
                            LaunchedEffect(playing, code) {
                                if (!playing) return@LaunchedEffect
                                playIdx = 0
                                while (playing && playIdx < track.size) {
                                    kotlinx.coroutines.delay(40L)
                                    playIdx += (track.size / 90).coerceAtLeast(1)
                                    if (playIdx >= track.size) { playIdx = track.size; playing = false }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            TrackCanvas(
                                points = track,
                                targets = marks,
                                times = times,
                                playIndex = playIdx
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TextButton(onClick = { playing = !playing; if (!playing && playIdx >= track.size) playIdx = 0 }) {
                                    Text(if (playing) "暂停回放" else "回放轨迹")
                                }
                                Text("${if (playIdx >= track.size) track.size else playIdx}/${track.size} 点",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("慢—快按段配速染色", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text("用时 " + "%02d:%02d".format(dur / 60, dur % 60),
                                    style = MaterialTheme.typography.bodySmall)
                                Text("配速 " + "%d'%02d\"".format(avgPace / 60, avgPace % 60),
                                    style = MaterialTheme.typography.bodySmall)
                                // 服务端 calorie 是「千分之一千卡」，135151 → 135.2 千卡
                                                                       Text("千卡 " + String.format(java.util.Locale.ROOT, "%.1f", cal / 1000.0),
                                    style = MaterialTheme.typography.bodySmall)
                                Text("步数 " + stepTotal, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("轨迹点 " + track.size + " · 打卡点 " + marks.size,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            // 轨迹明信片：把这条记录渲染成 1080×1440 的图并尝试存相册
                            TextButton(
                                onClick = {
                                    if (track.size < 2) {
                                        postNote = "这条记录没有轨迹点，出不了明信片"
                                    } else {
                                        val ll = track.map { (la, ln) ->
                                            com.haut.assistant.run.RunTrack.LatLng(la, ln)
                                        }
                                        val bmp = com.haut.assistant.run.RunPostcard.render(
                                            track = ll,
                                            distanceM = d.optDouble("distance", 0.0),
                                            durationS = dur,
                                            paceSecPerKm = avgPace,
                                            kcal = Math.round(cal / 1000.0).toInt(),
                                            title = "阳光跑"
                                        )
                                        postNote = com.haut.assistant.run.RunPostcard.save(ctx, bmp)
                                    }
                                }
                            ) { Text("生成明信片") }
                            if (postNote.isNotBlank()) {
                                Text(postNote, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("每公里配速", style = MaterialTheme.typography.bodySmall)
                            PaceBars(paces)
                            Spacer(Modifier.height(10.dp))
                            Text("步频", style = MaterialTheme.typography.bodySmall)
                            CadenceLine(steps)
                            // auditDetail 可能是数组（服务端给 [..]），数组空就说明没异常
                            val auditRaw = d.opt("auditDetail")
                            val audit = when (auditRaw) {
                                is org.json.JSONArray -> if (auditRaw.length() == 0) "" else auditRaw.toString()
                                else -> d.optString("auditDetail")
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("审核：" + (if (audit.isBlank()) "服务端没给说明（默认通过）" else audit),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
