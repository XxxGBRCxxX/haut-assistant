package com.haut.assistant.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.haut.assistant.data.model.Course
import com.haut.assistant.timetable.QrShare
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.flow.map

/**
 * **课表二维码分享**（2026-11-30 用户要求）。
 *
 * 同学扫一下就把课表导进他自己的 App（导入后按本地课存，不会被教务重拉删掉）。
 *
 * ## 装不下就直说
 * 二维码容量有限（最大版本约 2.9 KB），18 门课的课表压完通常 900–1300 字符能装下；
 * 装不下时**不偷偷砍课**，而是提示改用「导出课表 JSON」发文件。
 */
@Composable
fun QrShareScreen(vm: RootViewModel) {
    val accountId = vm.ui.accountId
    val flow = remember(accountId) {
        vm.repo.timetable.observeCourses(accountId).map { it as List<Course>? }
    }
    val courses by flow.collectAsState(initial = null)
    val all = courses ?: emptyList()

    val packed = remember(all) { if (all.isEmpty()) null else QrShare.pack(all) }
    val bitmap = remember(packed) {
        packed?.takeIf { !it.tooLong }?.let { com.haut.assistant.lib.QrImage.bitmap(it.text, 720) }
    }

    GdBackPage(nav = vm.nav, title = "课表二维码") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            if (courses == null) {
                Text("正在读本机课表…", style = MaterialTheme.typography.bodySmall)
            } else if (all.isEmpty()) {
                Text("本机这个学期还没有课，没有可分享的课表。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            } else {
                GdSection("扫这个")
                val p = packed
                if (p == null || bitmap == null) {
                    Text(
                        QrShare.hint(p ?: QrShare.Packed("", 0)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "去课表菜单用「导出课表 JSON」，把文件发给同学，他在「从 JSON 导入课表」里选就行。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "课表二维码",
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(QrShare.hint(p), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "二维码里只有课名、老师、星期节次、周次与教室；没有你的学号姓名，" +
                        "也没有颜色与提醒设置（那些属于每台手机自己的）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
