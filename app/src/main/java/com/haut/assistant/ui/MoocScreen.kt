package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import java.net.URLEncoder

/**
 * 中国大学 MOOC（icourse163）查询入口。
 *
 * 课程搜索、登录与学习进度都由官方网页完成，本页只负责把关键词编码后带到
 * 官方搜索页；不伪造课程列表，也不保存 MOOC 账号密码。
 */
@Composable
fun MoocScreen(vm: RootViewModel) {
    val ctx = LocalContext.current
    var keyword by remember { mutableStateOf("") }
    GdBackPage(vm.nav, "中国大学 MOOC") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "输入课程名、学校或关键词，在官方搜索页查看课程；登录、选课与学习记录都留在官方页面。",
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
            Button(
                onClick = {
                    val q = keyword.trim()
                    val url = if (q.isBlank()) "https://www.icourse163.org/"
                    else "https://www.icourse163.org/search.htm?search=" + URLEncoder.encode(q, "UTF-8")
                    OfficialWebActivity.open(ctx, "中国大学 MOOC · 课程搜索", url)
                },
                enabled = keyword.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("在官方页面搜索课程") }
            GdSection("官方直达")
            OutlinedButton(
                onClick = { OfficialWebActivity.open(ctx, "中国大学 MOOC", "https://www.icourse163.org/") },
                modifier = Modifier.fillMaxWidth()
            ) { Text("打开中国大学 MOOC 首页") }
            Text(
                "当前只提供官方网页查询入口；原生课程接口尚未接入，页面不会编造课程与成绩。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
