package com.haut.assistant.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Course
import com.haut.assistant.data.model.Weekday
import com.haut.assistant.data.repo.SessionGate
import com.haut.assistant.net.NetResult
import com.haut.assistant.timetable.FreeRoom
import com.haut.assistant.timetable.FreeRoomApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * **自习找空教室**（2026-12-17 接入教务全校数据）。
 *
 * 两种数据源必须分清：
 *   - 「教务全校」：向强智教务的空闲教室接口按星期/节次直接查，结果覆盖全校；
 *   - 「本机反推」：用已同步到本机的课表反推，只认识自己有课的教室。
 * 前者失败时**绝不**悄悄拿后者冒充全校，页面会保留已经拿到的全校结果（若时间未变）
 * 并在下面写清失败原因。
 */
@Composable
fun FreeRoomScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accountId = vm.ui.accountId
    val flow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by flow.collectAsState(initial = null)
    val all = courses ?: emptyList()

    val today = remember {
        com.haut.assistant.ui.StatsPhaseText.dayOfWeekOf(java.util.Calendar.getInstance())
    }
    var day by remember { mutableStateOf(if (today in 1..7) today else 1) }
    var startText by remember { mutableStateOf("1") }
    var endText by remember { mutableStateOf("2") }
    val week = vm.ui.week
    val semester = vm.ui.semester

    // 默认直接按教务全校排课查询；本机反推只作为接口失败时的辅助视图保留
    var wholeSchool by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<FreeRoomApi.Result?>(null) }
    var resultKey by remember { mutableStateOf("") }

    val start = startText.trim().toIntOrNull() ?: 0
    val end = endText.trim().toIntOrNull() ?: 0
    val key = day.toString() + "|" + start + "|" + end + "|" + week
    val list = remember(all, day, start, end, week) {
        if (start < 1 || end < start) emptyList()
        else FreeRoom.statusAt(all, day, start, end, week)
    }

    fun queryWholeSchool(forceLogin: Boolean = false) {
        if (loading) return
        if (start < 1 || end < start) {
            error = "节次填得不对（结束不能小于开始）"
            return
        }
        loading = true
        error = null
        scope.launch {
            val session = kotlinx.coroutines.withContext(Dispatchers.IO) {
                SessionGate.open(ctx, accountId, forceLogin)
            }
            if (session == null) {
                loading = false
                error = "没拿到教务会话：先到「我的 → 教务账号」确认已登录。"
                return@launch
            }
            val r = kotlinx.coroutines.withContext(Dispatchers.IO) {
                FreeRoomApi(session).query(semester, day, start, end, week)
            }
            when (r) {
                is NetResult.Ok -> {
                    loading = false
                    result = r.data
                    resultKey = key
                }
                is NetResult.NeedLogin -> {
                    loading = false
                    if (!forceLogin) {
                        queryWholeSchool(true)
                    } else {
                        error = r.hint.ifBlank { "教务会话过期了，重新登录后再试。" }
                    }
                }
                is NetResult.Rejected -> {
                    loading = false
                    error = r.message
                }
                is NetResult.Failed -> {
                    loading = false
                    error = r.message
                }
            }
        }
    }

    LaunchedEffect(wholeSchool, day, start, end, week) {
        if (wholeSchool && start >= 1 && end >= start) queryWholeSchool()
    }

    GdBackPage(nav = vm.nav, title = "自习找空教室") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !wholeSchool,
                    onClick = { wholeSchool = false },
                    label = { Text("本机课表反推") }
                )
                FilterChip(
                    selected = wholeSchool,
                    onClick = { wholeSchool = true },
                    label = { Text("教务全校") }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (wholeSchool) "按教务当前排课统计全校空闲教室，需要已登录教务；查询结果不代表临时借用或临时停课。"
                else FreeRoom.SCOPE_WHY,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(10.dp))
            GdSection("星期")
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (d in 1..7) {
                    FilterChip(
                        selected = day == d,
                        onClick = { day = d },
                        label = { Text(Weekday.of(d)?.label ?: ("第" + d + "天")) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            GdSection("节次（现在是第 " + (if (week > 0) week.toString() else "?") + " 周）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = startText,
                    onValueChange = { startText = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text("从第几节") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = endText,
                    onValueChange = { endText = it.filter { c -> c.isDigit() }.take(2) },
                    label = { Text("到第几节") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))
            if (wholeSchool) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { queryWholeSchool() }, enabled = !loading) {
                        Text(if (loading) "正在查全校…" else "查询教务全校")
                    }
                    if (result != null) {
                        TextButton(onClick = { queryWholeSchool() }, enabled = !loading) { Text("刷新") }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
                val shown = result
                if (shown != null && resultKey == key) {
                    Spacer(Modifier.height(10.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text("教务全校 · 空闲 " + shown.rooms.size + " 间教室",
                                style = MaterialTheme.typography.titleSmall)
                            if (shown.pageCapped) {
                                Text("教务一共报了 " + shown.total + " 间，这里列出前 " +
                                    shown.rooms.size + " 间。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(6.dp))
                            if (shown.rooms.isEmpty()) {
                                Text("教务这一时段没有返回空闲教室。",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            for (r in shown.rooms) {
                                val meta = listOf(r.campus, r.building,
                                    if (r.capacity.isBlank()) "" else "可坐 " + r.capacity + " 人")
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                                Text("· " + r.name + if (meta.isBlank()) "" else "（$meta）",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (error != null) {
                        Spacer(Modifier.height(4.dp))
                        Text("这次刷新失败了，上面还是上一次查询的结果。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (result != null && resultKey != key) {
                    Spacer(Modifier.height(6.dp))
                    Text("星期或节次变了，点「查询教务全校」重新拉一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (!loading && error == null) {
                    Spacer(Modifier.height(6.dp))
                    Text("还没查。点上面的按钮向教务要这个时段的空闲教室。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            if (start < 1 || end < start) "节次填得不对（结束不能小于开始）"
                            else FreeRoom.summary(list),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(6.dp))
                        val free = list.filter { it.free }
                        if (free.isNotEmpty()) {
                            Text("空着：" + free.joinToString("、") { it.room },
                                style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                        }
                        for (st in list.filter { !it.free }) {
                            Text("· " + FreeRoom.lineOf(st), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (courses == null) {
                Spacer(Modifier.height(8.dp))
                Text("正在读本机课表…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (wholeSchool) "字段只认教务回包里明确给出的教室名、校区、教学楼与座位数，缺的留空。"
                else "教室里没写名字的课不会进这一页（教务没给教室，猜一个只会把人指错地方）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
