package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「教务」Tab（用户 m09842 第 18 项）。
 *
 * ## 这一页只做一件事
 * 把**问教务要数据**的五个入口摆出来，按用户实际用的顺序：
 * 成绩 → 教务信息 → 教务里的页面 → 全部课程 → 校历。
 *
 * ## 为什么不在这里再画一遍数据
 * 成绩有多少门、信息有几页，各自页面里已经写得很细了；这一页画第二遍就会有两个真相
 * （比如这里说 12 门、成绩页说 13 门）。所以这里只写**本机缓存的存在性与时间**，
 * 具体内容点进去看。
 *
 * ## 和「更多」的分工
 * 这五样从「更多」搬到这里之后，「更多」剩下的是设置、账号、抢课、图片那一类
 * **本地功能**。两个页都不再重复列同一件事。
 */
@Composable
fun JwHomeScreen(vm: RootViewModel) {
    val nav = vm.nav
    val accountId = vm.ui.accountId

    // 本机缓存了几页教务信息：只数个数，内容不在这里展开
    var cachedPages by remember(accountId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(accountId) {
        cachedPages = withContext(Dispatchers.IO) {
            if (accountId <= 0L) 0 else vm.repo.info.all(accountId).size
        }
    }

    val rows = listOf(
        JwRow(Icons.Filled.Grade, "成绩查询", "按学期看成绩与绩点，算平均绩点") { nav.push(Route.Grades) },
        JwRow(Icons.Filled.Description, "教务信息", "预警、旷课、学分、个人信息这些页面") { nav.push(Route.InfoList) },
        JwRow(Icons.Filled.Menu, "教务里的页面", "教务首页菜单上有什么，这里就列什么") { nav.push(Route.JwMenu) },
        JwRow(Icons.Filled.List, "全部课程", "这学期选的每一门课（含没排进课表的）") { nav.push(Route.AllCourses) },
        JwRow(Icons.Filled.DateRange, "校历", "教务的校历事件，顺便定本学期第一周的周一") { nav.push(Route.Calendar) }
    )

    // 用户 m14306 之后这一页不再是底部一格（那一格换成了图书馆），是从「更多 → 教务」
    // 推进来的二级页，所以要有返回箭头。
    GdPage(title = "教务", onBack = { nav.back() }) { inner ->
        com.haut.assistant.ui.common.PageScrollHost("教务") {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = if (vm.ui.accountName.isBlank()) vm.ui.studentNo else vm.ui.accountName,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "学号 " + vm.ui.studentNo,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "本机存着 " + (cachedPages?.toString() ?: "…") + " 页教务信息",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                GdSection("要问教务要的东西")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        rows.forEachIndexed { i, row ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            JwEntry(row)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
        }
        }
    }
}

/** 上面那五行的一份静态描述。写成数据是为了让「加一行」只改一处。 */
private data class JwRow(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val open: () -> Unit
)

@Composable
private fun JwEntry(row: JwRow) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { row.open() }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = row.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = row.title, style = MaterialTheme.typography.bodyLarge)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = row.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
