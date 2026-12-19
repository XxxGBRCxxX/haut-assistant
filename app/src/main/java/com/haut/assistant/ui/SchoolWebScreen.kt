package com.haut.assistant.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.XgxtPages
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.theme.GdLook

/**
 * 「校内网页」总入口（2026-12-13 用户要求：给所有 web 功能设计功能页面）。
 *
 * 2026-12-14 补上「学习平台」一组：ITEST / U校园 / 学堂在线 三页原来在
 * [XgxtPages.PLATFORM_LIST] 里定义好了，但**没有任何界面引用它们** ——
 * 定义得再全，用户也到不了。这一页是它们唯一的入口。
 *
 * ## 为什么要有这一页
 * 学校那些页面（学工 4 页、教务 10 页、超星场地 1 页）原来散在「更多」的不同分组里，
 * 每一页都要在分组里翻；这一页按**系统**分块摆出来，一屏看清「我在学校还有哪些网页能查」。
 *
 * ## 每条点进去是什么
 * 还是 [com.haut.assistant.ui.EmbeddedWebScreen]：带同一套 Cookie 把官网装进来，
 * 只读的页在顶部挂一句话，**不提供任何自动填表 / 自动提交的按钮**。
 *
 * ## 登录态
 * 学工与教务共用 `.haut.edu.cn` 那套 CAS；没登录过教务时，这里如实说明「先去登录」，
 * 而不是打开一个空白页让人以为系统坏了。
 */
@Composable
fun SchoolWebScreen(vm: RootViewModel) {
    val nav = vm.nav
    val groups = listOf(
        "学工系统" to XgxtPages.XGXT_LIST,
        "学工个人档案" to XgxtPages.PERSONAL_LIST,
        "校园门户" to XgxtPages.PORTAL_LIST,
        "图书馆读者" to XgxtPages.LIB_LIST,
        "教务系统" to XgxtPages.JW_LIST,
        // U校园只读追踪需要网页登录态，恢复其内嵌登录入口；学堂在线保持不展示。
        "学习平台" to XgxtPages.PLATFORM_LIST.filterNot { it.key.contains("xuetang", true) || it.title.contains("学堂在线", true) },
        "超星 · 场地" to listOf(XgxtPages.SPORTS)
    )

    GdBackPage(nav = nav, title = "校内网页") { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(inner),
            contentPadding = PaddingValues(
                start = GdLook.GapL, end = GdLook.GapL,
                top = GdLook.GapL, bottom = GdLook.GapXxl
            ),
            verticalArrangement = Arrangement.spacedBy(GdLook.GapS)
        ) {
            item {
                Text(
                    "校内网页已全部改为原生页面：学工、教务、ITEST 与场地预约都走应用内功能页。" +
                        "只读查询直接展示结果；需要提交或办理的动作（请假、申诉、约场地）仍以学校系统为准。" +
                        "登录状态与教务账号共用统一登录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = GdLook.GapS)
                )
            }
            groups.forEach { (title, pages) ->
                item(key = "h-$title") {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = GdLook.GapL, bottom = GdLook.GapXs)
                    )
                }
                items(pages.size, key = { i -> pages[i].key }) { i ->
                    val page = pages[i]
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { nav.push(routeFor(page)) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(GdLook.GapL),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(page.title, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    page.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(GdLook.GapS))
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun routeFor(page: XgxtPages.Page): Route = when (page.key) {
    "jw-info" -> Route.ProfileDetail
    "jw-choose" -> Route.AllCourses
    "jw-score" -> Route.Grades
    "jw-exam" -> Route.InfoDetail(
        key = com.haut.assistant.net.api.InfoPages.EXAM_KEY,
        title = page.title,
        path = com.haut.assistant.net.api.InfoPages.examPath()
    )
    "jw-msg", "jw-plan", "jw-warn", "jw-grad", "jw-rank", "jw-book" ->
        Route.InfoDetail(
            key = page.key,
            title = page.title,
            path = "/jwglxt/" + page.url.substringAfter("/jwglxt/").substringBefore("#")
        )
    "platform-itest" -> Route.Itest
    "sports" -> Route.VenueBook
    else -> Route.WebEmbed(page.key)
}
