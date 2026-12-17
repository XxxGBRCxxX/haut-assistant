package com.haut.assistant.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.haut.assistant.platform.PlatformSpec
import com.haut.assistant.ui.common.GdPage

/**
 * **协议与端点**（2026-12-14，Alpha 9.78.13）。
 *
 * 把 [PlatformSpec] 那张账本印出来：每个平台一段，每条端点一行「方法 + 路径 + 状态 + 一句依据」。
 *
 * ## 这一页的用途不是「好看」
 *
 * 协议层最容易说错话：接口只验到 403，界面却像能用；某个路径根本不存在，却写成「暂不支持」。
 * 这一页把「哪条真通了、哪条被拒、哪条压根没打过」摆在一起，谁都能复核，
 * 也给下一个接手的人一张现成的清单（对照 `docs/协议文档/10-在线学习平台.md` 的附录）。
 *
 * ## 它不做什么
 *
 * - **不发请求**：全是离线数据（本页没有网络调用，断网也能看）；
 * - **不替你登录**：登录状态在「登录状态」那一页；
 * - **不把「没打过」说成「能用」**：状态词照 [PlatformSpec.kindText] 原样印。
 */
@Composable
fun ProtocolStatusScreen(vm: RootViewModel) {
    GdPage(title = "协议与端点", onBack = { vm.nav.back() }) { inner ->
        Column(
            Modifier.fillMaxWidth().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "这些结论都是实测记下来的：通了写「已验通」，只验到一半写「只验到一半」，" +
                    "对面拒绝写「被拒绝」，链路断在中途写「走不通」，没打过就写「没打过」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                totalsLine(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            PlatformSpec.ALL.forEach { p ->
                Card(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(p.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            p.host,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(p.conclusion, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            PlatformSpec.summary(p),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        p.endpoints.forEach { e -> EndpointRow(e) }
                    }
                }
            }

            val bad = PlatformSpec.notUsable()
            if (bad.isNotEmpty()) {
                Text(
                    "下面这 ${bad.size} 条一律不要说成「能用」",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(4.dp))
                bad.forEach { (p, e) ->
                    Text(
                        p.name + " · " + e.method + " " + e.path + " —— " + PlatformSpec.kindText(e.kind),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "依据与原始探测记录在协议文档里（仓库 `haut-protocol` 的 10-在线学习平台.md 附录 E/F）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EndpointRow(e: PlatformSpec.Endpoint) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KindChip(e.kind)
            Spacer(Modifier.padding(horizontal = 3.dp))
            Text(
                e.method + " " + e.path,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            e.note,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 状态小方块：只靠文字与颜色区分，不塞图标（读屏念得出来）。 */
@Composable
private fun KindChip(kind: PlatformSpec.Kind) {
    val scheme = MaterialTheme.colorScheme
    val bg: Color = when (kind) {
        PlatformSpec.Kind.VERIFIED -> scheme.secondaryContainer
        PlatformSpec.Kind.PARTIAL -> scheme.tertiaryContainer
        PlatformSpec.Kind.DENIED -> scheme.errorContainer
        PlatformSpec.Kind.BLOCKED -> scheme.errorContainer
        PlatformSpec.Kind.UNTRIED -> scheme.surfaceVariant
    }
    Box(
        Modifier
            .background(bg, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            PlatformSpec.kindText(kind),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurface
        )
    }
}

private fun totalsLine(): String {
    val t = PlatformSpec.totals()
    if (t.isEmpty()) return "还没有任何端点的记录"
    val order = listOf(
        PlatformSpec.Kind.VERIFIED,
        PlatformSpec.Kind.PARTIAL,
        PlatformSpec.Kind.DENIED,
        PlatformSpec.Kind.BLOCKED,
        PlatformSpec.Kind.UNTRIED
    )
    val parts = order.mapNotNull { k -> t[k]?.let { n -> PlatformSpec.kindText(k) + " " + n + " 条" } }
    return "共 " + PlatformSpec.ALL.sumOf { it.endpoints.size } + " 条端点：" + parts.joinToString("，")
}
