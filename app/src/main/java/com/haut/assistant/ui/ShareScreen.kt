package com.haut.assistant.ui

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.prefs.Prefs
import com.haut.assistant.core.time.TimeEngine
import com.haut.assistant.data.repo.AppRepository
import com.haut.assistant.exam.ExamCountdown
import com.haut.assistant.exam.ExamPlan
import com.haut.assistant.planner.DdlStore
import com.haut.assistant.privacy.Redact
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** 把本机缓存整理成可粘贴文本，分享前统一走 [Redact]；不上传、不带取件码与令牌。 */
@Composable
fun ShareScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val today = LocalDate.now()
    var timetable by remember { mutableStateOf("") }
    var exams by remember { mutableStateOf("") }
    var ddl by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        timetable = withContext(Dispatchers.IO) {
            val id = vm.ui.accountId
            val courses = runCatching { AppRepository.get(ctx).timetable.courses(id) }.getOrDefault(emptyList())
            if (courses.isEmpty()) "课表还没有缓存。"
            else buildString {
                appendLine("HAUT 课表 · 第 " + TimeEngine.weekOf(Prefs.firstMonday(ctx), today) + " 周")
                appendLine("（已隐藏账号与长数字，仅含课程安排）")
                courses.forEach { c ->
                    c.sections.forEach { sec ->
                        appendLine("周${"一二三四五六日".getOrElse(sec.day - 1) { '?' }} ${sec.periodLabel}  ${c.name}  ${sec.room}")
                    }
                }
            }
        }
        exams = withContext(Dispatchers.IO) {
            val lines = Prefs.examTexts(ctx, vm.ui.accountId).lines().filter { it.isNotBlank() }
            if (lines.isEmpty()) "考试还没有缓存。"
            else lines.joinToString("\n") { l -> ExamCountdown.lineOf(ExamCountdown.parseItem(ExamPlan.Item(l, l), today), today) }
        }
        ddl = withContext(Dispatchers.IO) {
            val items = DdlStore.list(ctx).filter { !it.done }
            if (items.isEmpty()) "没有未完成 DDL。"
            else items.joinToString("\n") { "· " + it.title + if (it.dueAt != null) "（有截止时间）" else "（未设截止时间）" }
        }
    }
    fun share(label: String, body: String) {
        val clean = Redact.text(body)
        preview = clean
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, label)
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        runCatching { ctx.startActivity(Intent.createChooser(send, "脱敏分享")) }
    }
    GdBackPage(nav = vm.nav, title = "脱敏分享") { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            Text("只使用本机缓存，不向学校发请求。分享前隐藏手机号和 6 位以上数字；取件码、密码、Cookie 永不进入分享内容。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            GdSection("选择要分享的内容")
            OutlinedButton(onClick = { share("HAUT 课表", "HAUT 课表\n$timetable") }, modifier = Modifier.fillMaxWidth()) { Text("分享课表") }
            OutlinedButton(onClick = { share("HAUT 考试", "HAUT 考试安排\n$exams") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("分享考试安排") }
            OutlinedButton(onClick = { share("HAUT DDL", "HAUT DDL\n$ddl") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("分享 DDL") }
            Button(onClick = { share("HAUT 校园摘要", "HAUT 校园摘要\n\n课表\n$timetable\n\n考试\n$exams\n\nDDL\n$ddl") }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("分享全部摘要") }
            Spacer(Modifier.height(18.dp))
            GdSection("分享预览")
            Text(if (preview.isBlank()) "点上面的按钮先生成并打开系统分享面板。" else preview, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(20.dp))
        }
    }
}
