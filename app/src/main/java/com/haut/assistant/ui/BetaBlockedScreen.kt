package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haut.assistant.ui.common.GdBackPage


/**
 * Beta 构建中，需要去掉的功能统一落到这里。
 *
 * 对应的入口在 [MoreScreen] 里也不显示；即使从通知、深链接或旧页面跳过来，
 * 也只会看到这张说明，不会进入功能代码。
 */
@Composable
fun BetaBlockedScreen(vm: RootViewModel) {
    GdBackPage(vm.nav, "Beta 版不提供") { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "这项功能不在 Beta 版里。",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Beta 版用于公开发布，已移除自动校园跑、学习通签到和抢课。需要这些功能的同学请使用本地 Alpha 版。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
