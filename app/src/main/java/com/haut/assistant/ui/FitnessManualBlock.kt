package com.haut.assistant.ui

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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.haut.assistant.fitness.Fitness
import com.haut.assistant.fitness.FitnessStore
import com.haut.assistant.ui.common.GdLineChart
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FitnessMetric(
    val id: String,
    val title: String,
    val value: (Fitness.Record) -> Double?,
    val text: (Double) -> String
)

private fun one(v: Double): String = String.format(Locale.US, "%.1f", v)

private fun plain(v: Double?): String {
    if (v == null) return ""
    return java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
}

private fun enduranceText(sec: Double): String {
    val total = sec.toInt().coerceAtLeast(0)
    return "${total / 60}分${(total % 60).toString().padStart(2, '0')}秒"
}

private val FIT_METRICS = listOf(
    FitnessMetric("bmi", "BMI", { it.bmiValue }, { one(it) }),
    FitnessMetric("total", "总分", { Fitness.overall(it) }, { one(it) }),
    FitnessMetric("lung", "肺活量", { it.lungMl?.toDouble() }, { it.toInt().toString() + " 毫升" }),
    FitnessMetric("sprint", "50 米", { it.sprintSec }, { one(it) + " 秒" }),
    FitnessMetric("sit", "坐位体前屈", { it.sitReachCm }, { one(it) + " 厘米" }),
    FitnessMetric("jump", "立定跳远", { it.jumpCm }, { one(it) + " 厘米" }),
    FitnessMetric("strength", "引体 / 仰卧", { it.strengthCount?.toDouble() }, { it.toInt().toString() + " 次" }),
    FitnessMetric("run", "长跑", { it.enduranceSec }, { enduranceText(it) })
)

private fun buildSeries(metric: FitnessMetric, records: List<Fitness.Record>): StatsChart.Series {
    val day = SimpleDateFormat("M/d", Locale.getDefault())
    val detail = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    val points = records.mapNotNull { r ->
        val v = metric.value(r)?.takeIf { it.isFinite() } ?: return@mapNotNull null
        StatsChart.Point(
            label = day.format(Date(r.at)),
            value = v.toFloat(),
            valueText = metric.text(v),
            detail = detail.format(Date(r.at)) + "：" + metric.text(v)
        )
    }
    return StatsChart.Series(
        name = metric.title + "趋势",
        unit = StatsChart.UNIT_FITNESS,
        points = points,
        note = "按本机保存时间排序，只包含录入过这一项的记录；缺项不会自动补 0。"
    )
}

@Composable
private fun FitField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        modifier = modifier
    )
}

/** 体测手工录入：支持直接填总分、七项得分，或填原始数据自动算 BMI / 总分并画趋势。 */
@Composable
fun FitnessManualBlock() {
    val ctx = LocalContext.current
    val initial = remember { FitnessStore.load(ctx) }
    var history by remember { mutableStateOf<List<Fitness.Record>>(emptyList()) }
    var scores by remember {
        mutableStateOf(
            listOf(initial?.bmi, initial?.lung, initial?.sprint, initial?.sitReach, initial?.jump, initial?.strength, initial?.endurance)
                .map { it?.toString() ?: "" }
        )
    }
    var total by remember { mutableStateOf(plain(initial?.totalScore)) }
    var height by remember { mutableStateOf(plain(initial?.heightCm)) }
    var weight by remember { mutableStateOf(plain(initial?.weightKg)) }
    var lungMl by remember { mutableStateOf(initial?.lungMl?.toString() ?: "") }
    var sprintSec by remember { mutableStateOf(plain(initial?.sprintSec)) }
    var sitReachCm by remember { mutableStateOf(plain(initial?.sitReachCm)) }
    var jumpCm by remember { mutableStateOf(plain(initial?.jumpCm)) }
    var strengthCount by remember { mutableStateOf(initial?.strengthCount?.toString() ?: "") }
    var enduranceSec by remember { mutableStateOf(plain(initial?.enduranceSec)) }
    var metricId by remember { mutableStateOf("bmi") }
    var result by remember { mutableStateOf(initial?.let { Fitness.line(it) } ?: "填总分、七项得分或原始数据后点保存。") }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        history = withContext(Dispatchers.IO) { FitnessStore.loadAll(ctx) }
    }

    val scoreLabels = listOf(
        "BMI 得分", "肺活量得分", "50 米跑得分", "坐位体前屈得分", "立定跳远得分",
        "引体向上 / 仰卧起坐得分", "1000 米 / 800 米跑得分"
    )

    fun parseScore(raw: String): Pair<Boolean, Int?> {
        val t = raw.trim()
        if (t.isEmpty()) return true to null
        val n = t.toIntOrNull()
        return if (n != null && n in 0..100) true to n else false to null
    }

    fun parseD(raw: String, min: Double, max: Double): Pair<Boolean, Double?> {
        val t = raw.trim()
        if (t.isEmpty()) return true to null
        val d = t.toDoubleOrNull()
        return if (d != null && d.isFinite() && d in min..max) true to d else false to null
    }

    fun parseI(raw: String, min: Int, max: Int): Pair<Boolean, Int?> {
        val t = raw.trim()
        if (t.isEmpty()) return true to null
        val d = t.toDoubleOrNull()
        val n = d?.takeIf { it == it.toInt().toDouble() && it in min.toDouble()..max.toDouble() }?.toInt()
        return if (n != null) true to n else false to null
    }

    fun save() {
        val parsedScores = scores.map { parseScore(it) }
        if (parsedScores.any { !it.first }) {
            message = "七项得分可以留空，但填了就必须是 0-100 的整数。"
            return
        }
        val totalPair = parseD(total, 0.0, 100.0)
        if (!totalPair.first) {
            message = "总分请填 0-100 之间的数字。"
            return
        }
        val h = parseD(height, 80.0, 250.0)
        val w = parseD(weight, 20.0, 300.0)
        val lm = parseI(lungMl, 0, 10000)
        val sp = parseD(sprintSec, 0.0, 60.0)
        val sr = parseD(sitReachCm, -50.0, 50.0)
        val jp = parseD(jumpCm, 0.0, 400.0)
        val st = parseI(strengthCount, 0, 200)
        val ed = parseD(enduranceSec, 0.0, 3600.0)
        val rawPairs = listOf(h, w, lm, sp, sr, jp, st, ed)
        if (rawPairs.any { !it.first }) {
            message = "原始数据有数值超出范围：身高 80-250cm、体重 20-300kg、肺活量 0-10000ml、50 米 0-60 秒、坐位体前屈 -50~50cm、立定跳远 0-400cm、引体 0-200 次、长跑 0-3600 秒。"
            return
        }
        val ns = parsedScores.map { it.second }
        val hasRaw = rawPairs.any { it.second != null }
        if (totalPair.second == null && ns.all { it == null } && !hasRaw) {
            message = "至少填一项总分、七项得分或原始数据。"
            return
        }
        val r = Fitness.Record(
            at = System.currentTimeMillis(),
            bmi = ns[0],
            lung = ns[1],
            sprint = ns[2],
            sitReach = ns[3],
            jump = ns[4],
            strength = ns[5],
            endurance = ns[6],
            totalScore = totalPair.second,
            heightCm = h.second,
            weightKg = w.second,
            lungMl = lm.second,
            sprintSec = sp.second,
            sitReachCm = sr.second,
            jumpCm = jp.second,
            strengthCount = st.second,
            enduranceSec = ed.second
        )
        FitnessStore.save(ctx, r)
        history = FitnessStore.loadAll(ctx)
        val overall = Fitness.overall(r)
        val bmi = r.bmiValue
        result = when {
            overall != null -> Fitness.line(r) + (bmi?.let { " · BMI " + one(it) } ?: "")
            bmi != null -> "已保存原始数据 · BMI " + one(bmi) + "；补填总分或七项得分后可显示等级。"
            else -> "已保存原始数据；补填总分或七项得分后可显示等级。"
        }
        message = "已保存到本机体测历史。"
    }

    GdSection("体测成绩（手动录入）")
    Text(
        "可以直接填学校公布的总分；也可以填七项折算得分按常见国家学生体质健康标准权重（" +
            Fitness.weights.joinToString("、") { it.first + " " + it.second + "%" } +
            "）算参考总分。只填原始数据也能保存，BMI 会自动计算。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(8.dp))
    FitField("总分（可选，0-100）", total, { if (it.length <= 6) total = it }, Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    scoreLabels.indices.forEach { i ->
        FitField(
            scoreLabels[i] + "（可选，0-100）",
            scores[i],
            { s -> if (s.length <= 3 && s.all { it.isDigit() }) scores = scores.toMutableList().also { it[i] = s } },
            Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
    }

    Spacer(Modifier.height(6.dp))
    Text(
        "原始数据（可选，用于 BMI 和折线图）",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitField("身高 cm", height, { height = it }, Modifier.weight(1f))
        FitField("体重 kg", weight, { weight = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitField("肺活量 ml", lungMl, { lungMl = it }, Modifier.weight(1f))
        FitField("50 米 秒", sprintSec, { sprintSec = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitField("坐位体前屈 cm", sitReachCm, { sitReachCm = it }, Modifier.weight(1f))
        FitField("立定跳远 cm", jumpCm, { jumpCm = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FitField("引体/仰卧 次", strengthCount, { strengthCount = it }, Modifier.weight(1f))
        FitField("长跑 秒", enduranceSec, { enduranceSec = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Button(onClick = { save() }) { Text("保存并计算") }
    if (message.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(10.dp))
    Text(result, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

    Spacer(Modifier.height(16.dp))
    Text("体测数据趋势", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FIT_METRICS.forEach { m ->
            FilterChip(selected = metricId == m.id, onClick = { metricId = m.id }, label = { Text(m.title) })
        }
    }
    val metric = FIT_METRICS.firstOrNull { it.id == metricId } ?: FIT_METRICS.first()
    Spacer(Modifier.height(6.dp))
    GdLineChart(buildSeries(metric, history))

    if (history.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Text("历史记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        history.takeLast(10).reversed().forEach { r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(df.format(Date(r.at)), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(Fitness.line(r), style = MaterialTheme.typography.bodyMedium)
                    val bmi = r.bmiValue
                    val extras = ArrayList<String>()
                    if (bmi != null) extras.add("BMI " + one(bmi))
                    r.totalScore?.let { extras.add("录入总分 " + one(it)) }
                    if (r.lungMl != null) extras.add("肺活量 " + r.lungMl + "ml")
                    if (r.sprintSec != null) extras.add("50 米 " + plain(r.sprintSec) + "s")
                    if (r.sitReachCm != null) extras.add("体前屈 " + plain(r.sitReachCm) + "cm")
                    if (r.jumpCm != null) extras.add("跳远 " + plain(r.jumpCm) + "cm")
                    if (r.strengthCount != null) extras.add("引体/仰卧 " + r.strengthCount + " 次")
                    if (r.enduranceSec != null) extras.add("长跑 " + enduranceText(r.enduranceSec))
                    if (extras.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(extras.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "说明：这里按常见国家学生体质健康标准权重做加权参考，不替学校认定免测、缓测或毕业结论；最终以学校体育部门公布为准。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
