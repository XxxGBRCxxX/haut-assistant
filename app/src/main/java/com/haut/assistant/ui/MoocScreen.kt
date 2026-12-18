package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haut.assistant.net.NetResult
import com.haut.assistant.net.api.MoocApi
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 中国大学 MOOC 公开课程查询。
 *
 * 搜索走 icourse163 的公开课程建议接口（无需登录），只展示接口真实返回的
 * 课程名 / 学校；点「官网查看」跳到官方搜索页，选课、登录和学习记录都以官网为准。
 */
@Composable
fun MoocScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    val api = remember { MoocApi() }
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var courses by remember { mutableStateOf<List<MoocApi.Course>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    fun runSearch() {
        val q = keyword.trim()
        if (q.isBlank()) { note = "先输入课程名、学校或关键词。"; return }
        if (loading) return
        loading = true
        note = "正在查询…"
        scope.launch {
            when (val r = withContext(Dispatchers.IO) { api.suggest(q) }) {
                is NetResult.Ok -> {
                    courses = r.data
                    note = "查到 ${r.data.size} 门公开课程"
                }
                else -> {
                    courses = emptyList()
                    note = r.message("MOOC 查询失败")
                }
            }
            loading = false
        }
    }

    GdBackPage(vm.nav, "中国大学 MOOC") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "输入课程名、学校或关键词，先看官方公开接口返回的课程，再点「官网查看」去官方页面登录、选课。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it.take(60) },
                label = { Text("课程 / 学校 / 关键词") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { runSearch() }, enabled = !loading, modifier = Modifier.weight(1f)) {
                    Text(if (loading) "查询中…" else "查询课程")
                }
                OutlinedButton(
                    onClick = {
                        val q = keyword.trim()
                        val url = if (q.isBlank()) MoocApi.HOME else MoocApi.searchUrl(q)
                        OfficialWebActivity.open(ctx, "中国大学 MOOC · 官方搜索", url)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("官网搜索") }
            }
            if (note.isNotBlank()) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (courses.isNotEmpty()) GdSection("公开课程（${courses.size}）")
            courses.forEach { c ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(c.name, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (c.school.isBlank()) "学校未标注" else c.school,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "课程 ID ${c.id}" + if (c.termId > 0) " · 当前学期 ${c.termId}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                OfficialWebActivity.open(
                                    ctx,
                                    "中国大学 MOOC · ${c.name}",
                                    MoocApi.searchUrl(c.name)
                                )
                            },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        ) { Text("官网查看 / 选课") }
                    }
                }
            }
            Text(
                "这里只查询公开课程目录，不显示个人成绩、学习进度或测验答案；课程内容与选课以官方页面为准。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
