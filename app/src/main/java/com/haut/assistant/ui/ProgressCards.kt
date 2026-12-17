package com.haut.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.model.Course
import java.time.LocalTime

/** 今日课程进度：只按本机课表与全局时间规则计算，不把未同步说成“今天没课”。 */
data class CourseDayProgress(
    val total: Int,
    val done: Int,
    val ongoing: Int,
    val text: String
) {
    val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100)

    companion object {
        fun compute(
            courses: List<Course>?,
            week: Int,
            day: Int,
            nowMinutes: Int,
            slots: Map<Int, Pair<String, String>>
        ): CourseDayProgress {
            if (courses == null) return CourseDayProgress(0, 0, 0, "课表还没同步")
            var total = 0
            var done = 0
            var ongoing = 0
            for (c in courses) {
                if (!c.occursInWeek(week)) continue
                for (s in c.sections) {
                    if (!s.valid || s.day != day) continue
                    val start = slots[s.startPeriod]?.first?.let { TimeEngine.toMinutes(it) } ?: continue
                    val end = slots[s.endPeriod]?.second?.let { TimeEngine.toMinutes(it) } ?: continue
                    total++
                    if (nowMinutes >= end) done++
                    else if (nowMinutes >= start) ongoing++
                }
            }
            val text = when {
                total == 0 -> "今天没有课"
                ongoing > 0 -> "今天 $total 节 · 已上 $done 节 · 正在上 $ongoing 节"
                done >= total -> "今天 $total 节已全部上完"
                else -> "今天 $total 节 · 已上 $done 节"
            }
            return CourseDayProgress(total, done, ongoing, text)
        }
    }
}

@Composable
fun ProgressCard(title: String, progressText: String, detail: String, percent: Int, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(14.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(progressText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { percent.coerceIn(0, 100) / 100f },
            modifier = Modifier.fillMaxWidth().height(8.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 共享的校园跑进度条状态文本。 */
fun runDetail(p: com.haut.assistant.run.SunRunProgress): String {
    val weekly = when {
        p.weekMin > 0 && p.weekMax > 0 -> "每周至少 ${p.weekMin} 次、至多 ${p.weekMax} 次"
        p.weekMin > 0 -> "每周至少 ${p.weekMin} 次"
        p.weekMax > 0 -> "每周至多 ${p.weekMax} 次"
        else -> "每周要求未公布"
    }
    return weekly
}
